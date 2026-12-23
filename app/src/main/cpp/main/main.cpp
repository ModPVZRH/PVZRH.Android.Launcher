/* Custom libmain.so — bridges Unity native loading to BepInEx via libfusion. */

#include <jni.h>
#include <dlfcn.h>
#include <string>
#include <vector>
#include <fstream>
#include <cstring>
#include <android/log.h>
#include <android/dlext.h>
#include <atomic>

#define LOG_TAG "LibMain"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

using JNI_OnLoad_t = jint (*)(JavaVM *vm, void *reserved);
using JNI_Unload_t = void (*)(JavaVM *vm, void *reserved);
using FusionStageFromConfigPath_t = bool (*)(const char *configPath);
using FusionBootstrapFromLibMain_t = bool (*)(JNIEnv *env);
extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *, void *);

static FILE *logFile = nullptr;
static std::string log_path;
static std::string override_unity_path;
static std::string override_il2cpp_path;

static void *unityLibHandle = nullptr;
static void *il2cppLibHandle = nullptr;
static void *originalMainHandle = nullptr;
enum class LoadState { Fresh, Loading, Loaded, Stopped };
static std::atomic<LoadState> loadState{LoadState::Fresh};

static void nlog(const char *msg) {
    __android_log_write(ANDROID_LOG_INFO, "LibMainN", msg);
}

// Sibling library path resolution

static std::string build_sibling_library_path(const char *libraryFileName)
{
    Dl_info info{};
    if (dladdr(reinterpret_cast<void *>(&build_sibling_library_path), &info) == 0 || !info.dli_fname) {
        return {};
    }
    std::string selfPath(info.dli_fname);
    size_t lastSlash = selfPath.find_last_of('/');
    if (lastSlash == std::string::npos) return {};
    return selfPath.substr(0, lastSlash + 1) + libraryFileName;
}

static bool preload_sibling_library(const char *libraryFileName)
{
    const std::string siblingPath = build_sibling_library_path(libraryFileName);
    if (siblingPath.empty()) {
        LOGE("preload_sibling_library: failed to build path for %s", libraryFileName);
        return false;
    }
    dlerror();
    void *handle = dlopen(siblingPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        const char *err = dlerror();
        LOGE("preload_sibling_library: dlopen failed for %s at %s: %s",
             libraryFileName, siblingPath.c_str(), err ? err : "(no dlerror)");
        return false;
    }
    LOGI("preload_sibling_library: loaded %s from %s", libraryFileName, siblingPath.c_str());
    return true;
}

static bool preload_dotnet_runtime_libraries()
{
    const char *required[] = {
        "libcoreclr.so", "libclrjit.so",
        "libSystem.Native.so",
        "libSystem.Globalization.Native.so",
        "libSystem.IO.Compression.Native.so",
        "libcrypto.so", "libssl.so",
        "libSystem.Security.Cryptography.Native.OpenSsl.so"
    };
    for (const char *libName : required) {
        if (!preload_sibling_library(libName)) {
            LOGE("preload_dotnet_runtime_libraries: failed to load %s", libName);
            return false;
        }
    }
    preload_sibling_library("libmscordaccore.so");
    preload_sibling_library("libmscordbi.so");
    return true;
}

// Resolve libfusion.so at runtime

static void *resolve_or_load_fusion_handle()
{
    dlerror();
    void *fusionHandle = dlopen("libfusion.so", RTLD_NOW | RTLD_NOLOAD);
    if (fusionHandle) {
        nlog("fusion: already loaded");
        return fusionHandle;
    }
    nlog("fusion: not loaded, preloading");

    preload_sibling_library("libdobby.so");
    nlog("fusion: dobby preloaded");
    if (!preload_dotnet_runtime_libraries()) { LOGE("fusion: dotnet FAILED"); return nullptr; }
    nlog("fusion: dotnet OK");
    if (!preload_sibling_library("libfusion.so")) { LOGE("fusion: fusion.so FAILED"); return nullptr; }
    nlog("fusion: fusion.so preloaded OK");

    dlerror();
    fusionHandle = dlopen("libfusion.so", RTLD_NOW | RTLD_NOLOAD);
    if (!fusionHandle) {
        LOGE("fusion: STILL not visible");
        return nullptr;
    }
    nlog("fusion: all OK");
    return fusionHandle;
}

static bool resolve_fusion_symbols(FusionStageFromConfigPath_t *stageFromConfig,
                                   FusionBootstrapFromLibMain_t *bootstrap)
{
    void *fusionHandle = resolve_or_load_fusion_handle();
    if (!fusionHandle) return false;

    dlerror();
    *stageFromConfig = reinterpret_cast<FusionStageFromConfigPath_t>(
        dlsym(fusionHandle, "fusion_stage_from_config_path"));
    if (!*stageFromConfig) {
        LOGE("dlsym fusion_stage_from_config_path failed: %s", dlerror());
        return false;
    }

    dlerror();
    *bootstrap = reinterpret_cast<FusionBootstrapFromLibMain_t>(
        dlsym(fusionHandle, "fusion_bootstrap_from_libmain"));
    if (!*bootstrap) {
        LOGE("dlsym fusion_bootstrap_from_libmain failed: %s", dlerror());
        return false;
    }

    return true;
}

// Config path resolution

static std::string jstring_to_string(JNIEnv *env, jstring value)
{
    if (!value) return {};
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

static jobject current_application(JNIEnv *env)
{
    jclass activityThreadClass = env->FindClass("android/app/ActivityThread");
    if (!activityThreadClass) {
        LOGE("ActivityThread class not found");
        return nullptr;
    }

    jmethodID currentApp = env->GetStaticMethodID(activityThreadClass,
        "currentApplication", "()Landroid/app/Application;");
    if (!currentApp) {
        LOGE("currentApplication method not found");
        return nullptr;
    }

    return env->CallStaticObjectMethod(activityThreadClass, currentApp);
}

static std::string resolve_staged_config_path(JNIEnv *env, jobject app)
{
    if (env->ExceptionCheck() || !app) {
        LOGE("currentApplication returned null");
        return {};
    }

    jclass contextClass = env->FindClass("android/content/Context");
    if (!contextClass) return {};
    jmethodID getFilesDir = env->GetMethodID(contextClass, "getFilesDir",
        "()Ljava/io/File;");
    if (!getFilesDir) return {};
    jobject filesDirObj = env->CallObjectMethod(app, getFilesDir);
    if (env->ExceptionCheck() || !filesDirObj) {
        LOGE("getFilesDir returned null");
        return {};
    }

    jclass fileClass = env->FindClass("java/io/File");
    if (!fileClass) return {};
    jmethodID getAbsolutePath = env->GetMethodID(fileClass, "getAbsolutePath",
        "()Ljava/lang/String;");
    if (!getAbsolutePath) return {};
    jstring pathStr = (jstring)env->CallObjectMethod(filesDirObj, getAbsolutePath);
    if (env->ExceptionCheck() || !pathStr) return {};

    std::string filesDir = jstring_to_string(env, pathStr);
    return filesDir.empty() ? std::string{} : filesDir + "/bootstrap/active.cfg";
}

// Read the state of this exact libmain mapping, including the transition to Stopped.
static jstring JNICALL loaded_il2cpp_path(JNIEnv *env, jobject)
{
    if (loadState.load() != LoadState::Loaded) return nullptr;
    return env->NewStringUTF(override_il2cpp_path.c_str());
}

static bool register_loader_query(JNIEnv *env, jobject app)
{
    // Unity loads us through the game's ClassLoader. Resolve the launcher class
    // through its Application without loading a second libmain in that namespace.
    jclass context = env->FindClass("android/content/Context");
    if (!context) return false;
    auto getLoader = env->GetMethodID(context, "getClassLoader", "()Ljava/lang/ClassLoader;");
    if (!getLoader) return false;
    jobject loader = env->CallObjectMethod(app, getLoader);
    if (env->ExceptionCheck() || !loader) return false;
    jclass loaderClass = env->FindClass("java/lang/ClassLoader");
    if (!loaderClass) return false;
    auto loadClass = env->GetMethodID(loaderClass, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    if (!loadClass) return false;
    auto name = env->NewStringUTF("com.bepinex.android.fusion.NativeLibraryManager");
    if (!name) return false;
    auto manager = static_cast<jclass>(env->CallObjectMethod(loader, loadClass, name));
    if (env->ExceptionCheck() || !manager) return false;
    static const JNINativeMethod query = {
        "loadedIl2cppPath", "()Ljava/lang/String;", reinterpret_cast<void *>(loaded_il2cpp_path)
    };
    return env->RegisterNatives(manager, &query, 1) == JNI_OK;
}

static std::string read_config_value(const std::string &path, const char *key)
{
    FILE *file = fopen(path.c_str(), "r");
    if (!file) return {};
    char line[4096];
    const size_t keyLength = strlen(key);
    std::string value;
    while (fgets(line, sizeof(line), file)) {
        if (strncmp(line, key, keyLength) == 0 && line[keyLength] == '=') {
            value.assign(line + keyLength + 1);
            while (!value.empty() && (value.back() == '\n' || value.back() == '\r')) value.pop_back();
            break;
        }
    }
    fclose(file);
    return value;
}

static bool load_original_game_main(JNIEnv *env, const std::string &configPath)
{
    if (originalMainHandle) return true;
    const std::string gameLibDir = read_config_value(configPath, "gameLibraryDirectory");
    if (gameLibDir.empty()) return false;

    const std::string sourcePath = gameLibDir + "/libmain.so";
    // The original and replacement share a SONAME. Ask the Android linker for a
    // distinct local mapping instead of editing arbitrary bytes in the ELF image.
    if (sourcePath == build_sibling_library_path("libmain.so")) {
        LOGE("Original libmain path points to the launcher itself");
        return false;
    }
    android_dlextinfo ext{};
    ext.flags = ANDROID_DLEXT_FORCE_LOAD;
    dlerror();
    void *handle = android_dlopen_ext(sourcePath.c_str(), RTLD_NOW | RTLD_LOCAL, &ext);
    if (!handle) {
        LOGE("original libmain load failed (%s): %s", sourcePath.c_str(), dlerror());
        return false;
    }

    // Keep this mapping alive even after partial JNI registration: Java may hold
    // pointers into it. The launcher will discard this process on the next launch.
    originalMainHandle = handle;
    auto originalOnLoad = reinterpret_cast<JNI_OnLoad_t>(dlsym(handle, "JNI_OnLoad"));
    if (originalOnLoad == &JNI_OnLoad) {
        LOGE("Original libmain resolved to the replacement; refusing recursive JNI initialization");
        return false;
    }
    if (originalOnLoad) {
        JavaVM *vm = nullptr;
        if (env->GetJavaVM(&vm) != JNI_OK || originalOnLoad(vm, nullptr) < JNI_VERSION_1_6 ||
            env->ExceptionCheck()) {
            LOGE("original libmain JNI_OnLoad failed");
            return false;
        }
    }
    LOGI("original game libmain JNI registered");
    return true;
}

// Library load/unload helpers

jboolean internal_load(JNIEnv *env, const char *libraryPath, void **libHandle)
{
    if (libraryPath) nlog(libraryPath); else LOGE("internal_load: NULL path");
    if (!libraryPath) {
        return JNI_FALSE;
    }

    void *handle = dlopen(libraryPath, RTLD_LAZY | RTLD_LOCAL);
    if (handle) nlog("internal_load: dlopen OK"); else LOGE("internal_load: dlopen FAILED");
    if (!handle) {
        return JNI_FALSE;
    }

    /* Call JNI_OnLoad if present (libil2cpp.so may not have it) */
    nlog("internal_load: checking JNI_OnLoad");
    JNI_OnLoad_t jniOnLoad = reinterpret_cast<JNI_OnLoad_t>(
        dlsym(handle, "JNI_OnLoad"));
    if (jniOnLoad) {
        nlog("internal_load: calling JNI_OnLoad");
        JavaVM *vm = nullptr;
        if (env->GetJavaVM(&vm) != JNI_OK) {
            LOGE("internal_load: GetJavaVM FAILED");
            dlclose(handle);
            return JNI_FALSE;
        }
        jint result = jniOnLoad(vm, nullptr);
        nlog("internal_load: JNI_OnLoad returned");
        if (result < JNI_VERSION_1_6) {
            dlclose(handle);
            return JNI_FALSE;
        }
    }

    *libHandle = handle;
    nlog("internal_load: done");
    return JNI_TRUE;
}

jboolean internal_unload(JNIEnv *env, void **libHandle)
{
    if (!*libHandle) return JNI_FALSE;

    JavaVM *vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK) return JNI_FALSE;

    void *handle = *libHandle;
    *libHandle = nullptr;

    void *unloadSym = dlsym(handle, "JNI_Unload");
    if (unloadSym) {
        JNI_Unload_t jniUnload = reinterpret_cast<JNI_Unload_t>(unloadSym);
        jniUnload(vm, nullptr);
    }
    dlclose(handle);
    return JNI_TRUE;
}

// Exports

extern "C" {

void libmain_set_override_unity_path(const char *path)
{
    override_unity_path = path;
    LOGI("override unity path: %s", path ? path : "(null)");
}

void libmain_set_override_il2cpp_path(const char *path)
{
    override_il2cpp_path = path;
    LOGI("override il2cpp path: %s", path ? path : "(null)");
}

const char *libmain_get_override_unity_path()
{
    return override_unity_path.c_str();
}

const char *libmain_get_override_il2cpp_path()
{
    return override_il2cpp_path.c_str();
}

void libmain_set_log_path(const char *path)
{
    log_path = path;
    if (logFile) { fclose(logFile); logFile = nullptr; }
    if (!log_path.empty()) {
        logFile = fopen(log_path.c_str(), "w");
        if (logFile) LOGI("Logging to %s", log_path.c_str());
    }
}

// NativeLoader.load / unload replacement

JNIEXPORT jboolean JNICALL
load(JNIEnv *env, jclass clazz, jstring path)
{
    nlog("load() called");
    auto expected = LoadState::Fresh;
    if (!loadState.compare_exchange_strong(expected, LoadState::Loading)) {
        LOGE("NativeLoader.load requires a fresh game process");
        return JNI_FALSE;
    }
    (void)clazz;
    (void)path;

    /* 1. Resolve libfusion symbols */
    nlog("load: resolving fusion symbols");
    FusionStageFromConfigPath_t stageFromConfig = nullptr;
    FusionBootstrapFromLibMain_t bootstrap = nullptr;
    if (!resolve_fusion_symbols(&stageFromConfig, &bootstrap)) {
        LOGE("load: FAILED to resolve fusion symbols");
        return JNI_FALSE;
    }
    nlog("load: fusion symbols resolved OK");

    /* 2. Read staged config */
    nlog("load: resolving config path");
    jobject app = current_application(env);
    std::string configPath = resolve_staged_config_path(env, app);
    if (configPath.empty() || !register_loader_query(env, app)) {
        LOGE("load: FAILED to resolve config or register the IL2CPP loader query");
        if (env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
        }
        return JNI_FALSE;
    }
    nlog("load: config path OK");

    /* 3. Stage fusion */
    nlog("load: calling fusion_stage_from_config_path");
    if (!stageFromConfig(configPath.c_str())) {
        LOGE("load: fusion_stage_from_config_path FAILED");
        return JNI_FALSE;
    }
    nlog("load: fusion staged OK");

    /* Load libunity first — loading il2cpp before libunity causes early IL2CPP constructors. */
    nlog("load: loading libunity");
    if (!internal_load(env, override_unity_path.c_str(), &unityLibHandle)) {
        LOGE("load: FAILED to load libunity.so");
        return JNI_FALSE;
    }
    nlog("load: libunity OK");

    nlog("load: loading libil2cpp");
    if (!internal_load(env, override_il2cpp_path.c_str(), &il2cppLibHandle)) {
        // Keep all mappings alive until process exit, including partial loads.
        LOGE("load: FAILED to load libil2cpp.so");
        return JNI_FALSE;
    }
    nlog("load: libil2cpp OK");

    /* 5. Bootstrap fusion */
    nlog("load: calling fusion_bootstrap_from_libmain");
    if (!bootstrap(env)) {
        LOGE("load: fusion_bootstrap FAILED");
        return JNI_FALSE;
    }

    nlog("load: COMPLETE");
    loadState.store(LoadState::Loaded);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
unload(JNIEnv *env, jclass activityObject)
{
    // CoreCLR finalizers and native detours may still call Unity/IL2CPP. Unmapping
    // either library here creates dangling code pointers. A new launch gets a new
    // :game process; the OS releases all mappings together at process exit.
    loadState.store(LoadState::Stopped);
    if (logFile) { fclose(logFile); logFile = nullptr; }
    LOGI("NativeLoader stopped; native mappings retained until process exit");
    return JNI_TRUE;
}

// Constructor runs before JNI_OnLoad 鈥?verifies library code executes at all
__attribute__((constructor)) static void libmain_ctor() {
    nlog("libmain constructor");
}

JNIEXPORT jint JNICALL
JNI_OnLoad(JavaVM *vm, void *reserved)
{
    nlog("JNI_OnLoad enter");

    JNIEnv *globalEnv;
    if (vm->GetEnv(reinterpret_cast<void **>(&globalEnv), JNI_VERSION_1_6) != JNI_OK) {
        LOGE("GetEnv FAILED");
        return JNI_ERR;
    }

    // Run the game's additional JNI registrations first. Its JNI_OnLoad may also
    // register NativeLoader.load/unload; re-register our replacements below so
    // injection is preserved and the original loader never loads a second Unity.
    const std::string configPath = resolve_staged_config_path(globalEnv, current_application(globalEnv));
    if (configPath.empty() || globalEnv->ExceptionCheck() ||
        !load_original_game_main(globalEnv, configPath)) {
        if (globalEnv->ExceptionCheck()) {
            globalEnv->ExceptionDescribe();
            globalEnv->ExceptionClear();
        }
        return JNI_ERR;
    }

    jclass clazz = globalEnv->FindClass("com/unity3d/player/NativeLoader");
    if (!clazz) {
        LOGE("FindClass NativeLoader FAILED");
        if (globalEnv->ExceptionCheck()) {
            globalEnv->ExceptionDescribe();
            globalEnv->ExceptionClear();
        }
        return JNI_ERR;
    }

    static const JNINativeMethod methods[] = {
        {"load",   "(Ljava/lang/String;)Z", reinterpret_cast<void *>(load)},
        {"unload", "()Z",                   reinterpret_cast<void *>(unload)}
    };

    jint ret = globalEnv->RegisterNatives(clazz, methods,
        sizeof(methods) / sizeof(JNINativeMethod));
    if (ret != JNI_OK) {
        LOGE("RegisterNatives FAILED");
        return ret;
    }

    nlog("RegisterNatives OK");
    return JNI_VERSION_1_6;
}

} /* extern "C" */
