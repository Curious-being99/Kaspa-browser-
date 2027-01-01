#include <jni.h>
#include <limits.h>
#include <pthread.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

static JavaVM *g_vm;
static jobject g_host;
static jmethodID g_on_command;
static pthread_mutex_t g_host_lock = PTHREAD_MUTEX_INITIALIZER;

JNIEXPORT void JNICALL
Java_com_example_blood_BloodBrowserHostView_nativeBindHost(JNIEnv *env, jobject self) {
    JavaVM *vm = NULL;
    if ((*env)->GetJavaVM(env, &vm) != JNI_OK || vm == NULL) return;
    jclass cls = (*env)->GetObjectClass(env, self);
    if (cls == NULL) return;
    jmethodID method = (*env)->GetMethodID(env, cls, "onBloodCommand", "(I[B)V");
    (*env)->DeleteLocalRef(env, cls);
    if (method == NULL) return;
    jobject global = (*env)->NewGlobalRef(env, self);
    if (global == NULL) return;

    pthread_mutex_lock(&g_host_lock);
    jobject previous = g_host;
    g_vm = vm;
    g_host = global;
    g_on_command = method;
    pthread_mutex_unlock(&g_host_lock);
    if (previous != NULL) (*env)->DeleteGlobalRef(env, previous);
}

JNIEXPORT void JNICALL
Java_com_example_blood_BloodBrowserHostView_nativeUnbindHost(JNIEnv *env, jobject self) {
    jobject previous = NULL;
    pthread_mutex_lock(&g_host_lock);
    if (g_host != NULL && (*env)->IsSameObject(env, g_host, self)) {
        previous = g_host;
        g_host = NULL;
        g_on_command = NULL;
    }
    pthread_mutex_unlock(&g_host_lock);
    if (previous != NULL) (*env)->DeleteGlobalRef(env, previous);
}

/* Called on Blood's render thread. The Java callback only posts to Android main. */
bool blood_browser_dispatch(uint32_t command, const uint8_t *input, size_t input_len) {
    if (input_len > (size_t)INT_MAX || (input_len > 0 && input == NULL)) return false;
    JavaVM *vm = NULL;
    jobject host = NULL;
    jmethodID callback = NULL;

    pthread_mutex_lock(&g_host_lock);
    vm = g_vm;
    pthread_mutex_unlock(&g_host_lock);
    if (vm == NULL) return false;

    /*
     * Blood may dispatch from a native render thread that has never entered
     * the JVM. Attach it before creating any local references: GetEnv on a
     * detached thread cannot provide a JNIEnv and must not be used to access
     * g_host.
     */
    JNIEnv *env = NULL;
    bool attached = false;
    jint state = (*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if ((*vm)->AttachCurrentThread(vm, (void **)&env, NULL) != JNI_OK) return false;
        attached = true;
    } else if (state != JNI_OK || env == NULL) {
        return false;
    }

    pthread_mutex_lock(&g_host_lock);
    if (g_vm == vm && g_host != NULL && g_on_command != NULL) {
        host = (*env)->NewLocalRef(env, g_host);
        callback = g_on_command;
    }
    pthread_mutex_unlock(&g_host_lock);
    if (host == NULL || callback == NULL) {
        if (attached) (*vm)->DetachCurrentThread(vm);
        return false;
    }

    jbyteArray payload = (*env)->NewByteArray(env, (jsize)input_len);
    if (payload == NULL) {
        if (attached) (*vm)->DetachCurrentThread(vm);
        return false;
    }
    if (input_len > 0) {
        (*env)->SetByteArrayRegion(env, payload, 0, (jsize)input_len, (const jbyte *)input);
    }
    if (!(*env)->ExceptionCheck(env)) {
        (*env)->CallVoidMethod(env, host, callback, (jint)command, payload);
    }
    bool ok = !(*env)->ExceptionCheck(env);
    if (!ok) (*env)->ExceptionClear(env);
    (*env)->DeleteLocalRef(env, payload);
    (*env)->DeleteLocalRef(env, host);
    if (attached) (*vm)->DetachCurrentThread(vm);
    return ok;
}
