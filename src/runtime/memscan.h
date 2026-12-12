#pragma once
// Offset finder: a small memory scanner for the guest's memory, used to find where the game keeps values such as
// the player's HP, and to write a report with the addresses as "main+0x..." image offsets plus the static
// pointer chains that lead to them. The report is what a modder needs to build a cheat that survives restarts.
//
// Workflow (see the OFFSET FINDER screen of the pause menu): FIRST scan for a value the game shows (for example
// the HP on the status screen), change the value in the game, NEXT scan for the new value, repeat until only a few
// addresses are left, then WRITE REPORT. Nothing here writes to the game's memory.
#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace dsr::memscan {

struct Region {
    uintptr_t lo = 0, hi = 0;  // [lo, hi)
};

struct Env {
    uintptr_t main_base = 0;       // image base of the game's main module: "main+0x..." is relative to it
    size_t main_size = 0;
    std::vector<Region> statics;   // writable parts of main (.data / .bss): pointer chains start here
    std::vector<Region> heap;      // the guest heap: game objects live here
    std::string out_dir;           // where reports and dumps are written
    std::string build_id;
};

enum class Type { kInt, kFloat };
enum class Mode { kExact, kChanged, kUnchanged, kIncreased, kDecreased };

class Scanner {
public:
    explicit Scanner(Env env);

    // Each returns a one-line status for the UI.
    std::string First(Type type, double value);
    std::string Next(Mode mode, double value);
    std::string Report();      // writes scan_<time>.txt (candidates, neighbourhoods, pointer chains)
    std::string DumpStatics(); // writes main_data_<time>.bin/.txt: the writable image of main
    void Reset();
    // VOLVISION_DSR_P2_8_HP_FREEZE_V1
    std::string SetFreeze(bool enabled, bool max_mode, double custom_value);
    void TickFreeze();
    bool IsFrozen() const { return freeze_on_; }
    // VOLVISION_DSR_P2_4_HP_FREEZE_V1
    std::string SetFreeze(bool enabled, bool max_mode, double custom_value);
    void TickFreeze();
    bool IsFrozen() const { return freeze_on_; }
    size_t Count() const { return cands_.size(); }

private:
    struct Cand {
        uintptr_t addr;
        uint32_t prev;
    };
    bool Match(uint32_t raw, uint32_t prev, Mode mode, double value) const;
    std::string Label(uintptr_t a) const;
    bool InRegions(uintptr_t a, size_t len) const;
    std::string FilePath(const char* prefix, const char* ext) const;

    Env env_;
    Type type_ = Type::kInt;
    bool have_ = false, truncated_ = false;
    bool freeze_on_ = false, freeze_max_ = false;
    uint32_t freeze_raw_ = 0;
    std::vector<uintptr_t> freeze_addrs_;
    bool freeze_on_ = false, freeze_max_ = false;
    uint32_t freeze_raw_ = 0;
    std::vector<uintptr_t> freeze_addrs_;
    bool freeze_on_ = false, freeze_max_ = false;
    uint32_t freeze_raw_ = 0;
    std::vector<uintptr_t> freeze_addrs_;
    std::vector<Cand> cands_;
};

// The scanner of the running game (built from the runtime's modules and heap on first use).
void SetOutputDir(const std::string& dir);
Scanner& Instance();

}  // namespace dsr::memscan
