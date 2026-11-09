#pragma once
#include <cstddef>
#include <cstdint>

namespace dsr::hle::os {
// True if p points into the guest heap set up through nn::os::SetMemoryHeapSize. Memory there is
// owned by the game's allocator (main exports malloc/free), everything else by the host.
bool GuestHeapContains(const void* p);
// Base and size of the committed guest heap (false before the game sets it up).
bool GuestHeapRange(uintptr_t* base, size_t* size);
}  // namespace dsr::hle::os
