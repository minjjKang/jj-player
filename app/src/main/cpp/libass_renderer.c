#include <android/bitmap.h>
#include <android/log.h>
#include <ass/ass.h>
#include <stdarg.h>
#include <jni.h>
#include <pthread.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

typedef struct OwnedTrack {
    ASS_Track *track;
    struct OwnedTrack *next;
} OwnedTrack;

typedef struct {
    ASS_Library *library;
    ASS_Renderer *renderer;
    pthread_mutex_t mutex;
    char *config, *font, *family;
    OwnedTrack *tracks;
    ASS_Track *last_frame;
} Session;

#define JNI_METHOD(name) Java_dev_jj_player_subtitle_ass_NativeLibass_##name
#define OWNER jobject self __attribute__((unused))

static void log_message(int level, const char *format, va_list args, void *data) {
    (void)data;
    if (level <= 4) {
        __android_log_vprint(level <= 1 ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "JJLibass", format, args);
    }
}

static void configure_fonts(Session *s) {
    if (s->config) setenv("FONTCONFIG_FILE", s->config, 1);
    ass_set_fonts(s->renderer, s->font, s->family, ASS_FONTPROVIDER_AUTODETECT, s->config, 1);
    s->last_frame = NULL;
}

// Kotlin serializes session lifetime on one worker. All access after creation
// (including font registration) also takes the session mutex.
static Session *lock_session(jlong handle) {
    Session *s = (Session *)(intptr_t)handle;
    if (s) pthread_mutex_lock(&s->mutex);
    return s;
}

static void destroy(Session *s) {
    while (s->tracks) {
        OwnedTrack *node = s->tracks;
        s->tracks = node->next;
        ass_free_track(node->track);
        free(node);
    }
    if (s->renderer) ass_renderer_done(s->renderer);
    if (s->library) ass_library_done(s->library);
    free(s->config);
    free(s->font);
    free(s->family);
    pthread_mutex_unlock(&s->mutex);
    pthread_mutex_destroy(&s->mutex);
    free(s);
}

static char *copy_string(JNIEnv *env, jstring value) {
    if (!value) return NULL;
    const char *utf = (*env)->GetStringUTFChars(env, value, NULL);
    if (!utf) return NULL;
    char *copy = strdup(utf);
    (*env)->ReleaseStringUTFChars(env, value, utf);
    return copy;
}

JNIEXPORT jlong JNICALL JNI_METHOD(nativeCreate)(JNIEnv *env, OWNER, jstring config,
        jstring font, jstring family, jstring dir) {
    Session *s = calloc(1, sizeof(*s));
    if (!s) return 0;
    if (pthread_mutex_init(&s->mutex, NULL)) {
        free(s);
        return 0;
    }
    pthread_mutex_lock(&s->mutex);
    if (!(s->config = copy_string(env, config))) goto fail;
    if (font && !(s->font = copy_string(env, font))) goto fail;
    if (family && !(s->family = copy_string(env, family))) goto fail;
    if (!(s->library = ass_library_init())) goto fail;
    ass_set_message_cb(s->library, log_message, NULL);
    ass_set_extract_fonts(s->library, 1);
    if (dir) {
        char *path = copy_string(env, dir);
        if (!path) goto fail;
        ass_set_fonts_dir(s->library, path);
        free(path);
    }
    if (!(s->renderer = ass_renderer_init(s->library))) goto fail;
    ass_set_shaper(s->renderer, ASS_SHAPING_COMPLEX);
    ass_set_hinting(s->renderer, ASS_HINTING_NONE);
    ass_set_use_margins(s->renderer, 1);
    ass_set_margins(s->renderer, 0, 0, 0, 0);
    configure_fonts(s);
    pthread_mutex_unlock(&s->mutex);
    return (jlong)(intptr_t)s;
fail:
    destroy(s);
    return 0;
}

JNIEXPORT void JNICALL JNI_METHOD(nativeAddFont)(JNIEnv *env, OWNER, jlong handle,
        jstring name, jbyteArray bytes) {
    Session *s = lock_session(handle);
    if (!s) return;
    if (name && bytes) {
        int size = (*env)->GetArrayLength(env, bytes);
        const char *label = (*env)->GetStringUTFChars(env, name, NULL);
        if (label) {
            jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
            if (data) {
                ass_add_font(s->library, label, (const char *)data, size);
                (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
            }
            (*env)->ReleaseStringUTFChars(env, name, label);
        }
    }
    pthread_mutex_unlock(&s->mutex);
}

JNIEXPORT void JNICALL JNI_METHOD(nativeUpdateFonts)(JNIEnv *env __attribute__((unused)), OWNER, jlong handle) {
    Session *s = lock_session(handle);
    if (!s) return;
    // ass_fonts_update is a compatibility stub. Rebuild the selector and glyph caches.
    configure_fonts(s);
    pthread_mutex_unlock(&s->mutex);
}

static jlong load_track(JNIEnv *env, jlong handle, jbyteArray bytes, int streaming) {
    Session *s = lock_session(handle);
    if (!s) return 0;
    ASS_Track *track = NULL;
    if (bytes) {
        int size = (*env)->GetArrayLength(env, bytes);
        jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
        if (data) {
            if (streaming) {
                track = ass_new_track(s->library);
                if (track) {
                    ass_set_check_readorder(track, 1);
                    ass_process_codec_private(track, (char *)data, size);
                }
            } else {
                track = ass_read_memory(s->library, (char *)data, (size_t)size, NULL);
            }
            (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
        }
    }
    if (track) {
        OwnedTrack *node = malloc(sizeof(*node));
        if (node) {
            *node = (OwnedTrack){track, s->tracks};
            s->tracks = node;
        } else {
            ass_free_track(track);
            track = NULL;
        }
    }
    pthread_mutex_unlock(&s->mutex);
    return (jlong)(intptr_t)track;
}

JNIEXPORT jlong JNICALL JNI_METHOD(nativeCreateStreamingTrack)(JNIEnv *env, OWNER, jlong handle, jbyteArray bytes) {
    return load_track(env, handle, bytes, 1);
}

JNIEXPORT jlong JNICALL JNI_METHOD(nativeLoadMemoryTrack)(JNIEnv *env, OWNER, jlong handle, jbyteArray bytes) {
    return load_track(env, handle, bytes, 0);
}

static OwnedTrack **find_track(Session *s, jlong id) {
    OwnedTrack **node = &s->tracks;
    while (*node && (jlong)(intptr_t)(*node)->track != id) node = &(*node)->next;
    return node;
}

JNIEXPORT void JNICALL JNI_METHOD(nativeProcessChunk)(JNIEnv *env, OWNER, jlong handle,
        jlong id, jbyteArray bytes, jlong start, jlong duration) {
    Session *s = lock_session(handle);
    if (!s) return;
    OwnedTrack *node = *find_track(s, id);
    if (node && bytes && duration > 0) {
        int size = (*env)->GetArrayLength(env, bytes);
        jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
        if (data) {
            ass_process_chunk(node->track, (char *)data, size, start, duration);
            (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
        }
    }
    pthread_mutex_unlock(&s->mutex);
}

JNIEXPORT void JNICALL JNI_METHOD(nativeFlushTrack)(JNIEnv *env __attribute__((unused)), OWNER, jlong handle, jlong id) {
    Session *s = lock_session(handle);
    if (!s) return;
    OwnedTrack *node = *find_track(s, id);
    if (node) ass_flush_events(node->track);
    s->last_frame = NULL;
    pthread_mutex_unlock(&s->mutex);
}

JNIEXPORT void JNICALL JNI_METHOD(nativeFreeTrack)(JNIEnv *env __attribute__((unused)), OWNER, jlong handle, jlong id) {
    Session *s = lock_session(handle);
    if (!s) return;
    OwnedTrack **link = find_track(s, id);
    if (*link) {
        OwnedTrack *node = *link;
        *link = node->next;
        ass_free_track(node->track);
        free(node);
        s->last_frame = NULL;
    }
    pthread_mutex_unlock(&s->mutex);
}

JNIEXPORT void JNICALL JNI_METHOD(nativeSetFrameSize)(JNIEnv *env __attribute__((unused)), OWNER, jlong handle,
        jint width, jint height, jint storage_w, jint storage_h) {
    Session *s = lock_session(handle);
    if (!s) return;
    ass_set_frame_size(s->renderer, width, height);
    if (storage_w > 0 && storage_h > 0) ass_set_storage_size(s->renderer, storage_w, storage_h);
    s->last_frame = NULL;
    pthread_mutex_unlock(&s->mutex);
}

static uint8_t mul255(unsigned a, unsigned b) {
    return (uint8_t)((a * b + 127) / 255);
}

static int blend(const ASS_Image *im, const AndroidBitmapInfo *info, uint8_t *pixels) {
    if (!im->bitmap || im->w <= 0 || im->h <= 0 || im->stride < im->w) return 0;
    int64_t left = im->dst_x, top = im->dst_y;
    int64_t right = left + im->w, bottom = top + im->h;
    if (right > info->width) right = info->width;
    if (bottom > info->height) bottom = info->height;
    if (left < 0) left = 0;
    if (top < 0) top = 0;
    unsigned opacity = 255 - (im->color & 255);
    if (!opacity || right <= left || bottom <= top) return 0;
    unsigned r = im->color >> 24, g = (im->color >> 16) & 255, b = (im->color >> 8) & 255;
    int visible = 0;
    for (int64_t y = top; y < bottom; ++y) {
        const uint8_t *mask = im->bitmap + (y - im->dst_y) * im->stride + (left - im->dst_x);
        uint8_t *dst = pixels + y * info->stride + left * 4;
        for (int64_t x = left; x < right; ++x, dst += 4) {
            unsigned k = mul255(*mask++, opacity);
            if (!k) continue;
            visible = 1;
            unsigned keep = 255 - k;
            dst[0] = mul255(r, k) + mul255(dst[0], keep);
            dst[1] = mul255(g, k) + mul255(dst[1], keep);
            dst[2] = mul255(b, k) + mul255(dst[2], keep);
            dst[3] = k + mul255(dst[3], keep);
        }
    }
    return visible;
}

JNIEXPORT jint JNICALL JNI_METHOD(nativeRenderFrame)(JNIEnv *env, OWNER, jlong handle, jlong id,
        jlong time, jobject target, jboolean holds_frame) {
    Session *s = lock_session(handle);
    if (!s) return -1;
    int status = -1, changed = 0;
    OwnedTrack *node = *find_track(s, id);
    if (!node || !target) goto end;
    ASS_Image *images = ass_render_frame(s->renderer, node->track, time, &changed);
    if (!changed && holds_frame && s->last_frame == node->track) {
        status = 0;
        goto end;
    }
    AndroidBitmapInfo info;
    void *pixels;
    if (AndroidBitmap_getInfo(env, target, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || (uint64_t)info.width * 4 > info.stride ||
        AndroidBitmap_lockPixels(env, target, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) goto end;
    memset(pixels, 0, (size_t)info.stride * info.height);
    int visible = 0;
    for (; images; images = images->next) visible |= blend(images, &info, pixels);
    if (AndroidBitmap_unlockPixels(env, target) == ANDROID_BITMAP_RESULT_SUCCESS) {
        s->last_frame = node->track;
        status = visible ? 1 : 2;
    }
end:
    if (status < 0) s->last_frame = NULL;
    pthread_mutex_unlock(&s->mutex);
    return status;
}

JNIEXPORT void JNICALL JNI_METHOD(nativeDestroy)(JNIEnv *env __attribute__((unused)), OWNER, jlong handle) {
    Session *s = lock_session(handle);
    if (s) destroy(s);
}
