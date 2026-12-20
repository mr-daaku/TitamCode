#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <pty.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>

static void close_fd_quiet(int fd) {
  if (fd >= 0) {
    close(fd);
  }
}

/**
 * Forks a real PTY (openpty/forkpty) and execs argv[0] with the given sanitized envp and cwd.
 * Returns IntArray { masterFd, childPid } on success, or throws IOException on failure.
 */
JNIEXPORT jintArray JNICALL
Java_com_example_runtime_TitanPtyNative_nativeForkPty(
    JNIEnv *env,
    jobject thiz,
    jobjectArray argvArray,
    jobjectArray envArray,
    jstring cwdStr,
    jint cols,
    jint rows) {
  (void)thiz;

  jsize argc = (*env)->GetArrayLength(env, argvArray);
  if (argc <= 0) {
    jclass ex = (*env)->FindClass(env, "java/io/IOException");
    (*env)->ThrowNew(env, ex, "argv must not be empty");
    return NULL;
  }

  char **argv = calloc((size_t)argc + 1, sizeof(char *));
  if (!argv) {
    jclass ex = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
    (*env)->ThrowNew(env, ex, "Failed to allocate argv");
    return NULL;
  }
  for (jsize i = 0; i < argc; i++) {
    jstring s = (jstring)(*env)->GetObjectArrayElement(env, argvArray, i);
    const char *utf = (*env)->GetStringUTFChars(env, s, NULL);
    argv[i] = strdup(utf ? utf : "");
    (*env)->ReleaseStringUTFChars(env, s, utf);
    (*env)->DeleteLocalRef(env, s);
  }
  argv[argc] = NULL;

  jsize envc = envArray ? (*env)->GetArrayLength(env, envArray) : 0;
  char **envp = calloc((size_t)envc + 1, sizeof(char *));
  if (!envp) {
    for (jsize i = 0; i < argc; i++) free(argv[i]);
    free(argv);
    jclass ex = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
    (*env)->ThrowNew(env, ex, "Failed to allocate envp");
    return NULL;
  }
  for (jsize i = 0; i < envc; i++) {
    jstring s = (jstring)(*env)->GetObjectArrayElement(env, envArray, i);
    const char *utf = (*env)->GetStringUTFChars(env, s, NULL);
    envp[i] = strdup(utf ? utf : "");
    (*env)->ReleaseStringUTFChars(env, s, utf);
    (*env)->DeleteLocalRef(env, s);
  }
  envp[envc] = NULL;

  const char *cwd = cwdStr ? (*env)->GetStringUTFChars(env, cwdStr, NULL) : NULL;

  struct winsize ws;
  memset(&ws, 0, sizeof(ws));
  ws.ws_col = (unsigned short)(cols > 0 ? cols : 80);
  ws.ws_row = (unsigned short)(rows > 0 ? rows : 24);

  int master_fd = -1;
  pid_t pid = forkpty(&master_fd, NULL, NULL, &ws);
  if (pid < 0) {
    int err = errno;
    if (cwd) (*env)->ReleaseStringUTFChars(env, cwdStr, cwd);
    for (jsize i = 0; i < argc; i++) free(argv[i]);
    free(argv);
    for (jsize i = 0; i < envc; i++) free(envp[i]);
    free(envp);
    jclass ex = (*env)->FindClass(env, "java/io/IOException");
    (*env)->ThrowNew(env, ex, strerror(err));
    return NULL;
  }

  if (pid == 0) {
    /* Child process */
    setsid();
    if (cwd && cwd[0] != '\0') {
      if (chdir(cwd) != 0) {
        /* Fallback to root if requested cwd missing */
        (void)chdir("/");
      }
    }
    execve(argv[0], argv, envp);
    _exit(127);
  }

  /* Parent process */
  if (cwd) (*env)->ReleaseStringUTFChars(env, cwdStr, cwd);
  for (jsize i = 0; i < argc; i++) free(argv[i]);
  free(argv);
  for (jsize i = 0; i < envc; i++) free(envp[i]);
  free(envp);

  int flags = fcntl(master_fd, F_GETFL, 0);
  if (flags >= 0) {
    fcntl(master_fd, F_SETFL, flags & ~O_NONBLOCK);
  }
  fcntl(master_fd, F_SETFD, FD_CLOEXEC);

  jintArray result = (*env)->NewIntArray(env, 2);
  jint pair[2] = {(jint)master_fd, (jint)pid};
  (*env)->SetIntArrayRegion(env, result, 0, 2, pair);
  return result;
}

JNIEXPORT jint JNICALL
Java_com_example_runtime_TitanPtyNative_nativeResize(
    JNIEnv *env,
    jobject thiz,
    jint masterFd,
    jint pid,
    jint cols,
    jint rows) {
  (void)env;
  (void)thiz;
  struct winsize ws;
  memset(&ws, 0, sizeof(ws));
  ws.ws_col = (unsigned short)(cols > 0 ? cols : 80);
  ws.ws_row = (unsigned short)(rows > 0 ? rows : 24);
  int rc = ioctl((int)masterFd, TIOCSWINSZ, &ws);
  if (pid > 0) {
    kill((pid_t)pid, SIGWINCH);
  }
  return rc == 0 ? 0 : -errno;
}

JNIEXPORT jint JNICALL
Java_com_example_runtime_TitanPtyNative_nativeRead(
    JNIEnv *env,
    jobject thiz,
    jint masterFd,
    jbyteArray buffer) {
  (void)thiz;
  jsize cap = (*env)->GetArrayLength(env, buffer);
  if (cap <= 0) return 0;
  jbyte *ptr = (*env)->GetByteArrayElements(env, buffer, NULL);
  if (!ptr) return -1;
  ssize_t n;
  do {
    n = read((int)masterFd, ptr, (size_t)cap);
  } while (n < 0 && errno == EINTR);
  (*env)->ReleaseByteArrayElements(env, buffer, ptr, 0);
  if (n < 0 && errno == EIO) {
    /* Linux PTY returns EIO when slave side closes */
    return 0;
  }
  return (jint)n;
}

JNIEXPORT jint JNICALL
Java_com_example_runtime_TitanPtyNative_nativeWrite(
    JNIEnv *env,
    jobject thiz,
    jint masterFd,
    jbyteArray data,
    jint length) {
  (void)thiz;
  if (length <= 0) return 0;
  jbyte *ptr = (*env)->GetByteArrayElements(env, data, NULL);
  if (!ptr) return -1;
  ssize_t written = 0;
  while (written < length) {
    ssize_t n = write((int)masterFd, ptr + written, (size_t)(length - written));
    if (n < 0) {
      if (errno == EINTR) continue;
      (*env)->ReleaseByteArrayElements(env, data, ptr, JNI_ABORT);
      return -errno;
    }
    written += n;
  }
  (*env)->ReleaseByteArrayElements(env, data, ptr, JNI_ABORT);
  return (jint)written;
}

JNIEXPORT jint JNICALL
Java_com_example_runtime_TitanPtyNative_nativeWaitPid(
    JNIEnv *env,
    jobject thiz,
    jint pid,
    jboolean noHang) {
  (void)env;
  (void)thiz;
  int status = 0;
  pid_t rc = waitpid((pid_t)pid, &status, noHang ? WNOHANG : 0);
  if (rc == 0) return -1; /* still running */
  if (rc < 0) return 1;
  if (WIFEXITED(status)) return WEXITSTATUS(status);
  if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
  return 0;
}

JNIEXPORT void JNICALL
Java_com_example_runtime_TitanPtyNative_nativeKill(
    JNIEnv *env,
    jobject thiz,
    jint pid,
    jint sig) {
  (void)env;
  (void)thiz;
  if (pid > 0) {
    kill((pid_t)(-pid), (int)sig);
    kill((pid_t)pid, (int)sig);
  }
}

JNIEXPORT void JNICALL
Java_com_example_runtime_TitanPtyNative_nativeClose(
    JNIEnv *env,
    jobject thiz,
    jint masterFd) {
  (void)env;
  (void)thiz;
  close_fd_quiet((int)masterFd);
}
