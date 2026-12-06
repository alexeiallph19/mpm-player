#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <dlfcn.h>
#include <android/log.h>

#define LOG_TAG "MPM_COLOR"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

/*
 * LibVLC Android 3.x JNI layout:
 * VLCObject.mInstance stores a vlcjni_object* (not a libvlc_media_player_t*).
 * In libvlcjni-vlcobject.h the first member is p_libvlc and the second member
 * is the union containing u.p_mp. Keep the LibVLC dependency pinned to 3.7.7.
 */
typedef struct {
    void *p_libvlc;
    union {
        void *p_libvlc;
        void *p_m;
        void *p_ml;
        void *p_md;
        void *p_mp;
        void *p_rd;
        void *p_r;
    } u;
    void *p_owner;
    void *p_sys;
} vlcjni_object_layout;

_Static_assert(offsetof(vlcjni_object_layout, u) == sizeof(void *),
               "Unexpected LibVLC JNI object layout");

typedef void (*set_adjust_int_fn)(void *, unsigned, int);
typedef int (*get_adjust_int_fn)(void *, unsigned);
typedef void (*set_adjust_float_fn)(void *, unsigned, float);
typedef float (*get_adjust_float_fn)(void *, unsigned);

JNIEXPORT jint JNICALL
Java_com_mpcmovil_MainActivity_nativeApplyVideoAdjust(
        JNIEnv *env, jobject thiz, jobject java_player,
        jfloat brightness, jfloat contrast, jfloat hue,
        jfloat saturation, jboolean enabled) {
    (void) thiz;

    if (java_player == NULL)
        return -1;

    jclass vlc_object_class = (*env)->FindClass(env, "org/videolan/libvlc/VLCObject");
    if (vlc_object_class == NULL)
        return -2;

    jfieldID instance_field = (*env)->GetFieldID(env, vlc_object_class, "mInstance", "J");
    (*env)->DeleteLocalRef(env, vlc_object_class);
    if (instance_field == NULL)
        return -3;

    jlong raw_instance = (*env)->GetLongField(env, java_player, instance_field);
    if ((*env)->ExceptionCheck(env))
        return -4;
    if (raw_instance == 0)
        return -5;

    vlcjni_object_layout *jni_object =
            (vlcjni_object_layout *)(uintptr_t) raw_instance;
    void *native_player = jni_object->u.p_mp;
    if (native_player == NULL)
        return -6;

    void *libvlc = dlopen("libvlc.so", RTLD_NOW);
    if (libvlc == NULL) {
        LOGE("dlopen(libvlc.so) failed: %s", dlerror());
        return -7;
    }

    set_adjust_int_fn set_int =
            (set_adjust_int_fn) dlsym(libvlc, "libvlc_video_set_adjust_int");
    get_adjust_int_fn get_int =
            (get_adjust_int_fn) dlsym(libvlc, "libvlc_video_get_adjust_int");
    set_adjust_float_fn set_float =
            (set_adjust_float_fn) dlsym(libvlc, "libvlc_video_set_adjust_float");
    get_adjust_float_fn get_float =
            (get_adjust_float_fn) dlsym(libvlc, "libvlc_video_get_adjust_float");

    if (set_int == NULL || get_int == NULL ||
        set_float == NULL || get_float == NULL) {
        LOGE("LibVLC adjust API symbols are missing");
        dlclose(libvlc);
        return -8;
    }

    /* LibVLC adjust enum: Enable=0, Contrast=1, Brightness=2, Hue=3, Saturation=4. */
    if (enabled) {
        /* Enable first so the filter creates its adjustment variables. */
        set_int(native_player, 0, 1);
        set_float(native_player, 1, contrast);
        set_float(native_player, 2, brightness);
        set_float(native_player, 3, hue);
        set_float(native_player, 4, saturation);
    } else {
        set_int(native_player, 0, 0);
    }

    const int actual_enabled = get_int(native_player, 0);
    int result = 0;
    if (actual_enabled != (enabled ? 1 : 0)) {
        LOGE("Adjust filter activation mismatch: requested=%d actual=%d",
             enabled ? 1 : 0, actual_enabled);
        result = -9;
    } else if (enabled) {
        const float actual_contrast = get_float(native_player, 1);
        const float actual_brightness = get_float(native_player, 2);
        const float actual_hue = get_float(native_player, 3);
        const float actual_saturation = get_float(native_player, 4);
        if (actual_contrast < contrast - 0.02f || actual_contrast > contrast + 0.02f ||
            actual_brightness < brightness - 0.02f || actual_brightness > brightness + 0.02f ||
            actual_hue < hue - 0.02f || actual_hue > hue + 0.02f ||
            actual_saturation < saturation - 0.02f || actual_saturation > saturation + 0.02f) {
            LOGE("Adjust values did not read back correctly");
            result = -10;
        }
    }

    dlclose(libvlc);
    return result;
}
