#pragma once
// CPU decoders for BC1..BC7 blocks (S3TC / RGTC / BPTC). Used on GPUs that lack textureCompressionBC (Mali, PowerVR,
// some Xclipse/Immortalis builds, ...): the texture is decoded while it is uploaded and kept as RGBA8 / R8 / RG8 / RGBA16F.
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <algorithm>

namespace dsr::hle::nvn::bcdec {

inline uint16_t F2H(float f) {
    uint32_t x; memcpy(&x, &f, 4);
    const uint32_t s = (x >> 16) & 0x8000u; const int e = int((x >> 23) & 0xff) - 127 + 15; const uint32_t m = x & 0x7fffffu;
    if (e <= 0) return uint16_t(s);
    if (e >= 31) return uint16_t(s | 0x7bffu);
    return uint16_t(s | (uint32_t(e) << 10) | (m >> 13));
}
inline void Rgb565(uint16_t c, uint8_t* o) {
    const int r = (c >> 11) & 31, g = (c >> 5) & 63, b = c & 31;
    o[0] = uint8_t((r << 3) | (r >> 2)); o[1] = uint8_t((g << 2) | (g >> 4)); o[2] = uint8_t((b << 3) | (b >> 2));
}
// mode 0: BC1 RGB (3-colour mode: 4th colour black, opaque); 1: BC1 RGBA (punch-through); 2: always 4 colours (BC2/BC3)
inline void Bc1(const uint8_t* b, uint8_t* out, int pitch, int mode) {
    uint8_t pal[4][4];
    const uint16_t c0 = uint16_t(b[0] | b[1] << 8), c1 = uint16_t(b[2] | b[3] << 8);
    Rgb565(c0, pal[0]); Rgb565(c1, pal[1]); pal[0][3] = pal[1][3] = 255;
    if (c0 > c1 || mode == 2) {
        for (int i = 0; i < 3; i++) {
            pal[2][i] = uint8_t((2 * pal[0][i] + pal[1][i]) / 3);
            pal[3][i] = uint8_t((pal[0][i] + 2 * pal[1][i]) / 3);
        }
        pal[2][3] = pal[3][3] = 255;
    } else {
        for (int i = 0; i < 3; i++) { pal[2][i] = uint8_t((pal[0][i] + pal[1][i]) / 2); pal[3][i] = 0; }
        pal[2][3] = 255; pal[3][3] = mode == 1 ? 0 : 255;
    }
    const uint32_t bits = b[4] | b[5] << 8 | b[6] << 16 | uint32_t(b[7]) << 24;
    for (int y = 0; y < 4; y++)
        for (int x = 0; x < 4; x++) memcpy(out + y * pitch + x * 4, pal[(bits >> (2 * (y * 4 + x))) & 3], 4);
}
inline void Bc4Vals(const uint8_t* b, uint8_t v[16], bool snorm) {
    uint8_t p[8];
    if (snorm) {
        const int a0 = std::max<int>(int8_t(b[0]), -127), a1 = std::max<int>(int8_t(b[1]), -127);
        int f[8]; f[0] = a0; f[1] = a1;
        if (a0 > a1) for (int i = 1; i < 7; i++) f[1 + i] = ((7 - i) * a0 + i * a1) / 7;
        else { for (int i = 1; i < 5; i++) f[1 + i] = ((5 - i) * a0 + i * a1) / 5; f[6] = -127; f[7] = 127; }
        for (int i = 0; i < 8; i++) p[i] = uint8_t(int8_t(f[i]));
    } else {
        const int a0 = b[0], a1 = b[1]; p[0] = uint8_t(a0); p[1] = uint8_t(a1);
        if (a0 > a1) for (int i = 1; i < 7; i++) p[1 + i] = uint8_t(((7 - i) * a0 + i * a1) / 7);
        else { for (int i = 1; i < 5; i++) p[1 + i] = uint8_t(((5 - i) * a0 + i * a1) / 5); p[6] = 0; p[7] = 255; }
    }
    uint64_t bits = 0; for (int i = 0; i < 6; i++) bits |= uint64_t(b[2 + i]) << (8 * i);
    for (int i = 0; i < 16; i++) v[i] = p[(bits >> (3 * i)) & 7];
}
inline void Bc4(const uint8_t* b, uint8_t* out, int pitch, bool snorm) {
    uint8_t v[16]; Bc4Vals(b, v, snorm);
    for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) out[y * pitch + x] = v[y * 4 + x];
}
inline void Bc5(const uint8_t* b, uint8_t* out, int pitch, bool snorm) {
    uint8_t r[16], g[16]; Bc4Vals(b, r, snorm); Bc4Vals(b + 8, g, snorm);
    for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) { out[y * pitch + x * 2] = r[y * 4 + x]; out[y * pitch + x * 2 + 1] = g[y * 4 + x]; }
}
inline void Bc2(const uint8_t* b, uint8_t* out, int pitch) {
    Bc1(b + 8, out, pitch, 2);
    uint64_t a = 0; for (int i = 0; i < 8; i++) a |= uint64_t(b[i]) << (8 * i);
    for (int i = 0; i < 16; i++) out[(i / 4) * pitch + (i % 4) * 4 + 3] = uint8_t(((a >> (4 * i)) & 15) * 17);
}
inline void Bc3(const uint8_t* b, uint8_t* out, int pitch) {
    Bc1(b + 8, out, pitch, 2);
    uint8_t v[16]; Bc4Vals(b, v, false);
    for (int i = 0; i < 16; i++) out[(i / 4) * pitch + (i % 4) * 4 + 3] = v[i];
}

// ---- BC7 ----
static const uint32_t kPart2[64] = {0x50505050,0x40404040,0x54545454,0x54505040,0x50404000,0x55545450,0x55545040,0x54504000,0x50400000,0x55555450,0x55544000,0x54400000,0x55555440,0x55550000,0x55555500,0x55000000,0x55150100,0x00004054,0x15010000,0x00405054,0x00004050,0x15050100,0x05010000,0x40505054,0x00404050,0x05010100,0x14141414,0x05141450,0x01155440,0x00555500,0x15014054,0x05414150,0x44444444,0x55005500,0x11441144,0x05055050,0x05500550,0x11114444,0x41144114,0x44111144,0x15055054,0x01055040,0x05041050,0x05455150,0x14414114,0x50050550,0x41411414,0x00141400,0x00041504,0x00105410,0x10541000,0x04150400,0x50410514,0x41051450,0x05415014,0x14054150,0x41050514,0x41505014,0x40011554,0x54150140,0x50505500,0x00555050,0x15151010,0x54540404};
static const uint32_t kPart3[64] = {0xaa685050,0x6a5a5040,0x5a5a4200,0x5450a0a8,0xa5a50000,0xa0a05050,0x5555a0a0,0x5a5a5050,0xaa550000,0xaa555500,0xaaaa5500,0x90909090,0x94949494,0xa4a4a4a4,0xa9a59450,0x2a0a4250,0xa5945040,0x0a425054,0xa5a5a500,0x55a0a0a0,0xa8a85454,0x6a6a4040,0xa4a45000,0x1a1a0500,0x0050a4a4,0xaaa59090,0x14696914,0x69691400,0xa08585a0,0xaa821414,0x50a4a450,0x6a5a0200,0xa9a58000,0x5090a0a8,0xa8a09050,0x24242424,0x00aa5500,0x24924924,0x24499224,0x50a50a50,0x500aa550,0xaaaa4444,0x66660000,0xa5a0a5a0,0x50a050a0,0x69286928,0x44aaaa44,0x66666600,0xaa444444,0x54a854a8,0x95809580,0x96969600,0xa85454a8,0x80959580,0xaa141414,0x96960000,0xaaaa1414,0xa05050a0,0xa0a5a5a0,0x96000000,0x40804080,0xa9a8a9a8,0xaaaaaa44,0x2a4a5254};
static const uint8_t kAnc2[64] = {15,15,15,15,15,15,15,15,15,15,15,15,15,15,15,15,15,2,8,2,2,8,8,15,2,8,2,2,8,8,2,2,15,15,6,8,2,8,15,15,2,8,2,2,2,15,15,6,6,2,6,8,15,15,2,2,15,15,15,15,15,2,2,15};
static const uint8_t kAnc3a[64] = {3,3,15,15,8,3,15,15,8,8,6,6,6,5,3,3,3,3,8,15,3,3,6,10,5,8,8,6,8,5,15,15,8,15,3,5,6,10,8,15,15,3,15,5,15,15,15,15,3,15,5,5,5,8,5,10,5,10,8,13,15,12,3,3};
static const uint8_t kAnc3b[64] = {15,8,8,3,15,15,3,8,15,15,15,15,15,15,15,8,15,8,15,3,15,8,15,8,3,15,6,10,15,15,10,8,15,3,15,10,10,8,9,10,6,15,8,15,3,6,6,8,15,3,15,15,15,15,15,15,15,15,15,15,3,15,15,8};

struct BitReader {
    const uint8_t* d; int pos;
    uint32_t Get(int n) { uint32_t r = 0; for (int i = 0; i < n; i++, pos++) r |= uint32_t((d[pos >> 3] >> (pos & 7)) & 1) << i; return r; }
};
inline int Interp(int a, int b, int w) { return (a * (64 - w) + b * w + 32) >> 6; }
inline void Bc7(const uint8_t* blk, uint8_t* out, int pitch) {
    static const uint8_t kW2[4] = {0, 21, 43, 64}, kW3[8] = {0, 9, 18, 27, 37, 46, 55, 64},
                         kW4[16] = {0, 4, 9, 13, 17, 21, 26, 30, 34, 38, 43, 47, 51, 55, 60, 64};
    //                       ns pb rb isb cb ab epb spb ib ib2
    static const int8_t kM[8][10] = {{3, 4, 0, 0, 4, 0, 1, 0, 3, 0}, {2, 6, 0, 0, 6, 0, 0, 1, 3, 0},
                                     {3, 6, 0, 0, 5, 0, 0, 0, 2, 0}, {2, 6, 0, 0, 7, 0, 1, 0, 2, 0},
                                     {1, 0, 2, 1, 5, 6, 0, 0, 2, 3}, {1, 0, 2, 0, 7, 8, 0, 0, 2, 2},
                                     {1, 0, 0, 0, 7, 7, 1, 0, 4, 0}, {2, 6, 0, 0, 5, 5, 1, 0, 2, 0}};
    BitReader br{blk, 0};
    int mode = 0;
    while (mode < 8 && !br.Get(1)) mode++;
    if (mode >= 8) {
        for (int y = 0; y < 4; y++) memset(out + y * pitch, 0, 16);
        return;
    }
    const int8_t* m = kM[mode];
    const int ns = m[0], pb = m[1], rb = m[2], isb = m[3], cb = m[4], ab = m[5], epb = m[6], spb = m[7], ib = m[8], ib2 = m[9];
    const int part = int(br.Get(pb));
    const int rot = int(br.Get(rb));
    const int idxmode = int(br.Get(isb));
    int ep[3][2][4];
    for (int c = 0; c < 3; c++) for (int s = 0; s < ns; s++) for (int e = 0; e < 2; e++) ep[s][e][c] = int(br.Get(cb));
    for (int s = 0; s < ns; s++) for (int e = 0; e < 2; e++) ep[s][e][3] = ab ? int(br.Get(ab)) : 255;
    if (epb) {
        for (int s = 0; s < ns; s++) for (int e = 0; e < 2; e++) {
            const int p = int(br.Get(1));
            for (int c = 0; c < 3; c++) ep[s][e][c] = ep[s][e][c] << 1 | p;
            if (ab) ep[s][e][3] = ep[s][e][3] << 1 | p;
        }
    } else if (spb) {
        for (int s = 0; s < ns; s++) {
            const int p = int(br.Get(1));
            for (int e = 0; e < 2; e++) for (int c = 0; c < 3; c++) ep[s][e][c] = ep[s][e][c] << 1 | p;
        }
    }
    const int cbits = cb + ((epb || spb) ? 1 : 0), abits = ab + (epb && ab ? 1 : 0);
    for (int s = 0; s < ns; s++) for (int e = 0; e < 2; e++) {
        for (int c = 0; c < 3; c++) { const int v = ep[s][e][c]; ep[s][e][c] = (v << (8 - cbits)) | (v >> (2 * cbits - 8)); }
        if (ab) { const int v = ep[s][e][3]; ep[s][e][3] = (v << (8 - abits)) | (v >> (2 * abits - 8)); }
    }
    auto subset_of = [&](int i) -> int {
        if (ns == 1) return 0;
        if (ns == 2) return int((kPart2[part] >> (2 * i)) & 3);
        return int((kPart3[part] >> (2 * i)) & 3);
    };
    auto is_anchor = [&](int i) -> bool {
        if (i == 0) return true;
        const int s = subset_of(i);
        if (ns == 2) return s == 1 && i == kAnc2[part];
        if (ns == 3) return (s == 1 && i == kAnc3a[part]) || (s == 2 && i == kAnc3b[part]);
        return false;
    };
    int idx[16], idx2[16];
    for (int i = 0; i < 16; i++) idx[i] = int(br.Get(is_anchor(i) ? ib - 1 : ib));
    if (ib2) for (int i = 0; i < 16; i++) idx2[i] = int(br.Get(is_anchor(i) ? ib2 - 1 : ib2));
    for (int i = 0; i < 16; i++) {
        const int s = subset_of(i);
        int ci = idx[i], ai = idx[i], cbts = ib, abts = ib;
        if (ib2) {
            if (idxmode) { ci = idx2[i]; cbts = ib2; ai = idx[i]; abts = ib; }
            else { ci = idx[i]; cbts = ib; ai = idx2[i]; abts = ib2; }
        }
        const uint8_t* wc = cbts == 2 ? kW2 : cbts == 3 ? kW3 : kW4;
        const uint8_t* wa = abts == 2 ? kW2 : abts == 3 ? kW3 : kW4;
        int px[4];
        for (int c = 0; c < 3; c++) px[c] = Interp(ep[s][0][c], ep[s][1][c], wc[ci]);
        px[3] = ab ? Interp(ep[s][0][3], ep[s][1][3], wa[ai]) : 255;
        if (rot) std::swap(px[3], px[rot - 1]);
        uint8_t* o = out + (i / 4) * pitch + (i % 4) * 4;
        for (int c = 0; c < 4; c++) o[c] = uint8_t(px[c]);
    }
}

// ---- formats ----
// NVN format numbers: 65/66 BC1 (RGB/RGBA), 67 BC2, 68 BC3, 69..72 their sRGB twins, 73/74 BC4 U/S, 75/76 BC5 U/S,
// 77/78 BC7 (+sRGB), 79/80 BC6H (signed / unsigned float).
inline bool IsBc(int f) { return f >= 65 && f <= 80; }
inline int DecodedBytesPerTexel(int f) {
    if (f == 73 || f == 74) return 1;
    if (f == 75 || f == 76) return 2;
    if (f == 79 || f == 80) return 8;
    return 4;
}
// Decodes a w x h level (block rows of src_row_bytes) into tightly typed texels (dst_pitch bytes per row).
inline void DecodeImage(int f, const uint8_t* src, size_t src_row_bytes, int w, int h, uint8_t* dst, size_t dst_pitch) {
    const int bpt = DecodedBytesPerTexel(f);
    const int block_bytes = (f == 65 || f == 66 || f == 69 || f == 70 || f == 73 || f == 74) ? 8 : 16;
    uint8_t tmp[16 * 8];
    const int bw = (w + 3) / 4, bh = (h + 3) / 4;
    for (int by = 0; by < bh; by++) {
        for (int bx = 0; bx < bw; bx++) {
            const uint8_t* b = src + size_t(by) * src_row_bytes + size_t(bx) * block_bytes;
            const int pitch = 4 * bpt;
            switch (f) {
                case 65: case 69: Bc1(b, tmp, pitch, 0); break;
                case 66: case 70: Bc1(b, tmp, pitch, 1); break;
                case 67: case 71: Bc2(b, tmp, pitch); break;
                case 68: case 72: Bc3(b, tmp, pitch); break;
                case 73: Bc4(b, tmp, pitch, false); break;
                case 74: Bc4(b, tmp, pitch, true); break;
                case 75: Bc5(b, tmp, pitch, false); break;
                case 76: Bc5(b, tmp, pitch, true); break;
                case 77: case 78: Bc7(b, tmp, pitch); break;
                default: {  // BC6H: not decoded (HDR); neutral grey so the surface is not black or white
                    const uint16_t g = F2H(0.18f), one = F2H(1.0f);
                    uint16_t* p = reinterpret_cast<uint16_t*>(tmp);
                    for (int i = 0; i < 16; i++) { p[i * 4] = g; p[i * 4 + 1] = g; p[i * 4 + 2] = g; p[i * 4 + 3] = one; }
                }
            }
            const int cw = std::min(4, w - bx * 4), ch = std::min(4, h - by * 4);
            for (int y = 0; y < ch; y++)
                memcpy(dst + size_t(by * 4 + y) * dst_pitch + size_t(bx) * 4 * bpt, tmp + y * pitch, size_t(cw) * bpt);
        }
    }
}

}  // namespace dsr::hle::nvn::bcdec
