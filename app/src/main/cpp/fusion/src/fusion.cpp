/* Core injection pipeline: config parse → hook → il2cpp_init → CoreCLR → BepInEx. */

#include "fusion.h"
#include <dlfcn.h>
#include <jni.h>
#include <string>
#include <vector>
#include <cstring>
#include <cstdio>
#include <dirent.h>
#include <sys/stat.h>
#include <unistd.h>
#include <android/log.h>

#define LOG_TAG "Fusion"
#include "startup_timing.h"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

void begin_library_cache(const std::string &gameStamp);
void commit_library_cache();

// Global config instance

FusionConfig g_config;
static std::string g_configPath;
static bool g_staged = false;

// Forward declarations

/* libmain overrides (defined in main.cpp with extern "C" linkage) */
extern "C" {
    void libmain_set_override_unity_path(const char *path);
    void libmain_set_override_il2cpp_path(const char *path);
    const char *libmain_get_override_unity_path();
    const char *libmain_get_override_il2cpp_path();
}

/* Hooking */
bool il2cpp_initialize(const char *il2cppPath);
bool il2cpp_install_init_hook(void *hookCallback);
void il2cpp_destroy_init_hook();
int il2cpp_init(char *domain_name);
void *il2cpp_get_handle();
uintptr_t il2cpp_get_library_base();
bool safehook_initialize(void *lib_handle, uintptr_t lib_base,
                         void *(*allocator)(void *, void *, size_t));

/* CoreCLR / BepInEx bootstrap */
bool dotnet_start_runtime();

// Config file parsing

static std::string read_file(const char *path)
{
    std::string result;
    FILE *f = fopen(path, "rb");
    if (!f) return result;

    fseek(f, 0, SEEK_END);
    long size = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (size > 0) {
        result.resize(size);
        fread(&result[0], 1, size, f);
    }
    fclose(f);
    return result;
}

/* Simple config parser — key=value per line. */
static bool parse_fusion_config(const char *text, FusionConfig *out)
{
    if (!text || !out) return false;

    const char *p = text;
    while (*p) {
        /* Skip whitespace */
        while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') p++;
        if (!*p) break;

        /* Read key */
        std::string key;
        while (*p && *p != '=' && *p != '\n' && *p != '\r') key += *p++;
        if (*p != '=') continue; /* skip malformed lines */
        p++; /* skip = */

        /* Read value */
        std::string value;
        while (*p && *p != '\n' && *p != '\r') value += *p++;
        if (*p) p++; /* skip newline */

        /* Assign */
        if (key == "gameLibraryDirectory") out->gameLibraryDir = value;
        else if (key == "appLibraryDirectory") out->appLibraryDir = value;
        else if (key == "appDataDirectory") out->appDataDir = value;
        else if (key == "bepInExDirectory") out->bepInExDir = value;
        else if (key == "dotnetDirectory") out->dotnetDir = value;
        else if (key == "unityDataDirectory") out->unityDataDir = value;
        else if (key == "gameStamp") out->gameStamp = value;
        else if (key == "unityVersion") out->unityVersion = value;
        else if (key == "unityMode") out->unityMode = value;
        else if (key == "unityPath") out->unityPath = value;
        else if (key == "unitySymbols") out->unitySymbols = value;
        else if (key == "disableTieredCompilation") out->disableTieredCompilation = (value == "true");
    }

    if (out->appLibraryDir.empty() || out->gameLibraryDir.empty() || out->appDataDir.empty()) return false;
    if (out->unityMode == "ORIGINAL") {
        return out->unityPath == out->gameLibraryDir + "/libunity.so" && out->unitySymbols.empty();
    }
    const auto root = out->appDataDir + "/libunity/";
    if (out->unityMode == "BUNDLED") {
        return out->unityPath == out->appLibraryDir + "/libunity.so" &&
               out->unitySymbols == root + "libunity.sym.so";
    }
    return out->unityMode == "ONLINE" && out->unityPath == root + "online/libunity.so" &&
           out->unitySymbols == root + "online/libunity.sym.so";
}

// Staging

static bool stage_fusion_config(const FusionConfig &config)
{
    LOGI("=== Staging Fusion ===");
    LOGI("  gameLibDir:   %s", config.gameLibraryDir.c_str());
    LOGI("  appLibDir:    %s", config.appLibraryDir.c_str());
    LOGI("  appDataDir:   %s", config.appDataDir.c_str());
    LOGI("  bepInExDir:   %s", config.bepInExDir.c_str());
    LOGI("  dotnetDir:    %s", config.dotnetDir.c_str());
    LOGI("  unityDataDir: %s", config.unityDataDir.c_str());
    LOGI("  unityVersion: %s", config.unityVersion.c_str());
    LOGI("  unityMode:    %s", config.unityMode.c_str());
    LOGI("  noTieredJit:  %s", config.disableTieredCompilation ? "true" : "false");

    /* Set library paths */
    const std::string& unityPath = config.unityPath;
    std::string il2cppPath;
    std::string gameIl2cppPath = config.gameLibraryDir + "/libil2cpp.so";

    /* Patch libil2cpp.so with 1MB code cave — bypasses Android 14+ W^X restrictions. */
    std::string patchedIl2CppPath = config.appDataDir + "/libil2cpp.so";
    LOGI("Preparing il2cpp: %s -> %s (1MB pool)", gameIl2cppPath.c_str(), patchedIl2CppPath.c_str());

    startup_timing_path = config.appDataDir + "/launcher-timing.txt";
    StartupTiming prepare("il2cpp");
    begin_library_cache(config.gameStamp);
    void *poolHandle = allocate_setup_injected_noload(
        gameIl2cppPath.c_str(),
        patchedIl2CppPath.c_str(),
        1024 * 1024);  // 1 MB code cave, load AFTER libunity
    prepare.finish(poolHandle != nullptr);
    if (!poolHandle) {
        // Loading an unpatched image can leave Dobby branches pointing into a
        // non-writable ELF and later abort inside il2cpp. Stop here with a
        // diagnostic instead of continuing in an unsafe mixed state.
        LOGE("allocate_setup_injected_noload failed — refusing unsafe il2cpp fallback");
        return false;
    } else {
        il2cppPath = patchedIl2CppPath;
        LOGI("Patched il2cpp ELF ready (load deferred until after libunity)");
    }

    LOGI("  unityPath:  %s", unityPath.c_str());
    LOGI("  il2cppPath: %s", il2cppPath.c_str());

    /* FusionCore pattern: hook libunity BEFORE libmain loads it.
     * Must use RTLD_GLOBAL so libmain's internal_load gets the same handle. */
    if (config.unityMode != "ORIGINAL") {
        StartupTiming hooks("unityHooks");
        const bool ready = try_hook_libunity(unityPath.c_str(), config.unitySymbols.c_str(),
                                            config.unityMode == "ONLINE");
        hooks.finish(ready);
        if (!ready) {
            LOGE("Unity initialization failed for %s, refusing to load another engine in this process",
                 config.unityMode.c_str());
            return false;
        }
    }

    libmain_set_override_unity_path(unityPath.c_str());
    libmain_set_override_il2cpp_path(il2cppPath.c_str());

    g_config = config;
    g_staged = true;

    LOGI("=== Fusion staged ===");
    return true;
}

// il2cpp_init hook callback

/* One-shot hook on il2cpp_init — destroys hook, calls real init, starts CoreCLR. */
static int il2cpp_init_hook(char *domain_name)
{
    __android_log_write(ANDROID_LOG_INFO, "FusionB", "il2cpp_init HOOK FIRED!");

    /* 1. Destroy hook IMMEDIATELY (one-shot pattern) */
    il2cpp_destroy_init_hook();
    __android_log_write(ANDROID_LOG_INFO, "FusionB", "hook destroyed (one-shot)");

    /* 2. Call the real il2cpp_init (goes through Dobby's trampoline) */
    StartupTiming runtime("il2cppInit");
    int result = il2cpp_init(domain_name);
    char initResult[64];
    snprintf(initResult, sizeof(initResult), "il2cppInitResult %d", result);
    record_startup_timing(initResult);
    runtime.finish(result > 0);
    { char buf[64]; snprintf(buf, sizeof(buf), "real il2cpp_init returned %d", result);
      __android_log_write(ANDROID_LOG_INFO, "FusionB", buf); }

    if (result <= 0) {
        LOGE("IL2CPP initialization failed (%d), skipping managed startup", result);
        return result;
    }

    /* 3. Set env vars for BepInEx 鈥?use libmain override paths */
    const char *il2cppPath = libmain_get_override_il2cpp_path();
    setenv("BEPINEX_GAME_ASSEMBLY_PATH", il2cppPath, 1);
    setenv("NEXT_GAME_BINARY", il2cppPath, 1);
    setenv("NEXT_BEPINEX_PATH", g_config.bepInExDir.c_str(), 1);
    setenv("NEXT_GAME_DATA_DIR", g_config.unityDataDir.c_str(), 1);
    setenv("NEXT_APP_DATA_DIR", g_config.appDataDir.c_str(), 1);
    setenv("NEXT_UNITY_VERSION", g_config.unityVersion.c_str(), 1);
    setenv("TMPDIR", g_config.appDataDir.c_str(), 1);
    setenv("DOTNET_ReadyToRun", "0", 1);
    setenv("DOTNET_EnableWriteXorExecute", "0", 1);
    __android_log_write(ANDROID_LOG_INFO, "FusionB", "env vars set");

    /* 4. Start CoreCLR + BepInEx */
    __android_log_write(ANDROID_LOG_INFO, "FusionB", "calling dotnet_start_runtime...");
    if (!dotnet_start_runtime()) {
        __android_log_write(ANDROID_LOG_ERROR, "FusionB", "dotnet_start_runtime FAILED");
        return result;
    }

    __android_log_write(ANDROID_LOG_INFO, "FusionB", "hook returning");
    return result;
}

// Public API

extern "C" {

bool fusion_stage_from_config_path(const char *configPath)
{
    LOGI("fusion_stage_from_config_path: %s", configPath);
    g_configPath = configPath;

    std::string content = read_file(configPath);
    if (content.empty()) {
        LOGE("Failed to read config: %s", configPath);
        return false;
    }
    LOGI("Config (%zu bytes):\n%s", content.size(), content.c_str());

    FusionConfig config;
    if (!parse_fusion_config(content.c_str(), &config)) {
        LOGE("Failed to parse config");
        return false;
    }

    return stage_fusion_config(config);
}

/* Bootstrap fusion: init IL2CPP, SafeHook, install il2cpp_init hook. */
bool fusion_bootstrap_from_libmain(JNIEnv *env)
{
    if (!g_staged) {
        LOGE("fusion_bootstrap called before staging!");
        return false;
    }

    LOGI("=== fusion_bootstrap_from_libmain ===");

    /* 1. Hook libunity to prevent null method crashes (FusionCore pattern) */
    const char *unityPath = libmain_get_override_unity_path();
    const char *il2cppPath = libmain_get_override_il2cpp_path();
    LOGI("unity path: %s", unityPath);
    LOGI("il2cpp path: %s", il2cppPath);

    /* 2. Initialize IL2CPP 鈥?dlopen libil2cpp.so with RTLD_GLOBAL */

    if (!il2cpp_initialize(il2cppPath)) {
        LOGE("il2cpp_initialize failed");
        return false;
    }
    if (!allocate_bind_loaded(il2cpp_get_handle())) return false;

    /* 3. Initialize SafeHook with injected code cave allocator */
    void *il2cppHandle = il2cpp_get_handle();
    uintptr_t il2cppBase = il2cpp_get_library_base();

    /* SafeHook uses the standalone Dobby build with a mandatory four-byte entry branch. */
    if (!safehook_initialize(il2cppHandle, il2cppBase, allocate_injected)) {
        LOGE("safehook_initialize failed");
        return false;
    }
    LOGI("SafeHook initialized");

    /* 4. Install il2cpp_init hook (one-shot, will fire when Unity calls il2cpp_init) */
    if (!il2cpp_install_init_hook(reinterpret_cast<void *>(il2cpp_init_hook))) {
        LOGE("Cannot install il2cpp_init hook");
        return false;
    }

    commit_library_cache();
    LOGI("Fusion bootstrap complete, waiting for il2cpp_init...");
    return true;
}

} /* extern "C" */
