#pragma once

namespace dsr::video {
// Platform layer: the surface the game renders into (ANativeWindow* on Android). May change when the
// app is paused/resumed; the NVN backend re-reads it when (re)creating the swapchain.
void SetNativeWindow(void* window);
void* GetNativeWindow();
// The Vulkan backend marks that it holds a surface / swapchain of the current window. When the window is taken away
// (SetNativeWindow(nullptr)) the platform layer waits (a short time) until the backend has released them: Android
// destroys the window as soon as that callback returns, and drivers (Adreno) crash when a swapchain outlives it.
void SetSurfaceInUse(bool in_use);
bool WaitSurfaceReleased(int timeout_ms);
}  // namespace dsr::video
