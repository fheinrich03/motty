// JNI bridge between motty's Kotlin code and libghostty-vt.
#include <jni.h>
#include <string.h>
#include <ghostty/vt.h>

JNIEXPORT jstring JNICALL Java_dev_motty_terminal_NativeSmoke_version(JNIEnv* env, jclass cls) {
  (void)cls;
  GhosttyTerminal terminal = NULL;
  if (ghostty_terminal_new(NULL, &terminal, 80, 24) != GHOSTTY_SUCCESS) return NULL;
  const char* hello = "hello\r\n";
  ghostty_terminal_vt_write(terminal, (const uint8_t*)hello, strlen(hello));
  ghostty_terminal_free(terminal);
  return (*env)->NewStringUTF(env, GHOSTTY_VT_VERSION);
}
