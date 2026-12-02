#include <android/log.h>
#include <dlfcn.h>
#include <inttypes.h>
#include <jni.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

// Public LibVLC 3 logging ABI. Resolve it from the same library the AAR loaded.
typedef struct libvlc_instance_t libvlc_instance_t;
typedef struct vlc_log_t libvlc_log_t;
typedef void (*log_callback)(void *, int, const libvlc_log_t *, const char *, va_list);
typedef void (*log_set)(libvlc_instance_t *, log_callback, void *);
typedef void (*log_unset)(libvlc_instance_t *);
typedef void (*log_get_object)(const libvlc_log_t *, const char **, const char **, uintptr_t *);
typedef void (*log_get_context)(const libvlc_log_t *, const char **, const char **, unsigned *);

enum { VLC_DEBUG = 0, VLC_WARNING = 3, VLC_ERROR = 4 };

typedef struct {
    uintptr_t object;
    char name[64];
} Module;

typedef struct {
    void *library;
    libvlc_instance_t *instance;
    log_unset unset;
    log_get_object get_object;
    log_get_context get_context;
    int minimum_log_level;
    pthread_mutex_t lock;
    Module decoder;
    Module output;
    jlong firstPictureCount;
    jlong decoderReadyCount;
    char chroma[5];
    int64_t mp4_read_failure_ms;
} Diagnostics;

static int64_t monotonic_ms(void)
{
    struct timespec now = {0};
    clock_gettime(CLOCK_MONOTONIC, &now);
    return (int64_t)now.tv_sec * 1000 + now.tv_nsec / 1000000;
}

static void capture(Diagnostics *data, const libvlc_log_t *ctx,
                    const char *format, va_list args)
{
    // The video decoder has a post-seek picture ready for the output surface.
    if (strcmp(format, "Received first picture") == 0 || strcmp(format, "end of video preroll") == 0) {
        pthread_mutex_lock(&data->lock);
        data->firstPictureCount++;
        pthread_mutex_unlock(&data->lock);
        return;
    }
    // In LibVLC 3 this is emitted after the input has waited for its decoders
    // during preroll. Use it only to pace requests, never as a displayed PTS.
    if (strcmp(format, "Decoder wait done in %d ms") == 0) {
        pthread_mutex_lock(&data->lock);
        data->decoderReadyCount++;
        pthread_mutex_unlock(&data->lock);
        return;
    }
    const int selected = strcmp(format, "using %s module \"%s\"") == 0;
    const int removed = strcmp(format, "removing module \"%s\"") == 0;
    const int video_format = strstr(format, ", 4cc ") != NULL;
    if (!selected && !removed && !video_format)
        return;

    const char *type = NULL;
    uintptr_t id = 0;
    data->get_object(ctx, &type, NULL, &id);
    if (id == 0 || type == NULL)
        return;

    pthread_mutex_lock(&data->lock);
    if (selected) {
        const char *capability = va_arg(args, const char *);
        const char *name = va_arg(args, const char *);
        if (strcmp(capability, "video decoder") == 0 && strcmp(type, "decoder") == 0) {
            data->decoder.object = id;
            snprintf(data->decoder.name, sizeof(data->decoder.name), "%s", name);
            data->chroma[0] = '\0';
        } else if (strcmp(capability, "vout display") == 0 && strcmp(type, "vout display") == 0) {
            data->output.object = id;
            snprintf(data->output.name, sizeof(data->output.name), "%s", name);
        }
    } else if (removed) {
        const char *name = va_arg(args, const char *);
        if (data->decoder.object == id && strcmp(data->decoder.name, name) == 0) {
            data->decoder = (Module){0};
            data->chroma[0] = '\0';
        }
        if (data->output.object == id && strcmp(data->output.name, name) == 0) {
            data->output = (Module){0};
            data->chroma[0] = '\0';
        }
    } else if (strcmp(type, "video output") == 0 && strcmp(data->decoder.name, "dav1d") == 0) {
        char message[256];
        vsnprintf(message, sizeof(message), format, args);
        if (strncmp(message, "original format ", sizeof("original format ") - 1) == 0) {
            const char *chroma = strstr(message, ", 4cc ");
            if (chroma != NULL && strlen(chroma) >= 10) {
                memcpy(data->chroma, chroma + 6, 4);
                data->chroma[4] = '\0';
            }
        }
    }
    pthread_mutex_unlock(&data->lock);
}

static void on_log(void *opaque, int level, const libvlc_log_t *ctx,
                   const char *format, va_list args)
{
    Diagnostics *data = opaque;
    const char *type = NULL;
    // The packaged LibVLC can report this MP4 warning under the "libvlc" module.
    const int mp4_sample_read = level == VLC_WARNING &&
        strcmp(format, "track[0x%x] will be disabled (eof?): Failed to read %d bytes sample at %" PRIu64) == 0;
    if (mp4_sample_read || level >= data->minimum_log_level)
        data->get_object(ctx, &type, NULL, NULL);
    if (mp4_sample_read && type != NULL && strcmp(type, "demux") == 0) {
        pthread_mutex_lock(&data->lock);
        data->mp4_read_failure_ms = monotonic_ms();
        pthread_mutex_unlock(&data->lock);
    }

    if (level == VLC_DEBUG) {
        va_list copy;
        va_copy(copy, args);
        capture(data, ctx, format, copy);
        va_end(copy);
    }

    if (level >= data->minimum_log_level) {
        const char *module = NULL;
        data->get_context(ctx, &module, NULL, NULL);
        char message[2048];
        vsnprintf(message, sizeof(message), format, args);
        int priority = level == VLC_DEBUG ? ANDROID_LOG_DEBUG
                     : level == VLC_WARNING ? ANDROID_LOG_WARN
                     : level >= VLC_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO;
        __android_log_print(priority, "VLC", "%s %s: %s",
                            module ? module : "", type ? type : "", message);
    }
}

JNIEXPORT jlong JNICALL
Java_dev_jj_player_player_engine_VlcDiagnostics_nativeOpen(
        JNIEnv *env, jobject self, jlong instance, jint minimum_log_level)
{
    (void)env;
    (void)self;
    if (instance == 0)
        return 0;
    void *library = dlopen("libvlc.so", RTLD_NOW | RTLD_LOCAL);
    if (library == NULL)
        return 0;
    log_set set = (log_set)dlsym(library, "libvlc_log_set");
    log_unset unset = (log_unset)dlsym(library, "libvlc_log_unset");
    log_get_object get_object = (log_get_object)dlsym(library, "libvlc_log_get_object");
    log_get_context get_context = (log_get_context)dlsym(library, "libvlc_log_get_context");
    Diagnostics *data = calloc(1, sizeof(*data));
    if (set == NULL || unset == NULL || get_object == NULL || get_context == NULL
        || data == NULL || pthread_mutex_init(&data->lock, NULL) != 0) {
        free(data);
        dlclose(library);
        return 0;
    }
    data->library = library;
    data->instance = (libvlc_instance_t *)(uintptr_t)instance;
    data->unset = unset;
    data->get_object = get_object;
    data->get_context = get_context;
    data->minimum_log_level = minimum_log_level;
    set(data->instance, on_log, data);
    return (jlong)(uintptr_t)data;
}

JNIEXPORT jobjectArray JNICALL
Java_dev_jj_player_player_engine_VlcDiagnostics_nativeRead(
        JNIEnv *env, jobject self, jlong handle)
{
    (void)self;
    Diagnostics *data = (Diagnostics *)(uintptr_t)handle;
    pthread_mutex_lock(&data->lock);
    Module decoder = data->decoder;
    Module output = data->output;
    char chroma[sizeof(data->chroma)];
    memcpy(chroma, data->chroma, sizeof(chroma));
    pthread_mutex_unlock(&data->lock);

    jclass string_class = (*env)->FindClass(env, "java/lang/String");
    if (string_class == NULL)
        return NULL;
    jobjectArray result = (*env)->NewObjectArray(env, 3, string_class, NULL);
    if (result == NULL)
        return NULL;
    const char *values[] = {decoder.name, output.name, chroma};
    for (jsize i = 0; i < 3; i++) {
        if (values[i][0] == '\0')
            continue;
        jstring item = (*env)->NewStringUTF(env, values[i]);
        if (item == NULL)
            return NULL;
        (*env)->SetObjectArrayElement(env, result, i, item);
        (*env)->DeleteLocalRef(env, item);
    }
    return result;
}

JNIEXPORT jlong JNICALL
Java_dev_jj_player_player_engine_VlcDiagnostics_nativePreviewGeneration(
        JNIEnv *env, jobject self, jlong handle)
{
    (void)env;
    (void)self;
    Diagnostics *data = (Diagnostics *)(uintptr_t)handle;
    pthread_mutex_lock(&data->lock);
    // Decoders which do not emit a video-preroll message still complete the input wait.
    jlong count = data->firstPictureCount + data->decoderReadyCount;
    pthread_mutex_unlock(&data->lock);
    return count;
}

JNIEXPORT jlong JNICALL
Java_dev_jj_player_player_engine_VlcDiagnostics_nativeDecoderReadyCount(
        JNIEnv *env, jobject self, jlong handle)
{
    (void)env;
    (void)self;
    Diagnostics *data = (Diagnostics *)(uintptr_t)handle;
    pthread_mutex_lock(&data->lock);
    jlong count = data->decoderReadyCount;
    pthread_mutex_unlock(&data->lock);
    return count;
}

JNIEXPORT jboolean JNICALL
Java_dev_jj_player_player_engine_VlcDiagnostics_nativeHasRecentMp4ReadFailure(
        JNIEnv *env, jobject self, jlong handle, jlong max_age_ms)
{
    (void)env;
    (void)self;
    Diagnostics *data = (Diagnostics *)(uintptr_t)handle;
    pthread_mutex_lock(&data->lock);
    int64_t failure_ms = data->mp4_read_failure_ms;
    pthread_mutex_unlock(&data->lock);
    return failure_ms != 0 && monotonic_ms() - failure_ms <= max_age_ms;
}

JNIEXPORT void JNICALL
Java_dev_jj_player_player_engine_VlcDiagnostics_nativeReset(
        JNIEnv *env, jobject self, jlong handle)
{
    (void)env;
    (void)self;
    Diagnostics *data = (Diagnostics *)(uintptr_t)handle;
    pthread_mutex_lock(&data->lock);
    data->decoder = (Module){0};
    data->output = (Module){0};
    data->chroma[0] = '\0';
    data->mp4_read_failure_ms = 0;
    pthread_mutex_unlock(&data->lock);
}

JNIEXPORT void JNICALL
Java_dev_jj_player_player_engine_VlcDiagnostics_nativeClose(
        JNIEnv *env, jobject self, jlong handle)
{
    (void)env;
    (void)self;
    Diagnostics *data = (Diagnostics *)(uintptr_t)handle;
    data->unset(data->instance);
    pthread_mutex_destroy(&data->lock);
    dlclose(data->library);
    free(data);
}
