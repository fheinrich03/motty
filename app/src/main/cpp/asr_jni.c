// JNI bridge to tinyasr (speech recognition) and tinylid (spoken language identification), both
// in the static libtinyasr.a from native/build-tinyasr.sh. The natives are registered in
// JNI_OnLoad; keep NATIVE_METHODS in sync with app/src/main/java/dev/motty/voice/TinyAsrNative.kt.
//
// Every call blocks. Kotlin makes them all from one thread (dev.motty.voice.TinyAsrEngine), which
// nativeLoad pins to the big cores so tinyasr's extra threads follow it.
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "tinyasr.h"
#include "tinylid.h"

static void throw_state(JNIEnv* env, const char* message) {
  jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
  if (cls) (*env)->ThrowNew(env, cls, message);
}

// From tinyasr.h: pin the calling thread to the cores of the fastest cluster, return their count.
static int pin_to_big_cores(void) {
  int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
  for (; n < CPU_SETSIZE; n++) {
    char path[64];
    snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
    FILE* f = fopen(path, "r");
    if (f == NULL) break;
    if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
    fclose(f);
    if (cap[n] > max) max = cap[n];
  }
  cpu_set_t set;
  CPU_ZERO(&set);
  for (int i = 0; i < n; i++) {
    if (max > 0 && cap[i] * 10 >= max * 9) {
      CPU_SET(i, &set);
      big++;
    }
  }
  if (big > 0) sched_setaffinity(0, sizeof set, &set);
  return big;
}

static jint native_version(JNIEnv* env, jclass cls) {
  (void)env;
  (void)cls;
  return (jint)tinyasr_version();
}

static jlong native_load(JNIEnv* env, jclass cls, jstring asr_path, jstring vad_path) {
  (void)cls;
  const char* asr = (*env)->GetStringUTFChars(env, asr_path, NULL);
  const char* vad = (*env)->GetStringUTFChars(env, vad_path, NULL);
  char err[512] = "";
  tinyasr_models* models = tinyasr_load_file(asr, vad, err, sizeof err);
  (*env)->ReleaseStringUTFChars(env, asr_path, asr);
  (*env)->ReleaseStringUTFChars(env, vad_path, vad);
  if (models == NULL) {
    throw_state(env, err[0] ? err : "tinyasr could not load the model");
    return 0;
  }
  int big = pin_to_big_cores();
  // More than four threads is no faster (tinyasr.h measured two on a Snapdragon 8 Elite).
  tinyasr_set_threads(models, big > 0 ? (big > 4 ? 4 : big) : 1);
  return (jlong)(intptr_t)models;
}

static void native_free(JNIEnv* env, jclass cls, jlong models) {
  (void)env;
  (void)cls;
  tinyasr_free((tinyasr_models*)(intptr_t)models);
}

// Appends a JSON array of words to a growing "[[...],[...]]" buffer.
typedef struct {
  char* data;
  size_t len;
  size_t cap;
} buffer;

static int buffer_append(buffer* b, const char* text, size_t n) {
  if (b->len + n + 1 > b->cap) {
    size_t cap = b->cap ? b->cap : 4096;
    while (b->len + n + 1 > cap) cap *= 2;
    char* grown = realloc(b->data, cap);
    if (grown == NULL) return 0;
    b->data = grown;
    b->cap = cap;
  }
  memcpy(b->data + b->len, text, n);
  b->len += n;
  return 1;
}

static int drain(tinyasr_file* file, buffer* out, int* first) {
  const char* words;
  while ((words = tinyasr_file_next(file)) != NULL) {
    if (!*first && !buffer_append(out, ",", 1)) return 0;
    if (!buffer_append(out, words, strlen(words))) return 0;
    *first = 0;
  }
  return 1;
}

// The full-context pass over a whole recording. Returns the UTF-8 bytes of a JSON array of word
// arrays ([[{"text","start","end"},...],...]), as bytes because NewStringUTF takes modified UTF-8.
static jbyteArray native_transcribe(JNIEnv* env, jclass cls, jlong models, jstring language, jfloatArray pcm) {
  (void)cls;
  const char* lang = (*env)->GetStringUTFChars(env, language, NULL);
  char err[512] = "";
  tinyasr_file* file = tinyasr_file_new((tinyasr_models*)(intptr_t)models, lang, 0, err, sizeof err);
  (*env)->ReleaseStringUTFChars(env, language, lang);
  if (file == NULL) {
    throw_state(env, err[0] ? err : "tinyasr could not start");
    return NULL;
  }
  buffer out = {0};
  int first = 1;
  int ok = buffer_append(&out, "[", 1);
  jsize count = (*env)->GetArrayLength(env, pcm);
  float* samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
  // Chunks of 1 s, draining as pieces get ready, as tinyasr.h describes.
  for (jsize at = 0; ok && at < count; at += 16000) {
    jsize n = count - at < 16000 ? count - at : 16000;
    tinyasr_file_push(file, samples + at, (size_t)n);
    ok = drain(file, &out, &first);
  }
  (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
  if (ok) {
    tinyasr_file_finish(file);
    ok = drain(file, &out, &first) && buffer_append(&out, "]", 1);
  }
  tinyasr_file_free(file);
  if (!ok) {
    free(out.data);
    throw_state(env, "out of memory");
    return NULL;
  }
  jbyteArray result = (*env)->NewByteArray(env, (jsize)out.len);
  if (result) (*env)->SetByteArrayRegion(env, result, 0, (jsize)out.len, (const jbyte*)out.data);
  free(out.data);
  return result;
}

static jlong native_lid_load(JNIEnv* env, jclass cls, jbyteArray lid_bytes, jbyteArray vad_bytes) {
  (void)cls;
  jsize lid_len = (*env)->GetArrayLength(env, lid_bytes);
  jbyte* lid_data = (*env)->GetByteArrayElements(env, lid_bytes, NULL);
  TinylidModel* lid = tinylid_load((const uint8_t*)lid_data, (size_t)lid_len);
  (*env)->ReleaseByteArrayElements(env, lid_bytes, lid_data, JNI_ABORT);
  if (lid == NULL) {
    throw_state(env, "tinylid could not load the model");
    return 0;
  }
  jsize vad_len = (*env)->GetArrayLength(env, vad_bytes);
  jbyte* vad_data = (*env)->GetByteArrayElements(env, vad_bytes, NULL);
  int32_t vad = tinylid_set_vad(lid, (const uint8_t*)vad_data, (size_t)vad_len);
  (*env)->ReleaseByteArrayElements(env, vad_bytes, vad_data, JNI_ABORT);
  if (vad != 0) {
    tinylid_free(lid);
    throw_state(env, "tinylid could not load Silero VAD");
    return 0;
  }
  return (jlong)(intptr_t)lid;
}

static void native_lid_free(JNIEnv* env, jclass cls, jlong lid) {
  (void)env;
  (void)cls;
  tinylid_free((TinylidModel*)(intptr_t)lid);
}

// Which of the comma-separated candidates is spoken: "<code> <probability> <seconds of speech>",
// or null when there is no speech.
static jstring native_lid_detect(JNIEnv* env, jclass cls, jlong lid_handle, jfloatArray pcm, jstring candidates) {
  (void)cls;
  TinylidModel* lid = (TinylidModel*)(intptr_t)lid_handle;
  jsize count = (*env)->GetArrayLength(env, pcm);
  float* samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
  float* speech = malloc((size_t)(count > 0 ? count : 1) * sizeof(float));
  int64_t speech_len = speech ? tinylid_speech(lid, samples, (size_t)count, speech) : -1;
  free(speech);
  const char* codes = (*env)->GetStringUTFChars(env, candidates, NULL);
  char lang[32] = "";
  float p = 0;
  int32_t found = tinylid_detect(lid, samples, (size_t)count, codes, lang, sizeof lang, &p);
  (*env)->ReleaseStringUTFChars(env, candidates, codes);
  (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
  if (found != 1) return NULL;
  char result[64];
  snprintf(result, sizeof result, "%s %.4f %.3f", lang, (double)p, speech_len > 0 ? (double)speech_len / 16000.0 : 0.0);
  return (*env)->NewStringUTF(env, result);
}

static const JNINativeMethod NATIVE_METHODS[] = {
    {"version", "()I", (void*)native_version},
    {"load", "(Ljava/lang/String;Ljava/lang/String;)J", (void*)native_load},
    {"free", "(J)V", (void*)native_free},
    {"transcribe", "(JLjava/lang/String;[F)[B", (void*)native_transcribe},
    {"lidLoad", "([B[B)J", (void*)native_lid_load},
    {"lidFree", "(J)V", (void*)native_lid_free},
    {"lidDetect", "(J[FLjava/lang/String;)Ljava/lang/String;", (void*)native_lid_detect},
};

JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* reserved) {
  (void)reserved;
  JNIEnv* env = NULL;
  if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
  jclass cls = (*env)->FindClass(env, "dev/motty/voice/TinyAsrNative");
  if (!cls) return JNI_ERR;
  jint count = (jint)(sizeof(NATIVE_METHODS) / sizeof(NATIVE_METHODS[0]));
  if ((*env)->RegisterNatives(env, cls, NATIVE_METHODS, count) != JNI_OK) return JNI_ERR;
  return JNI_VERSION_1_6;
}
