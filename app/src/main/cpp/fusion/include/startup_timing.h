#pragma once
#include <android/log.h>
#include <android/trace.h>
#include <time.h>

// CLOCK_BOOTTIME has the same time base as Android elapsedRealtimeNanos.
class StartupTiming {
    const char *stage;
    long long start;
    long long duration = -1;
    bool success = false;
    static long long now() {
        timespec ts{};
        clock_gettime(CLOCK_BOOTTIME, &ts);
        return ts.tv_sec * 1000000000LL + ts.tv_nsec;
    }
public:
    explicit StartupTiming(const char *name) : stage(name), start(now()) {
        ATrace_beginSection(stage);
    }
    void finish(bool ok = true) {
        if (duration >= 0) return;
        duration = now() - start;
        success = ok;
        ATrace_endSection();
    }
    // Keep the original end time but emit after the enclosing startup routine.
    // Unity can temporarily suppress logcat while CoreCLR is initializing.
    ~StartupTiming() {
        finish(false);
        __android_log_print(ANDROID_LOG_INFO, "LauncherTiming", "%s %lld %lld %s",
                            stage, start, duration, success ? "ok" : "failed");
    }
};
