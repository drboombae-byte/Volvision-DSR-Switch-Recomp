#include "runtime/memscan.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <memory>
#include <mutex>

#include <sys/stat.h>

#include "common/log.h"
#include "hle/os/heap.h"
#include "runtime/runtime.h"

namespace dsr::memscan {
namespace {
constexpr const char* kTag = "memscan";
constexpr size_t kMaxCandidates = 4'000'000;
constexpr size_t kListed = 300;       // candidates listed in the report
constexpr size_t kDetailed = 24;      // candidates with a memory neighbourhood and pointer chains
constexpr uintptr_t kWindow = 0x800;  // how far before an address a pointer may point (object start .. field)
constexpr size_t kMaxChains = 400;
constexpr size_t kMaxHolders = 4000;
/* VOLVISION_DSR_P2_8_SAFE_MEMSCAN_V1 */
bool IsMappedRange(uintptr_t a, size_t len) {
    if (!a || len == 0 || a + len < a) return false;
    FILE* m = fopen("/proc/self/maps", "r");
    if (!m) return true;
    char line[512];
    bool ok = false;
    while (fgets(line, sizeof line, m)) {
        unsigned long long lo = 0, hi = 0;
        char perms[8] = {};
        if (sscanf(line, "%llx-%llx %7s", &lo, &hi, perms) != 3) continue;
        if (perms[0] != 'r') continue;
        if (a >= uintptr_t(lo) && a + len <= uintptr_t(hi)) { ok = true; break; }
    }
    fclose(m);
    return ok;
}

uint32_t Load32(uintptr_t a) {
    uint32_t v;
    memcpy(&v, reinterpret_cast<const void*>(a), 4);
    return v;
}
uint64_t Load64(uintptr_t a) {
    uint64_t v;
    memcpy(&v, reinterpret_cast<const void*>(a), 8);
    return v;
}
float AsFloat(uint32_t raw) {
    float f;
    memcpy(&f, &raw, 4);
    return f;
}
std::string Hex(uint64_t v) {
    char b[24];
    snprintf(b, sizeof b, "0x%llx", (unsigned long long)v);
    return b;
}

// Windows [lo, lo + kWindow] around candidate addresses, sorted by lo; Find() returns every window holding a value.
struct Windows {
    struct W {
        uintptr_t lo;
        size_t id;
    };
    std::vector<W> w;
    void Add(uintptr_t target, size_t id) { w.push_back({target > kWindow ? target - kWindow : 0, id}); }
    void Sort() {
        std::sort(w.begin(), w.end(), [](const W& a, const W& b) { return a.lo < b.lo; });
    }
    uintptr_t MinLo() const { return w.empty() ? 0 : w.front().lo; }
    uintptr_t MaxHi() const { return w.empty() ? 0 : w.back().lo + kWindow; }
    template <class F>
    void Find(uint64_t v, F&& f) const {
        auto it = std::upper_bound(w.begin(), w.end(), v, [](uint64_t x, const W& a) { return x < a.lo; });
        while (it != w.begin()) {
            --it;
            if (v > it->lo + kWindow) break;  // windows have equal width, sorted by lo: earlier ones end earlier
            f(*it);
        }
    }
};
}  // namespace

Scanner::Scanner(Env env) : env_(std::move(env)) {}

void Scanner::Reset() {
    cands_.clear();
    cands_.shrink_to_fit();
    have_ = truncated_ = false;
    freeze_on_ = false;
    freeze_max_ = false;
    freeze_raw_ = 0;
    freeze_addrs_.clear();
}
/* VOLVISION_DSR_P2_8_HP_FREEZE_METHODS_V1 */
// VOLVISION_DSR_P2_8_HP_FREEZE_V1: Freeze HP/value or lock to Max HP across scanned candidates
std::string Scanner::SetFreeze(bool enabled, bool max_mode, double custom_value) {
    if (!enabled) {
        freeze_on_ = false;
        freeze_max_ = false;
        freeze_addrs_.clear();
        LOGI(kTag, "hp freeze disabled");
        return "HP freeze OFF";
    }
    freeze_addrs_.clear();
    if (!cands_.empty()) {
        const size_t cap = std::min<size_t>(cands_.size(), 16);
        for (size_t i = 0; i < cap; i++) freeze_addrs_.push_back(cands_[i].addr);
    }
    if (freeze_addrs_.empty()) {
        uintptr_t hb = 0;
        size_t hs = 0;
        if (hle::os::GuestHeapRange(&hb, &hs) && hs > 0x855a934 + 8) {
            const uintptr_t cand = hb + 0x855a934;
            if (InRegions(cand, 4)) freeze_addrs_.push_back(cand);
        }
    }
    if (freeze_addrs_.empty()) {
        LOGW(kTag, "hp freeze requested with 0 candidates");
        return "Scan your HP first (1+ match needed)";
    }
    freeze_max_ = max_mode;
    if (max_mode) {
        int32_t best = 0;
        for (uintptr_t a : freeze_addrs_) {
            if (!InRegions(a, 4)) continue;
            const int32_t cur = int32_t(Load32(a));
            if (cur > best) best = cur;
            for (int off = -0x40; off <= 0x80; off += 4) {
                const uintptr_t nb = a + off;
                if (InRegions(nb, 4)) {
                    const int32_t nv = int32_t(Load32(nb));
                    if (nv > best && nv < 100000) best = nv;
                }
            }
        }
        int32_t target_val = best > 0 ? best : int32_t(std::llround(custom_value));
        if (target_val <= 0) target_val = 999;
        uint32_t raw_out = 0;
        if (type_ == Type::kFloat) {
            const float fv = float(target_val);
            memcpy(&raw_out, &fv, 4);
        } else {
            memcpy(&raw_out, &target_val, 4);
        }
        freeze_raw_ = raw_out;
    } else {
        uint32_t raw_out = 0;
        if (custom_value > 0.0) {
            if (type_ == Type::kFloat) {
                const float fv = float(custom_value);
                memcpy(&raw_out, &fv, 4);
            } else {
                const int32_t iv = int32_t(std::llround(custom_value));
                memcpy(&raw_out, &iv, 4);
            }
        } else if (InRegions(freeze_addrs_[0], 4)) {
            raw_out = Load32(freeze_addrs_[0]);
        }
        freeze_raw_ = raw_out;
    }
    freeze_on_ = true;
    TickFreeze();
    char buf[192];
    int32_t disp_i = 0;
    memcpy(&disp_i, &freeze_raw_, 4);
    snprintf(buf, sizeof buf, "HP %s (%d on %zu addr%s)",
             freeze_max_ ? "MAX LOCKED" : "FROZEN", disp_i, freeze_addrs_.size(),
             freeze_addrs_.size() == 1 ? "" : "s");
    LOGI(kTag, "hp freeze active: %s", buf);
    return buf;
}

void Scanner::TickFreeze() {
    if (!freeze_on_ || freeze_addrs_.empty()) return;
    for (uintptr_t a : freeze_addrs_) {
        if (!InRegions(a, 4)) continue;
        uint32_t write_val = freeze_raw_;
        if (freeze_max_ && type_ == Type::kInt) {
            const int32_t cur = int32_t(Load32(a));
            int32_t target = int32_t(freeze_raw_);
            if (cur > target && cur < 100000) {
                target = cur;
                freeze_raw_ = uint32_t(target);
            }
            if (cur != target) memcpy(&write_val, &target, 4);
        }
        if (Load32(a) != write_val) {
            memcpy(reinterpret_cast<void*>(a), &write_val, 4);
        }
    }
}
// VOLVISION_DSR_P2_4_HP_FREEZE_V1: Freeze HP/value or lock to Max HP across scanned candidates
std::string Scanner::SetFreeze(bool enabled, bool max_mode, double custom_value) {
    if (!enabled) {
        freeze_on_ = false;
        freeze_max_ = false;
        freeze_addrs_.clear();
        LOGI(kTag, "hp freeze disabled");
        return "HP freeze OFF";
    }
    freeze_addrs_.clear();
    if (!cands_.empty()) {
        const size_t cap = std::min<size_t>(cands_.size(), 16);
        for (size_t i = 0; i < cap; i++) freeze_addrs_.push_back(cands_[i].addr);
    }
    if (freeze_addrs_.empty()) {
        uintptr_t hb = 0;
        size_t hs = 0;
        if (hle::os::GuestHeapRange(&hb, &hs) && hs > 0x855a934 + 8) {
            const uintptr_t cand = hb + 0x855a934;
            if (InRegions(cand, 4)) freeze_addrs_.push_back(cand);
        }
    }
    if (freeze_addrs_.empty()) {
        LOGW(kTag, "hp freeze requested with 0 candidates");
        return "Scan your HP first (1+ match needed)";
    }
    freeze_max_ = max_mode;
    if (max_mode) {
        int32_t best = 0;
        for (uintptr_t a : freeze_addrs_) {
            if (!InRegions(a, 4)) continue;
            const int32_t cur = int32_t(Load32(a));
            if (cur > best) best = cur;
            for (int off = -0x40; off <= 0x80; off += 4) {
                const uintptr_t nb = a + off;
                if (InRegions(nb, 4)) {
                    const int32_t nv = int32_t(Load32(nb));
                    if (nv > best && nv < 100000) best = nv;
                }
            }
        }
        int32_t target_val = best > 0 ? best : int32_t(std::llround(custom_value));
        if (target_val <= 0) target_val = 999;
        uint32_t raw_out = 0;
        if (type_ == Type::kFloat) {
            const float fv = float(target_val);
            memcpy(&raw_out, &fv, 4);
        } else {
            memcpy(&raw_out, &target_val, 4);
        }
        freeze_raw_ = raw_out;
    } else {
        uint32_t raw_out = 0;
        if (custom_value > 0.0) {
            if (type_ == Type::kFloat) {
                const float fv = float(custom_value);
                memcpy(&raw_out, &fv, 4);
            } else {
                const int32_t iv = int32_t(std::llround(custom_value));
                memcpy(&raw_out, &iv, 4);
            }
        } else if (InRegions(freeze_addrs_[0], 4)) {
            raw_out = Load32(freeze_addrs_[0]);
        }
        freeze_raw_ = raw_out;
    }
    freeze_on_ = true;
    TickFreeze();
    char buf[192];
    int32_t disp_i = 0;
    memcpy(&disp_i, &freeze_raw_, 4);
    snprintf(buf, sizeof buf, "HP %s (%d on %zu addr%s)",
             freeze_max_ ? "MAX LOCKED" : "FROZEN", disp_i, freeze_addrs_.size(),
             freeze_addrs_.size() == 1 ? "" : "s");
    LOGI(kTag, "hp freeze active: %s", buf);
    return buf;
}

void Scanner::TickFreeze() {
    if (!freeze_on_ || freeze_addrs_.empty()) return;
    for (uintptr_t a : freeze_addrs_) {
        if (!InRegions(a, 4)) continue;
        uint32_t write_val = freeze_raw_;
        if (freeze_max_ && type_ == Type::kInt) {
            const int32_t cur = int32_t(Load32(a));
            int32_t target = int32_t(freeze_raw_);
            if (cur > target && cur < 100000) {
                target = cur;
                freeze_raw_ = uint32_t(target);
            }
            if (cur != target) memcpy(&write_val, &target, 4);
        }
        if (Load32(a) != write_val) {
            memcpy(reinterpret_cast<void*>(a), &write_val, 4);
        }
    }
}

bool Scanner::InRegions(uintptr_t a, size_t len) const {
    /* VOLVISION_DSR_P2_8_SAFE_INREGIONS_V1 */
    for (const Region& r : env_.statics) if (a >= r.lo && a + len <= r.hi) return true;
    for (const Region& r : env_.heap) {
        if (a >= r.lo && a + len <= r.hi) return IsMappedRange(a, len);
    }
    return false;
}

std::string Scanner::Label(uintptr_t a) const {
    if (a >= env_.main_base && a < env_.main_base + env_.main_size) return "main+" + Hex(a - env_.main_base);
    for (const Region& r : env_.heap) if (a >= r.lo && a < r.hi) return "heap+" + Hex(a - r.lo);
    return Hex(a);
}

bool Scanner::Match(uint32_t raw, uint32_t prev, Mode mode, double value) const {
    if (type_ == Type::kInt) {
        const int32_t a = int32_t(raw), b = int32_t(prev);
        switch (mode) {
            case Mode::kExact: return a == int32_t(std::llround(value));
            case Mode::kChanged: return a != b;
            case Mode::kUnchanged: return a == b;
            case Mode::kIncreased: return a > b;
            case Mode::kDecreased: return a < b;
        }
    } else {
        const float a = AsFloat(raw), b = AsFloat(prev);
        if (!std::isfinite(a)) return false;
        switch (mode) {
            case Mode::kExact: return std::fabs(a - float(value)) < 0.01f;
            case Mode::kChanged: return std::fabs(a - b) > 0.0001f;
            case Mode::kUnchanged: return std::fabs(a - b) <= 0.0001f;
            case Mode::kIncreased: return a > b + 0.0001f;
            case Mode::kDecreased: return a < b - 0.0001f;
        }
    }
    return false;
}

std::string Scanner::First(Type type, double value) {
    Reset();
    type_ = type;
    size_t scanned = 0;
    for (const std::vector<Region>* set : {&env_.statics, &env_.heap}) {
        for (const Region& r : *set) {
            uintptr_t a = (r.lo + 3) & ~uintptr_t(3);
            for (; a + 4 <= r.hi; a += 4) {
                const uint32_t raw = Load32(a);
                if (Match(raw, raw, Mode::kExact, value)) {
                    if (cands_.size() >= kMaxCandidates) {
                        truncated_ = true;
                        goto done;
                    }
                    cands_.push_back({a, raw});
                }
            }
            scanned += (r.hi - r.lo);
        }
    }
done:
    have_ = true;
    char buf[200];
    snprintf(buf, sizeof buf, "%s %s%.4g: %zu matches in %zu MB%s", type == Type::kInt ? "int" : "float", "=", value,
             cands_.size(), scanned >> 20, truncated_ ? " (too many: use a value that is less common)" : "");
    LOGI(kTag, "first scan: %s", buf);
    return buf;
}

std::string Scanner::Next(Mode mode, double value) {
    if (!have_) return "do a FIRST scan first";
    size_t keep = 0;
    for (size_t i = 0; i < cands_.size(); i++) {
        Cand c = cands_[i];
        if (!InRegions(c.addr, 4)) continue;
        const uint32_t raw = Load32(c.addr);
        if (Match(raw, c.prev, mode, value)) {
            c.prev = raw;
            cands_[keep++] = c;
        }
    }
    cands_.resize(keep);
    char buf[160];
    snprintf(buf, sizeof buf, "%zu matches left", keep);
    LOGI(kTag, "next scan: %s", buf);
    return buf;
}

std::string Scanner::FilePath(const char* prefix, const char* ext) const {
    mkdir(env_.out_dir.c_str(), 0775);
    time_t now = time(nullptr);
    tm t;
    localtime_r(&now, &t);
    char name[96];
    snprintf(name, sizeof name, "/%s_%04d%02d%02d_%02d%02d%02d.%s", prefix, t.tm_year + 1900, t.tm_mon + 1, t.tm_mday,
             t.tm_hour, t.tm_min, t.tm_sec, ext);
    return env_.out_dir + name;
}

std::string Scanner::Report() {
    if (!have_) return "nothing to report: do a scan first";
    const std::string path = FilePath("scan", "txt");
    FILE* f = fopen(path.c_str(), "w");
    if (!f) return "cannot write " + path;
    fprintf(f, "DSR offset report\nmain build id: %s\nmain image base: %s, size %s (\"main+0x...\" = offset in the image, as in Ghidra)\n",
            env_.build_id.c_str(), Hex(env_.main_base).c_str(), Hex(env_.main_size).c_str());
    for (const Region& r : env_.heap) fprintf(f, "guest heap: %s - %s (\"heap+0x...\" changes between runs)\n", Hex(r.lo).c_str(), Hex(r.hi).c_str());
    for (const Region& r : env_.statics) fprintf(f, "main writable: %s - %s (main+%s .. main+%s)\n", Hex(r.lo).c_str(), Hex(r.hi).c_str(),
                                                  Hex(r.lo - env_.main_base).c_str(), Hex(r.hi - env_.main_base).c_str());
    fprintf(f, "value type: %s, candidates left: %zu%s\n\n", type_ == Type::kInt ? "int32" : "float32", cands_.size(),
            truncated_ ? " (first scan was cut off at the limit)" : "");

    fprintf(f, "== candidates (first %zu) ==\n", std::min(cands_.size(), kListed));
    for (size_t i = 0; i < cands_.size() && i < kListed; i++) {
        const uint32_t raw = InRegions(cands_[i].addr, 4) ? Load32(cands_[i].addr) : 0;
        fprintf(f, "%s  addr %s  value %d / %g\n", Label(cands_[i].addr).c_str(), Hex(cands_[i].addr).c_str(), int32_t(raw),
                double(AsFloat(raw)));
    }

    const size_t detailed = std::min(cands_.size(), kDetailed);
    fprintf(f, "\n== neighbourhood of the first %zu candidates (offset from the candidate, hex, int32, float32) ==\n", detailed);
    fprintf(f, "(player stats usually sit together: look for max HP, stamina and max stamina near the HP)\n");
    for (size_t i = 0; i < detailed; i++) {
        const uintptr_t c = cands_[i].addr;
        fprintf(f, "\n-- %s (%s)\n", Label(c).c_str(), Hex(c).c_str());
        for (int off = -0x40; off <= 0x80; off += 4) {
            const uintptr_t a = c + off;
            if (!InRegions(a, 4)) continue;
            const uint32_t raw = Load32(a);
            fprintf(f, "  %c0x%02x  %08x  %11d  %g\n", off < 0 ? '-' : '+', off < 0 ? -off : off, raw, int32_t(raw), double(AsFloat(raw)));
        }
    }

    // Pointer chains: a static address in main that points (directly, or through one heap object) to the candidate.
    // "main+S -> +a" means: read the pointer at main+S, add a, that is the value's address.
    fprintf(f, "\n== static pointer chains (read pointer at main+S, add the offsets in order) ==\n");
    Windows w1;
    for (size_t i = 0; i < detailed; i++) w1.Add(cands_[i].addr, i);
    w1.Sort();
    size_t lines = 0;
    std::vector<std::pair<uintptr_t, size_t>> heap_holders;  // (address of a heap qword that points near a candidate, candidate)
    if (!w1.w.empty()) {
        for (const Region& r : env_.statics) {
            for (uintptr_t a = (r.lo + 7) & ~uintptr_t(7); a + 8 <= r.hi && lines < kMaxChains; a += 8) {
                const uint64_t v = Load64(a);
                if (v < w1.MinLo() || v > w1.MaxHi()) continue;
                w1.Find(v, [&](const Windows::W& w) {
                    if (lines >= kMaxChains) return;
                    const uintptr_t c = cands_[w.id].addr;
                    if (v > c) return;
                    fprintf(f, "%s -> +%s   (value at %s)\n", Label(a).c_str(), Hex(c - v).c_str(), Label(c).c_str());
                    lines++;
                });
            }
        }
        for (const Region& r : env_.heap) {
            for (uintptr_t a = (r.lo + 7) & ~uintptr_t(7); a + 8 <= r.hi && heap_holders.size() < kMaxHolders; a += 8) {
                const uint64_t v = Load64(a);
                if (v < w1.MinLo() || v > w1.MaxHi()) continue;
                w1.Find(v, [&](const Windows::W& w) {
                    if (heap_holders.size() < kMaxHolders && v <= cands_[w.id].addr) heap_holders.push_back({a, w.id});
                });
            }
        }
    }
    fprintf(f, "(%zu direct chains)\n\n== two-step chains: main+S -> +a -> +b ==\n", lines);
    Windows w2;
    for (size_t i = 0; i < heap_holders.size(); i++) w2.Add(heap_holders[i].first, i);
    w2.Sort();
    size_t lines2 = 0;
    if (!w2.w.empty()) {
        for (const Region& r : env_.statics) {
            for (uintptr_t a = (r.lo + 7) & ~uintptr_t(7); a + 8 <= r.hi && lines2 < kMaxChains; a += 8) {
                const uint64_t v = Load64(a);
                if (v < w2.MinLo() || v > w2.MaxHi()) continue;
                w2.Find(v, [&](const Windows::W& w) {
                    if (lines2 >= kMaxChains) return;
                    const auto& h = heap_holders[w.id];
                    if (v > h.first) return;
                    const uintptr_t c = cands_[h.second].addr;
                    const uint64_t second = Load64(h.first);
                    fprintf(f, "%s -> +%s -> +%s   (value at %s)\n", Label(a).c_str(), Hex(h.first - v).c_str(),
                            Hex(c - second).c_str(), Label(c).c_str());
                    lines2++;
                });
            }
        }
    }
    fprintf(f, "(%zu two-step chains; chains from main+ are the ones that survive a restart)\n", lines2);
    fclose(f);
    LOGI(kTag, "report written: %s (%zu candidates, %zu + %zu chains)", path.c_str(), cands_.size(), lines, lines2);
    return "report: " + path;
}

std::string Scanner::DumpStatics() {
    const std::string bin = FilePath("main_data", "bin");
    FILE* f = fopen(bin.c_str(), "wb");
    if (!f) return "cannot write " + bin;
    std::string txt = bin.substr(0, bin.size() - 3) + "txt";
    FILE* t = fopen(txt.c_str(), "w");
    if (t) fprintf(t, "main build id %s, image base %s\nThe .bin is the regions below, one after the other.\n", env_.build_id.c_str(), Hex(env_.main_base).c_str());
    size_t total = 0;
    for (const Region& r : env_.statics) {
        fwrite(reinterpret_cast<const void*>(r.lo), 1, r.hi - r.lo, f);
        if (t) fprintf(t, "main+%s size %s (file offset %s)\n", Hex(r.lo - env_.main_base).c_str(), Hex(r.hi - r.lo).c_str(), Hex(total).c_str());
        total += r.hi - r.lo;
    }
    fclose(f);
    if (t) fclose(t);
    LOGI(kTag, "main data dump written: %s (%zu MB)", bin.c_str(), total >> 20);
    return "dump: " + bin;
}

// ---- the running game -----------------------------------------------------------------------------------

namespace {
std::string g_out_dir;
std::mutex g_mutex;
std::unique_ptr<Scanner> g_scanner;

// Writable parts of the main image, from the kernel's view of the process (code is skipped).
std::vector<Region> StaticRegions(uintptr_t lo, uintptr_t hi) {
    std::vector<Region> out;
    FILE* m = fopen("/proc/self/maps", "r");
    if (!m) return out;
    char line[512];
    while (fgets(line, sizeof line, m)) {
        unsigned long long a = 0, b = 0;
        char perms[8] = {};
        if (sscanf(line, "%llx-%llx %7s", &a, &b, perms) != 3) continue;
        if (perms[0] != 'r' || perms[1] != 'w') continue;
        const uintptr_t s = std::max<uintptr_t>(a, lo), e = std::min<uintptr_t>(b, hi);
        if (s < e) out.push_back({s, e});
    }
    fclose(m);
    return out;
}
}  // namespace

void SetOutputDir(const std::string& dir) { g_out_dir = dir; }

Scanner& Instance() {
    std::lock_guard<std::mutex> lk(g_mutex);
    if (!g_scanner) {
        const Runtime& rt = GetRuntime();
        Env e;
        e.main_base = rt.main.base();
        e.main_size = rt.main.size();
        e.build_id = rt.main_nso.build_id_hex;
        e.statics = StaticRegions(e.main_base, e.main_base + e.main_size);
        uintptr_t hb = 0;
        size_t hs = 0;
        if (hle::os::GuestHeapRange(&hb, &hs) && hs) e.heap.push_back({hb, hb + hs});
        e.out_dir = g_out_dir.empty() ? "." : g_out_dir;
        g_scanner = std::make_unique<Scanner>(std::move(e));
    }
    return *g_scanner;
}

}  // namespace dsr::memscan
