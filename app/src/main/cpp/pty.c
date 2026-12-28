// Starts a child process in a pseudo terminal, for mosh-client (plan phase 3). Pattern from
// ConnectBot's org_mosh_MoshClient.cpp, with argv and environment prepared before fork so the
// child only makes async-signal-safe calls until exec.
//
// The natives are registered in JNI_OnLoad. Keep NATIVE_METHODS in sync with
// app/src/main/java/dev/motty/mosh/PtyNative.kt.
#define _GNU_SOURCE  // pipe2
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <pty.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static void throw_io(JNIEnv* env, const char* format, ...) __attribute__((format(printf, 2, 3)));

static void throw_io(JNIEnv* env, const char* format, ...) {
  char message[256];
  va_list args;
  va_start(args, format);
  vsnprintf(message, sizeof(message), format, args);
  va_end(args);
  jclass cls = (*env)->FindClass(env, "java/io/IOException");
  if (cls) (*env)->ThrowNew(env, cls, message);
}

static void free_strings(char** strings) {
  if (!strings) return;
  for (char** s = strings; *s; s++) free(*s);
  free(strings);
}

/** Copies a Java String[] into a NULL-terminated C array, or returns NULL with an exception set. */
static char** to_strings(JNIEnv* env, jobjectArray array) {
  jsize count = (*env)->GetArrayLength(env, array);
  char** strings = calloc((size_t)count + 1, sizeof(char*));
  if (!strings) {
    throw_io(env, "out of memory");
    return NULL;
  }
  for (jsize i = 0; i < count; i++) {
    jstring item = (jstring)(*env)->GetObjectArrayElement(env, array, i);
    const char* chars = item ? (*env)->GetStringUTFChars(env, item, NULL) : NULL;
    strings[i] = chars ? strdup(chars) : NULL;
    if (chars) (*env)->ReleaseStringUTFChars(env, item, chars);
    if (item) (*env)->DeleteLocalRef(env, item);
    if (!strings[i]) {
      free_strings(strings);
      if (!(*env)->ExceptionCheck(env)) throw_io(env, "invalid argument %d", (int)i);
      return NULL;
    }
  }
  return strings;
}

static struct winsize window(jint cols, jint rows, jint width_px, jint height_px) {
  struct winsize size = {
      .ws_row = (unsigned short)rows,
      .ws_col = (unsigned short)cols,
      .ws_xpixel = (unsigned short)(width_px > 0 ? width_px : 0),
      .ws_ypixel = (unsigned short)(height_px > 0 ? height_px : 0),
  };
  return size;
}

/** Child side after forkpty: reset what the runtime changed, close inherited fds, exec. */
__attribute__((noreturn)) static void exec_child(const char* path, char** argv, char** envp, int error_fd,
                                                long max_fd) {
  sigset_t none;
  sigemptyset(&none);
  sigprocmask(SIG_SETMASK, &none, NULL);
  struct sigaction dfl;
  memset(&dfl, 0, sizeof(dfl));
  dfl.sa_handler = SIG_DFL;
  for (int sig = 1; sig < NSIG; sig++) sigaction(sig, &dfl, NULL);

  for (long fd = 3; fd < max_fd; fd++) {
    if (fd != error_fd) close((int)fd);
  }

  execve(path, argv, envp);
  int error = errno;
  ssize_t ignored = write(error_fd, &error, sizeof(error));
  (void)ignored;
  _exit(127);
}

static jintArray pty_start(JNIEnv* env, jclass cls, jstring path, jobjectArray argv_array,
                           jobjectArray envp_array, jint cols, jint rows, jint width_px,
                           jint height_px) {
  (void)cls;
  const char* path_chars = (*env)->GetStringUTFChars(env, path, NULL);
  if (!path_chars) return NULL;
  char* exe = strdup(path_chars);
  (*env)->ReleaseStringUTFChars(env, path, path_chars);
  char** argv = to_strings(env, argv_array);
  char** envp = argv ? to_strings(env, envp_array) : NULL;
  jintArray result = NULL;
  if (!exe || !argv || !envp) {
    if (!(*env)->ExceptionCheck(env)) throw_io(env, "out of memory");
    goto done;
  }
  if (access(exe, X_OK) != 0) {
    throw_io(env, "%s is not executable: %s", exe, strerror(errno));
    goto done;
  }

  int error_pipe[2];
  if (pipe2(error_pipe, O_CLOEXEC) != 0) {
    throw_io(env, "pipe failed: %s", strerror(errno));
    goto done;
  }
  long max_fd = sysconf(_SC_OPEN_MAX);
  if (max_fd < 0 || max_fd > 65536) max_fd = 65536;
  struct winsize size = window(cols, rows, width_px, height_px);

  int master = -1;
  pid_t pid = forkpty(&master, NULL, NULL, &size);
  if (pid == 0) exec_child(exe, argv, envp, error_pipe[1], max_fd);
  close(error_pipe[1]);
  if (pid < 0) {
    close(error_pipe[0]);
    throw_io(env, "forkpty failed: %s", strerror(errno));
    goto done;
  }
  fcntl(master, F_SETFD, FD_CLOEXEC);

  // The pipe closes on a successful exec (O_CLOEXEC) or carries exec's errno.
  int exec_error = 0;
  ssize_t read_bytes;
  do {
    read_bytes = read(error_pipe[0], &exec_error, sizeof(exec_error));
  } while (read_bytes < 0 && errno == EINTR);
  close(error_pipe[0]);
  if (read_bytes != 0) {
    waitpid(pid, NULL, 0);
    close(master);
    throw_io(env, "cannot run %s: %s", exe, read_bytes > 0 ? strerror(exec_error) : "no exec status");
    goto done;
  }

  jint values[2] = {master, (jint)pid};
  result = (*env)->NewIntArray(env, 2);
  if (result) {
    (*env)->SetIntArrayRegion(env, result, 0, 2, values);
  } else {
    kill(pid, SIGKILL);
    waitpid(pid, NULL, 0);
    close(master);
  }

done:
  free(exe);
  free_strings(argv);
  free_strings(envp);
  return result;
}

static void pty_resize(JNIEnv* env, jclass cls, jint fd, jint cols, jint rows, jint width_px,
                       jint height_px) {
  (void)cls;
  struct winsize size = window(cols, rows, width_px, height_px);
  if (ioctl(fd, TIOCSWINSZ, &size) != 0) throw_io(env, "resize failed: %s", strerror(errno));
}

/** Waits for the child to end; returns its exit code, or 128 plus the signal that killed it. */
static jint pty_wait_for(JNIEnv* env, jclass cls, jint pid) {
  (void)env;
  (void)cls;
  int status = 0;
  pid_t ended;
  do {
    ended = waitpid((pid_t)pid, &status, 0);
  } while (ended < 0 && errno == EINTR);
  if (ended < 0) return -1;
  if (WIFEXITED(status)) return WEXITSTATUS(status);
  if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
  return -1;
}

static jint pty_signal(JNIEnv* env, jclass cls, jint pid, jint signal) {
  (void)env;
  (void)cls;
  return kill((pid_t)pid, signal);
}

static const JNINativeMethod NATIVE_METHODS[] = {
    {"start", "(Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;IIII)[I", (void*)pty_start},
    {"resize", "(IIIII)V", (void*)pty_resize},
    {"waitFor", "(I)I", (void*)pty_wait_for},
    {"signal", "(II)I", (void*)pty_signal},
};

JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* reserved) {
  (void)reserved;
  JNIEnv* env = NULL;
  if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
  jclass cls = (*env)->FindClass(env, "dev/motty/mosh/PtyNative");
  if (!cls) return JNI_ERR;
  jint count = (jint)(sizeof(NATIVE_METHODS) / sizeof(NATIVE_METHODS[0]));
  if ((*env)->RegisterNatives(env, cls, NATIVE_METHODS, count) != JNI_OK) return JNI_ERR;
  return JNI_VERSION_1_6;
}
