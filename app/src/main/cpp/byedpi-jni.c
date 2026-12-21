#include <errno.h>
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <arpa/inet.h>

#include "byedpi/error.h"
#include "main.h"

extern int server_fd;
static pthread_mutex_t proxy_mutex = PTHREAD_MUTEX_INITIALIZER;
static int proxy_started;
static int proxy_running;
static JavaVM *gubin_vm;
volatile int g_gubin_block_quic = 0;

int __wrap_daemon(__attribute__((unused)) int nochdir, __attribute__((unused)) int noclose) {
    LOG(LOG_S, "daemon mode is not supported in the native worker");
    errno = EPERM;
    return -1;
}

JNIEXPORT jint JNICALL
Java_app_gubindpi_core_ByeDpiProxy_jniStartProxy(JNIEnv *env, __attribute__((unused)) jobject thiz, jobjectArray args) {
    pthread_mutex_lock(&proxy_mutex);
    if (proxy_started) {
        pthread_mutex_unlock(&proxy_mutex);
        LOG(LOG_S, "proxy process already used");
        return -1;
    }
    proxy_started = 1;
    pthread_mutex_unlock(&proxy_mutex);

    int argc = (*env)->GetArrayLength(env, args);
    char **argv = calloc(argc + 1, sizeof(char *));
    int result = -1;
    if (!argv) {
        return result;
    }

    for (int i = 0; i < argc; i++) {
        jstring arg = (jstring) (*env)->GetObjectArrayElement(env, args, i);
        if (!arg) {
            goto cleanup;
        }

        const char *arg_str = (*env)->GetStringUTFChars(env, arg, NULL);
        if (arg_str) {
            argv[i] = strdup(arg_str);
            (*env)->ReleaseStringUTFChars(env, arg, arg_str);
        }
        (*env)->DeleteLocalRef(env, arg);
        if (!argv[i]) {
            goto cleanup;
        }
    }

    LOG(LOG_S, "starting proxy with %d args", argc);
    pthread_mutex_lock(&proxy_mutex);
    server_fd = -1;
    proxy_running = 1;
    pthread_mutex_unlock(&proxy_mutex);

    result = main(argc, argv);

    pthread_mutex_lock(&proxy_mutex);
    proxy_running = 0;
    pthread_mutex_unlock(&proxy_mutex);
    LOG(LOG_S, "proxy return code %d", result);

cleanup:
    for (int i = 0; i < argc; i++) free(argv[i]);
    free(argv);
    return result;
}

JNIEXPORT jint JNICALL
Java_app_gubindpi_core_ByeDpiProxy_jniStopProxy(__attribute__((unused)) JNIEnv *env, __attribute__((unused)) jobject thiz) {
    LOG(LOG_S, "send shutdown to proxy");
    pthread_mutex_lock(&proxy_mutex);
    int result = proxy_running && server_fd >= 0 ? shutdown(server_fd, SHUT_RDWR) : -1;
    pthread_mutex_unlock(&proxy_mutex);
    return result;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    gubin_vm = vm;
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL
Java_app_gubindpi_core_ByeDpiProxy_jniSetBlockQuic(JNIEnv *env,
        __attribute__((unused)) jobject thiz, jboolean enabled) {
    (void)env;
    g_gubin_block_quic = enabled ? 1 : 0;
}

#ifdef ANDROID_APP
int gubin_doh_resolve(const char *host, void *out_addr) {
    if (!gubin_vm || !host || !out_addr) return 0;
    JNIEnv *env = NULL;
    if ((*gubin_vm)->GetEnv(gubin_vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK || !env)
        return 0;
    jclass cls = (*env)->FindClass(env, "app/gubindpi/core/DnsBridge");
    if (!cls) { (*env)->ExceptionClear(env); return 0; }
    jmethodID method = (*env)->GetStaticMethodID(env, cls, "resolveIpv4",
            "(Ljava/lang/String;)Ljava/lang/String;");
    if (!method) { (*env)->ExceptionClear(env); (*env)->DeleteLocalRef(env, cls); return 0; }
    jstring jhost = (*env)->NewStringUTF(env, host);
    if (!jhost) { (*env)->DeleteLocalRef(env, cls); return 0; }
    jstring result = (jstring)(*env)->CallStaticObjectMethod(env, cls, method, jhost);
    int ok = 0;
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    } else if (result) {
        const char *ip = (*env)->GetStringUTFChars(env, result, NULL);
        if (ip) {
            struct in_addr parsed;
            if (inet_pton(AF_INET, ip, &parsed) == 1) {
                memcpy(out_addr, &parsed, sizeof(parsed));
                ok = 1;
            }
            (*env)->ReleaseStringUTFChars(env, result, ip);
        }
        (*env)->DeleteLocalRef(env, result);
    }
    (*env)->DeleteLocalRef(env, jhost);
    (*env)->DeleteLocalRef(env, cls);
    return ok;
}
#endif
