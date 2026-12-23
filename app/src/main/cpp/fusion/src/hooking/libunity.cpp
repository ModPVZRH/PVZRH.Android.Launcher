/* Hooks scripting_method_invoke and path_check in libunity.so. */

#include "fusion.h"
#include "utilities/elf.h"
#include <dlfcn.h>
#include <string>
#include <cstring>
#include <android/log.h>
#include <limits>

#define TAG "LibUnityHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

// scripting_method_invoke hook

using scripting_method_invoke_fn = void* (*)(void* method, void* obj,
                                              void* args, void* exc, bool something);
static scripting_method_invoke_fn g_original_scripting_method_invoke = nullptr;

static void* scripting_method_invoke_hook(void* method, void* obj,
                                           void* args, void* exc, bool something)
{
    if (!method) {
        return nullptr;
    }
    return g_original_scripting_method_invoke(method, obj, args, exc, something);
}

// IsInForbiddenLocation(const core::basic_string<...>&, const char* const*, size_t).
// Keep the Unity string opaque: it is not a null-terminated char*.

using path_check_fn = bool (*)(const void* path, const char* const* blacklist, size_t count);
static path_check_fn g_original_path_check = nullptr;

static bool path_check_hook(const void* path, const char* const*, size_t)
{
    LOGI("IsInForbiddenLocation called with string object %p — returning false", path);
    return false;
}

// Public API

extern "C" {

bool try_hook_libunity(const char *libUnityPath, const char *symbolPath, bool online)
{
    // Validate everything before mapping the first Unity image. No in-process retries.
    const auto symbols = resolve_unity_symbols(libUnityPath, symbolPath, online);
    if (symbols.build_id.empty()) {
        LOGE("Invalid Unity pair or missing required symbols: %s, %s", libUnityPath, symbolPath);
        return false;
    }
    LOGI("Unity build ID %s, symbols %s", symbols.build_id.c_str(), symbolPath);
    void *handle = dlopen(libUnityPath, RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        LOGE("Failed to load libunity for hooking: %s. Error: %s", libUnityPath, dlerror());
        return false;
    }

    Dl_info info{};
    void *onLoad = dlsym(handle, "JNI_OnLoad");
    if (!onLoad || !dladdr(onLoad, &info) || !info.dli_fbase) {
        LOGE("Failed to find base address of libunity");
        return false;
    }
    const auto base = reinterpret_cast<uintptr_t>(info.dli_fbase);
    const uintptr_t rva = symbols.invoke;
    if (symbols.path_check > std::numeric_limits<uintptr_t>::max() - base) return false;
    if (rva > std::numeric_limits<uintptr_t>::max() - base) {
        LOGE("Failed to find target function for scripting_method_invoke_hook");
        return false;
    }
    void *target = reinterpret_cast<void *>(base + rva);

    LOGI("scripting_method_invoke @ %p (base=%p, rva=0x%zx)", target, (void*)base, rva);

    int ret = safehook_install(
        target,
        reinterpret_cast<void *>(scripting_method_invoke_hook),
        reinterpret_cast<void **>(&g_original_scripting_method_invoke));

    if (ret != 0) {
        LOGE("DobbyHook scripting_method_invoke failed: %d", ret);
        return false;
    }

    LOGI("scripting_method_invoke hook installed");

    if (!online) {
        LOGI("Using installed Unity with original path checks");
        return true;
    }
    const uintptr_t path_check_rva = symbols.path_check;
    void *path_check_target = reinterpret_cast<void *>(base + path_check_rva);

    LOGI("path_check @ %p (base=%p, rva=0x%zx)", path_check_target, (void*)base, path_check_rva);

    int ret2 = safehook_install(
        path_check_target,
        reinterpret_cast<void *>(path_check_hook),
        reinterpret_cast<void **>(&g_original_path_check));

    if (ret2 != 0) {
        LOGE("DobbyHook path_check failed: %d", ret2);
        return false;
    }
    LOGI("path_check hook installed");
    return true;
}

} /* extern "C" */
