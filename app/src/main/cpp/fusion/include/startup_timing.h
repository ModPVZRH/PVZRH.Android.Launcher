#pragma once
#include <android/log.h>
#include <android/trace.h>
#include <time.h>
#include <cstdio>
#include <string>

// One native startup per game process. Never depend on logcat retaining every tag.
inline std::string startup_timing_path;

inline void record_startup_timing(const char *line) {
    if (!startup_timing_path.empty()) {
        if (auto *file = fopen(startup_timing_path.c_str(), "a")) {
            fprintf(file, "%s\n", line);
            fclose(file);
        }
    }
    __android_log_write(ANDROID_LOG_INFO, "LauncherTiming", line);
}

// CLOCK_BOOTTIME has the same time base as Android elapsedRealtimeNanos.
class StartupTiming {
    const char *stage;
    long long start;
    bool finished = false;
    static long long now() {
        timespec ts{};
        clock_gettime(CLOCK_BOOTTIME, &ts);
        return ts.tv_sec * 1000000000LL + ts.tv_nsec;
    }
public:
    explicit StartupTiming(const char *name) : stage(name), start(now()) {
        // SIGABRT does not unwind C++ destructors. Persist the entry before calling the runtime.
        char line[128];
        snprintf(line, sizeof(line), "%s %lld 0 started", stage, start);
        record_startup_timing(line);
        ATrace_beginSection(stage);
    }
    void finish(bool ok = true) {
        if (finished) return;
        finished = true;
        const auto duration = now() - start;
        ATrace_endSection();
        char line[128];
        snprintf(line, sizeof(line), "%s %lld %lld %s", stage, start, duration, ok ? "ok" : "failed");
        record_startup_timing(line);
    }
    ~StartupTiming() { finish(false); }
};
