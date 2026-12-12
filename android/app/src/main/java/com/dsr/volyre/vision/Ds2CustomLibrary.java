package com.dsr.volyre.vision;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Volvision Studio v4 Custom Library & Preset Engine:
 *  - Imports & manages user .cube 3D LUTs (live in BOTH Photo Studio CPU DSP & Video Studio OpenGL ES 2.0),
 *    custom .ttf/.otf Fonts for Text layers, custom Stickers/Overlays, custom SFX/Music, and My Presets
 *    (saved Video, Photo & Audio mastering presets stored cleanly as JSON under captures/library/).
 */
final class Ds2CustomLibrary {
    private Ds2CustomLibrary() { }

    static final int TAB_LUTS = 0, TAB_FONTS = 1, TAB_STICKERS = 2, TAB_SFX = 3, TAB_PRESETS = 4;
    static final String[] TAB_NAMES = {"3D LUTs", "Fonts", "Stickers", "SFX", "Presets"};

    interface LibraryCallbacks {
        default void onSelectLut(File lutFile) { }
        default void onSelectFont(File fontFile) { }
        default void onSelectSticker(File imgFile, String name) { }
        default void onSelectSfx(File audioFile, String name) { }
        default void onApplyVideoPreset(JSONObject preset) { }
        default void onApplyPhotoPreset(JSONObject preset) { }
        default void onApplyAudioPreset(JSONObject preset) { }
    }

    /** Parsed 3D LUT ready for both CPU trilinear lookup (Photo) and 2D GL strip upload (Video). */
    static final class CubeLut {
        final String path;
        final String title;
        final int size;     // 2..33 (larger LUTs like 65 are resampled cleanly to 33)
        final float[] rgb;  // length = size * size * size * 3, order: ((b * size + g) * size + r) * 3
        private Bitmap glStrip;

        CubeLut(String path, String title, int size, float[] rgb) {
            this.path = path;
            this.title = title;
            this.size = size;
            this.rgb = rgb;
        }

        /** Builds a (size*size) x size ARGB_8888 2D strip Bitmap for hardware trilinear GLSL sampling. */
        synchronized Bitmap toGlStripBitmap() {
            if (glStrip != null && !glStrip.isRecycled()) return glStrip;
            int w = size * size;
            int h = size;
            int[] px = new int[w * h];
            for (int b = 0; b < size; b++) {
                int xBase = b * size;
                for (int g = 0; g < size; g++) {
                    int row = g * w + xBase;
                    for (int r = 0; r < size; r++) {
                        int idx = ((b * size + g) * size + r) * 3;
                        int rr = clamp255(Math.round(rgb[idx] * 255f));
                        int gg = clamp255(Math.round(rgb[idx + 1] * 255f));
                        int bb = clamp255(Math.round(rgb[idx + 2] * 255f));
                        px[row + r] = 0xFF000000 | (rr << 16) | (gg << 8) | bb;
                    }
                }
            }
            glStrip = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            glStrip.setPixels(px, 0, w, 0, 0, w, h);
            return glStrip;
        }
    }

    private static final LruCache<String, CubeLut> LUT_CACHE = new LruCache<>(8);
    private static final Map<String, Typeface> FONT_CACHE = new HashMap<>();

    // ---- Directory Helpers ----
    static File rootDir(Context c) {
        File d = new File(Config.capturesDir(c), "library");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static File lutsDir(Context c) { return subDir(c, "luts"); }
    static File fontsDir(Context c) { return subDir(c, "fonts"); }
    static File stickersDir(Context c) { return subDir(c, "stickers"); }
    static File sfxDir(Context c) { return subDir(c, "sfx"); }

    private static File subDir(Context c, String name) {
        File d = new File(rootDir(c), name);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    static List<File> listLuts(Context c) { return listExt(lutsDir(c), ".cube"); }
    static List<File> listFonts(Context c) { return listExt(fontsDir(c), ".ttf", ".otf"); }
    static List<File> listStickers(Context c) { return listExt(stickersDir(c), ".png", ".webp", ".jpg", ".jpeg"); }
    static List<File> listSfx(Context c) { return listExt(sfxDir(c), ".mp3", ".m4a", ".wav", ".ogg", ".aac"); }

    private static List<File> listExt(File dir, String... exts) {
        List<File> out = new ArrayList<>();
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        Arrays.sort(fs, Comparator.comparing(f -> f.getName().toLowerCase(Locale.ROOT)));
        for (File f : fs) {
            if (!f.isFile()) continue;
            String low = f.getName().toLowerCase(Locale.ROOT);
            for (String e : exts) if (low.endsWith(e)) { out.add(f); break; }
        }
        return out;
    }

    static String niceName(File f) {
        if (f == null) return "";
        return f.getName().replaceFirst("\\.[^.]+$", "");
    }

    // ---- Custom Font Loader ----
    static Typeface loadTypeface(String fontPath, int fallbackIdx) {
        if (fontPath != null && !fontPath.isEmpty()) {
            synchronized (FONT_CACHE) {
                Typeface cached = FONT_CACHE.get(fontPath);
                if (cached != null) return cached;
                File f = new File(fontPath);
                if (f.isFile()) {
                    try {
                        Typeface tf = Typeface.createFromFile(f);
                        if (tf != null) {
                            FONT_CACHE.put(fontPath, tf);
                            return tf;
                        }
                    } catch (Throwable ignored) { }
                }
            }
        }
        return Ds2StudioLayers.resolveTypeface(fallbackIdx);
    }

    // ---- .cube 3D LUT Parser & CPU Photo Applier ----
    static CubeLut loadCubeLut(String path) {
        if (path == null || path.isEmpty()) return null;
        synchronized (LUT_CACHE) {
            CubeLut hit = LUT_CACHE.get(path);
            if (hit != null) return hit;
        }
        File f = new File(path);
        if (!f.isFile()) return null;
        try {
            CubeLut parsed = parseCubeFile(f);
            if (parsed != null) {
                synchronized (LUT_CACHE) { LUT_CACHE.put(path, parsed); }
            }
            return parsed;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static CubeLut parseCubeFile(File f) throws IOException {
        int rawSize = 0;
        String title = niceName(f);
        float[] domMin = {0f, 0f, 0f};
        float[] domMax = {1f, 1f, 1f};
        float[] vals = null;
        int idx = 0;

        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8), 32768)) {
            String line;
            while ((line = br.readLine()) != null) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                String up = t.toUpperCase(Locale.ROOT);
                if (up.startsWith("TITLE")) {
                    String rest = t.substring(5).trim().replace("\"", "");
                    if (!rest.isEmpty()) title = rest;
                } else if (up.startsWith("LUT_3D_SIZE")) {
                    String[] parts = t.split("\\s+");
                    if (parts.length >= 2) {
                        rawSize = Integer.parseInt(parts[1]);
                        if (rawSize < 2 || rawSize > 129) throw new IOException("Unsupported LUT_3D_SIZE: " + rawSize);
                        vals = new float[rawSize * rawSize * rawSize * 3];
                    }
                } else if (up.startsWith("DOMAIN_MIN")) {
                    String[] parts = t.split("\\s+");
                    if (parts.length >= 4) {
                        domMin[0] = Float.parseFloat(parts[1]);
                        domMin[1] = Float.parseFloat(parts[2]);
                        domMin[2] = Float.parseFloat(parts[3]);
                    }
                } else if (up.startsWith("DOMAIN_MAX")) {
                    String[] parts = t.split("\\s+");
                    if (parts.length >= 4) {
                        domMax[0] = Float.parseFloat(parts[1]);
                        domMax[1] = Float.parseFloat(parts[2]);
                        domMax[2] = Float.parseFloat(parts[3]);
                    }
                } else if (up.startsWith("LUT_1D_SIZE")) {
                    throw new IOException("1D .cube LUTs not supported — please import a 3D .cube LUT");
                } else if (vals != null && idx + 3 <= vals.length) {
                    char c0 = t.charAt(0);
                    if ((c0 >= '0' && c0 <= '9') || c0 == '-' || c0 == '.' || c0 == '+') {
                        String[] parts = t.split("\\s+");
                        if (parts.length >= 3) {
                            vals[idx++] = clamp01((Float.parseFloat(parts[0]) - domMin[0]) / Math.max(1e-5f, domMax[0] - domMin[0]));
                            vals[idx++] = clamp01((Float.parseFloat(parts[1]) - domMin[1]) / Math.max(1e-5f, domMax[1] - domMin[1]));
                            vals[idx++] = clamp01((Float.parseFloat(parts[2]) - domMin[2]) / Math.max(1e-5f, domMax[2] - domMin[2]));
                        }
                    }
                }
            }
        }
        if (rawSize < 2 || vals == null || idx < rawSize * rawSize * rawSize * 3) {
            throw new IOException("Invalid or incomplete .cube 3D LUT file");
        }
        if (rawSize <= 33) {
            return new CubeLut(f.getAbsolutePath(), title, rawSize, vals);
        }
        // Downsample 65x65x65 LUT cleanly to 33x33x33 for fast mobile GPU texture upload
        int dstN = 33;
        float[] resampled = new float[dstN * dstN * dstN * 3];
        for (int b = 0; b < dstN; b++) {
            float bf = b / (float) (dstN - 1);
            for (int g = 0; g < dstN; g++) {
                float gf = g / (float) (dstN - 1);
                for (int r = 0; r < dstN; r++) {
                    float rf = r / (float) (dstN - 1);
                    int outIdx = ((b * dstN + g) * dstN + r) * 3;
                    sampleTrilinear(vals, rawSize, rf, gf, bf, resampled, outIdx);
                }
            }
        }
        return new CubeLut(f.getAbsolutePath(), title, dstN, resampled);
    }

    /** Applies a .cube 3D LUT with trilinear interpolation & strength blending to an ARGB pixel buffer (Photo Studio). */
    static void applyLutToPixels(int[] px, String lutPath, int intensityPct) {
        if (px == null || lutPath == null || lutPath.isEmpty() || intensityPct <= 0) return;
        CubeLut lut = loadCubeLut(lutPath);
        if (lut == null) return;
        float w = Math.max(0f, Math.min(1f, intensityPct / 100f));
        float[] outRgb = new float[3];
        int sz = lut.size;
        float[] data = lut.rgb;

        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = c & 0xFF000000;
            float r = ((c >> 16) & 255) / 255f;
            float g = ((c >> 8) & 255) / 255f;
            float b = (c & 255) / 255f;
            sampleTrilinear(data, sz, r, g, b, outRgb, 0);
            int nr = clamp255(Math.round((r + (outRgb[0] - r) * w) * 255f));
            int ng = clamp255(Math.round((g + (outRgb[1] - g) * w) * 255f));
            int nb = clamp255(Math.round((b + (outRgb[2] - b) * w) * 255f));
            px[i] = a | (nr << 16) | (ng << 8) | nb;
        }
    }

    private static void sampleTrilinear(float[] data, int n, float r, float g, float b, float[] dst, int dstOff) {
        float rf = clamp01(r) * (n - 1);
        float gf = clamp01(g) * (n - 1);
        float bf = clamp01(b) * (n - 1);
        int r0 = Math.min(n - 1, (int) rf), r1 = Math.min(n - 1, r0 + 1);
        int g0 = Math.min(n - 1, (int) gf), g1 = Math.min(n - 1, g0 + 1);
        int b0 = Math.min(n - 1, (int) bf), b1 = Math.min(n - 1, b0 + 1);
        float dr = rf - r0, dg = gf - g0, db = bf - b0;

        int i000 = ((b0 * n + g0) * n + r0) * 3;
        int i100 = ((b0 * n + g0) * n + r1) * 3;
        int i010 = ((b0 * n + g1) * n + r0) * 3;
        int i110 = ((b0 * n + g1) * n + r1) * 3;
        int i001 = ((b1 * n + g0) * n + r0) * 3;
        int i101 = ((b1 * n + g0) * n + r1) * 3;
        int i011 = ((b1 * n + g1) * n + r0) * 3;
        int i111 = ((b1 * n + g1) * n + r1) * 3;

        for (int ch = 0; ch < 3; ch++) {
            float c00 = data[i000 + ch] + (data[i100 + ch] - data[i000 + ch]) * dr;
            float c10 = data[i010 + ch] + (data[i110 + ch] - data[i010 + ch]) * dr;
            float c01 = data[i001 + ch] + (data[i101 + ch] - data[i001 + ch]) * dr;
            float c11 = data[i011 + ch] + (data[i111 + ch] - data[i011 + ch]) * dr;
            float c0 = c00 + (c10 - c00) * dg;
            float c1 = c01 + (c11 - c01) * dg;
            dst[dstOff + ch] = clamp01(c0 + (c1 - c0) * db);
        }
    }

    // ---- File Import Helper (Copies URI from Android File Picker into Custom Library) ----
    static void importUriAsset(Activity a, int tab, Runnable onImported) {
        String mime = tab == TAB_STICKERS ? "image/*" : (tab == TAB_SFX ? "audio/*" : "*/*");
        LauncherActivity.pickStudioUri(a, mime, LauncherActivity.REQ_STUDIO_PICK_FILE, uri -> {
            new Thread(() -> {
                try {
                    String name = queryName(a, uri);
                    if (name == null || name.trim().isEmpty()) {
                        name = tab == TAB_LUTS ? "custom-lut.cube"
                                : (tab == TAB_FONTS ? "custom-font.ttf"
                                : (tab == TAB_STICKERS ? "sticker.png" : "sfx.mp3"));
                    }
                    name = name.replace('\\', '_').replace('/', '_').trim();
                    String low = name.toLowerCase(Locale.ROOT);
                    File targetDir;
                    if (tab == TAB_LUTS) {
                        if (!low.endsWith(".cube")) name += ".cube";
                        targetDir = lutsDir(a);
                    } else if (tab == TAB_FONTS) {
                        if (!low.endsWith(".ttf") && !low.endsWith(".otf")) name += ".ttf";
                        targetDir = fontsDir(a);
                    } else if (tab == TAB_STICKERS) {
                        if (!low.endsWith(".png") && !low.endsWith(".webp") && !low.endsWith(".jpg") && !low.endsWith(".jpeg")) name += ".png";
                        targetDir = stickersDir(a);
                    } else {
                        if (!low.endsWith(".mp3") && !low.endsWith(".m4a") && !low.endsWith(".wav") && !low.endsWith(".ogg") && !low.endsWith(".aac")) name += ".m4a";
                        targetDir = sfxDir(a);
                    }

                    File dst = new File(targetDir, name);
                    try (InputStream is = a.getContentResolver().openInputStream(uri);
                         FileOutputStream fos = new FileOutputStream(dst)) {
                        if (is == null) throw new IOException("Cannot read selected file");
                        byte[] buf = new byte[32768];
                        for (int n; (n = is.read(buf)) > 0; ) fos.write(buf, 0, n);
                    }

                    // Validate LUT / Font immediately so user gets instant feedback
                    if (tab == TAB_LUTS) {
                        CubeLut parsed = parseCubeFile(dst);
                        synchronized (LUT_CACHE) { LUT_CACHE.put(dst.getAbsolutePath(), parsed); }
                    } else if (tab == TAB_FONTS) {
                        Typeface tf = Typeface.createFromFile(dst);
                        if (tf == null) { dst.delete(); throw new IOException("Invalid TTF/OTF font file"); }
                        synchronized (FONT_CACHE) { FONT_CACHE.put(dst.getAbsolutePath(), tf); }
                    }

                    final String savedName = dst.getName();
                    a.runOnUiThread(() -> {
                        Toast.makeText(a, "Imported to Library: " + savedName, Toast.LENGTH_SHORT).show();
                        if (onImported != null) onImported.run();
                    });
                } catch (Throwable ex) {
                    a.runOnUiThread(() -> Toast.makeText(a, "Import failed: " + ex.getMessage(), Toast.LENGTH_LONG).show());
                }
            }, "ds2-lib-import").start();
        });
    }

    // ---- Saveable JSON Presets (Video, Photo & Audio) ----
    static List<JSONObject> loadPresets(Context c, String kind) {
        List<JSONObject> out = new ArrayList<>();
        File f = new File(rootDir(c), "presets_" + kind + ".json");
        if (!f.isFile()) return out;
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), 1024 * 1024)];
            int n = fis.read(b);
            if (n > 0) {
                JSONArray arr = new JSONArray(new String(b, 0, n, StandardCharsets.UTF_8));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) out.add(o);
                }
            }
        } catch (Throwable ignored) { }
        return out;
    }

    static void savePreset(Context c, String kind, JSONObject obj) {
        List<JSONObject> all = loadPresets(c, kind);
        String name = obj.optString("name", "Preset");
        for (int i = all.size() - 1; i >= 0; i--) {
            if (name.equalsIgnoreCase(all.get(i).optString("name", ""))) all.remove(i);
        }
        all.add(0, obj);
        writePresets(c, kind, all);
    }

    static void deletePreset(Context c, String kind, int idx) {
        List<JSONObject> all = loadPresets(c, kind);
        if (idx >= 0 && idx < all.size()) {
            all.remove(idx);
            writePresets(c, kind, all);
        }
    }

    private static void writePresets(Context c, String kind, List<JSONObject> list) {
        JSONArray arr = new JSONArray();
        for (JSONObject o : list) arr.put(o);
        File f = new File(rootDir(c), "presets_" + kind + ".json");
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(arr.toString(2).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) { }
    }

    static JSONObject encodeVideoPreset(String name, Ds2MediaProcessor.VideoParams p) {
        JSONObject j = new JSONObject();
        try {
            j.put("name", name);
            j.put("lookIdx", p.lookIdx);
            j.put("customLutPath", p.customLutPath != null ? p.customLutPath : "");
            j.put("customLutIntensity", p.customLutIntensity);
            j.put("exposure", p.exposure); j.put("brightness", p.brightness);
            j.put("contrast", p.contrast); j.put("saturation", p.saturation);
            j.put("warmth", p.warmth); j.put("tint", p.tint); j.put("fade", p.fade);
            j.put("vignette", p.vignette); j.put("sharpen", p.sharpen); j.put("blur", p.blur);
            j.put("grain", p.grain); j.put("chromaAb", p.chromaAb);
            j.put("scanlines", p.scanlines); j.put("glitch", p.glitch); j.put("pixelate", p.pixelate);
            j.put("beatShake", p.beatShake); j.put("zoomPulse", p.zoomPulse);
            j.put("flashPulse", p.flashPulse); j.put("prism", p.prism);
            j.put("filmBurn", p.filmBurn); j.put("dreamyGlow", p.dreamyGlow); j.put("radialBlur", p.radialBlur);
            j.put("invert", p.invert); j.put("letterbox", p.letterbox);
        } catch (Throwable ignored) { }
        return j;
    }

    static void applyVideoPreset(JSONObject j, Ds2MediaProcessor.VideoParams p) {
        if (j == null || p == null) return;
        p.lookIdx = j.optInt("lookIdx", 0);
        String lp = j.optString("customLutPath", "");
        p.customLutPath = (!lp.isEmpty() && new File(lp).isFile()) ? lp : null;
        p.customLutIntensity = j.optInt("customLutIntensity", 100);
        p.exposure = j.optInt("exposure", 0); p.brightness = j.optInt("brightness", 0);
        p.contrast = j.optInt("contrast", 100); p.saturation = j.optInt("saturation", 100);
        p.warmth = j.optInt("warmth", 0); p.tint = j.optInt("tint", 0); p.fade = j.optInt("fade", 0);
        p.vignette = j.optInt("vignette", 0); p.sharpen = j.optInt("sharpen", 0); p.blur = j.optInt("blur", 0);
        p.grain = j.optInt("grain", 0); p.chromaAb = j.optInt("chromaAb", 0);
        p.scanlines = j.optInt("scanlines", 0); p.glitch = j.optInt("glitch", 0); p.pixelate = j.optInt("pixelate", 0);
        p.beatShake = j.optInt("beatShake", 0); p.zoomPulse = j.optInt("zoomPulse", 0);
        p.flashPulse = j.optInt("flashPulse", 0); p.prism = j.optInt("prism", 0);
        p.filmBurn = j.optInt("filmBurn", 0); p.dreamyGlow = j.optInt("dreamyGlow", 0); p.radialBlur = j.optInt("radialBlur", 0);
        p.invert = j.optBoolean("invert", false); p.letterbox = j.optBoolean("letterbox", false);
    }

    static JSONObject encodePhotoPreset(String name, Ds2MediaProcessor.PhotoParams p) {
        JSONObject j = new JSONObject();
        try {
            j.put("name", name);
            j.put("look", p.look); j.put("lookIntensity", p.lookIntensity); j.put("lookFade", p.lookFade);
            j.put("customLutPath", p.customLutPath != null ? p.customLutPath : "");
            j.put("customLutIntensity", p.customLutIntensity);
            j.put("exposure", p.exposure); j.put("brightness", p.brightness); j.put("contrast", p.contrast);
            j.put("highlights", p.highlights); j.put("shadows", p.shadows);
            j.put("saturation", p.saturation); j.put("vibrance", p.vibrance);
            j.put("warmth", p.warmth); j.put("tint", p.tint); j.put("clarity", p.clarity);
            j.put("vignette", p.vignette); j.put("grain", p.grain); j.put("bloom", p.bloom);
            j.put("halation", p.halation); j.put("chromaAb", p.chromaAb);
            j.put("letterbox", p.letterbox);
        } catch (Throwable ignored) { }
        return j;
    }

    static void applyPhotoPreset(JSONObject j, Ds2MediaProcessor.PhotoParams p) {
        if (j == null || p == null) return;
        p.look = j.optInt("look", 0); p.lookIntensity = j.optInt("lookIntensity", 100); p.lookFade = j.optInt("lookFade", 0);
        String lp = j.optString("customLutPath", "");
        p.customLutPath = (!lp.isEmpty() && new File(lp).isFile()) ? lp : null;
        p.customLutIntensity = j.optInt("customLutIntensity", 100);
        p.exposure = j.optInt("exposure", 0); p.brightness = j.optInt("brightness", 0); p.contrast = j.optInt("contrast", 100);
        p.highlights = j.optInt("highlights", 0); p.shadows = j.optInt("shadows", 0);
        p.saturation = j.optInt("saturation", 100); p.vibrance = j.optInt("vibrance", 0);
        p.warmth = j.optInt("warmth", 0); p.tint = j.optInt("tint", 0); p.clarity = j.optInt("clarity", 0);
        p.vignette = j.optInt("vignette", 0); p.grain = j.optInt("grain", 0); p.bloom = j.optInt("bloom", 0);
        p.halation = j.optInt("halation", 0); p.chromaAb = j.optInt("chromaAb", 0);
        p.letterbox = j.optBoolean("letterbox", false);
    }

    static JSONObject encodeAudioPreset(String name, Ds2AudioStudioUI.AudioEditParams p) {
        JSONObject j = new JSONObject();
        try {
            j.put("name", name);
            j.put("eq60", p.eq60); j.put("eq230", p.eq230); j.put("eq910", p.eq910);
            j.put("eq3600", p.eq3600); j.put("eq12000", p.eq12000);
            j.put("volume", p.volume); j.put("compressor", p.compressor);
            j.put("noiseGate", p.noiseGate); j.put("stereoWidth", p.stereoWidth);
            j.put("reverb", p.reverb); j.put("normalize", p.normalize);
        } catch (Throwable ignored) { }
        return j;
    }

    static void applyAudioPreset(JSONObject j, Ds2AudioStudioUI.AudioEditParams p) {
        if (j == null || p == null) return;
        p.eq60 = j.optInt("eq60", 0); p.eq230 = j.optInt("eq230", 0); p.eq910 = j.optInt("eq910", 0);
        p.eq3600 = j.optInt("eq3600", 0); p.eq12000 = j.optInt("eq12000", 0);
        p.volume = j.optInt("volume", 100); p.compressor = j.optInt("compressor", 0);
        p.noiseGate = j.optInt("noiseGate", 0); p.stereoWidth = j.optInt("stereoWidth", 100);
        p.reverb = j.optInt("reverb", 0); p.normalize = j.optBoolean("normalize", false);
    }

    static void promptSavePresetName(Activity a, String title, java.util.function.Consumer<String> onName) {
        final EditText et = new EditText(a);
        et.setHint("My Pro Look");
        et.setSingleLine(true);
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("Save", (d, w) -> {
                    String n = et.getText().toString().trim();
                    if (!n.isEmpty() && onName != null) onName.accept(n);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---- Frosted Glass Custom Library Modal ----
    static void openModal(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                          int initialTab, final String presetKind, final LibraryCallbacks cb) {
        final int[] curTab = {Math.max(0, Math.min(TAB_NAMES.length - 1, initialTab))};
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xC804060D);
        scrim.setClickable(true);
        final Runnable close = () -> overlayHost.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(12));
        card.setClickable(true);

        LinearLayout hdr = k.rowLayout();
        hdr.addView(k.title("Volvision Custom Library", 16.5f), k.weight(1));
        TextView closeBtn = miniBtn(k, "Close", false, close);
        hdr.addView(closeBtn, k.wrap());
        card.addView(hdr, k.match());

        final FrameLayout tabHost = new FrameLayout(a);
        card.addView(tabHost, k.gap(k.match(), 8));

        final FrameLayout bodyHost = new FrameLayout(a);
        int bodyH = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.52f);
        card.addView(bodyHost, k.gap(new LinearLayout.LayoutParams(-1, bodyH), 8));

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            tabHost.removeAllViews();
            tabHost.addView(k.subTabs(TAB_NAMES, curTab[0], idx -> { curTab[0] = idx; rebuild[0].run(); }), k.match());

            final int keepScrollY = DsGlassKit.captureHostScrollY(bodyHost);
            bodyHost.removeAllViews();
            LinearLayout col = k.column();
            col.setPadding(0, k.dp(2), k.dp(4), k.dp(8));
            int tab = curTab[0];

            if (tab == TAB_LUTS) {
                col.addView(k.button("+ Import .cube 3D LUT File", true, () -> importUriAsset(a, TAB_LUTS, rebuild[0])), k.match());
                col.addView(k.note("Import any 17x / 33x / 65x .cube 3D LUT (DaVinci, CapCut, Premiere). Works live in Photo & Video Studio!", 4));
                List<File> luts = listLuts(a);
                if (luts.isEmpty()) col.addView(k.note("No custom .cube LUTs imported yet.", 8));
                for (File f : luts) {
                    col.addView(assetRow(k, "palette", niceName(f), Ds2MediaStore.formatSize(f.length()) + " · 3D LUT",
                            cb != null ? () -> { close.run(); cb.onSelectLut(f); } : null,
                            () -> { f.delete(); LUT_CACHE.remove(f.getAbsolutePath()); rebuild[0].run(); }), k.gap(k.match(), 4));
                }
            } else if (tab == TAB_FONTS) {
                col.addView(k.button("+ Import Custom Font (.ttf / .otf)", true, () -> importUriAsset(a, TAB_FONTS, rebuild[0])), k.match());
                col.addView(k.note("Imported fonts appear automatically inside Text > Font & Layout in both Photo & Video Studio.", 4));
                List<File> fonts = listFonts(a);
                if (fonts.isEmpty()) col.addView(k.note("No custom fonts imported yet.", 8));
                for (File f : fonts) {
                    col.addView(assetRow(k, "font", niceName(f), Ds2MediaStore.formatSize(f.length()) + " · Custom Font",
                            cb != null ? () -> { close.run(); cb.onSelectFont(f); } : null,
                            () -> { f.delete(); FONT_CACHE.remove(f.getAbsolutePath()); rebuild[0].run(); }), k.gap(k.match(), 4));
                }
            } else if (tab == TAB_STICKERS) {
                col.addView(k.button("+ Import Sticker / Overlay Image", true, () -> importUriAsset(a, TAB_STICKERS, rebuild[0])), k.match());
                List<File> stks = listStickers(a);
                if (stks.isEmpty()) col.addView(k.note("No custom stickers imported yet.", 8));
                for (File f : stks) {
                    col.addView(assetRow(k, "star", niceName(f), Ds2MediaStore.formatSize(f.length()) + " · Overlay",
                            cb != null ? () -> { close.run(); cb.onSelectSticker(f, niceName(f)); } : null,
                            () -> { f.delete(); rebuild[0].run(); }), k.gap(k.match(), 4));
                }
            } else if (tab == TAB_SFX) {
                col.addView(k.button("+ Import SFX / Audio Clip", true, () -> importUriAsset(a, TAB_SFX, rebuild[0])), k.match());
                List<File> sfxs = listSfx(a);
                if (sfxs.isEmpty()) col.addView(k.note("No custom SFX clips imported yet.", 8));
                for (File f : sfxs) {
                    col.addView(assetRow(k, "music", niceName(f), Ds2MediaStore.formatSize(f.length()) + " · Audio",
                            cb != null ? () -> { close.run(); cb.onSelectSfx(f, niceName(f)); } : null,
                            () -> { f.delete(); rebuild[0].run(); }), k.gap(k.match(), 4));
                }
            } else {
                String[] kinds = presetKind != null ? new String[] {presetKind} : new String[] {"video", "photo", "audio"};
                for (String kind : kinds) {
                    List<JSONObject> ps = loadPresets(a, kind);
                    col.addView(k.section(kind.toUpperCase(Locale.ROOT) + " PRESETS (" + ps.size() + ")"));
                    if (ps.isEmpty()) {
                        col.addView(k.note("Save presets from the Filters / EQ panels to reuse them in 1 tap.", 4));
                    }
                    for (int i = 0; i < ps.size(); i++) {
                        final int pIdx = i;
                        final JSONObject po = ps.get(i);
                        Runnable applyR = null;
                        if (cb != null) {
                            if ("video".equals(kind)) applyR = () -> { close.run(); cb.onApplyVideoPreset(po); };
                            else if ("photo".equals(kind)) applyR = () -> { close.run(); cb.onApplyPhotoPreset(po); };
                            else if ("audio".equals(kind)) applyR = () -> { close.run(); cb.onApplyAudioPreset(po); };
                        }
                        col.addView(assetRow(k, "sparkles", po.optString("name", "Preset"), kind + " preset",
                                applyR, () -> { deletePreset(a, kind, pIdx); rebuild[0].run(); }), k.gap(k.match(), 4));
                    }
                }
            }

            ScrollView sv = k.wrapScrollWithShadows(col);
            bodyHost.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            DsGlassKit.lockScrollY(sv, keepScrollY);
        };
        rebuild[0].run();

        int w = Math.min(k.dp(500), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.72f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
    }

    private static View assetRow(DsGlassKit k, String icon, String title, String sub, Runnable onUse, Runnable onDel) {
        LinearLayout row = k.rowLayout();
        row.setPadding(k.dp(9), k.dp(7), k.dp(9), k.dp(7));
        row.setBackground(k.fill(0x16FFFFFF, 10));
        FrameLayout ic = new FrameLayout(k.ctx);
        ic.setBackground(k.fill(0x2ADFC07A, 8));
        ic.addView(Ds2StudioIcons.view(k.ctx, icon, DsGlassKit.GOLD_BRIGHT, 14),
                new FrameLayout.LayoutParams(k.dp(14), k.dp(14), Gravity.CENTER));
        row.addView(ic, new LinearLayout.LayoutParams(k.dp(28), k.dp(26)));

        LinearLayout txt = k.column();
        TextView nm = k.text(title, 12f, 1, DsGlassKit.BONE);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(nm, k.match());
        TextView sb = k.text(sub, 10f, 0, DsGlassKit.DIM);
        sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(sb, k.match());
        LinearLayout.LayoutParams tlp = k.weight(1); tlp.leftMargin = k.dp(8);
        row.addView(txt, tlp);

        if (onUse != null) {
            row.addView(miniBtn(k, "Use", true, onUse), k.wrap());
            k.clickable(row, onUse);
        }
        View del = Ds2StudioIcons.iconBtn(k, "trash", DsGlassKit.EMBER, 13, 28, 26, 0x1AFFFFFF, 8, onDel);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(k.dp(28), k.dp(26));
        dlp.leftMargin = k.dp(5);
        row.addView(del, dlp);
        return row;
    }

    private static TextView miniBtn(DsGlassKit k, String l, boolean primary, Runnable c) {
        TextView b = k.button(l, primary, c);
        b.setTextSize(10.5f);
        b.setPadding(k.dp(9), k.dp(4), k.dp(9), k.dp(4));
        b.setMinHeight(k.dp(26));
        return b;
    }

    private static String queryName(Context c, Uri uri) {
        if (uri == null) return null;
        try (Cursor cur = c.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return cur.getString(idx);
            }
        } catch (Throwable ignored) { }
        String last = uri.getLastPathSegment();
        if (last != null && last.contains("/")) last = last.substring(last.lastIndexOf('/') + 1);
        return last;
    }

    private static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }
    private static int clamp255(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }
}
