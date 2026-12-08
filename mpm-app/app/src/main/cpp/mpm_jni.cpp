#include <jni.h>
#include <android/log.h>
#include <GLES2/gl2.h>
#include <EGL/egl.h>
#include <mpv/client.h>
#include <mpv/render.h>
#include <mpv/render_gl.h>
extern "C" {
#include <libavcodec/jni.h>
}
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "MPMEngine", __VA_ARGS__)

static jobject g_android_context = nullptr;
static bool g_jni_ready = false;

struct MpmInstance {
    mpv_handle* mpv = nullptr;
    mpv_render_context* render = nullptr;
    JavaVM* vm = nullptr;
    jobject renderTarget = nullptr;
    jmethodID requestRender = nullptr;
};

static MpmInstance* fromHandle(jlong value) {
    return reinterpret_cast<MpmInstance*>(static_cast<intptr_t>(value));
}

static void* getProcAddress(void*, const char* name) {
    return reinterpret_cast<void*>(eglGetProcAddress(name));
}

static void onMpvUpdate(void* opaque) {
    auto* instance = static_cast<MpmInstance*>(opaque);
    if (!instance || !instance->vm || !instance->renderTarget || !instance->requestRender) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    jint state = instance->vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if (instance->vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    } else if (state != JNI_OK) return;
    env->CallVoidMethod(instance->renderTarget, instance->requestRender);
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (attached) instance->vm->DetachCurrentThread();
}

static jobject boxedInt(JNIEnv* env, int64_t value) {
    jclass cls = env->FindClass("java/lang/Integer");
    jmethodID method = env->GetStaticMethodID(cls, "valueOf", "(I)Ljava/lang/Integer;");
    return env->CallStaticObjectMethod(cls, method, static_cast<jint>(value));
}
static jobject boxedDouble(JNIEnv* env, double value) {
    jclass cls = env->FindClass("java/lang/Double");
    jmethodID method = env->GetStaticMethodID(cls, "valueOf", "(D)Ljava/lang/Double;");
    return env->CallStaticObjectMethod(cls, method, static_cast<jdouble>(value));
}
static jobject boxedBoolean(JNIEnv* env, bool value) {
    jclass cls = env->FindClass("java/lang/Boolean");
    jmethodID method = env->GetStaticMethodID(cls, "valueOf", "(Z)Ljava/lang/Boolean;");
    return env->CallStaticObjectMethod(cls, method, static_cast<jboolean>(value));
}
static std::string toString(JNIEnv* env, jstring value) {
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeCreate(JNIEnv* env, jclass, jobject context) {
    auto* instance = new MpmInstance();
    env->GetJavaVM(&instance->vm);
    if (!g_jni_ready) {
        int vm_result = av_jni_set_java_vm(instance->vm, nullptr);
        g_android_context = env->NewGlobalRef(context);
        int ctx_result = av_jni_set_android_app_ctx(g_android_context, nullptr);
        if (vm_result < 0 || ctx_result < 0) LOGE("Android JNI registration failed: vm=%d context=%d", vm_result, ctx_result);
        g_jni_ready = true;
    }
    instance->mpv = mpv_create();
    if (!instance->mpv) { delete instance; return 0; }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(instance));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeInitialize(JNIEnv*, jclass, jlong handle) {
    auto* i = fromHandle(handle);
    if (!i || !i->mpv) return MPV_ERROR_INVALID_PARAMETER;
    int result = mpv_initialize(i->mpv);
    if (result < 0) LOGE("mpv_initialize failed: %s", mpv_error_string(result));
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeDestroy(JNIEnv* env, jclass, jlong handle) {
    auto* i = fromHandle(handle);
    if (!i) return;
    if (i->render) mpv_render_context_free(i->render);
    if (i->renderTarget) env->DeleteGlobalRef(i->renderTarget);
    if (i->mpv) mpv_terminate_destroy(i->mpv);
    delete i;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeSetOptionString(JNIEnv* env, jclass, jlong handle, jstring key, jstring value) {
    auto* i = fromHandle(handle);
    if (!i || !i->mpv) return MPV_ERROR_INVALID_PARAMETER;
    std::string k = toString(env, key), v = toString(env, value);
    return mpv_set_option_string(i->mpv, k.c_str(), v.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeCommand(JNIEnv* env, jclass, jlong handle, jobjectArray args) {
    auto* i = fromHandle(handle);
    if (!i || !i->mpv || !args) return MPV_ERROR_INVALID_PARAMETER;
    jsize count = env->GetArrayLength(args);
    std::vector<std::string> values;
    std::vector<const char*> argv;
    values.reserve(count); argv.reserve(count + 1);
    for (jsize n = 0; n < count; ++n) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(args, n));
        values.push_back(toString(env, item));
        env->DeleteLocalRef(item);
    }
    for (auto& value : values) argv.push_back(value.c_str());
    argv.push_back(nullptr);
    int result = mpv_command(i->mpv, argv.data());
    if (result < 0) LOGE("mpv_command failed: %s", mpv_error_string(result));
    return result;
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeGetPropertyInt(JNIEnv* env, jclass, jlong h, jstring name) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return nullptr;
    int64_t value = 0; std::string key = toString(env, name);
    return mpv_get_property(i->mpv, key.c_str(), MPV_FORMAT_INT64, &value) < 0 ? nullptr : boxedInt(env, value);
}
extern "C" JNIEXPORT void JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeSetPropertyInt(JNIEnv* env, jclass, jlong h, jstring name, jint value) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return;
    int64_t v = value; std::string key = toString(env, name);
    mpv_set_property(i->mpv, key.c_str(), MPV_FORMAT_INT64, &v);
}
extern "C" JNIEXPORT jobject JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeGetPropertyDouble(JNIEnv* env, jclass, jlong h, jstring name) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return nullptr;
    double value = 0; std::string key = toString(env, name);
    return mpv_get_property(i->mpv, key.c_str(), MPV_FORMAT_DOUBLE, &value) < 0 ? nullptr : boxedDouble(env, value);
}
extern "C" JNIEXPORT void JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeSetPropertyDouble(JNIEnv* env, jclass, jlong h, jstring name, jdouble value) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return;
    double v = value; std::string key = toString(env, name);
    mpv_set_property(i->mpv, key.c_str(), MPV_FORMAT_DOUBLE, &v);
}
extern "C" JNIEXPORT jobject JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeGetPropertyBoolean(JNIEnv* env, jclass, jlong h, jstring name) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return nullptr;
    int flag = 0; std::string key = toString(env, name);
    return mpv_get_property(i->mpv, key.c_str(), MPV_FORMAT_FLAG, &flag) < 0 ? nullptr : boxedBoolean(env, flag != 0);
}
extern "C" JNIEXPORT void JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeSetPropertyBoolean(JNIEnv* env, jclass, jlong h, jstring name, jboolean value) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return;
    int flag = value ? 1 : 0; std::string key = toString(env, name);
    mpv_set_property(i->mpv, key.c_str(), MPV_FORMAT_FLAG, &flag);
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeGetPropertyString(JNIEnv* env, jclass, jlong h, jstring name) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return nullptr;
    char* value = nullptr; std::string key = toString(env, name);
    if (mpv_get_property(i->mpv, key.c_str(), MPV_FORMAT_STRING, &value) < 0 || !value) return nullptr;
    jstring result = env->NewStringUTF(value); mpv_free(value); return result;
}
extern "C" JNIEXPORT void JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeSetPropertyString(JNIEnv* env, jclass, jlong h, jstring name, jstring value) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return;
    std::string key = toString(env, name), v = toString(env, value);
    mpv_set_property_string(i->mpv, key.c_str(), v.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeSetRenderTarget(JNIEnv* env, jclass, jlong h, jobject target) {
    auto* i = fromHandle(h); if (!i) return;
    if (i->renderTarget) env->DeleteGlobalRef(i->renderTarget);
    i->renderTarget = env->NewGlobalRef(target);
    jclass cls = env->GetObjectClass(target);
    i->requestRender = env->GetMethodID(cls, "requestRender", "()V");
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeInitializeRenderer(JNIEnv*, jclass, jlong h) {
    auto* i = fromHandle(h); if (!i || !i->mpv) return MPV_ERROR_INVALID_PARAMETER;
    if (i->render) { mpv_render_context_free(i->render); i->render = nullptr; }
    mpv_opengl_init_params gl = { getProcAddress, nullptr };
    mpv_render_param params[] = {
        { MPV_RENDER_PARAM_API_TYPE, const_cast<char*>(MPV_RENDER_API_TYPE_OPENGL) },
        { MPV_RENDER_PARAM_OPENGL_INIT_PARAMS, &gl },
        { MPV_RENDER_PARAM_INVALID, nullptr }
    };
    int result = mpv_render_context_create(&i->render, i->mpv, params);
    if (result >= 0) mpv_render_context_set_update_callback(i->render, onMpvUpdate, i);
    else LOGE("mpv_render_context_create failed: %s", mpv_error_string(result));
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_mpmplayer_android_engine_MpmEngine_nativeRenderFrame(JNIEnv*, jclass, jlong h) {
    auto* i = fromHandle(h); if (!i || !i->render) return;
    GLint fbo = 0, width = 0, height = 0;
    glGetIntegerv(GL_FRAMEBUFFER_BINDING, &fbo);
    GLint viewport[4] = {0,0,0,0}; glGetIntegerv(GL_VIEWPORT, viewport);
    width = viewport[2]; height = viewport[3];
    mpv_opengl_fbo target = { fbo, width, height, 0 };
    int flip = 1;
    mpv_render_param params[] = {
        { MPV_RENDER_PARAM_OPENGL_FBO, &target },
        { MPV_RENDER_PARAM_FLIP_Y, &flip },
        { MPV_RENDER_PARAM_INVALID, nullptr }
    };
    mpv_render_context_render(i->render, params);
    mpv_render_context_report_swap(i->render);
}
