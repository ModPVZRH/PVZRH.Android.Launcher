#include "utilities/elf.h"
#include <jni.h>

static std::string path(JNIEnv* env, jstring value) {
    const char* data = env->GetStringUTFChars(value, nullptr);
    if (!data) return {};
    std::string result(data);
    env->ReleaseStringUTFChars(value, data);
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_bepinex_android_UnityInfo_build(JNIEnv* env, jobject, jstring library) {
    const auto build = get_unity_build(path(env, library).c_str());
    return build.empty() ? nullptr : env->NewStringUTF(build.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_bepinex_android_UnityInfo_pairId(JNIEnv* env, jobject, jstring library, jstring symbols, jboolean online) {
    const auto lib = path(env, library);
    if (lib.empty()) return nullptr;
    const auto result = resolve_unity_symbols(lib.c_str(), path(env, symbols).c_str(), online);
    return result.build_id.empty() ? nullptr : env->NewStringUTF(result.build_id.c_str());
}
