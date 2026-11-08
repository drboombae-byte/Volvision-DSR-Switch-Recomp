#pragma once
// Vulkan entry points. The backend calls vk* functions through trampolines (vk_shim_arm64.S); this fills
// them in from either the system Vulkan loader or a custom driver (Adreno/Turnip) loaded with libadrenotools.
#include <string>

namespace dsr::vk {

struct LoaderOptions {
    std::string driver;       // folder name below drivers_dir; empty or "system" = the phone's own driver
    std::string drivers_dir;  // <app files>/drivers (private to the app: Android only loads code from there)
    std::string tmp_dir;      // private scratch folder adrenotools copies the driver into
};

// Must run before the first Vulkan call. Falls back to the system driver if the custom one fails.
// Returns false only if no Vulkan library could be opened at all.
bool InitVulkan(const LoaderOptions& opt);

}  // namespace dsr::vk
