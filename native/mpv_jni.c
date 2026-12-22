/*
 * The part of libmpv's client API the app needs, for app.meridian.client.mpv.MpvLib. Built with
 * libmpv by scripts/build-libmpv.sh. mpv reads media through the app (an `app://` address), so
 * neither it nor FFmpeg has any network code of its own.
 */
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include <mpv/client.h>
#include <mpv/stream_cb.h>

#define FN(name) Java_app_meridian_client_mpv_MpvLib_##name
#define MPV(handle) ((mpv_handle *)(intptr_t)(handle))
#define BUFFER_SIZE (256 * 1024)

extern int av_jni_set_java_vm(void *vm, void *log_ctx);

static JavaVM *vm;
static pthread_key_t attached;
static jclass object_class, long_class;
static jmethodID long_of;
static jmethodID source_open, stream_read, stream_seek, stream_size, stream_close, stream_cancel;

static void detach(void *env) {
    (void)env;
    (*vm)->DetachCurrentThread(vm);
}

/* mpv calls back on threads of its own. */
static JNIEnv *env_here(void) {
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK) return env;
    if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) return NULL;
    pthread_setspecific(attached, env);
    return env;
}

static int failed(JNIEnv *env) {
    if (!(*env)->ExceptionCheck(env)) return 0;
    (*env)->ExceptionClear(env);
    return 1;
}

JNIEXPORT jint JNI_OnLoad(JavaVM *java_vm, void *reserved) {
    (void)reserved;
    vm = java_vm;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    pthread_key_create(&attached, detach);
    object_class = (*env)->NewGlobalRef(env, (*env)->FindClass(env, "java/lang/Object"));
    long_class = (*env)->NewGlobalRef(env, (*env)->FindClass(env, "java/lang/Long"));
    long_of = (*env)->GetStaticMethodID(env, long_class, "valueOf", "(J)Ljava/lang/Long;");
    jclass source = (*env)->FindClass(env, "app/meridian/client/mpv/MpvSource");
    if (!source) return JNI_ERR;
    jclass stream = (*env)->FindClass(env, "app/meridian/client/mpv/MpvStream");
    if (!stream) return JNI_ERR;
    source_open = (*env)->GetMethodID(env, source, "open", "(Ljava/lang/String;)Lapp/meridian/client/mpv/MpvStream;");
    stream_read = (*env)->GetMethodID(env, stream, "read", "([BI)I");
    stream_seek = (*env)->GetMethodID(env, stream, "seek", "(J)J");
    stream_size = (*env)->GetMethodID(env, stream, "size", "()J");
    stream_close = (*env)->GetMethodID(env, stream, "close", "()V");
    stream_cancel = (*env)->GetMethodID(env, stream, "cancel", "()V");
    if ((*env)->ExceptionCheck(env)) return JNI_ERR;
    av_jni_set_java_vm(vm, NULL);
    return JNI_VERSION_1_6;
}

/* Text from mpv may hold any bytes, which NewStringUTF does not take; Kotlin decodes it. */
static jbyteArray bytes(JNIEnv *env, const char *text) {
    if (!text) return NULL;
    jsize n = (jsize)strlen(text);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *)text);
    return out;
}

/* A C string of UTF-8 bytes made by Kotlin; the caller frees it. */
static char *text_of(JNIEnv *env, jbyteArray value) {
    jsize n = (*env)->GetArrayLength(env, value);
    char *out = malloc((size_t)n + 1);
    if (!out) return NULL;
    (*env)->GetByteArrayRegion(env, value, 0, n, (jbyte *)out);
    out[n] = 0;
    return out;
}

/* Streams */

struct cookie {
    jobject stream;
    jbyteArray buffer;
};

static int64_t on_read(void *opaque, char *buf, uint64_t wanted) {
    struct cookie *c = opaque;
    JNIEnv *env = env_here();
    if (!env) return -1;
    jint n = wanted > BUFFER_SIZE ? BUFFER_SIZE : (jint)wanted;
    jint got = (*env)->CallIntMethod(env, c->stream, stream_read, c->buffer, n);
    if (failed(env) || got < 0) return -1;
    if (got > 0) (*env)->GetByteArrayRegion(env, c->buffer, 0, got, (jbyte *)buf);
    return got;
}

static int64_t on_seek(void *opaque, int64_t offset) {
    struct cookie *c = opaque;
    JNIEnv *env = env_here();
    if (!env) return MPV_ERROR_GENERIC;
    jlong at = (*env)->CallLongMethod(env, c->stream, stream_seek, (jlong)offset);
    return failed(env) || at < 0 ? MPV_ERROR_GENERIC : at;
}

static int64_t on_size(void *opaque) {
    struct cookie *c = opaque;
    JNIEnv *env = env_here();
    if (!env) return MPV_ERROR_UNSUPPORTED;
    jlong size = (*env)->CallLongMethod(env, c->stream, stream_size);
    return failed(env) || size < 0 ? MPV_ERROR_UNSUPPORTED : size;
}

static void on_cancel(void *opaque) {
    struct cookie *c = opaque;
    JNIEnv *env = env_here();
    if (!env) return;
    (*env)->CallVoidMethod(env, c->stream, stream_cancel);
    failed(env);
}

static void on_close(void *opaque) {
    struct cookie *c = opaque;
    JNIEnv *env = env_here();
    if (env) {
        (*env)->CallVoidMethod(env, c->stream, stream_close);
        failed(env);
        (*env)->DeleteGlobalRef(env, c->stream);
        (*env)->DeleteGlobalRef(env, c->buffer);
    }
    free(c);
}

static int on_open(void *source, char *uri, mpv_stream_cb_info *info) {
    JNIEnv *env = env_here();
    if (!env) return MPV_ERROR_LOADING_FAILED;
    /* The app makes these addresses itself, in plain ASCII. */
    jstring address = (*env)->NewStringUTF(env, uri);
    if (failed(env)) return MPV_ERROR_LOADING_FAILED;
    jobject stream = (*env)->CallObjectMethod(env, (jobject)source, source_open, address);
    int bad = failed(env) || !stream;
    (*env)->DeleteLocalRef(env, address);
    if (bad) return MPV_ERROR_LOADING_FAILED;
    struct cookie *c = calloc(1, sizeof *c);
    jbyteArray buffer = (*env)->NewByteArray(env, BUFFER_SIZE);
    if (!c || !buffer) {
        failed(env);
        free(c);
        return MPV_ERROR_NOMEM;
    }
    c->stream = (*env)->NewGlobalRef(env, stream);
    c->buffer = (*env)->NewGlobalRef(env, buffer);
    (*env)->DeleteLocalRef(env, stream);
    (*env)->DeleteLocalRef(env, buffer);
    info->cookie = c;
    info->read_fn = on_read;
    info->seek_fn = on_seek;
    info->size_fn = on_size;
    info->close_fn = on_close;
    info->cancel_fn = on_cancel;
    return 0;
}

/* Client API */

JNIEXPORT jlong JNICALL FN(create)(JNIEnv *env, jclass type) {
    (void)env;
    (void)type;
    return (jlong)(intptr_t)mpv_create();
}

JNIEXPORT jint JNICALL FN(initialize)(JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    return mpv_initialize(MPV(handle));
}

/* Opens `app://` addresses with source; returns the reference to release() after terminate(). */
JNIEXPORT jlong JNICALL FN(serve)(JNIEnv *env, jclass type, jlong handle, jobject source) {
    (void)type;
    jobject ref = (*env)->NewGlobalRef(env, source);
    if (mpv_stream_cb_add_ro(MPV(handle), "app", ref, on_open) < 0) {
        (*env)->DeleteGlobalRef(env, ref);
        return 0;
    }
    return (jlong)(intptr_t)ref;
}

JNIEXPORT void JNICALL FN(terminate)(JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    mpv_terminate_destroy(MPV(handle));
}

/* mpv takes a Surface as a global reference, which has to outlive its use. */
JNIEXPORT jlong JNICALL FN(retain)(JNIEnv *env, jclass type, jobject object) {
    (void)type;
    return (jlong)(intptr_t)(*env)->NewGlobalRef(env, object);
}

JNIEXPORT void JNICALL FN(release)(JNIEnv *env, jclass type, jlong ref) {
    (void)type;
    if (ref) (*env)->DeleteGlobalRef(env, (jobject)(intptr_t)ref);
}

/* Before initialize() this sets an option. */
JNIEXPORT jint JNICALL FN(set)(JNIEnv *env, jclass type, jlong handle, jbyteArray name, jbyteArray value) {
    (void)type;
    char *n = text_of(env, name), *v = text_of(env, value);
    int result = n && v ? mpv_set_property_string(MPV(handle), n, v) : MPV_ERROR_NOMEM;
    free(n);
    free(v);
    return result;
}

/* As set(), without waiting for the player to get to it. */
JNIEXPORT jint JNICALL FN(setAsync)(JNIEnv *env, jclass type, jlong handle, jbyteArray name, jbyteArray value) {
    (void)type;
    char *n = text_of(env, name), *v = text_of(env, value);
    int result = n && v ? mpv_set_property_async(MPV(handle), 0, n, MPV_FORMAT_STRING, &v) : MPV_ERROR_NOMEM;
    free(n);
    free(v);
    return result;
}

JNIEXPORT jbyteArray JNICALL FN(get)(JNIEnv *env, jclass type, jlong handle, jbyteArray name) {
    (void)type;
    char *n = text_of(env, name);
    char *value = n ? mpv_get_property_string(MPV(handle), n) : NULL;
    jbyteArray out = bytes(env, value);
    mpv_free(value);
    free(n);
    return out;
}

JNIEXPORT jint JNICALL FN(observe)(JNIEnv *env, jclass type, jlong handle, jbyteArray name) {
    (void)type;
    char *n = text_of(env, name);
    int result = n ? mpv_observe_property(MPV(handle), 0, n, MPV_FORMAT_STRING) : MPV_ERROR_NOMEM;
    free(n);
    return result;
}

JNIEXPORT jint JNICALL FN(command)(JNIEnv *env, jclass type, jlong handle, jlong id, jobjectArray args) {
    (void)type;
    jsize count = (*env)->GetArrayLength(env, args);
    char **list = calloc((size_t)count + 1, sizeof *list);
    if (!list) return MPV_ERROR_NOMEM;
    int ok = 1;
    for (jsize i = 0; i < count; i++) {
        jbyteArray arg = (*env)->GetObjectArrayElement(env, args, i);
        list[i] = text_of(env, arg);
        ok = ok && list[i];
        (*env)->DeleteLocalRef(env, arg);
    }
    int result = ok ? mpv_command_async(MPV(handle), (uint64_t)id, (const char **)list) : MPV_ERROR_NOMEM;
    for (jsize i = 0; i < count; i++) free(list[i]);
    free(list);
    return result;
}

JNIEXPORT jint JNICALL FN(log)(JNIEnv *env, jclass type, jlong handle, jbyteArray level) {
    (void)type;
    char *l = text_of(env, level);
    int result = l ? mpv_request_log_messages(MPV(handle), l) : MPV_ERROR_NOMEM;
    free(l);
    return result;
}

/* The next event as {kind, error, detail, entry, name, value}, or null when the wait is over. */
JNIEXPORT jobjectArray JNICALL FN(next)(JNIEnv *env, jclass type, jlong handle, jdouble seconds) {
    (void)type;
    mpv_event *event = mpv_wait_event(MPV(handle), seconds);
    if (event->event_id == MPV_EVENT_NONE) return NULL;
    jlong numbers[4] = {event->event_id, event->error, (jlong)event->reply_userdata, 0};
    jbyteArray name = NULL, value = NULL;
    switch (event->event_id) {
    case MPV_EVENT_PROPERTY_CHANGE: {
        mpv_event_property *p = event->data;
        name = bytes(env, p->name);
        if (p->format == MPV_FORMAT_STRING) value = bytes(env, *(char **)p->data);
        break;
    }
    case MPV_EVENT_COMMAND_REPLY: {
        mpv_node *result = &((mpv_event_command *)event->data)->result;
        if (result->format != MPV_FORMAT_NODE_MAP) break;
        for (int i = 0; i < result->u.list->num; i++) {
            mpv_node *field = &result->u.list->values[i];
            if (field->format == MPV_FORMAT_INT64 && !strcmp(result->u.list->keys[i], "playlist_entry_id"))
                numbers[3] = field->u.int64;
        }
        break;
    }
    case MPV_EVENT_START_FILE:
        numbers[3] = ((mpv_event_start_file *)event->data)->playlist_entry_id;
        break;
    case MPV_EVENT_END_FILE: {
        mpv_event_end_file *end = event->data;
        numbers[1] = end->error;
        numbers[2] = end->reason;
        numbers[3] = end->playlist_entry_id;
        value = bytes(env, mpv_error_string(end->error));
        break;
    }
    case MPV_EVENT_LOG_MESSAGE: {
        mpv_event_log_message *line = event->data;
        name = bytes(env, line->prefix);
        value = bytes(env, line->text);
        break;
    }
    default:
        break;
    }
    jobjectArray out = (*env)->NewObjectArray(env, 6, object_class, NULL);
    if (!out) return NULL;
    for (int i = 0; i < 4; i++) {
        jobject boxed = (*env)->CallStaticObjectMethod(env, long_class, long_of, numbers[i]);
        (*env)->SetObjectArrayElement(env, out, i, boxed);
        (*env)->DeleteLocalRef(env, boxed);
    }
    (*env)->SetObjectArrayElement(env, out, 4, name);
    (*env)->SetObjectArrayElement(env, out, 5, value);
    return out;
}
