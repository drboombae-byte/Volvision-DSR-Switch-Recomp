// Android entry point (NativeActivity + native_app_glue).
//
// Files: everything lives in Download/DSRNative on the phone's shared storage (needs "All files access", asked
// for on first launch; refused -> the app's private folder Android/data/com.dsr.volyre.vision/files instead):
//   game/          the extracted game (the folder containing exefs/, dvdbnd0.bdt, ...)
//   save/ cache/   save data, GPU pipeline cache
//   settings.txt
//   logs/          dsr_<date>_<time>.txt run logs, frame captures, shader dumps (also logcat: adb logcat -s 'DSR/*')
#include <chrono>
#include <android/input.h>
#include <android/log.h>
#include <android_native_app_glue.h>
#include <spawn.h>
#include <dirent.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <time.h>
#include <unistd.h>

#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cstring>
#include <vector>
#include <cmath>
#include <string>
#include <cstdlib>
#include <cstdio>
#include <thread>
#include <mutex>

#include "common/crash.h"
#include "common/log.h"
#include "common/platform.h"
#include "common/profiler.h"
#include "hle/input.h"
#include "hle/nvn/backend.h"
#include "hle/nvn/vk_loader.h"
#include "hle/video.h"
#include "runtime/memscan.h"
#include "runtime/runtime.h"

namespace {
constexpr const char* kTag = "android";

std::atomic<bool> g_game_started{false};
dsr::input::PadState g_pad;  // physical controller (main thread only)

// On-screen controls (TouchControlsView.java) are polled into these by TouchPollThread.
std::atomic<uint64_t> g_touch_buttons{0};
std::atomic<uint64_t> g_pad_activity{0};  // counts physical controller input (the Java side hides the touch overlay)
std::atomic<int32_t> g_touch_axes[4] = {};  // lx, ly, rx, ry
std::mutex g_publish_mutex;

// Physical controller and touch controls merged into the one virtual pad the game polls.
void PublishPad() {
    std::lock_guard<std::mutex> lk(g_publish_mutex);
    dsr::input::PadState s = g_pad;
    s.buttons |= g_touch_buttons.load();
    const int32_t t[4] = {g_touch_axes[0].load(), g_touch_axes[1].load(), g_touch_axes[2].load(), g_touch_axes[3].load()};
    if (t[0] || t[1]) { s.lx = t[0]; s.ly = t[1]; }
    if (t[2] || t[3]) { s.rx = t[2]; s.ry = t[3]; }
    dsr::input::SetPad(s);
}

bool FileExists(const std::string& p) {
    struct stat st;
    return stat(p.c_str(), &st) == 0;
}

// mkdir -p.
void MakeDirs(const std::string& path) {
    for (size_t i = 1; i <= path.size(); i++)
        if (i == path.size() || path[i] == '/') mkdir(path.substr(0, i).c_str(), 0775);
}

std::string Prop(const char* name) {
    char v[PROP_VALUE_MAX] = "";
    __system_property_get(name, v);
    return v;
}

// ---- log file ------------------------------------------------------------------------------------
// Android 13 restricts writing to shared folders by plain file path, so the primary route is MediaStore
// (the supported, permission-free way for an app to add a file to Download/). Fallbacks: plain path in
// Download/, Android/media/<package>/ (browsable with file managers), then the app's private folder.

// Clears and describes a pending Java exception.
bool JniFailed(JNIEnv* env, std::string* why, const char* step) {
    if (!env->ExceptionCheck()) return false;
    env->ExceptionClear();
    *why = std::string("exception in ") + step;
    return true;
}

// Creates Download/DSRNative/logs/<name> through MediaStore and returns a writable fd, or -1.
int CreateDownloadViaMediaStore(android_app* app, const char* name, std::string* why,
                                const char* mime_type = "text/plain") {
    JavaVM* vm = app->activity->vm;
    JNIEnv* env = nullptr;
    // Only detach afterwards if this call attached the thread.
    bool attached_here = false;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || !env) {
        if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK || !env) {
            *why = "AttachCurrentThread failed";
            return -1;
        }
        attached_here = true;
    }
    int fd = -1;
    jobject activity = app->activity->clazz;
    do {
        jclass cv_cls = env->FindClass("android/content/ContentValues");
        if (JniFailed(env, why, "FindClass ContentValues") || !cv_cls) break;
        jmethodID cv_ctor = env->GetMethodID(cv_cls, "<init>", "()V");
        jmethodID cv_put = env->GetMethodID(cv_cls, "put", "(Ljava/lang/String;Ljava/lang/String;)V");
        if (JniFailed(env, why, "ContentValues methods")) break;
        jobject values = env->NewObject(cv_cls, cv_ctor);
        if (JniFailed(env, why, "new ContentValues")) break;
        const char* kv[][2] = {{"_display_name", name}, {"mime_type", mime_type}, {"relative_path", "Download/DSRNative/logs"}};
        for (auto& p : kv) {
            jstring k = env->NewStringUTF(p[0]);
            jstring v = env->NewStringUTF(p[1]);
            env->CallVoidMethod(values, cv_put, k, v);
            env->DeleteLocalRef(k);
            env->DeleteLocalRef(v);
        }
        if (JniFailed(env, why, "ContentValues.put")) break;

        jclass dl_cls = env->FindClass("android/provider/MediaStore$Downloads");
        if (JniFailed(env, why, "FindClass MediaStore.Downloads") || !dl_cls) break;
        jfieldID uri_field = env->GetStaticFieldID(dl_cls, "EXTERNAL_CONTENT_URI", "Landroid/net/Uri;");
        if (JniFailed(env, why, "EXTERNAL_CONTENT_URI")) break;
        jobject collection = env->GetStaticObjectField(dl_cls, uri_field);

        jclass act_cls = env->GetObjectClass(activity);
        jmethodID get_cr = env->GetMethodID(act_cls, "getContentResolver", "()Landroid/content/ContentResolver;");
        jobject resolver = env->CallObjectMethod(activity, get_cr);
        if (JniFailed(env, why, "getContentResolver") || !resolver) break;
        jclass cr_cls = env->GetObjectClass(resolver);
        jmethodID insert = env->GetMethodID(cr_cls, "insert",
                                            "(Landroid/net/Uri;Landroid/content/ContentValues;)Landroid/net/Uri;");
        jobject item = env->CallObjectMethod(resolver, insert, collection, values);
        if (JniFailed(env, why, "ContentResolver.insert")) break;
        if (!item) {
            *why = "ContentResolver.insert returned null";
            break;
        }
        jmethodID open_fd = env->GetMethodID(cr_cls, "openFileDescriptor",
                                             "(Landroid/net/Uri;Ljava/lang/String;)Landroid/os/ParcelFileDescriptor;");
        jstring mode = env->NewStringUTF("w");
        jobject pfd = env->CallObjectMethod(resolver, open_fd, item, mode);
        env->DeleteLocalRef(mode);
        if (JniFailed(env, why, "openFileDescriptor") || !pfd) break;
        jclass pfd_cls = env->GetObjectClass(pfd);
        jmethodID detach = env->GetMethodID(pfd_cls, "detachFd", "()I");
        fd = env->CallIntMethod(pfd, detach);
        if (JniFailed(env, why, "detachFd")) fd = -1;
    } while (false);
    if (attached_here) vm->DetachCurrentThread();
    return fd;
}

// Mirrors this process's logcat (Java exceptions, ART/JNI aborts, libc "Fatal signal" lines — things
// our own logger cannot see) into a second file. A small shell keeps logcat running until a few seconds
// after this process dies, so the end of a crash is captured too. Apps may read their own logs.
void StartLogcatMirror(int fd) {
    char script[512];
    snprintf(script, sizeof(script),
             "logcat -v threadtime --pid=%d & L=$!; "
             "while kill -0 %d 2>/dev/null; do sleep 1; done; sleep 5; kill $L",
             getpid(), getpid());
    posix_spawn_file_actions_t fa;
    posix_spawn_file_actions_init(&fa);
    posix_spawn_file_actions_adddup2(&fa, fd, STDOUT_FILENO);
    posix_spawn_file_actions_adddup2(&fa, fd, STDERR_FILENO);
    char* argv[] = {const_cast<char*>("sh"), const_cast<char*>("-c"), script, nullptr};
    pid_t pid;
    int rc = posix_spawn(&pid, "/system/bin/sh", &fa, nullptr, argv, environ);
    posix_spawn_file_actions_destroy(&fa);
    close(fd);
    if (rc == 0)
        LOGI(kTag, "logcat mirror started (pid %d)", pid);
    else
        LOGW(kTag, "logcat mirror failed to start: %s", strerror(rc));
}

android_app* g_app_for_files = nullptr;

}  // namespace
extern "C" JNIEXPORT void JNICALL Java_com_dsr_volyre_vision_TextInput_onResult(JNIEnv* env, jclass, jstring text,
                                                                            jboolean ok);
namespace {

// Software keyboard: com.dsr.volyre.vision.TextInput.show(activity, title, initial, maxLength). The class is
// loaded through the activity's class loader because FindClass on a native thread only sees system
// classes. The result comes back through TextInput.onResult (below).
bool RequestTextImpl(const char* title, const std::u16string& initial, int max_length) {
    android_app* app = g_app_for_files;
    if (!app) return false;
    JavaVM* vm = app->activity->vm;
    JNIEnv* env = nullptr;
    bool attached_here = false;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || !env) {
        if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK || !env) return false;
        attached_here = true;
    }
    bool ok = false;
    do {
        jobject activity = app->activity->clazz;
        jclass act_cls = env->GetObjectClass(activity);
        jmethodID get_loader = env->GetMethodID(act_cls, "getClassLoader", "()Ljava/lang/ClassLoader;");
        jobject loader = env->CallObjectMethod(activity, get_loader);
        if (env->ExceptionCheck() || !loader) break;
        jclass loader_cls = env->FindClass("java/lang/ClassLoader");
        jmethodID load = env->GetMethodID(loader_cls, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
        jstring name = env->NewStringUTF("com.dsr.volyre.vision.TextInput");
        auto cls = static_cast<jclass>(env->CallObjectMethod(loader, load, name));
        env->DeleteLocalRef(name);
        if (env->ExceptionCheck() || !cls) break;
        // NativeActivity loads this library itself, so Java cannot find our JNI functions by name: register
        // the callback explicitly (once).
        static bool registered = false;
        if (!registered) {
            JNINativeMethod m{const_cast<char*>("onResult"), const_cast<char*>("(Ljava/lang/String;Z)V"),
                              reinterpret_cast<void*>(&Java_com_dsr_volyre_vision_TextInput_onResult)};
            if (env->RegisterNatives(cls, &m, 1) != JNI_OK || env->ExceptionCheck()) break;
            registered = true;
        }
        jmethodID show = env->GetStaticMethodID(cls, "show", "(Landroid/app/Activity;Ljava/lang/String;Ljava/lang/String;I)V");
        if (env->ExceptionCheck() || !show) break;
        jstring jtitle = env->NewStringUTF(title);
        jstring jinit = env->NewString(reinterpret_cast<const jchar*>(initial.data()), jsize(initial.size()));
        env->CallStaticVoidMethod(cls, show, activity, jtitle, jinit, jint(max_length));
        env->DeleteLocalRef(jtitle);
        env->DeleteLocalRef(jinit);
        ok = !env->ExceptionCheck();
    } while (false);
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
    }
    if (attached_here) vm->DetachCurrentThread();
    if (!ok) LOGW(kTag, "could not show the text input dialog");
    return ok;
}
int CreateUserFileImpl(const char* name, const char* mime_type) {
    if (!g_app_for_files) return -1;
    std::string why;
    int fd = CreateDownloadViaMediaStore(g_app_for_files, name, &why, mime_type);
    if (fd < 0) LOGW(kTag, "could not create %s: %s", name, why.c_str());
    return fd;
}

void SetupLogFile(android_app* app) {
    g_app_for_files = app;
    dsr::platform::SetCreateUserFile(&CreateUserFileImpl);
    dsr::platform::SetRequestText(&RequestTextImpl);
    time_t now = time(nullptr);
    tm t;
    localtime_r(&now, &t);
    char name[64];
    strftime(name, sizeof(name), "dsr_%Y%m%d_%H%M%S.txt", &t);

    std::vector<std::string> failures;
    std::string why;
    int fd = CreateDownloadViaMediaStore(app, name, &why);
    if (fd >= 0) {
        dsr::SetLogFileFd(fd);
        LOGI(kTag, "log file: Download/DSRNative/logs/%s (via MediaStore)", name);
        char logcat_name[80];
        strftime(logcat_name, sizeof(logcat_name), "dsr_%Y%m%d_%H%M%S_logcat.txt", &t);
        std::string why2;
        int lfd = CreateDownloadViaMediaStore(app, logcat_name, &why2);
        if (lfd >= 0) {
            LOGI(kTag, "logcat file: Download/DSRNative/logs/%s", logcat_name);
            StartLogcatMirror(lfd);
        } else {
            LOGW(kTag, "logcat file not created: %s", why2.c_str());
        }
        return;
    }
    failures.push_back("MediaStore Download/DSRNative/logs: " + why);

    std::string app_dir = app->activity->externalDataPath ? app->activity->externalDataPath : "";
    const std::string package = "com.dsr.volyre.vision";
    const std::string paths[] = {
        "/storage/emulated/0/Download/DSRNative/logs",
        "/storage/emulated/0/Android/media/" + package,
        app_dir,
    };
    for (const std::string& dir : paths) {
        if (dir.empty()) continue;
        MakeDirs(dir);
        std::string path = dir + "/" + name;
        if (dsr::OpenLogFile(path.c_str())) {
            LOGI(kTag, "log file: %s", path.c_str());
            for (const auto& f : failures) LOGW(kTag, "log location skipped: %s", f.c_str());
            return;
        }
        failures.push_back(path + ": " + strerror(errno));
    }
    for (const auto& f : failures) LOGW(kTag, "log location failed: %s", f.c_str());
    LOGW(kTag, "could not create a log file (logcat only)");
}

void LogDeviceInfo() {
    LOGI(kTag, "DSR Native build %s", DSR_BUILD_ID);
    LOGI(kTag, "native code: %s", dsr::platform::NativeCodeOptimized() ? "optimised" : "NOT OPTIMISED (-O0): expect very low speed");
    LOGI(kTag, "device: %s %s (%s), Android %s (API %s), build %s", Prop("ro.product.manufacturer").c_str(),
         Prop("ro.product.model").c_str(), Prop("ro.product.device").c_str(), Prop("ro.build.version.release").c_str(),
         Prop("ro.build.version.sdk").c_str(), Prop("ro.build.display.id").c_str());
    LOGI(kTag, "soc: %s %s, cpus: %ld, page size: %ld", Prop("ro.soc.manufacturer").c_str(), Prop("ro.soc.model").c_str(),
         sysconf(_SC_NPROCESSORS_ONLN), sysconf(_SC_PAGESIZE));
    long pages = sysconf(_SC_PHYS_PAGES);
    LOGI(kTag, "ram: %ld MiB", pages > 0 ? long((int64_t(pages) * sysconf(_SC_PAGESIZE)) >> 20) : -1L);
}

bool g_face_by_position = false;  // `face_buttons` setting (see KeyToButton)
std::string g_driver;             // `driver` setting: folder name below <files>/drivers, empty = system driver
std::string g_game_dir_override;  // `game_dir` setting: user-selected game folder, empty = <base>/game

// Splits a "key = value" line. Values may contain spaces (folder names); '#' starts a comment line.
bool ParseSettingLine(const char* line, std::string* key, std::string* value) {
    while (*line == ' ' || *line == '\t') line++;
    if (*line == '#' || *line == '\0' || *line == '\n' || *line == '\r') return false;
    const char* eq = strchr(line, '=');
    if (!eq) return false;
    auto trim = [](std::string s) {
        size_t b = 0, e = s.size();
        while (b < e && (s[b] == ' ' || s[b] == '\t')) b++;
        while (e > b && (s[e - 1] == ' ' || s[e - 1] == '\t' || s[e - 1] == '\r' || s[e - 1] == '\n')) e--;
        return s.substr(b, e - b);
    };
    *key = trim(std::string(line, eq));
    *value = trim(std::string(eq + 1));
    return !key->empty();
}

jfieldID g_f_frames_ns = nullptr, g_f_fps = nullptr;  // optional GameActivity fields (frame time stamp, live fps lock)

// settings.txt beside the game folder: "key = value" lines, '#' comments. It is written by the launcher
// screen (LauncherActivity); every key can also be edited by hand. Missing file = defaults.
void LoadSettings(const std::string& path, dsr::RuntimeConfig* cfg) {
    FILE* f = fopen(path.c_str(), "r");
    if (!f) {
        LOGW(kTag, "settings: %s not found (%s): using defaults", path.c_str(), strerror(errno));
        cfg->profile = false;
        return;
    }
    cfg->profile = false;
    char line[1024];
    while (fgets(line, sizeof(line), f)) {
        std::string key, value;
        if (!ParseSettingLine(line, &key, &value)) continue;
        const int v = atoi(value.c_str());
        if (key == "fps") cfg->target_fps = std::clamp(v, 30, 60);
        else if (key == "game_language") {
            static const char* const kOk[] = {"en-US", "en-GB", "ja", "fr", "fr-CA", "de", "it", "es", "es-419", "ko", "nl", "pt", "ru", "zh-CN", "zh-TW"};
            for (const char* c : kOk)
                if (value == c) cfg->language = value;
        }
        else if (key == "resolution") cfg->docked = false;  // 1080p (docked mode) was removed: always 720p handheld mode
        else if (key == "async_pipelines") cfg->async_pipelines = v != 0;
        else if (key == "auto_capture") cfg->auto_capture = v != 0;
        else if (key == "profile") cfg->profile = v != 0;
        else if (key == "pin_render_thread") cfg->pin_render_thread = v != 0;
        else if (key == "record_thread") cfg->record_thread = v != 0;
        else if (key == "fast_cores") cfg->fast_cores = v != 0;
        else if (key == "audio_smooth") cfg->audio_smooth = v != 0;
        else if (key == "face_buttons") g_face_by_position = value == "position";
        else if (key == "present_mode") cfg->present_mode = value;
        else if (key == "display_mode") cfg->display_mode = value == "ultrawide" ? 1 : value == "stretch" ? 2 : 0;
        else if (key == "present_filter") cfg->present_linear = value != "nearest";
        else if (key == "aniso") cfg->aniso_override = (v >= 1 && v <= 16) ? v : 0;
        else if (key == "tex_bias") {
            const float b = float(atof(value.c_str()));
            cfg->tex_lod_bias = (b >= -1.0f && b <= 3.0f) ? b : 0.0f;
        }
        else if (key == "driver") g_driver = (value == "system") ? "" : value;
        else if (key == "game_dir") g_game_dir_override = (value == "default") ? "" : value;
        else if (key == "gamma") {
            const float g = float(atof(value.c_str()));
            cfg->gamma = g >= 0.5f && g <= 3.0f ? g : 1.0f;
        } else if (key == "exposure") {
            const float e = float(atof(value.c_str()));
            cfg->exposure = e >= 0.25f && e <= 4.0f ? e : dsr::RuntimeConfig{}.exposure;
        }
    }
    fclose(f);
    LOGI(kTag, "settings (%s): %s, fps %d, async pipelines %s, gamma %.2f, exposure %.2f, present mode %s, "
         "face buttons by %s, driver %s, display mode %d, aniso %d, texture bias %.2f", path.c_str(), cfg->docked ? "1080p (docked)" : "720p (handheld)",
         cfg->target_fps, cfg->async_pipelines ? "on" : "off", cfg->gamma, cfg->exposure, cfg->present_mode.c_str(),
         g_face_by_position ? "position" : "label", g_driver.empty() ? "system" : g_driver.c_str(),
         cfg->display_mode, cfg->aniso_override, cfg->tex_lod_bias);
    if (cfg->profile) dsr::profiler::Enable();
}

// The app's folder for everything the player handles: game/, save/, cache/, settings.txt (logs, frame captures
// and shader dumps go to logs/ inside it, through MediaStore).
constexpr const char* kSharedDir = "/storage/emulated/0/Download/DSRNative";

// GameActivity.storageAccess(): 0 = still waiting for the player's answer, 1 = granted, 2 = refused.
int StorageAccess(android_app* app) {
    JavaVM* vm = app->activity->vm;
    JNIEnv* env = nullptr;
    bool attached_here = false;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || !env) {
        if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK || !env) return 2;
        attached_here = true;
    }
    int r = 2;
    jclass cls = env->GetObjectClass(app->activity->clazz);
    jmethodID m = cls ? env->GetStaticMethodID(cls, "storageAccess", "()I") : nullptr;
    if (m && !env->ExceptionCheck()) r = env->CallStaticIntMethod(cls, m);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        r = 2;
    }
    if (attached_here) vm->DetachCurrentThread();
    return r;
}

bool CopyFile(const std::string& from, const std::string& to) {
    FILE* in = fopen(from.c_str(), "rb");
    if (!in) return false;
    FILE* out = fopen(to.c_str(), "wb");
    if (!out) {
        fclose(in);
        return false;
    }
    std::vector<char> buf(1 << 16);
    size_t n;
    bool ok = true;
    while ((n = fread(buf.data(), 1, buf.size(), in)) > 0)
        if (fwrite(buf.data(), 1, n, out) != n) ok = false;
    fclose(in);
    if (fclose(out) != 0) ok = false;
    return ok;
}

// Copies a folder tree; files already present at the destination are kept. Returns the number of files copied.
int CopyTree(const std::string& from, const std::string& to) {
    DIR* d = opendir(from.c_str());
    if (!d) return 0;
    mkdir(to.c_str(), 0775);
    int copied = 0;
    while (dirent* e = readdir(d)) {
        if (!strcmp(e->d_name, ".") || !strcmp(e->d_name, "..")) continue;
        const std::string a = from + "/" + e->d_name, b = to + "/" + e->d_name;
        struct stat st;
        if (stat(a.c_str(), &st) != 0) continue;
        if (S_ISDIR(st.st_mode))
            copied += CopyTree(a, b);
        else if (!FileExists(b) && CopyFile(a, b))
            copied++;
    }
    closedir(d);
    return copied;
}

// Brings saves, settings and caches over from the folder used before (Android/data/<package>/files). The game
// files are not copied (several GB): if they are only there, they are used from there until moved.
void MigrateFromAppFolder(const std::string& old_dir, const std::string& base) {
    if (old_dir.empty() || old_dir == base || !FileExists(old_dir)) return;
    if (!FileExists(base + "/settings.txt") && FileExists(old_dir + "/settings.txt") &&
        CopyFile(old_dir + "/settings.txt", base + "/settings.txt"))
        LOGI(kTag, "moved over: settings.txt from %s", old_dir.c_str());
    if (int n = CopyTree(old_dir + "/save", base + "/save"))
        LOGI(kTag, "moved over: %d save file(s) from %s/save (the originals are kept)", n, old_dir.c_str());
    if (int n = CopyTree(old_dir + "/cache", base + "/cache"))
        LOGI(kTag, "moved over: %d cache file(s) from %s/cache", n, old_dir.c_str());
}

bool CanWriteIn(const std::string& dir) {
    const std::string probe = dir + "/.write_test";
    FILE* f = fopen(probe.c_str(), "w");
    if (!f) return false;
    fclose(f);
    unlink(probe.c_str());
    return true;
}

void StartGame(android_app* app) {
    if (g_game_started) return;
    // Wait for the answer to the storage access request (the settings screen is up on a first launch).
    const int access = StorageAccess(app);
    if (access == 0) {
        static bool logged = false;
        if (!logged) LOGI(kTag, "waiting for storage access (\"All files access\" for Download/DSRNative)");
        logged = true;
        return;
    }
    if (g_game_started.exchange(true)) return;
    const std::string old_dir = app->activity->externalDataPath ? app->activity->externalDataPath : "";
    std::string base = kSharedDir;
    if (access == 1) MakeDirs(base);
    if (access != 1 || !CanWriteIn(base)) {
        LOGW(kTag, "no access to %s (%s): using the app's private folder %s instead", kSharedDir,
             access == 1 ? strerror(errno) : "storage access refused", old_dir.c_str());
        base = old_dir.empty() ? "/sdcard" : old_dir;
    } else {
        LOGI(kTag, "app folder: %s", base.c_str());
        MigrateFromAppFolder(old_dir, base);
    }
    dsr::RuntimeConfig cfg;
    cfg.game_dir = base + "/game";
    cfg.save_dir = base + "/save";
    cfg.cache_dir = base + "/cache";
    // On a first launch the app's own folder may not exist yet (Android creates it lazily), and then nothing
    // below could be written. Create it and everything the user is expected to find in it.
    MakeDirs(base);
    mkdir(cfg.game_dir.c_str(), 0775);
    mkdir(cfg.save_dir.c_str(), 0775);
    mkdir(cfg.cache_dir.c_str(), 0775);
    LoadSettings(base + "/settings.txt", &cfg);
    dsr::memscan::SetOutputDir(base + "/offsets");
    if (!g_game_dir_override.empty()) {
        LOGI(kTag, "game folder chosen in the launcher: %s", g_game_dir_override.c_str());
        cfg.game_dir = g_game_dir_override;
    }
    if (g_game_dir_override.empty() && !FileExists(cfg.game_dir + "/exefs/main") && base != old_dir &&
        FileExists(old_dir + "/game/exefs/main")) {
        LOGW(kTag, "game files are still in %s/game: using them from there; move them to %s/game", old_dir.c_str(),
             base.c_str());
        cfg.game_dir = old_dir + "/game";
    }
    LOGI(kTag, "game dir: %s", cfg.game_dir.c_str());
    if (!FileExists(cfg.game_dir + "/exefs/main")) {
        const std::string note = cfg.game_dir + "/PUT_GAME_FILES_HERE.txt";
        if (!FileExists(note))
            if (FILE* w = fopen(note.c_str(), "w")) {
                fputs("Copy the contents of the extracted Dark Souls Remastered (Switch) folder here: the folder\n"
                      "that contains exefs/, dvdbnd0.bdt, dvdbnd0.bhd5 and so on, so that this folder holds\n"
                      "exefs/main directly. Then start the app again.\n"
                      "Settings are in settings.txt next to this folder.\n",
                      w);
                fclose(w);
            }
        LOGE(kTag, "game files not found: expected %s/exefs/main", cfg.game_dir.c_str());
        LOGE(kTag, "copy the extracted game folder (the one containing exefs/ and dvdbnd0.bdt) there, e.g.:");
        LOGE(kTag, "  adb push DarkSoulsR/. %s/", cfg.game_dir.c_str());
        return;
    }
    const std::string files_dir = app->activity->internalDataPath ? app->activity->internalDataPath : "";
    const std::string driver = g_driver;
    std::thread([cfg, files_dir, driver] {
        dsr::vk::LoaderOptions vo;
        vo.driver = driver;
        vo.drivers_dir = files_dir + "/drivers";
        vo.tmp_dir = files_dir + "/vk_tmp";
        dsr::vk::InitVulkan(vo);
        std::string err;
        if (!dsr::LoadGame(cfg, &err)) {
            LOGE(kTag, "LoadGame failed: %s", err.c_str());
            return;
        }
        dsr::LogImportReport(false);
        int rc = dsr::RunGame();
        LOGI(kTag, "game exited with %d", rc);
    }).detach();
}

// Offset finder (pause menu): commands come from Java static fields, the work runs on its own thread, the answer
// is copied back into Java fields by the poll thread.
struct ScanFields {
    jfieldID seq = nullptr, cmd = nullptr, type = nullptr, mode = nullptr, value = nullptr;
    jfieldID count = nullptr, busy = nullptr, msg = nullptr;
};
std::atomic<bool> g_scan_busy{false}, g_scan_dirty{false};
std::mutex g_scan_mutex;
std::string g_scan_msg;
std::atomic<uint64_t> g_scan_count{0};

void StartScan(int cmd, int type, int mode, double value) {
    if (g_scan_busy.exchange(true)) return;  // one at a time
    std::thread([=] {
        using namespace dsr::memscan;
        std::string r;
        Scanner& s = Instance();
        switch (cmd) {
            case 1: r = s.First(type == 1 ? Type::kFloat : Type::kInt, value); break;
            case 2: r = s.Next(Mode(std::clamp(mode, 0, 4)), value); break;
            case 3: r = s.Report(); break;
            case 4: r = s.DumpStatics(); break;
            case 5: s.Reset(); r = "scan cleared"; break;
            // VOLVISION_DSR_P2_8_HP_FREEZE_CMD_V1
            case 6: r = s.SetFreeze(mode >= 0, mode == 1, value); break;
            // VOLVISION_DSR_P2_4_HP_FREEZE_CMD_V1
            case 6: r = s.SetFreeze(mode >= 0, mode == 1, value); break;
            default: r = "?"; break;
        }
        {
            std::lock_guard<std::mutex> lk(g_scan_mutex);
            g_scan_msg = r;
        }
        g_scan_count = s.Count();
        g_scan_dirty = true;
        g_scan_busy = false;
    }).detach();
}

// Reads the state of the Java touch overlay (static fields of GameActivity) ~250 times a second.
void TouchPollThread(android_app* app, jclass cls, jfieldID f_on, jfieldID f_buttons, jfieldID f_axes[4],
                     jfieldID f_paused, jfieldID f_frames, jfieldID f_pad, jfieldID f_display, const ScanFields* sf) {
    JavaVM* vm = app->activity->vm;
    JNIEnv* env = nullptr;
    if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK || !env) return;
    bool was_on = false;
    int tick = 0;
    uint64_t last_pad = ~0ull;
    jint last_seq = sf && sf->seq ? env->GetStaticIntField(cls, sf->seq) : 0;
    while (!app->destroyRequested) {
        // Pause flag (Java -> native) and counters (native -> Java), about 4 times a second for the counters.
        if (f_paused) dsr::SetPaused(env->GetStaticBooleanField(cls, f_paused) == JNI_TRUE);
        if (sf && sf->seq && (tick & 7) == 0) {
            const jint seq = env->GetStaticIntField(cls, sf->seq);
            if (seq != last_seq) {
                last_seq = seq;
                StartScan(env->GetStaticIntField(cls, sf->cmd), env->GetStaticIntField(cls, sf->type),
                          env->GetStaticIntField(cls, sf->mode), env->GetStaticDoubleField(cls, sf->value));
                if (sf->busy) env->SetStaticBooleanField(cls, sf->busy, JNI_TRUE);
            }
            if (g_scan_dirty.exchange(false)) {
                std::string m;
                {
                    std::lock_guard<std::mutex> lk(g_scan_mutex);
                    m = g_scan_msg;
                }
                if (sf->msg) {
                    jstring js = env->NewStringUTF(m.c_str());
                    env->SetStaticObjectField(cls, sf->msg, js);
                    env->DeleteLocalRef(js);
                }
                if (sf->count) env->SetStaticLongField(cls, sf->count, jlong(g_scan_count.load()));
                if (sf->busy) env->SetStaticBooleanField(cls, sf->busy, JNI_FALSE);
                if (env->ExceptionCheck()) env->ExceptionClear();
            }
        }
        if (f_display) {  // display mode switched from the pause menu: the presenter reads it every frame
            const int mode = env->GetStaticIntField(cls, f_display);
            if (mode >= 0 && mode <= 2) dsr::GetRuntime().config.display_mode = mode;
        }
        if ((++tick & 15) == 0) {
            // The count goes out together with the time it was taken: the FPS counter divides by that time, so the
            // irregular polling here can no longer show false drops (a 30 fps game reading 16 for a moment).
            if (f_frames) {
                const auto now = std::chrono::steady_clock::now().time_since_epoch();
                env->SetStaticLongField(cls, f_frames, jlong(dsr::FramesCounted()));
                if (g_f_frames_ns) env->SetStaticLongField(cls, g_f_frames_ns, jlong(std::chrono::duration_cast<std::chrono::nanoseconds>(now).count()));
            }
            if (g_f_fps) {  // frame rate lock changed in the pause menu: takes effect at once
                const int fps = env->GetStaticIntField(cls, g_f_fps);
                if (fps >= 30 && fps <= 60 && fps != dsr::GetRuntime().config.target_fps) dsr::GetRuntime().config.target_fps = fps;
            }
        }
        if (f_pad) {
            const uint64_t pad = g_pad_activity.load(std::memory_order_relaxed);
            if (pad != last_pad) {
                last_pad = pad;
                env->SetStaticLongField(cls, f_pad, jlong(pad));
            }
        }
        const bool on = env->GetStaticBooleanField(cls, f_on) == JNI_TRUE;
        if (on) {
            const uint64_t b = uint64_t(env->GetStaticLongField(cls, f_buttons));
            int32_t a[4];
            for (int i = 0; i < 4; i++) a[i] = env->GetStaticIntField(cls, f_axes[i]);
            bool changed = b != g_touch_buttons.load() || !was_on;
            for (int i = 0; i < 4; i++) changed |= a[i] != g_touch_axes[i].load();
            if (changed) {
                g_touch_buttons = b;
                for (int i = 0; i < 4; i++) g_touch_axes[i] = a[i];
                PublishPad();
            }
        } else if (was_on) {
            g_touch_buttons = 0;
            for (auto& x : g_touch_axes) x = 0;
            PublishPad();
        }
        /* VOLVISION_DSR_P2_4_HP_FREEZE_TICK_V1 */
        dsr::memscan::Instance().TickFreeze();
        /* VOLVISION_DSR_P2_8_HP_FREEZE_TICK_V1 */
        dsr::memscan::Instance().TickFreeze();
        was_on = on;
        usleep(4000);
    }
    vm->DetachCurrentThread();
}

void StartTouchPolling(android_app* app) {
    JavaVM* vm = app->activity->vm;
    JNIEnv* env = nullptr;
    bool attached_here = false;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || !env) {
        if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK || !env) return;
        attached_here = true;
    }
    jclass local = env->GetObjectClass(app->activity->clazz);
    jclass cls = local ? static_cast<jclass>(env->NewGlobalRef(local)) : nullptr;
    static jfieldID axes[4];
    jfieldID on = nullptr, buttons = nullptr, paused = nullptr, frames = nullptr, pad = nullptr, display = nullptr;
    static ScanFields scan;
    if (cls) {
        on = env->GetStaticFieldID(cls, "sTouchOn", "Z");
        buttons = env->GetStaticFieldID(cls, "sTouchButtons", "J");
        axes[0] = env->GetStaticFieldID(cls, "sTouchLX", "I");
        axes[1] = env->GetStaticFieldID(cls, "sTouchLY", "I");
        axes[2] = env->GetStaticFieldID(cls, "sTouchRX", "I");
        axes[3] = env->GetStaticFieldID(cls, "sTouchRY", "I");
    }
    const bool failed = !cls || env->ExceptionCheck();
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (!failed) {  // optional fields: the game still runs without them (no pause / counter / auto-hide)
        paused = env->GetStaticFieldID(cls, "sPaused", "Z");
        if (env->ExceptionCheck()) { env->ExceptionClear(); paused = nullptr; }
        frames = env->GetStaticFieldID(cls, "sFrames", "J");
        if (env->ExceptionCheck()) { env->ExceptionClear(); frames = nullptr; }
        g_f_frames_ns = env->GetStaticFieldID(cls, "sFramesNs", "J");
        if (env->ExceptionCheck()) { env->ExceptionClear(); g_f_frames_ns = nullptr; }
        g_f_fps = env->GetStaticFieldID(cls, "sFps", "I");
        if (env->ExceptionCheck()) { env->ExceptionClear(); g_f_fps = nullptr; }
        pad = env->GetStaticFieldID(cls, "sPadActivity", "J");
        if (env->ExceptionCheck()) { env->ExceptionClear(); pad = nullptr; }
        display = env->GetStaticFieldID(cls, "sDisplayMode", "I");
        if (env->ExceptionCheck()) { env->ExceptionClear(); display = nullptr; }
        auto field = [&](const char* name, const char* sig) {
            jfieldID id = env->GetStaticFieldID(cls, name, sig);
            if (env->ExceptionCheck()) { env->ExceptionClear(); id = nullptr; }
            return id;
        };
        scan.seq = field("sScanSeq", "I");
        scan.cmd = field("sScanCmd", "I");
        scan.type = field("sScanType", "I");
        scan.mode = field("sScanMode", "I");
        scan.value = field("sScanValue", "D");
        scan.count = field("sScanCount", "J");
        scan.busy = field("sScanBusy", "Z");
        scan.msg = field("sScanMsg", "Ljava/lang/String;");
        if (!scan.cmd || !scan.type || !scan.mode || !scan.value) scan.seq = nullptr;  // incomplete: finder off
    }
    if (attached_here) vm->DetachCurrentThread();
    if (failed) {
        LOGW(kTag, "touch controls: fields not found");
        return;
    }
    std::thread(TouchPollThread, app, cls, on, buttons, axes, paused, frames, pad, display, &scan).detach();
}

int32_t AxisToStick(float v) {
    if (std::fabs(v) < 0.08f) return 0;  // dead zone
    return int32_t(std::lround(std::fmax(-1.0f, std::fmin(1.0f, v)) * 32767.0f));
}

uint64_t KeyToButton(int32_t key) {
    using namespace dsr::input;
    switch (key) {
        // By label (default): the button Android reports as A is the Switch's A, and so on.
        // `face_buttons = position` maps by position instead (Xbox-style pads, whose A sits where the Switch's
        // B is; this was the only behaviour before).
        case AKEYCODE_BUTTON_A: return g_face_by_position ? kB : kA;
        case AKEYCODE_BUTTON_B: return g_face_by_position ? kA : kB;
        case AKEYCODE_BUTTON_X: return g_face_by_position ? kY : kX;
        case AKEYCODE_BUTTON_Y: return g_face_by_position ? kX : kY;
        case AKEYCODE_BUTTON_L1: return kL;
        case AKEYCODE_BUTTON_R1: return kR;
        case AKEYCODE_BUTTON_L2: return kZL;
        case AKEYCODE_BUTTON_R2: return kZR;
        case AKEYCODE_BUTTON_THUMBL: return kStickL;
        case AKEYCODE_BUTTON_THUMBR: return kStickR;
        case AKEYCODE_BUTTON_START: return kPlus;
        case AKEYCODE_BUTTON_SELECT: return kMinus;
        case AKEYCODE_DPAD_UP: return kUp;
        case AKEYCODE_DPAD_DOWN: return kDown;
        case AKEYCODE_DPAD_LEFT: return kLeft;
        case AKEYCODE_DPAD_RIGHT: return kRight;
        default: return 0;
    }
}

int32_t OnInput(android_app*, AInputEvent* ev) {
    using namespace dsr::input;
    const int32_t type = AInputEvent_getType(ev);
    if (type == AINPUT_EVENT_TYPE_KEY) {
        static int logged = 0;
        const int32_t code = AKeyEvent_getKeyCode(ev);
        uint64_t b = KeyToButton(code);
        if (logged < 40 && AKeyEvent_getAction(ev) == AKEY_EVENT_ACTION_DOWN) {
            logged++;
            LOGI(kTag, "input: key %d down (source 0x%x) -> %s", code, AInputEvent_getSource(ev),
                 b ? "mapped" : "not mapped");
        }
        if (!b) return 0;
        g_pad_activity.fetch_add(1, std::memory_order_relaxed);
        const uint64_t before = g_pad.buttons;
        if (AKeyEvent_getAction(ev) == AKEY_EVENT_ACTION_DOWN)
            g_pad.buttons |= b;
        else if (AKeyEvent_getAction(ev) == AKEY_EVENT_ACTION_UP)
            g_pad.buttons &= ~b;
        // Diagnostics: pressing both sticks in (L3 + R3) saves a frame capture (dsr_frame_*.bin) of the next frame.
        {
            using namespace dsr::input;
            const uint64_t both = kStickL | kStickR;
            if ((g_pad.buttons & both) == both && (before & both) != both) {
                LOGI(kTag, "L3 + R3: frame capture requested");
                dsr::hle::nvn::GetBackend().RequestCapture(0);
            }
        }
        PublishPad();
        return 1;
    }
    if (type == AINPUT_EVENT_TYPE_MOTION && (AInputEvent_getSource(ev) & AINPUT_SOURCE_JOYSTICK) == AINPUT_SOURCE_JOYSTICK) {
        {   // a stick resting near its centre sends events too: only real movement or a held trigger / hat counts
            const float ax = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_X, 0), ay = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_Y, 0);
            const float az = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_Z, 0), arz = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_RZ, 0);
            const float hx0 = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_HAT_X, 0), hy0 = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_HAT_Y, 0);
            if (std::fabs(ax) > 0.25f || std::fabs(ay) > 0.25f || std::fabs(az) > 0.25f || std::fabs(arz) > 0.25f ||
                std::fabs(hx0) > 0.5f || std::fabs(hy0) > 0.5f ||
                AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_LTRIGGER, 0) > 0.5f ||
                AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_RTRIGGER, 0) > 0.5f)
                g_pad_activity.fetch_add(1, std::memory_order_relaxed);
        }
        g_pad.lx = AxisToStick(AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_X, 0));
        g_pad.ly = -AxisToStick(AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_Y, 0));
        g_pad.rx = AxisToStick(AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_Z, 0));
        g_pad.ry = -AxisToStick(AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_RZ, 0));
        // Analog triggers and hat-switch d-pads.
        auto set = [](uint64_t bit, bool on) { g_pad.buttons = on ? (g_pad.buttons | bit) : (g_pad.buttons & ~bit); };
        set(kZL, AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_LTRIGGER, 0) > 0.5f ||
                     AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_BRAKE, 0) > 0.5f);
        set(kZR, AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_RTRIGGER, 0) > 0.5f ||
                     AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_GAS, 0) > 0.5f);
        float hx = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_HAT_X, 0);
        float hy = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_HAT_Y, 0);
        set(kLeft, hx < -0.5f);
        set(kRight, hx > 0.5f);
        set(kUp, hy < -0.5f);
        set(kDown, hy > 0.5f);
        PublishPad();
        return 1;
    }
    return 0;
}

const char* CmdName(int32_t cmd) {
    switch (cmd) {
        case APP_CMD_INPUT_CHANGED: return "INPUT_CHANGED";
        case APP_CMD_INIT_WINDOW: return "INIT_WINDOW";
        case APP_CMD_TERM_WINDOW: return "TERM_WINDOW";
        case APP_CMD_WINDOW_RESIZED: return "WINDOW_RESIZED";
        case APP_CMD_WINDOW_REDRAW_NEEDED: return "WINDOW_REDRAW_NEEDED";
        case APP_CMD_CONTENT_RECT_CHANGED: return "CONTENT_RECT_CHANGED";
        case APP_CMD_GAINED_FOCUS: return "GAINED_FOCUS";
        case APP_CMD_LOST_FOCUS: return "LOST_FOCUS";
        case APP_CMD_CONFIG_CHANGED: return "CONFIG_CHANGED";
        case APP_CMD_LOW_MEMORY: return "LOW_MEMORY";
        case APP_CMD_START: return "START";
        case APP_CMD_RESUME: return "RESUME";
        case APP_CMD_SAVE_STATE: return "SAVE_STATE";
        case APP_CMD_PAUSE: return "PAUSE";
        case APP_CMD_STOP: return "STOP";
        case APP_CMD_DESTROY: return "DESTROY";
        default: return "?";
    }
}

void OnCmd(android_app* app, int32_t cmd) {
    LOGI(kTag, "lifecycle: %s", CmdName(cmd));
    switch (cmd) {
        case APP_CMD_INIT_WINDOW:
            LOGI(kTag, "window ready %p", app->window);
            dsr::video::SetNativeWindow(app->window);
            StartGame(app);
            break;
        case APP_CMD_RESUME:
        case APP_CMD_GAINED_FOCUS:
            if (app->window) StartGame(app);  // back from the storage access screen
            break;
        case APP_CMD_TERM_WINDOW:
            LOGI(kTag, "window lost");
            dsr::video::SetNativeWindow(nullptr);
            /* VOLVISION_DSR_P1_TERM_WINDOW_RELEASE_V1: Enqueue ReleaseSurface so paused render thread drops swapchain immediately */
            dsr::hle::nvn::GpuEnqueue([] { dsr::hle::nvn::GetBackend().ReleaseSurface(); });
            // Android destroys the window when this handler returns: give the render thread time to drop its swapchain.
            if (!dsr::video::WaitSurfaceReleased(1500)) LOGW(kTag, "render thread did not release the surface in time");
            break;
        default:
            break;
    }
}
}  // namespace

void android_main(android_app* app) {
    dsr::SetLogLevel(dsr::LogLevel::Debug);
    SetupLogFile(app);
    dsr::InstallCrashHandler();
    LOGI(kTag, "Dark Souls Remastered native runtime starting");
    LogDeviceInfo();
    app->onAppCmd = OnCmd;
    app->onInputEvent = OnInput;
    StartTouchPolling(app);
    while (!app->destroyRequested) {
        int events;
        android_poll_source* source;
        while (ALooper_pollOnce(-1, nullptr, &events, reinterpret_cast<void**>(&source)) >= 0) {
            if (source) source->process(app, source);
            if (app->destroyRequested) break;
        }
    }
    LOGI(kTag, "activity destroyed (android_main returning)");
}

// Called by com.dsr.volyre.vision.TextInput when the player confirms or cancels the dialog.
extern "C" JNIEXPORT void JNICALL Java_com_dsr_volyre_vision_TextInput_onResult(JNIEnv* env, jclass, jstring text,
                                                                            jboolean ok) {
    std::u16string s;
    if (text) {
        const jchar* chars = env->GetStringChars(text, nullptr);
        s.assign(reinterpret_cast<const char16_t*>(chars), size_t(env->GetStringLength(text)));
        env->ReleaseStringChars(text, chars);
    }
    LOGI("swkbd", "text input %s (%zu characters)", ok ? "confirmed" : "cancelled", s.size());
    dsr::platform::DeliverText(ok, s);
}

/* VOLVISION_DSR_P1_STUDIO_AUDIO_JNI_V1: Internal game audio tap JNI for Volvision Studio screen recorder */
extern "C" int dsr_audio_tap_start(int gain_pct);
extern "C" void dsr_audio_tap_stop(void);
extern "C" int dsr_audio_tap_read(int16_t* dst, int max_samples);

extern "C" JNIEXPORT jboolean JNICALL Java_com_dsr_volyre_vision_GameActivity_nativeStartAudioTap(
    JNIEnv*, jclass, jint gainPct) {
    return dsr_audio_tap_start(int(gainPct)) ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL Java_com_dsr_volyre_vision_GameActivity_nativeStopAudioTap(JNIEnv*, jclass) {
    dsr_audio_tap_stop();
}
extern "C" JNIEXPORT jint JNICALL Java_com_dsr_volyre_vision_GameActivity_nativeDrainAudioTap(
    JNIEnv* env, jclass, jshortArray dst, jint maxShorts) {
    if (!dst || maxShorts <= 0) return 0;
    const jsize arrLen = env->GetArrayLength(dst);
    const int cap = std::min<int>(int(maxShorts), int(arrLen));
    if (cap <= 0) return 0;
    jshort* ptr = env->GetShortArrayElements(dst, nullptr);
    if (!ptr) return 0;
    const int n = dsr_audio_tap_read(reinterpret_cast<int16_t*>(ptr), cap);
    env->ReleaseShortArrayElements(dst, ptr, 0);
    return jint(n);
}
