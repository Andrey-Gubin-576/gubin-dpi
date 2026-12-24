#include <errno.h>
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <arpa/inet.h>

#include "byedpi/error.h"
#include "byedpi/params.h"
#include "main.h"

extern int server_fd;
static pthread_mutex_t proxy_mutex = PTHREAD_MUTEX_INITIALIZER;
static int proxy_started;
static int proxy_running;
static JavaVM *gubin_vm;
volatile int g_gubin_block_quic = 0;
#ifdef ANDROID_APP
static jclass gubin_dns_bridge_class;
static jmethodID gubin_dns_resolve_method;
static jmethodID gubin_dns_configured_method;
#endif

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
#ifdef ANDROID_APP
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK || !env) return JNI_ERR;
    jclass local_class = (*env)->FindClass(env, "app/gubindpi/core/DnsBridge");
    if (!local_class) return JNI_ERR;
    gubin_dns_bridge_class = (jclass)(*env)->NewGlobalRef(env, local_class);
    gubin_dns_resolve_method = (*env)->GetStaticMethodID(env, local_class, "resolveAddress",
            "(Ljava/lang/String;Z)Ljava/lang/String;");
    gubin_dns_configured_method = (*env)->GetStaticMethodID(env, local_class,
            "hasConfiguredResolver", "()Z");
    (*env)->DeleteLocalRef(env, local_class);
    if (!gubin_dns_bridge_class || !gubin_dns_resolve_method || !gubin_dns_configured_method) {
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        return JNI_ERR;
    }
#endif
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL
Java_app_gubindpi_core_ByeDpiProxy_jniSetBlockQuic(JNIEnv *env,
        __attribute__((unused)) jobject thiz, jboolean enabled) {
    (void)env;
    g_gubin_block_quic = enabled ? 1 : 0;
}

#ifdef ANDROID_APP
static JNIEnv *gubin_get_env(int *attached) {
    *attached = 0;
    if (!gubin_vm) return NULL;
    JNIEnv *env = NULL;
    jint status = (*gubin_vm)->GetEnv(gubin_vm, (void **)&env, JNI_VERSION_1_6);
    if (status == JNI_OK) return env;
    if (status == JNI_EDETACHED &&
        (*gubin_vm)->AttachCurrentThread(gubin_vm, &env, NULL) == JNI_OK) {
        *attached = 1;
        return env;
    }
    return NULL;
}

static void gubin_release_env(int attached) {
    if (attached && gubin_vm) (*gubin_vm)->DetachCurrentThread(gubin_vm);
}

int gubin_dns_resolver_configured(void) {
    int attached;
    JNIEnv *env = gubin_get_env(&attached);
    if (!env || !gubin_dns_bridge_class || !gubin_dns_configured_method) {
        gubin_release_env(attached);
        return 0;
    }
    jboolean configured = (*env)->CallStaticBooleanMethod(env, gubin_dns_bridge_class,
            gubin_dns_configured_method);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        configured = JNI_FALSE;
    }
    gubin_release_env(attached);
    return configured == JNI_TRUE;
}

int gubin_doh_resolve(const char *host, union sockaddr_u *out_addr, int prefer_ipv6) {
    if (!host || !out_addr) return 0;
    int attached;
    JNIEnv *env = gubin_get_env(&attached);
    if (!env || !gubin_dns_bridge_class || !gubin_dns_resolve_method) {
        gubin_release_env(attached);
        return 0;
    }
    jstring jhost = (*env)->NewStringUTF(env, host);
    if (!jhost) {
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        gubin_release_env(attached);
        return 0;
    }
    jstring result = (jstring)(*env)->CallStaticObjectMethod(env, gubin_dns_bridge_class,
            gubin_dns_resolve_method, jhost, prefer_ipv6 ? JNI_TRUE : JNI_FALSE);
    int resolved_family = 0;
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    } else if (result) {
        const char *ip = (*env)->GetStringUTFChars(env, result, NULL);
        if (ip) {
            if (inet_pton(AF_INET, ip, &out_addr->in.sin_addr) == 1) {
                resolved_family = AF_INET;
            } else if (prefer_ipv6 && inet_pton(AF_INET6, ip, &out_addr->in6.sin6_addr) == 1) {
                resolved_family = AF_INET6;
            }
            (*env)->ReleaseStringUTFChars(env, result, ip);
        }
        (*env)->DeleteLocalRef(env, result);
    }
    (*env)->DeleteLocalRef(env, jhost);
    gubin_release_env(attached);
    return resolved_family;
}
#endif
