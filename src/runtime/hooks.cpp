// Hooks on specific functions inside the game's main module (this build only, matched by build id).
// They replace engine functions whose output is useful to us but goes nowhere in a retail build.
#include <algorithm>
#include <cstdarg>
#include <cstdint>
#include <thread>
#include <chrono>
#include <cstdio>
#include <cstring>

#include "common/log.h"
#include "hle/os/os.h"
#include <atomic>

#include "runtime/runtime.h"

namespace dsr {
namespace {
float* g_game_step = nullptr;  // the game's per-frame time step (scratch page), when patched
std::atomic<bool> g_paused{false};
std::atomic<bool> g_limiter_hooked{false};
std::atomic<uint64_t> g_frames{0};
using limiter_clock = std::chrono::steady_clock;
limiter_clock::time_point g_last_frame;

// Replacement for the game's frame limiter, main+0x70bd90 (this, fps): called once per game update on the
// render thread. Same contract as the original: skip when the engine's global flag says so; sleep until a
// frame period has passed since the last call; remember the tick at this+0x310. Then the game's time step is
// set to the period that actually passed, and the frame-skip state (this+0x31d/0x31e/0x320) is kept clear.
void FrameLimiter(uint8_t* self, int /*fps*/) {
    const Runtime& rt = GetRuntime();
    g_frames.fetch_add(1, std::memory_order_relaxed);
    // Pause menu: hold the render thread here (it drives the game update), then restart the frame timing so
    // the time spent paused does not become one huge game step.
    if (g_paused.load(std::memory_order_acquire)) {
        while (g_paused.load(std::memory_order_acquire)) std::this_thread::sleep_for(std::chrono::milliseconds(5));
        g_last_frame = {};
    }
    if (*reinterpret_cast<const int32_t*>(rt.main.base() + 0x251fb4c) != 0) return;
    using clock = limiter_clock;
    clock::time_point& last = g_last_frame;
    const int fps = FrameRateNow();
    const auto period = std::chrono::nanoseconds(1'000'000'000 / fps);
    auto now = clock::now();
    if (last.time_since_epoch().count() != 0 && now < last + period) {
        std::this_thread::sleep_until(last + period);
        now = clock::now();
    }
    const double seconds = last.time_since_epoch().count() ? std::chrono::duration<double>(now - last).count() : 1.0 / fps;
    last = now;
    if (g_game_step) *g_game_step = float(std::clamp(seconds, 1.0 / 60.0, 1.0 / 30.0));
    *reinterpret_cast<int64_t*>(self + 0x310) = hle::os::NowTicks();
    self[0x31d] = 0;
    self[0x31e] = 0;
    *reinterpret_cast<double*>(self + 0x320) = 0;
}

// Dark Souls Remastered (Switch) 1.0.3, main build id 5a797a3a5da6c4f3468cb7c84e4dde63...
constexpr const char* kBuildId = "5a797a3a5da6c4f3468cb7c84e4dde63";

void Trim(char* s) {
    size_t n = strlen(s);
    while (n && (s[n - 1] == '\n' || s[n - 1] == '\r')) s[--n] = 0;
}

uintptr_t GuestOffset(const void* p) {
    uintptr_t a = reinterpret_cast<uintptr_t>(p);
    const loader::Module& m = GetRuntime().main;
    return m.Contains(a) ? a - m.base() : 0;
}

// main+0x7fea18: engine debug print, (int level, const char* fmt, ...)
void EngineLog(int level, const char* fmt, ...) {
    char msg[2048];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(msg, sizeof(msg), fmt ? fmt : "", ap);
    va_end(ap);
    Trim(msg);
    if (msg[0]) LOGI("engine", "[%d] %s", level, msg);
}

// main+0x7feb30: same with a va_list
void EngineLogV(int level, const char* fmt, va_list ap) {
    char msg[2048];
    vsnprintf(msg, sizeof(msg), fmt ? fmt : "", ap);
    Trim(msg);
    if (msg[0]) LOGI("engine", "[%d] %s", level, msg);
}

// main+0x7892d8: DL_PANIC(const char* file, int line, const char* fmt, ...)
void EnginePanic(const char* file, int line, const char* fmt, ...) {
    char msg[2048];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(msg, sizeof(msg), fmt ? fmt : "", ap);
    va_end(ap);
    Trim(msg);
    const char* base = file ? strrchr(file, '/') : nullptr;
    FATAL("engine", "DL_PANIC: %s  (%s:%d, called from main+0x%lx)", msg, base ? base + 1 : (file ? file : "?"), line,
          (unsigned long)GuestOffset(__builtin_return_address(0)));
}

struct Hook {
    uint64_t offset;
    void* fn;
    const char* name;
};
const Hook kHooks[] = {
    {0x7fea18, reinterpret_cast<void*>(&EngineLog), "engine log"},
    {0x7feb30, reinterpret_cast<void*>(&EngineLogV), "engine vlog"},
    {0x7892d8, reinterpret_cast<void*>(&EnginePanic), "DL_PANIC"},
};

}  // namespace

float GameFrameTime() { return g_game_step ? *g_game_step : 1.0f / 30.0f; }
namespace {
std::atomic<int> g_movies{0};
}
void SetPaused(bool paused) {
    if (g_paused.exchange(paused) != paused) LOGI("hooks", "game %s", paused ? "paused" : "resumed");
}
bool IsPaused() { return g_paused.load(std::memory_order_acquire); }
bool PauseAvailable() { return g_limiter_hooked.load(); }
uint64_t FramesCounted() { return g_frames.load(std::memory_order_relaxed); }
void SetMoviePlaying(bool playing) {
    const int n = playing ? ++g_movies : --g_movies;
    LOGI("hooks", "movie %s: frame rate %d fps", playing ? "started" : "ended", n > 0 ? 30 : std::clamp(GetRuntime().config.target_fps, 30, 60));
}
int FrameRateNow() {
    return g_movies.load(std::memory_order_relaxed) > 0 ? 30 : std::clamp(GetRuntime().config.target_fps, 30, 60);
}

void InstallGameHooks() {
    Runtime& rt = GetRuntime();
    if (rt.main_nso.build_id_hex.rfind(kBuildId, 0) != 0) {
        LOGW("hooks", "unknown game build %.32s: engine hooks disabled", rt.main_nso.build_id_hex.c_str());
        return;
    }
    // Lighting workaround (the "Lighting Workaround" 1.0.3 mod people use on Eden / yuzu: the scene is far too dark
    // on some GPU drivers; it changes one instruction, main+0x1c4624, to `mov w24, #0`). Only applied when the
    // instruction there writes w24 and is not a branch/compare-and-branch/store, so a different build is never hit
    // blindly. The original word is logged either way.
    {
        constexpr uint64_t kLightOff = 0x1c4624;
        constexpr uint32_t kMovW24Zero = 0x52800018;
        const uint32_t cur = *reinterpret_cast<const uint32_t*>(rt.main.base() + kLightOff);
        const bool writes_w24 = (cur & 0x1f) == 24;
        const bool branch = (cur & 0x7c000000) == 0x14000000 || (cur & 0x7e000000) == 0x34000000 ||
                            (cur & 0x7e000000) == 0x36000000 || (cur & 0xff000010) == 0x54000000;
        const bool store = (cur & 0x3b000000) == 0x39000000 && !(cur & 0x00400000);
        std::string err;
        if (cur == kMovW24Zero) {
            LOGI("hooks", "lighting workaround: already in place at main+0x%lx", (unsigned long)kLightOff);
        } else if (writes_w24 && !branch && !store && rt.main.PatchInstruction(kLightOff, cur, kMovW24Zero, &err)) {
            LOGI("hooks", "lighting workaround applied at main+0x%lx (was %08x)", (unsigned long)kLightOff, cur);
        } else {
            LOGI("hooks", "lighting workaround not applicable to this build: main+0x%lx holds %08x (%s)", (unsigned long)kLightOff, cur,
                 err.empty() ? "not a write to w24" : err.c_str());
        }
    }
    // Frame rate (fps = 60). The same two places a well-known Switch 60 fps mod changes, done differently:
    // 1. The game's per-frame update (main+0x66c99c) steps every system by a constant 1/30 s loaded from
    //    read-only data (main+0x66c9c8 adrp x8, page; +0x66c9cc ldr s8, [x8, #0x970]). It now loads a float in
    //    the scratch page instead.
    // 2. The render thread's frame limiter (main+0x70bd90, called once per game update with a hard-coded 30) is
    //    replaced by FrameLimiter: it paces to 60 and sets that float to the measured frame period (1/60..1/30 s),
    //    so the game keeps normal speed at 60 fps and when heavy areas run slower. It also keeps the game's
    //    frame-skip mode off (with it, slow frames ran two updates per shown frame).
    {  // always: the target can be changed live from the pause menu, and 30 fps paces the same way
        std::string err;
        float* step = reinterpret_cast<float*>(rt.main.ScratchPage());
        *step = 1.0f / 30.0f;
        const uint32_t adrp = rt.main.EncodeAdrp(0x66c9c8, 8, reinterpret_cast<uintptr_t>(step));
        bool ok = rt.main.PatchInstruction(0x66c9c8, 0xB00080A8, adrp, &err) &&
                  rt.main.PatchInstruction(0x66c9cc, 0xBD497108, 0xBD400108, &err);  // ldr s8, [x8]
        if (ok) ok = rt.main.HookFunction(0x70bd90, reinterpret_cast<void*>(&FrameLimiter), &err);
        if (ok) {
            g_game_step = step;
            g_limiter_hooked = true;
            LOGI("hooks", "60 fps: own frame limiter, game time step follows the frame time");
        } else {
            LOGW("hooks", "60 fps patches failed (%s): staying at 30 fps", err.c_str());
            rt.main.PatchInstruction(0x66c9cc, 0xBD400108, 0xBD497108, &err);  // undo, if the first ones applied
            rt.main.PatchInstruction(0x66c9c8, rt.main.EncodeAdrp(0x66c9c8, 8, reinterpret_cast<uintptr_t>(step)),
                                     0xB00080A8, &err);
            rt.config.target_fps = 30;
        }
    }
    if (!g_limiter_hooked.load()) {
        // 30 fps: the game keeps its own time step; the limiter is still replaced (same pacing at 30) so the
        // pause menu can hold the game and the FPS counter has frames to count.
        std::string err;
        if (rt.main.HookFunction(0x70bd90, reinterpret_cast<void*>(&FrameLimiter), &err)) {
            g_limiter_hooked = true;
            LOGI("hooks", "30 fps: frame limiter hooked (pause and FPS counter support)");
        } else {
            LOGW("hooks", "frame limiter hook failed (%s): pause and FPS counter unavailable", err.c_str());
        }
    }
    for (const Hook& h : kHooks) {
        std::string err;
        if (rt.main.HookFunction(h.offset, h.fn, &err))
            LOGI("hooks", "hooked %s at main+0x%lx", h.name, (unsigned long)h.offset);
        else
            LOGW("hooks", "could not hook %s: %s", h.name, err.c_str());
    }
}

}  // namespace dsr
