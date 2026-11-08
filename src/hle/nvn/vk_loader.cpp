#if defined(__ANDROID__)
#include "hle/nvn/vk_loader.h"

#include <dlfcn.h>
#include <sys/stat.h>

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>

#include "common/log.h"

#if defined(DSR_HAVE_ADRENOTOOLS)
#include <adrenotools/driver.h>
#endif

extern "C" void* dsr_vk_ptrs[];  // vk_shim_arm64.S

namespace dsr::vk {
namespace {
constexpr const char* kTag = "vkload";

const char* const kNames[] = {
#include "hle/nvn/vk_names.inc"
};
constexpr int kCount = int(sizeof(kNames) / sizeof(kNames[0]));

int32_t MissingFunction() { return -7; }  // VK_ERROR_EXTENSION_NOT_PRESENT

// "libraryName" from the driver's meta.json (the format used by Turnip driver packages).
std::string ReadLibraryName(const std::string& meta_path) {
    FILE* f = fopen(meta_path.c_str(), "rb");
    if (!f) return "";
    char buf[4096];
    size_t n = fread(buf, 1, sizeof(buf) - 1, f);
    fclose(f);
    buf[n] = 0;
    const char* p = strstr(buf, "\"libraryName\"");
    if (!p) return "";
    p = strchr(p + 13, ':');
    if (!p) return "";
    p = strchr(p, '"');
    if (!p) return "";
    const char* e = strchr(p + 1, '"');
    return e ? std::string(p + 1, e) : "";
}

void MakeDirs(const std::string& path) {
    for (size_t i = 1; i <= path.size(); i++)
        if (i == path.size() || path[i] == '/') mkdir(path.substr(0, i).c_str(), 0771);
}

// Directory this library (libdsr.so) was extracted to: adrenotools needs its hook libraries from there.
std::string OwnLibDir() {
    Dl_info info;
    if (!dladdr(reinterpret_cast<void*>(&OwnLibDir), &info) || !info.dli_fname) return "";
    std::string p = info.dli_fname;
    if (p.find("!/") != std::string::npos) return "";  // still inside the APK: not extracted
    size_t s = p.rfind('/');
    return s == std::string::npos ? "" : p.substr(0, s);
}
}  // namespace

bool InitVulkan(const LoaderOptions& opt) {
    void* handle = nullptr;
    const bool want_custom = !opt.driver.empty() && opt.driver != "system";
    if (want_custom) {
#if defined(DSR_HAVE_ADRENOTOOLS)
        const std::string dir = opt.drivers_dir + "/" + opt.driver + "/";
        const std::string lib = ReadLibraryName(dir + "meta.json");
        const std::string hooks = OwnLibDir();
        if (lib.empty()) {
            LOGW(kTag, "custom driver '%s': no libraryName in %smeta.json, using the system driver",
                 opt.driver.c_str(), dir.c_str());
        } else if (hooks.empty()) {
            LOGW(kTag, "custom driver '%s': native libraries are not extracted, using the system driver",
                 opt.driver.c_str());
        } else {
            MakeDirs(opt.tmp_dir);
            void* mapping = nullptr;
            const std::string hooks_dir = hooks + "/";
            handle = adrenotools_open_libvulkan(RTLD_NOW | RTLD_LOCAL, ADRENOTOOLS_DRIVER_CUSTOM,
                                                opt.tmp_dir.c_str(), hooks_dir.c_str(), dir.c_str(), lib.c_str(),
                                                nullptr, &mapping);
            if (handle)
                LOGI(kTag, "custom Vulkan driver loaded: %s (%s)", opt.driver.c_str(), lib.c_str());
            else
                LOGW(kTag, "custom driver '%s' could not be loaded (needs an Adreno GPU): using the system driver",
                     opt.driver.c_str());
        }
#else
        LOGW(kTag, "this build has no custom driver support: using the system driver");
#endif
    }
    if (!handle) {
        handle = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
        if (!handle) {
            LOGE(kTag, "cannot open libvulkan.so: %s", dlerror());
            for (int i = 0; i < kCount; i++) dsr_vk_ptrs[i] = reinterpret_cast<void*>(&MissingFunction);
            return false;
        }
        LOGI(kTag, "using the system Vulkan driver");
    }
    int missing = 0;
    for (int i = 0; i < kCount; i++) {
        void* fn = dlsym(handle, kNames[i]);
        if (!fn) {
            LOGW(kTag, "%s not found in the Vulkan library", kNames[i]);
            fn = reinterpret_cast<void*>(&MissingFunction);
            missing++;
        }
        dsr_vk_ptrs[i] = fn;
    }
    LOGI(kTag, "%d Vulkan functions bound (%d missing)", kCount, missing);
    return true;
}

}  // namespace dsr::vk
#endif  // __ANDROID__
