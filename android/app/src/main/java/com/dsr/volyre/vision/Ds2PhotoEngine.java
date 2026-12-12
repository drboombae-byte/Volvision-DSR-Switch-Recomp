package com.dsr.volyre.vision;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Random;

/**
 * Volvision Studio v2 Photo DSP Engine (90+ real parameters):
 *  - Light: Exposure, Brightness, Contrast, Highlights, Shadows, Whites, Blacks, Gamma, Fade, Dehaze,
 *           Input/Output Levels, S-Curve, Highlight Roll-off, Shadow Lift, Clarity, Micro-Structure, HDR Tone Map, Auto-Enhance.
 *  - Color: Saturation, Vibrance, Temp, Tint, Hue, Color Boost, Warm Protect, Sepia,
 *           8-Band Selective HSL (24 channels), RGB Mixer, Highlight/Shadow Split Tone + Balance,
 *           5-Channel B&W Mixer, Bleach Bypass, Cross Process, Invert, Solarize, 8 Duotone Palettes.
 *  - 32 Real Color-Graded Looks (4 categories) w/ Intensity + Look Fade.
 *  - FX: Unsharp Sharpen + Radius, Gaussian/Motion/Radial/Tilt-Shift Blur, Vignette (Amount/Feather/Roundness),
 *        Chromatic Aberration, RGB Split + Angle, Scanlines, VHS Glitch, Pixelate, Halftone, Edge Glow/Sketch,
 *        Posterize, Film Grain (Amount/Size), Oil Smooth, Bloom + Threshold, Orton Dream, Halation, 6 Light Leaks,
 *        Blur-Fit Canvas (5 ratios), 8 Frame Styles (Width/Radius/Color), Cinema Letterbox.
 *  - Geometry: Crop + 9 Aspect Ratios, Mirror Tile, Straighten (-45..45), Rotate 90, Flip H/V, H/V Perspective Keystone, Zoom.
 */
final class Ds2PhotoEngine {
    private Ds2PhotoEngine() { }

    static final String[] LOOK_CATS = {"Souls & Cinema", "Cyber & Neon", "Film Stock", "Vintage & B&W"};
    static final String[] PHOTO_LOOKS = {
            "Original",
            // 1..8: Souls & Cinema
            "Majula Sunset", "Bonfire Ember", "Drangleic Rain", "Iron Keep Molten",
            "Shrine Teal", "Dark Fantasy", "Anamorphic Gold", "Moonlight Cathedral",
            // 9..16: Cyber & Neon
            "Vice Neon", "Cyberpunk", "Synthwave Pink", "Acid Emerald",
            "Electric Cobalt", "Laser Violet", "Vaporwave Haze", "Night Drive",
            // 17..24: Film Stock
            "Portra 400", "Velvia 50", "Cinestill 800T", "Kodachrome 64",
            "Ektar 100", "Fuji Pro 400H", "Gold 200", "Agfa Vista",
            // 25..32: Vintage & B&W
            "Vintage 70s", "Matte Film", "Desert Heat", "Polaroid Warm",
            "Noir High-Key", "Ilford HP5", "Silver Gelatin", "Infrared"
    };

    static final String[] HSL_BAND_NAMES = {"Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta"};
    static final int[] HSL_BAND_COLORS = {
            0xFFFF4D5A, 0xFFFF9640, 0xFFFFDD4A, 0xFF4ADE80,
            0xFF38E8D8, 0xFF4B9BFF, 0xFFA46BFF, 0xFFFF5EC4
    };
    static final float[] HSL_BAND_CENTERS = {0f, 30f, 60f, 120f, 180f, 225f, 275f, 320f};

    static final String[] DUOTONE_NAMES = {
            "Off", "Obsidian Gold", "Cyber Pink/Cyan", "Bonfire Ember", "Emerald Night",
            "Cobalt Sunset", "Crimson Noir", "Violet Dream", "Sepia Ink"
    };
    static final int[][] DUOTONE_PAIRS = {
            {0xFF000000, 0xFFFFFFFF},
            {0xFF0B0E18, 0xFFF3D99B},
            {0xFF190A36, 0xFF4CF4E6},
            {0xFF1A0705, 0xFFFF9B3D},
            {0xFF061B16, 0xFF7BFFBA},
            {0xFF0C1840, 0xFFFFB86C},
            {0xFF120509, 0xFFFF4D6D},
            {0xFF140B29, 0xFFD99BFF},
            {0xFF1F160E, 0xFFEFD6B4}
    };

    static final String[] LIGHT_LEAK_NAMES = {
            "Off", "Warm Corner", "Ember Flare", "Prism Rainbow", "Sunset Burn", "Teal Leak", "Gold Bokeh"
    };

    static final String[] CANVAS_FIT_NAMES = {"Off", "16:9 Wide", "9:16 Vertical", "1:1 Square", "4:5 Portrait", "21:9 Cinema"};
    static final float[] CANVAS_FIT_RATIOS = {0f, 16f / 9f, 9f / 16f, 1f, 4f / 5f, 21f / 9f};

    static final String[] FRAME_LABELS = {
            "None", "White Gallery", "Cinema Black", "Obsidian Gold", "Glass Neon",
            "Polaroid Card", "Double Hairline", "Film Strip"
    };
    static final int[] FRAME_SWATCHES = {
            0xFFF6F6F6, 0xFF080A10, 0xFFDFC07A, 0xFF4ED4C6, 0xFFFF5C77, 0xFF9E7BFF, 0xFF23293A, 0xFFE8D7B9
    };

    static final String[] CROP_LABELS = {
            "Freeform", "16:9 Wide", "21:9 Cinema", "4:3 Classic", "3:2 Photo",
            "1:1 Square", "4:5 Portrait", "9:16 Vertical", "2:3 Poster"
    };
    static final float[] CROP_RATIOS = {
            0f, 16f / 9f, 21f / 9f, 4f / 3f, 3f / 2f, 1f, 4f / 5f, 9f / 16f, 2f / 3f
    };

    static final String[] MIRROR_LABELS = {"Off", "Mirror Horizontal", "Mirror Vertical", "Kaleido Quad"};
    static final String[] EXPORT_RES_LABELS = {"Original Full Res", "4K UHD (2160p)", "2K QHD (1440p)", "1080p Full HD", "720p Compact"};
    static final int[] EXPORT_RES_MAX_H = {0, 2160, 1440, 1080, 720};

    /** Computes histogram percentiles on preview bitmap and sets balanced Auto-Enhance parameters. */
    static void applyAutoEnhance(Bitmap sample, Ds2MediaProcessor.PhotoParams p) {
        if (sample == null) return;
        int w = sample.getWidth(), h = sample.getHeight();
        int step = Math.max(1, Math.min(w, h) / 160);
        int[] hist = new int[256];
        long total = 0, lumSum = 0;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int c = sample.getPixel(x, y);
                int l = (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8;
                hist[l]++;
                lumSum += l;
                total++;
            }
        }
        if (total <= 0) return;
        int p2 = 0, p98 = 255;
        long acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc >= total * 2 / 100) { p2 = i; break; }
        }
        acc = 0;
        for (int i = 255; i >= 0; i--) {
            acc += hist[i];
            if (acc >= total * 2 / 100) { p98 = i; break; }
        }
        int avg = (int) (lumSum / total);
        p.levelBlack = Math.min(45, Math.max(0, p2 - 4));
        p.levelWhite = Math.max(200, Math.min(255, p98 + 4));
        p.exposure = clamp((118 - avg) / 3, -24, 26);
        p.contrast = 110;
        p.highlights = -12;
        p.shadows = 16;
        p.clarity = 18;
        p.vibrance = 18;
        p.sharpen = 16;
    }

    static Bitmap renderPhoto(Bitmap src, Ds2MediaProcessor.PhotoParams p, boolean applyCrop, boolean previewMode) {
        if (src == null) return null;

        // 1. Rotate / Straighten / Flip / Keystone / Zoom
        Bitmap geom = applyGeometry(src, p);
        int ow = geom.getWidth(), oh = geom.getHeight();

        // 2. Crop
        int cx = 0, cy = 0, cw = ow, ch = oh;
        if (applyCrop && (p.cropL > 0.002f || p.cropT > 0.002f || p.cropR < 0.998f || p.cropB < 0.998f)) {
            cx = Math.max(0, Math.min(ow - 2, Math.round(p.cropL * ow)));
            cy = Math.max(0, Math.min(oh - 2, Math.round(p.cropT * oh)));
            int rx = Math.max(cx + 2, Math.min(ow, Math.round(p.cropR * ow)));
            int by = Math.max(cy + 2, Math.min(oh, Math.round(p.cropB * oh)));
            cw = rx - cx;
            ch = by - cy;
        }

        Bitmap out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColorFilter(new ColorMatrixColorFilter(buildBaseMatrix(p)));
        canvas.drawBitmap(geom, new Rect(cx, cy, cx + cw, cy + ch), new Rect(0, 0, cw, ch), paint);
        if (geom != src) geom.recycle();

        // 3. Mirror Tile Effect
        if (p.mirrorMode > 0) {
            applyMirrorTile(out, p.mirrorMode);
        }

        // 4. Pixel DSP Pass (Levels/Curves/LUT + 8-Band HSL + Split Tone + B&W Mixer + Bleach/Cross/Duotone/Solarize/Invert)
        boolean needHsl = p.hasHslEdits();
        boolean needLut = p.highlights != 0 || p.shadows != 0 || p.whites != 0 || p.blacks != 0
                || p.gamma != 100 || p.levelBlack > 0 || p.levelWhite < 255 || p.levelMid != 0
                || p.outBlack > 0 || p.outWhite < 255 || p.sCurve != 0 || p.highlightRolloff > 0
                || p.shadowLift > 0 || p.dehaze != 0 || p.hdrTone > 0 || p.posterize >= 3
                || p.solarize > 0 || p.invertColors || p.hasToneCurveEdits();
        boolean needCube = p.customLutPath != null && !p.customLutPath.isEmpty() && p.customLutIntensity > 0;
        boolean needColorDsp = needHsl || p.colorBoost > 0 || p.warmProtect > 0 || p.sepia > 0
                || p.splitHiStr > 0 || p.splitShStr > 0 || p.bwMode || p.bleachBypass > 0
                || p.crossProcess > 0 || (p.duotoneMode > 0 && p.duotoneStrength > 0)
                || p.lookFade > 0;

        if (needLut || needColorDsp || needCube) {
            int[] px = new int[cw * ch];
            out.getPixels(px, 0, cw, 0, 0, cw, ch);
            if (needLut) applyToneLut(px, p);
            if (needColorDsp) applyColorDsp(px, p, needHsl);
            if (needCube) Ds2CustomLibrary.applyLutToPixels(px, p.customLutPath, p.customLutIntensity);
            out.setPixels(px, 0, cw, 0, 0, cw, ch);
        }

        // 5. Spatial / Convolution FX Pass (Clarity, Structure, Sharpen, Blurs, Bloom, Orton, Halation, Glitch, Grain)
        boolean needSpatial = p.clarity != 0 || p.structure > 0 || p.sharpen > 0 || p.blur > 0
                || p.motionBlur > 0 || p.radialBlur > 0 || p.tiltShift > 0 || p.bloom > 0
                || p.ortonGlow > 0 || p.halation > 0 || p.chromaAb > 0 || p.rgbSplit > 0
                || p.scanlines > 0 || p.vhsGlitch > 0 || p.pixelate > 1 || p.halftone > 0
                || p.sketchEdge > 0 || p.oilSmooth > 0 || p.grain > 0;
        if (needSpatial) {
            int[] px = new int[cw * ch];
            out.getPixels(px, 0, cw, 0, 0, cw, ch);
            float scaleF = previewMode ? Math.max(0.5f, Math.min(1f, cw / 960f)) : Math.max(1f, cw / 960f);

            if (p.oilSmooth > 0) {
                int r = Math.max(1, Math.round((1 + p.oilSmooth / 28f) * scaleF));
                boxBlurInPlace(px, cw, ch, Math.min(r, 6));
            }
            if (p.pixelate > 1) {
                applyPixelate(px, cw, ch, Math.max(2, Math.round(p.pixelate * scaleF)));
            }
            if (p.clarity != 0 || p.structure > 0 || p.localContrast > 0) {
                applyClarityStructure(px, cw, ch, p, scaleF);
            }
            if (p.sharpen > 0) {
                applySharpen(px, cw, ch, p.sharpen, Math.max(1, Math.min(4, p.sharpenRadius)));
            }
            if (p.blur > 0) {
                boxBlurInPlace(px, cw, ch, Math.max(1, Math.min(28, Math.round(p.blur * scaleF))));
            }
            if (p.motionBlur > 0) {
                applyMotionBlur(px, cw, ch, Math.max(1, Math.min(24, Math.round(p.motionBlur * scaleF))), p.motionAngle);
            }
            if (p.radialBlur > 0) {
                applyRadialBlur(px, cw, ch, p.radialBlur);
            }
            if (p.tiltShift > 0) {
                applyTiltShift(px, cw, ch, p.tiltShift, p.tiltShiftY, scaleF);
            }
            if (p.bloom > 0) {
                applyBloom(px, cw, ch, p.bloom, p.bloomThreshold, scaleF);
            }
            if (p.ortonGlow > 0) {
                applyOrton(px, cw, ch, p.ortonGlow, scaleF);
            }
            if (p.halation > 0) {
                applyHalation(px, cw, ch, p.halation, scaleF);
            }
            if (p.chromaAb > 0) {
                applyChromaAb(px, cw, ch, Math.max(1, Math.round(p.chromaAb / 8f * scaleF)));
            }
            if (p.rgbSplit > 0) {
                applyRgbSplit(px, cw, ch, Math.max(1, Math.round(p.rgbSplit * scaleF)), p.rgbSplitAngle);
            }
            if (p.sketchEdge > 0) {
                applySketchEdge(px, cw, ch, p.sketchEdge);
            }
            if (p.halftone > 0) {
                applyHalftone(px, cw, ch, p.halftone, Math.max(4, Math.round(6 * scaleF)));
            }
            if (p.scanlines > 0) {
                applyScanlines(px, cw, ch, p.scanlines);
            }
            if (p.vhsGlitch > 0) {
                applyVhsGlitch(px, cw, ch, p.vhsGlitch, scaleF);
            }
            if (p.grain > 0) {
                applyGrain(px, cw, ch, p.grain, Math.max(1, p.grainSize));
            }
            out.setPixels(px, 0, cw, 0, 0, cw, ch);
        }

        // 6. Canvas Overlays: Ambient Glow, Light Leaks, Vignette, Letterbox
        Canvas c2 = new Canvas(out);
        if (p.ambientGlow > 0) {
            Paint ag = new Paint(Paint.ANTI_ALIAS_FLAG);
            int a = clamp(Math.round(p.ambientGlow * 0.9f), 0, 120);
            ag.setShader(new RadialGradient(cw * 0.5f, ch * 0.45f, Math.max(cw, ch) * 0.65f,
                    Color.argb(a, 255, 224, 168), 0x00000000, Shader.TileMode.CLAMP));
            c2.drawRect(0, 0, cw, ch, ag);
        }
        if (p.lightLeakPreset > 0 && p.lightLeakOpacity > 0) {
            drawLightLeak(c2, cw, ch, p.lightLeakPreset, p.lightLeakOpacity / 100f);
        }
        if (p.vignette != 0) {
            drawVignette(c2, cw, ch, p.vignette, p.vignetteFeather, p.vignetteRoundness);
        }
        if (p.letterbox) {
            int barH = Math.max(0, (ch - Math.round(cw / 2.35f)) / 2);
            if (barH > 0) {
                Paint bp = new Paint();
                bp.setColor(0xFF000000);
                c2.drawRect(0, 0, cw, barH, bp);
                c2.drawRect(0, ch - barH, cw, ch, bp);
            }
        }

        // 6.5 Freehand Draw, Highlighter, Neon Glow, Spot-Blur & Mosaic-Censor Brush Strokes
        if (!p.drawStrokes.isEmpty()) {
            Ds2PhotoDrawOverlayView.renderStrokes(out, p.drawStrokes);
        }

        // 7. Blur-Fit Canvas (e.g., convert 16:9 screenshot into crisp 9:16 or 1:1 with blurred backdrop)
        if (applyCrop && p.canvasFitIdx > 0 && p.canvasFitIdx < CANVAS_FIT_RATIOS.length) {
            out = applyBlurFitCanvas(out, CANVAS_FIT_RATIOS[p.canvasFitIdx], p.canvasBlur);
            cw = out.getWidth();
            ch = out.getHeight();
        }

        // 8. Frame Borders (8 styles + custom width, radius & color)
        if (p.frameStyle > 0) {
            out = applyFrameStyle(out, p);
            cw = out.getWidth();
            ch = out.getHeight();
        }

        // 9. Bake interactive Text & Image Overlay layers on full-resolution export (preview renders them live in Ds2StudioCanvasView!)
        Canvas c3 = new Canvas(out);
        if (!previewMode && (!p.overlayLayers.isEmpty() || !p.textLayers.isEmpty())) {
            Ds2StudioLayers.drawAllLayers(c3, cw, ch, p.textLayers, p.overlayLayers, 0L, false, false);
        }
        if (p.caption != null && !p.caption.trim().isEmpty()) {
            drawCaption(c3, cw, ch, p.caption.trim(), p);
        } else if (p.showWatermark) {
            drawCaption(c3, cw, ch, "VOLVISION · DARK SOULS II", p);
        }

        return out;
    }

    static File exportPhotoWithProgress(File input, File output, Ds2MediaProcessor.PhotoParams p,
                                        Ds2MediaProcessor.Progress cb) throws IOException {
        if (cb != null) cb.onProgress(5, "Decoding full-resolution source…");
        Bitmap src = BitmapFactory.decodeFile(input.getAbsolutePath());
        if (src == null) throw new IOException("Could not decode photo");
        if (cb != null && cb.cancelled()) { src.recycle(); throw new IOException("Export cancelled"); }

        Bitmap out = null;
        try {
            if (cb != null) cb.onProgress(30, "Rendering Studio grade, HSL & FX…");
            out = renderPhoto(src, p, true, false);
            if (cb != null && cb.cancelled()) throw new IOException("Export cancelled");

            // Optional export resolution cap
            int maxH = p.exportResIdx >= 0 && p.exportResIdx < EXPORT_RES_MAX_H.length ? EXPORT_RES_MAX_H[p.exportResIdx] : 0;
            if (maxH > 0 && out.getHeight() > maxH) {
                if (cb != null) cb.onProgress(68, "Scaling to " + maxH + "p…");
                int nw = Math.max(2, Math.round(out.getWidth() * (maxH / (float) out.getHeight())));
                Bitmap scaled = Bitmap.createScaledBitmap(out, nw, maxH, true);
                if (scaled != out) { out.recycle(); out = scaled; }
            }

            if (cb != null) cb.onProgress(82, "Encoding " + Ds2MediaProcessor.photoExt(p.formatIdx).toUpperCase() + "…");
            File parent = output.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            File tmp = new File(output.getAbsolutePath() + ".part");
            Bitmap.CompressFormat fmt = p.formatIdx == 1 ? Bitmap.CompressFormat.JPEG
                    : (p.formatIdx == 2 ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.PNG);
            int q = p.formatIdx == 0 ? 100 : clamp(p.exportQuality, 50, 100);
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                out.compress(fmt, q, fos);
                fos.getFD().sync();
            }
            if (cb != null && cb.cancelled()) { tmp.delete(); throw new IOException("Export cancelled"); }
            if (output.exists()) output.delete();
            if (!tmp.renameTo(output)) throw new IOException("Could not save edited photo");
            if (cb != null) cb.onProgress(100, "Export complete!");
            return output;
        } finally {
            if (out != null && out != src && !out.isRecycled()) out.recycle();
            if (!src.isRecycled()) src.recycle();
        }
    }

    // ---- Geometry (Rotate, Straighten, Flip, Keystone Tilt, Zoom) ----
    private static Bitmap applyGeometry(Bitmap src, Ds2MediaProcessor.PhotoParams p) {
        int w = src.getWidth(), h = src.getHeight();
        float totalRot = p.rotateDeg + p.straightenDeg;
        boolean hasTilt = p.tiltH != 0 || p.tiltV != 0;
        boolean hasZoom = p.canvasZoom > 100;
        if (Math.abs(totalRot) < 0.01f && !p.flipH && !p.flipV && !hasTilt && !hasZoom) return src;

        Bitmap cur = src;
        if (Math.abs(totalRot) > 0.01f || p.flipH || p.flipV) {
            Matrix m = new Matrix();
            if (Math.abs(totalRot) > 0.01f) m.postRotate(totalRot);
            if (p.flipH || p.flipV) m.postScale(p.flipH ? -1f : 1f, p.flipV ? -1f : 1f);
            cur = Bitmap.createBitmap(src, 0, 0, w, h, m, true);
        }
        if (hasTilt || hasZoom) {
            int tw = cur.getWidth(), th = cur.getHeight();
            Bitmap dst = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(dst);
            Matrix pm = new Matrix();
            if (hasTilt) {
                float dx = (p.tiltH / 100f) * tw * 0.22f;
                float dy = (p.tiltV / 100f) * th * 0.22f;
                float[] sPts = {0, 0, tw, 0, tw, th, 0, th};
                float[] dPts = {
                        Math.max(0, dx), Math.max(0, dy),
                        tw - Math.max(0, dx), Math.max(0, -dy),
                        tw - Math.max(0, -dx), th - Math.max(0, -dy),
                        Math.max(0, -dx), th - Math.max(0, dy)
                };
                pm.setPolyToPoly(sPts, 0, dPts, 0, 4);
            }
            if (hasZoom) {
                float z = p.canvasZoom / 100f;
                pm.postScale(z, z, tw * 0.5f, th * 0.5f);
            }
            Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(cur, pm, pt);
            if (cur != src) cur.recycle();
            cur = dst;
        }
        return cur;
    }

    private static void applyMirrorTile(Bitmap bmp, int mode) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        if (mode == 1 || mode == 3) {
            int hw = w / 2;
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < hw; x++) px[row + (w - 1 - x)] = px[row + x];
            }
        }
        if (mode == 2 || mode == 3) {
            int hh = h / 2;
            for (int y = 0; y < hh; y++) {
                System.arraycopy(px, y * w, px, (h - 1 - y) * w, w);
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h);
    }

    // ---- Base ColorMatrix (32 Looks + Saturation/Vibrance + Hue + Exposure/Contrast/Warmth/Tint/RGB) ----
    static ColorMatrix buildBaseMatrix(Ds2MediaProcessor.PhotoParams p) {
        ColorMatrix cm = new ColorMatrix();
        if (p.look > 0 && p.lookIntensity > 0) {
            ColorMatrix lk = lookMatrix32(p.look);
            float t = p.lookIntensity / 100f;
            float[] arr = lk.getArray();
            float[] id = {1,0,0,0,0, 0,1,0,0,0, 0,0,1,0,0, 0,0,0,1,0};
            for (int i = 0; i < 20; i++) arr[i] = id[i] + (arr[i] - id[i]) * t;
            cm.postConcat(new ColorMatrix(arr));
        }

        float sat = (p.saturation / 100f) * (1f + p.vibrance * 0.0045f);
        if (Math.abs(sat - 1f) > 0.005f) {
            ColorMatrix sm = new ColorMatrix();
            sm.setSaturation(Math.max(0f, sat));
            cm.postConcat(sm);
        }

        if (p.hue != 0) {
            double rad = Math.toRadians(p.hue);
            float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
            float lr = 0.213f, lg = 0.715f, lb = 0.072f;
            cm.postConcat(new ColorMatrix(new float[] {
                    lr + cos * (1 - lr) + sin * (-lr), lg + cos * (-lg) + sin * (-lg), lb + cos * (-lb) + sin * (1 - lb), 0, 0,
                    lr + cos * (-lr) + sin * (0.143f), lg + cos * (1 - lg) + sin * (0.140f), lb + cos * (-lb) + sin * (-0.283f), 0, 0,
                    lr + cos * (-lr) + sin * (-(1 - lr)), lg + cos * (-lg) + sin * (lg), lb + cos * (1 - lb) + sin * (lb), 0, 0,
                    0, 0, 0, 1, 0}));
        }

        float expScale = (float) Math.pow(2.0, p.exposure / 65.0);
        float c = (p.contrast / 100f) * expScale;
        float lift = p.fade * 0.35f;
        float t = 128f * (1f - (p.contrast / 100f)) + p.brightness * 1.35f + lift;
        float rScale = (p.redGain / 100f) * (1f + p.warmth * 0.0042f) * (1f + p.tint * 0.002f);
        float gScale = (p.greenGain / 100f) * (1f - p.tint * 0.0036f);
        float bScale = (p.blueGain / 100f) * (1f - p.warmth * 0.0042f) * (1f + p.tint * 0.002f);
        cm.postConcat(new ColorMatrix(new float[] {
                c * rScale, 0, 0, 0, t,
                0, c * gScale, 0, 0, t,
                0, 0, c * bScale, 0, t,
                0, 0, 0, 1, 0}));
        return cm;
    }

    private static ColorMatrix lookMatrix32(int look) {
        ColorMatrix lk = new ColorMatrix();
        switch (look) {
            // 1..8: Souls & Cinema
            case 1: lk.set(new float[] {1.14f,0.06f,0,0,7, 0,1.05f,0,0,2, 0,0,0.86f,0,-6, 0,0,0,1,0}); break; // Majula Sunset
            case 2: lk.set(new float[] {1.26f,0.08f,0,0,10, 0.04f,0.96f,0,0,-4, 0,0,0.72f,0,-14, 0,0,0,1,0}); break; // Bonfire Ember
            case 3: lk.set(new float[] {0.84f,0.02f,0.04f,0,-8, 0,0.95f,0.06f,0,-4, 0.04f,0.08f,1.18f,0,6, 0,0,0,1,0}); break; // Drangleic Rain
            case 4: lk.set(new float[] {1.30f,0.05f,-0.04f,0,8, 0.05f,0.90f,0,0,-6, -0.02f,0,0.68f,0,-12, 0,0,0,1,0}); break; // Iron Keep Molten
            case 5: lk.set(new float[] {1.08f,0.02f,-0.04f,0,-4, 0,1.03f,0.04f,0,-2, -0.04f,0.06f,1.15f,0,6, 0,0,0,1,0}); break; // Shrine Teal
            case 6: lk.setSaturation(0.62f); lk.postConcat(new ColorMatrix(new float[] {1.16f,0,0,0,-14, 0,1.12f,0,0,-12, 0,0.04f,1.20f,0,-8, 0,0,0,1,0})); break; // Dark Fantasy
            case 7: lk.set(new float[] {1.18f,0.06f,-0.02f,0,-4, 0.02f,1.06f,0,0,-2, -0.04f,0.04f,0.94f,0,4, 0,0,0,1,0}); break; // Anamorphic Gold
            case 8: lk.set(new float[] {0.82f,0,0.06f,0,-10, 0.02f,0.98f,0.08f,0,-2, 0.06f,0.12f,1.28f,0,10, 0,0,0,1,0}); break; // Moonlight Cathedral
            // 9..16: Cyber & Neon
            case 9: lk.set(new float[] {1.18f,0,0.12f,0,4, 0,0.94f,0.08f,0,0, 0.08f,0.04f,1.24f,0,10, 0,0,0,1,0}); break; // Vice Neon
            case 10: lk.set(new float[] {1.24f,-0.04f,0.14f,0,-8, -0.02f,1.06f,0.10f,0,-6, 0.14f,0.04f,1.30f,0,8, 0,0,0,1,0}); break; // Cyberpunk
            case 11: lk.set(new float[] {1.28f,0,0.16f,0,8, 0,0.88f,0.10f,0,-4, 0.14f,0,1.22f,0,12, 0,0,0,1,0}); break; // Synthwave Pink
            case 12: lk.set(new float[] {0.74f,0.06f,0,0,-6, 0.06f,1.26f,0.04f,0,5, 0,0.06f,0.82f,0,-6, 0,0,0,1,0}); break; // Acid Emerald
            case 13: lk.set(new float[] {0.82f,0,0.06f,0,-6, 0.02f,1.02f,0.08f,0,0, 0.04f,0.10f,1.34f,0,14, 0,0,0,1,0}); break; // Electric Cobalt
            case 14: lk.set(new float[] {1.16f,-0.04f,0.18f,0,4, 0,0.86f,0.12f,0,-4, 0.18f,0,1.30f,0,14, 0,0,0,1,0}); break; // Laser Violet
            case 15: lk.set(new float[] {1.06f,0.04f,0.12f,0,18, 0.04f,0.96f,0.08f,0,12, 0.12f,0.08f,1.14f,0,22, 0,0,0,1,0}); break; // Vaporwave Haze
            case 16: lk.set(new float[] {0.92f,0.04f,0.06f,0,-14, 0,1.04f,0.08f,0,-10, 0.04f,0.12f,1.24f,0,2, 0,0,0,1,0}); break; // Night Drive
            // 17..24: Film Stock
            case 17: lk.set(new float[] {1.06f,0.04f,0,0,8, 0.01f,1.03f,0.01f,0,6, 0,0.03f,0.95f,0,8, 0,0,0,1,0}); break; // Portra 400
            case 18: lk.setSaturation(1.42f); lk.postConcat(new ColorMatrix(new float[] {1.10f,0,0,0,-8, 0,1.10f,0,0,-8, 0,0,1.12f,0,-6, 0,0,0,1,0})); break; // Velvia 50
            case 19: lk.set(new float[] {1.04f,0.02f,0.04f,0,-2, 0,1.04f,0.05f,0,2, 0.02f,0.08f,1.16f,0,8, 0,0,0,1,0}); break; // Cinestill 800T
            case 20: lk.set(new float[] {1.16f,0.05f,-0.02f,0,2, 0.02f,1.04f,0,0,0, -0.02f,0.02f,0.88f,0,-4, 0,0,0,1,0}); break; // Kodachrome 64
            case 21: lk.setSaturation(1.28f); lk.postConcat(new ColorMatrix(new float[] {1.12f,0.03f,0,0,-2, 0,1.04f,0,0,-2, 0,0,1.02f,0,-4, 0,0,0,1,0})); break; // Ektar 100
            case 22: lk.set(new float[] {0.96f,0.03f,0.02f,0,10, 0.02f,1.04f,0.02f,0,10, 0.02f,0.05f,1.02f,0,12, 0,0,0,1,0}); break; // Fuji Pro 400H
            case 23: lk.set(new float[] {1.14f,0.08f,0,0,8, 0.03f,1.04f,0,0,4, 0,0.02f,0.84f,0,-4, 0,0,0,1,0}); break; // Gold 200
            case 24: lk.set(new float[] {1.10f,0.04f,0,0,4, 0.02f,1.08f,0,0,4, 0.04f,0.02f,0.96f,0,2, 0,0,0,1,0}); break; // Agfa Vista
            // 25..32: Vintage & B&W
            case 25: lk.set(new float[] {0.96f,0.16f,0.05f,0,12, 0.04f,0.92f,0.04f,0,7, 0,0.06f,0.74f,0,2, 0,0,0,1,0}); break; // Vintage 70s
            case 26: lk.set(new float[] {0.88f,0,0,0,24, 0,0.88f,0,0,22, 0,0,0.88f,0,26, 0,0,0,1,0}); break; // Matte Film
            case 27: lk.set(new float[] {1.22f,0.06f,0,0,8, 0.02f,1.04f,0,0,2, 0,0,0.76f,0,-10, 0,0,0,1,0}); break; // Desert Heat
            case 28: lk.set(new float[] {1.02f,0.08f,0.02f,0,16, 0.04f,1.00f,0.02f,0,12, 0.04f,0.04f,0.84f,0,10, 0,0,0,1,0}); break; // Polaroid Warm
            case 29: lk.setSaturation(0f); lk.postConcat(new ColorMatrix(new float[] {1.38f,0,0,0,-38, 0,1.38f,0,0,-38, 0,0,1.38f,0,-38, 0,0,0,1,0})); break; // Noir High-Key
            case 30: lk.setSaturation(0f); lk.postConcat(new ColorMatrix(new float[] {1.18f,0,0,0,-10, 0,1.18f,0,0,-10, 0,0,1.18f,0,-10, 0,0,0,1,0})); break; // Ilford HP5
            case 31: lk.setSaturation(0f); lk.postConcat(new ColorMatrix(new float[] {1.12f,0,0,0,10, 0,1.10f,0,0,8, 0,0,1.04f,0,4, 0,0,0,1,0})); break; // Silver Gelatin
            case 32: lk.set(new float[] {0.2f,1.1f,-0.2f,0,0, 0.7f,0.2f,0.1f,0,0, -0.1f,0.1f,1.1f,0,0, 0,0,0,1,0}); break; // Infrared
            default: break;
        }
        return lk;
    }

    // ---- Tone LUT Pass (Levels, Curves, Highlights, Shadows, Whites, Blacks, Gamma, Dehaze, HDR, Posterize, Solarize, Invert) ----
    private static void applyToneLut(int[] px, Ds2MediaProcessor.PhotoParams p) {
        int[] lut = new int[256];
        float invGamma = 100f / Math.max(10f, p.gamma);
        float inB = p.levelBlack / 255f;
        float inW = Math.max(inB + 0.05f, p.levelWhite / 255f);
        float midExp = (float) Math.pow(2.0, -p.levelMid / 60.0);
        float outB = p.outBlack / 255f;
        float outW = Math.max(outB + 0.05f, p.outWhite / 255f);
        float hi = p.highlights / 100f;
        float sh = p.shadows / 100f;
        float wh = p.whites / 100f;
        float bl = p.blacks / 100f;
        float sc = p.sCurve / 100f;
        float roll = p.highlightRolloff / 100f;
        float slift = p.shadowLift / 100f;
        float dehaze = p.dehaze / 100f;
        float hdr = p.hdrTone / 100f;
        int steps = p.posterize >= 3 ? p.posterize : 0;
        float sol = p.solarize / 100f;

        for (int i = 0; i < 256; i++) {
            float v = i / 255f;
            // Input levels
            v = (v - inB) / (inW - inB);
            if (v < 0f) v = 0f; else if (v > 1f) v = 1f;
            if (p.levelMid != 0) v = (float) Math.pow(v, midExp);

            // Dehaze (expands contrast and deepens darks)
            if (dehaze != 0f) {
                v = (v - 0.14f * dehaze) / Math.max(0.4f, 1f - 0.22f * dehaze);
                if (v < 0f) v = 0f; else if (v > 1f) v = 1f;
            }
            // Gamma
            if (p.gamma != 100) v = (float) Math.pow(v, invGamma);
            // Shadows & Highlights
            if (sh != 0f) v += sh * 0.34f * (1f - v) * (1f - v) * (float) Math.sqrt(Math.max(0.001f, v));
            if (hi != 0f) v += hi * 0.34f * v * v * (1f - v * 0.45f);
            // Whites & Blacks
            if (wh != 0f && v > 0.55f) {
                float t = (v - 0.55f) / 0.45f;
                v += wh * 0.26f * t * t;
            }
            if (bl != 0f && v < 0.45f) {
                float t = (0.45f - v) / 0.45f;
                v += bl * 0.22f * t * t;
            }
            // S-Curve
            if (sc != 0f) {
                float s = v * v * (3f - 2f * v);
                v = v + (s - v) * sc * 0.85f;
            }
            // 5-Point Interactive Tone Curve Spline
            if (p.hasToneCurveEdits()) {
                v = Ds2ToneCurveView.evalCurve(p.toneCurveY, Math.max(0f, Math.min(1f, v)) * 255f) / 255f;
            }
            // Highlight Roll-off (soft film shoulder) & Shadow Lift
            if (roll > 0f && v > 0.65f) {
                float excess = (v - 0.65f) / 0.35f;
                v = 0.65f + 0.35f * (excess / (1f + excess * roll * 0.9f));
            }
            if (slift > 0f) {
                v = slift * 0.16f + v * (1f - slift * 0.16f);
            }
            // HDR Tone Map (boosts shadow visibility & tames highlights)
            if (hdr > 0f) {
                float mapped = (float) Math.pow(Math.max(0f, Math.min(1f, v)), 1f - hdr * 0.26f);
                mapped = mapped + (mapped * mapped * (3f - 2f * mapped) - mapped) * (0.28f * hdr);
                v = v + (mapped - v) * hdr;
            }
            // Output levels
            v = outB + Math.max(0f, Math.min(1f, v)) * (outW - outB);
            if (v < 0f) v = 0f; else if (v > 1f) v = 1f;

            // Solarize
            if (sol > 0f) {
                float sv = v > 0.5f ? (1f - v) * 2f : v * 2f;
                v = v + (sv - v) * sol;
            }
            if (p.invertColors) v = 1f - v;
            int iv = clamp(Math.round(v * 255f), 0, 255);
            if (steps >= 3) iv = Math.round((iv / 255f) * (steps - 1)) * 255 / (steps - 1);
            lut[i] = iv;
        }
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            px[i] = (c & 0xFF000000) | (lut[(c >> 16) & 255] << 16) | (lut[(c >> 8) & 255] << 8) | lut[c & 255];
        }
    }

    // ---- Color DSP Pass (8-Band Selective HSL, Split Toning, B&W Mixer, Bleach Bypass, Cross Process, Duotone, Sepia) ----
    private static void applyColorDsp(int[] px, Ds2MediaProcessor.PhotoParams p, boolean needHsl) {
        float hiR = 0, hiG = 0, hiB = 0, shR = 0, shG = 0, shB = 0;
        if (p.splitHiStr > 0) {
            int c = Color.HSVToColor(new float[] {p.splitHiHue, 0.85f, 1f});
            hiR = ((c >> 16) & 255) / 255f - 0.5f;
            hiG = ((c >> 8) & 255) / 255f - 0.5f;
            hiB = (c & 255) / 255f - 0.5f;
        }
        if (p.splitShStr > 0) {
            int c = Color.HSVToColor(new float[] {p.splitShHue, 0.85f, 1f});
            shR = ((c >> 16) & 255) / 255f - 0.5f;
            shG = ((c >> 8) & 255) / 255f - 0.5f;
            shB = (c & 255) / 255f - 0.5f;
        }
        float hiS = p.splitHiStr / 100f * 0.48f;
        float shS = p.splitShStr / 100f * 0.48f;
        float splitPivot = 0.5f - (p.splitBalance / 250f);

        float boost = p.colorBoost / 100f;
        float warmProt = p.warmProtect / 100f;
        float sep = p.sepia / 100f;
        float bleach = p.bleachBypass / 100f;
        float cross = p.crossProcess / 100f;
        float fadeAmt = p.lookFade / 100f;

        boolean useDuo = p.duotoneMode > 0 && p.duotoneMode < DUOTONE_PAIRS.length && p.duotoneStrength > 0;
        float duoStr = p.duotoneStrength / 100f;
        int d0 = useDuo ? DUOTONE_PAIRS[p.duotoneMode][0] : 0;
        int d1 = useDuo ? DUOTONE_PAIRS[p.duotoneMode][1] : 0;
        float d0r = (d0 >> 16) & 255, d0g = (d0 >> 8) & 255, d0b = d0 & 255;
        float d1r = (d1 >> 16) & 255, d1g = (d1 >> 8) & 255, d1b = d1 & 255;

        float[] hsv = new float[3];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = c & 0xFF000000;
            float r = ((c >> 16) & 255) / 255f;
            float g = ((c >> 8) & 255) / 255f;
            float b = (c & 255) / 255f;

            // 8-Band Selective HSL (smooth cosine falloff across neighboring hue centers)
            if (needHsl || boost > 0f || warmProt > 0f) {
                Color.RGBToHSV(clamp(Math.round(r * 255f), 0, 255),
                        clamp(Math.round(g * 255f), 0, 255),
                        clamp(Math.round(b * 255f), 0, 255), hsv);
                if (needHsl && hsv[1] > 0.03f) {
                    float h = hsv[0];
                    float dh = 0f, ds = 0f, dl = 0f;
                    for (int band = 0; band < 8; band++) {
                        int bh = p.hslHue[band], bs = p.hslSat[band], bl = p.hslLum[band];
                        if (bh == 0 && bs == 0 && bl == 0) continue;
                        float dist = Math.abs(h - HSL_BAND_CENTERS[band]);
                        if (dist > 180f) dist = 360f - dist;
                        if (dist < 42f) {
                            float w = 0.5f * (1f + (float) Math.cos(dist * Math.PI / 42.0));
                            dh += bh * w;
                            ds += bs * w;
                            dl += bl * w;
                        }
                    }
                    hsv[0] = (hsv[0] + dh + 360f) % 360f;
                    hsv[1] = Math.max(0f, Math.min(1f, hsv[1] * (1f + ds / 100f)));
                    hsv[2] = Math.max(0f, Math.min(1f, hsv[2] + (dl / 220f) * (0.25f + 0.75f * hsv[1])));
                }
                if (boost > 0f) {
                    float satGain = (1f - hsv[1]) * boost * 0.55f;
                    if (warmProt > 0f && hsv[0] >= 12f && hsv[0] <= 52f) satGain *= (1f - warmProt * 0.75f);
                    hsv[1] = Math.min(1f, hsv[1] + satGain);
                }
                int rgb = Color.HSVToColor(hsv);
                r = ((rgb >> 16) & 255) / 255f;
                g = ((rgb >> 8) & 255) / 255f;
                b = (rgb & 255) / 255f;
            }

            float lum = 0.2126f * r + 0.7152f * g + 0.0722f * b;

            // Split Toning
            if (hiS > 0f || shS > 0f) {
                float hw = Math.max(0f, Math.min(1f, (lum - splitPivot) / Math.max(0.15f, 1f - splitPivot)));
                float sw = Math.max(0f, Math.min(1f, (splitPivot - lum) / Math.max(0.15f, splitPivot)));
                r += hiR * hiS * hw + shR * shS * sw;
                g += hiG * hiS * hw + shG * shS * sw;
                b += hiB * hiS * hw + shB * shS * sw;
            }

            // Cross Process (cinematic cyan/green shadows, warm magenta/gold highlights)
            if (cross > 0f) {
                float cr = r + cross * (0.14f * lum - 0.05f);
                float cg = g + cross * (0.06f * (1f - Math.abs(lum - 0.5f) * 2f));
                float cb = b + cross * (0.16f * (1f - lum) - 0.06f);
                r = cr; g = cg; b = cb;
            }

            // Bleach Bypass (desaturated high-contrast overlay with luminance)
            if (bleach > 0f) {
                float ov = lum < 0.5f ? (2f * lum * lum) : (1f - 2f * (1f - lum) * (1f - lum));
                r = r + ((ov * 0.65f + r * 0.35f) - r) * bleach;
                g = g + ((ov * 0.65f + g * 0.35f) - g) * bleach;
                b = b + ((ov * 0.65f + b * 0.35f) - b) * bleach;
            }

            // Sepia
            if (sep > 0f) {
                float sr = r * 0.393f + g * 0.769f + b * 0.189f;
                float sg = r * 0.349f + g * 0.686f + b * 0.168f;
                float sb = r * 0.272f + g * 0.534f + b * 0.131f;
                r += (sr - r) * sep;
                g += (sg - g) * sep;
                b += (sb - b) * sep;
            }

            // 5-Channel Monochrome B&W Mixer
            if (p.bwMode) {
                float yMix = Math.min(r, g);
                float cMix = Math.min(g, b);
                float bw = (r * (p.bwRed / 100f) * 0.30f
                        + g * (p.bwGreen / 100f) * 0.59f
                        + b * (p.bwBlue / 100f) * 0.11f
                        + yMix * ((p.bwYellow - 100) / 260f)
                        + cMix * ((p.bwCyan - 100) / 260f));
                r = bw; g = bw; b = bw;
            }

            // Duotone Mapping
            if (useDuo) {
                float dlum = Math.max(0f, Math.min(1f, 0.2126f * r + 0.7152f * g + 0.0722f * b));
                float dr = (d0r + (d1r - d0r) * dlum) / 255f;
                float dg = (d0g + (d1g - d0g) * dlum) / 255f;
                float db = (d0b + (d1b - d0b) * dlum) / 255f;
                r += (dr - r) * duoStr;
                g += (dg - g) * duoStr;
                b += (db - b) * duoStr;
            }

            // Look Matte Fade
            if (fadeAmt > 0f) {
                float lift = fadeAmt * 0.18f;
                r = lift + r * (1f - lift * 0.7f);
                g = lift + g * (1f - lift * 0.7f);
                b = lift + b * (1f - lift * 0.7f);
            }

            px[i] = a
                    | (clamp(Math.round(r * 255f), 0, 255) << 16)
                    | (clamp(Math.round(g * 255f), 0, 255) << 8)
                    | clamp(Math.round(b * 255f), 0, 255);
        }
    }

    // ---- Spatial & Stylize FX ----
    private static void applyClarityStructure(int[] px, int w, int h, Ds2MediaProcessor.PhotoParams p, float scaleF) {
        int[] blurred = px.clone();
        int radius = Math.max(2, Math.min(12, Math.round((p.clarity != 0 ? 6f : 3f) * scaleF)));
        boxBlurInPlace(blurred, w, h, radius);
        float amt = (p.clarity * 0.011f) + (p.structure * 0.0085f) + (p.localContrast * 0.007f);
        for (int i = 0; i < px.length; i++) {
            int c = px[i], b = blurred[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
            int br = (b >> 16) & 255, bg = (b >> 8) & 255, bbl = b & 255;
            int lum = (r * 77 + g * 150 + bl * 29) >> 8;
            // Midtone mask keeps highlights/blacks clean without harsh halos
            float midW = 1f - Math.abs(lum - 128f) / 148f;
            if (midW < 0.25f) midW = 0.25f;
            float k = amt * midW;
            int nr = clamp(Math.round(r + (r - br) * k), 0, 255);
            int ng = clamp(Math.round(g + (g - bg) * k), 0, 255);
            int nb = clamp(Math.round(bl + (bl - bbl) * k), 0, 255);
            px[i] = (c & 0xFF000000) | (nr << 16) | (ng << 8) | nb;
        }
    }

    private static void applySharpen(int[] px, int w, int h, int amount, int radius) {
        int[] blurred = px.clone();
        boxBlurInPlace(blurred, w, h, radius);
        float k = amount / 42f;
        for (int i = 0; i < px.length; i++) {
            int c = px[i], b = blurred[i];
            int r = clamp(Math.round(((c >> 16) & 255) + (((c >> 16) & 255) - ((b >> 16) & 255)) * k), 0, 255);
            int g = clamp(Math.round(((c >> 8) & 255) + (((c >> 8) & 255) - ((b >> 8) & 255)) * k), 0, 255);
            int bl = clamp(Math.round((c & 255) + ((c & 255) - (b & 255)) * k), 0, 255);
            px[i] = (c & 0xFF000000) | (r << 16) | (g << 8) | bl;
        }
    }

    static void boxBlurInPlace(int[] px, int w, int h, int r) {
        if (r < 1 || w < 3 || h < 3) return;
        int[] tmp = new int[w * h];
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w, sr = 0, sg = 0, sb = 0;
            for (int x = -r; x <= r; x++) {
                int c = px[row + clamp(x, 0, w - 1)];
                sr += (c >> 16) & 255; sg += (c >> 8) & 255; sb += c & 255;
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int cOut = px[row + clamp(x - r, 0, w - 1)];
                int cIn = px[row + clamp(x + r + 1, 0, w - 1)];
                sr += ((cIn >> 16) & 255) - ((cOut >> 16) & 255);
                sg += ((cIn >> 8) & 255) - ((cOut >> 8) & 255);
                sb += (cIn & 255) - (cOut & 255);
            }
        }
        for (int x = 0; x < w; x++) {
            int sr = 0, sg = 0, sb = 0;
            for (int y = -r; y <= r; y++) {
                int c = tmp[clamp(y, 0, h - 1) * w + x];
                sr += (c >> 16) & 255; sg += (c >> 8) & 255; sb += c & 255;
            }
            for (int y = 0; y < h; y++) {
                px[y * w + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int cOut = tmp[clamp(y - r, 0, h - 1) * w + x];
                int cIn = tmp[clamp(y + r + 1, 0, h - 1) * w + x];
                sr += ((cIn >> 16) & 255) - ((cOut >> 16) & 255);
                sg += ((cIn >> 8) & 255) - ((cOut >> 8) & 255);
                sb += (cIn & 255) - (cOut & 255);
            }
        }
    }

    private static void applyMotionBlur(int[] px, int w, int h, int len, int angleDeg) {
        int[] src = px.clone();
        double rad = Math.toRadians(angleDeg);
        float dx = (float) Math.cos(rad), dy = (float) Math.sin(rad);
        int samples = Math.min(13, Math.max(5, len));
        int half = samples / 2;
        float step = len / (float) Math.max(1, half);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int sr = 0, sg = 0, sb = 0;
                for (int s = -half; s <= half; s++) {
                    int sx = clamp(Math.round(x + dx * s * step), 0, w - 1);
                    int sy = clamp(Math.round(y + dy * s * step), 0, h - 1);
                    int c = src[sy * w + sx];
                    sr += (c >> 16) & 255; sg += (c >> 8) & 255; sb += c & 255;
                }
                int cnt = half * 2 + 1;
                px[row + x] = 0xFF000000 | ((sr / cnt) << 16) | ((sg / cnt) << 8) | (sb / cnt);
            }
        }
    }

    private static void applyRadialBlur(int[] px, int w, int h, int strength) {
        int[] src = px.clone();
        float cx = w * 0.5f, cy = h * 0.5f;
        float amt = (strength / 100f) * 0.14f;
        final int taps = 7;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            float dy = y - cy;
            for (int x = 0; x < w; x++) {
                float dx = x - cx;
                int sr = 0, sg = 0, sb = 0;
                for (int t = 0; t < taps; t++) {
                    float f = 1f - (t / (float) (taps - 1)) * amt;
                    int sx = clamp(Math.round(cx + dx * f), 0, w - 1);
                    int sy = clamp(Math.round(cy + dy * f), 0, h - 1);
                    int c = src[sy * w + sx];
                    sr += (c >> 16) & 255; sg += (c >> 8) & 255; sb += c & 255;
                }
                px[row + x] = 0xFF000000 | ((sr / taps) << 16) | ((sg / taps) << 8) | (sb / taps);
            }
        }
    }

    private static void applyTiltShift(int[] px, int w, int h, int strength, int bandYPct, float scaleF) {
        int[] blurred = px.clone();
        int rad = Math.max(2, Math.min(18, Math.round((strength / 8f) * scaleF)));
        boxBlurInPlace(blurred, w, h, rad);
        float centerY = (bandYPct / 100f) * h;
        float clearHalf = h * 0.14f;
        float feather = h * 0.22f;
        for (int y = 0; y < h; y++) {
            float d = Math.abs(y - centerY) - clearHalf;
            if (d <= 0f) continue;
            float t = Math.min(1f, d / Math.max(1f, feather));
            int row = y * w;
            for (int x = 0; x < w; x++) {
                px[row + x] = lerpRgb(px[row + x], blurred[row + x], t);
            }
        }
    }

    private static void applyBloom(int[] px, int w, int h, int strength, int thresholdPct, float scaleF) {
        int thr = Math.round(thresholdPct * 2.55f);
        int[] glow = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            int lum = (r * 77 + g * 150 + b * 29) >> 8;
            if (lum > thr) {
                float f = (lum - thr) / (float) Math.max(1, 255 - thr);
                glow[i] = 0xFF000000
                        | (clamp(Math.round(r * f), 0, 255) << 16)
                        | (clamp(Math.round(g * f), 0, 255) << 8)
                        | clamp(Math.round(b * f), 0, 255);
            } else {
                glow[i] = 0xFF000000;
            }
        }
        int rad = Math.max(3, Math.min(18, Math.round(8f * scaleF)));
        boxBlurInPlace(glow, w, h, rad);
        float s = strength / 85f;
        for (int i = 0; i < px.length; i++) {
            int c = px[i], g = glow[i];
            int nr = clamp(Math.round(((c >> 16) & 255) + ((g >> 16) & 255) * s), 0, 255);
            int ng = clamp(Math.round(((c >> 8) & 255) + ((g >> 8) & 255) * s), 0, 255);
            int nb = clamp(Math.round((c & 255) + (g & 255) * s), 0, 255);
            px[i] = (c & 0xFF000000) | (nr << 16) | (ng << 8) | nb;
        }
    }

    private static void applyOrton(int[] px, int w, int h, int strength, float scaleF) {
        int[] soft = px.clone();
        boxBlurInPlace(soft, w, h, Math.max(3, Math.min(16, Math.round(9f * scaleF))));
        float k = strength / 120f;
        for (int i = 0; i < px.length; i++) {
            int c = px[i], s = soft[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            int sr = Math.min(255, Math.round(((s >> 16) & 255) * 1.18f));
            int sg = Math.min(255, Math.round(((s >> 8) & 255) * 1.18f));
            int sb = Math.min(255, Math.round((s & 255) * 1.18f));
            // Screen-blend soft bright copy
            int br = 255 - ((255 - r) * (255 - sr) / 255);
            int bg = 255 - ((255 - g) * (255 - sg) / 255);
            int bb = 255 - ((255 - b) * (255 - sb) / 255);
            px[i] = (c & 0xFF000000)
                    | (clamp(Math.round(r + (br - r) * k), 0, 255) << 16)
                    | (clamp(Math.round(g + (bg - g) * k), 0, 255) << 8)
                    | clamp(Math.round(b + (bb - b) * k), 0, 255);
        }
    }

    private static void applyHalation(int[] px, int w, int h, int strength, float scaleF) {
        int[] redGlow = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int lum = (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8;
            if (lum > 185) {
                int v = clamp((lum - 185) * 3, 0, 255);
                redGlow[i] = 0xFF000000 | (v << 16) | ((v / 4) << 8);
            } else {
                redGlow[i] = 0xFF000000;
            }
        }
        boxBlurInPlace(redGlow, w, h, Math.max(3, Math.min(14, Math.round(7f * scaleF))));
        float s = strength / 95f;
        for (int i = 0; i < px.length; i++) {
            int c = px[i], g = redGlow[i];
            int nr = clamp(Math.round(((c >> 16) & 255) + ((g >> 16) & 255) * s), 0, 255);
            int ng = clamp(Math.round(((c >> 8) & 255) + ((g >> 8) & 255) * s * 0.5f), 0, 255);
            int nb = c & 255;
            px[i] = (c & 0xFF000000) | (nr << 16) | (ng << 8) | nb;
        }
    }

    private static void applyChromaAb(int[] px, int w, int h, int shift) {
        int[] src = px.clone();
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int r = (src[row + clamp(x + shift, 0, w - 1)] >> 16) & 255;
                int g = (src[row + x] >> 8) & 255;
                int b = src[row + clamp(x - shift, 0, w - 1)] & 255;
                px[row + x] = (src[row + x] & 0xFF000000) | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static void applyRgbSplit(int[] px, int w, int h, int dist, int angleDeg) {
        int[] src = px.clone();
        double rad = Math.toRadians(angleDeg);
        int dx = Math.round((float) Math.cos(rad) * dist);
        int dy = Math.round((float) Math.sin(rad) * dist);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int r = (src[clamp(y + dy, 0, h - 1) * w + clamp(x + dx, 0, w - 1)] >> 16) & 255;
                int g = (src[row + x] >> 8) & 255;
                int b = src[clamp(y - dy, 0, h - 1) * w + clamp(x - dx, 0, w - 1)] & 255;
                px[row + x] = (src[row + x] & 0xFF000000) | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static void applyPixelate(int[] px, int w, int h, int bs) {
        for (int y = 0; y < h; y += bs) {
            for (int x = 0; x < w; x += bs) {
                int c = px[Math.min(h - 1, y + bs / 2) * w + Math.min(w - 1, x + bs / 2)];
                int yMax = Math.min(h, y + bs), xMax = Math.min(w, x + bs);
                for (int yy = y; yy < yMax; yy++) {
                    int row = yy * w;
                    for (int xx = x; xx < xMax; xx++) px[row + xx] = c;
                }
            }
        }
    }

    private static void applyHalftone(int[] px, int w, int h, int strength, int cell) {
        float mix = strength / 100f;
        int half = cell / 2;
        for (int y = 0; y < h; y += cell) {
            for (int x = 0; x < w; x += cell) {
                int cy = Math.min(h - 1, y + half), cx = Math.min(w - 1, x + half);
                int c = px[cy * w + cx];
                int lum = (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8;
                float rDot = (1f - lum / 255f) * half * 1.15f;
                float r2 = rDot * rDot;
                int yMax = Math.min(h, y + cell), xMax = Math.min(w, x + cell);
                for (int yy = y; yy < yMax; yy++) {
                    int dy = yy - cy, row = yy * w;
                    for (int xx = x; xx < xMax; xx++) {
                        int dx = xx - cx;
                        int dotC = (dx * dx + dy * dy <= r2) ? 0xFF101218 : 0xFFF4EFE6;
                        px[row + xx] = lerpRgb(px[row + xx], dotC, mix);
                    }
                }
            }
        }
    }

    private static void applySketchEdge(int[] px, int w, int h, int strength) {
        int[] src = px.clone();
        float mix = strength / 100f;
        for (int y = 1; y < h - 1; y++) {
            int row = y * w;
            for (int x = 1; x < w - 1; x++) {
                int lL = lumOf(src[row + x - 1]), lR = lumOf(src[row + x + 1]);
                int lT = lumOf(src[(y - 1) * w + x]), lB = lumOf(src[(y + 1) * w + x]);
                int edge = clamp(Math.abs(lR - lL) + Math.abs(lB - lT), 0, 255);
                int c = src[row + x];
                int r = clamp(((c >> 16) & 255) + Math.round(edge * mix * 0.9f), 0, 255);
                int g = clamp(((c >> 8) & 255) + Math.round(edge * mix * 0.72f), 0, 255);
                int b = clamp((c & 255) + Math.round(edge * mix * 0.45f), 0, 255);
                px[row + x] = (c & 0xFF000000) | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static void applyScanlines(int[] px, int w, int h, int strength) {
        float darken = 1f - (strength / 100f) * 0.55f;
        for (int y = 0; y < h; y += 3) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int c = px[row + x];
                int r = Math.round(((c >> 16) & 255) * darken);
                int g = Math.round(((c >> 8) & 255) * darken);
                int b = Math.round((c & 255) * darken);
                px[row + x] = (c & 0xFF000000) | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static void applyVhsGlitch(int[] px, int w, int h, int strength, float scaleF) {
        Random rnd = new Random(1337L + strength * 31L);
        int bands = 4 + strength / 8;
        int maxShift = Math.max(4, Math.round((strength / 3.5f) * scaleF));
        int[] rowBuf = new int[w];
        for (int b = 0; b < bands; b++) {
            int y0 = rnd.nextInt(Math.max(1, h));
            int bh = Math.max(2, Math.round((2 + rnd.nextInt(12)) * scaleF));
            int shift = rnd.nextInt(maxShift * 2 + 1) - maxShift;
            for (int y = y0; y < Math.min(h, y0 + bh); y++) {
                int row = y * w;
                System.arraycopy(px, row, rowBuf, 0, w);
                for (int x = 0; x < w; x++) {
                    int sx = clamp(x + shift, 0, w - 1);
                    int r = (rowBuf[clamp(sx + 2, 0, w - 1)] >> 16) & 255;
                    int g = (rowBuf[sx] >> 8) & 255;
                    int bl = rowBuf[clamp(sx - 2, 0, w - 1)] & 255;
                    px[row + x] = 0xFF000000 | (r << 16) | (g << 8) | bl;
                }
            }
        }
    }

    private static void applyGrain(int[] px, int w, int h, int strength, int size) {
        Random rnd = new Random(424242L);
        int amp = Math.max(4, Math.round(strength * 0.58f));
        if (size <= 1) {
            for (int i = 0; i < px.length; i++) {
                int n = rnd.nextInt(amp * 2 + 1) - amp;
                int c = px[i];
                px[i] = (c & 0xFF000000)
                        | (clamp(((c >> 16) & 255) + n, 0, 255) << 16)
                        | (clamp(((c >> 8) & 255) + n, 0, 255) << 8)
                        | clamp((c & 255) + n, 0, 255);
            }
        } else {
            for (int y = 0; y < h; y += size) {
                for (int x = 0; x < w; x += size) {
                    int n = rnd.nextInt(amp * 2 + 1) - amp;
                    int yMax = Math.min(h, y + size), xMax = Math.min(w, x + size);
                    for (int yy = y; yy < yMax; yy++) {
                        int row = yy * w;
                        for (int xx = x; xx < xMax; xx++) {
                            int c = px[row + xx];
                            px[row + xx] = (c & 0xFF000000)
                                    | (clamp(((c >> 16) & 255) + n, 0, 255) << 16)
                                    | (clamp(((c >> 8) & 255) + n, 0, 255) << 8)
                                    | clamp((c & 255) + n, 0, 255);
                        }
                    }
                }
            }
        }
    }

    // ---- Light Leaks, Vignette, Blur-Fit Canvas & 8 Frame Styles ----
    private static void drawLightLeak(Canvas c, int w, int h, int preset, float op) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
        int a1 = clamp(Math.round(op * 210), 0, 255);
        int a2 = clamp(Math.round(op * 145), 0, 255);
        float maxD = Math.max(w, h);
        switch (preset) {
            case 1: // Warm Corner
                p.setShader(new RadialGradient(0, 0, maxD * 0.72f,
                        Color.argb(a1, 255, 165, 70), 0x00000000, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                break;
            case 2: // Ember Flare
                p.setShader(new RadialGradient(w * 0.85f, h * 0.2f, maxD * 0.65f,
                        Color.argb(a1, 255, 86, 40), 0x00000000, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                break;
            case 3: // Prism Rainbow
                p.setShader(new LinearGradient(0, 0, w * 0.6f, h * 0.8f,
                        new int[] {Color.argb(a2, 255, 65, 130), Color.argb(a2, 255, 210, 60),
                                Color.argb(a2, 60, 225, 255), 0x00000000},
                        new float[] {0f, 0.3f, 0.6f, 1f}, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                break;
            case 4: // Sunset Burn
                p.setShader(new LinearGradient(0, h, w * 0.55f, h * 0.25f,
                        new int[] {Color.argb(a1, 255, 100, 45), Color.argb(a2, 255, 200, 95), 0x00000000},
                        null, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                break;
            case 5: // Teal Leak
                p.setShader(new RadialGradient(w * 0.15f, h * 0.85f, maxD * 0.68f,
                        Color.argb(a1, 55, 228, 220), 0x00000000, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                break;
            case 6: // Gold Bokeh
                Random r = new Random(77L);
                for (int i = 0; i < 14; i++) {
                    float bx = r.nextFloat() * w, by = r.nextFloat() * h;
                    float br = maxD * (0.04f + r.nextFloat() * 0.09f);
                    p.setShader(new RadialGradient(bx, by, br,
                            Color.argb(a2, 255, 225, 145), 0x00000000, Shader.TileMode.CLAMP));
                    c.drawCircle(bx, by, br, p);
                }
                break;
            default: break;
        }
    }

    private static void drawVignette(Canvas c, int w, int h, int amount, int featherPct, int roundPct) {
        boolean bright = amount < 0;
        int alpha = clamp(Math.round(Math.abs(amount) * 2.25f), 0, 238);
        int edgeColor = bright ? Color.argb(alpha, 255, 255, 255) : Color.argb(alpha, 0, 0, 0);
        float innerStop = Math.max(0.12f, 0.72f - (featherPct / 100f) * 0.50f);
        float rx = Math.max(w, h) * (0.68f + (roundPct / 100f) * 0.18f);
        Paint vp = new Paint(Paint.ANTI_ALIAS_FLAG);
        vp.setShader(new RadialGradient(w * 0.5f, h * 0.5f, rx,
                new int[] {0x00000000, 0x00000000, edgeColor},
                new float[] {0f, innerStop, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, vp);
    }

    private static Bitmap applyBlurFitCanvas(Bitmap fg, float targetRatio, int blurPx) {
        int fw = fg.getWidth(), fh = fg.getHeight();
        float curRatio = fw / (float) Math.max(1, fh);
        if (Math.abs(curRatio - targetRatio) < 0.02f) return fg;
        int outW, outH;
        if (curRatio > targetRatio) {
            outW = fw;
            outH = Math.max(fh, Math.round(fw / targetRatio));
        } else {
            outH = fh;
            outW = Math.max(fw, Math.round(fh * targetRatio));
        }
        Bitmap canvasBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(canvasBmp);
        // Fast blurred backdrop (render at 1/4 res then scale up smoothly)
        int bw = Math.max(32, outW / 4), bh = Math.max(32, outH / 4);
        Bitmap bgSmall = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(bgSmall);
        float sc = Math.max(bw / (float) fw, bh / (float) fh);
        float dw = fw * sc, dh = fh * sc;
        bc.drawBitmap(fg, null, new RectF((bw - dw) * 0.5f, (bh - dh) * 0.5f, (bw + dw) * 0.5f, (bh + dh) * 0.5f),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] bpx = new int[bw * bh];
        bgSmall.getPixels(bpx, 0, bw, 0, 0, bw, bh);
        boxBlurInPlace(bpx, bw, bh, Math.max(2, Math.min(16, blurPx / 2)));
        bgSmall.setPixels(bpx, 0, bw, 0, 0, bw, bh);

        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(bgSmall, null, new Rect(0, 0, outW, outH), pt);
        bgSmall.recycle();
        // Slight dim behind foreground photo
        Paint dim = new Paint(); dim.setColor(0x44000000); c.drawRect(0, 0, outW, outH, dim);
        c.drawBitmap(fg, (outW - fw) * 0.5f, (outH - fh) * 0.5f, pt);
        fg.recycle();
        return canvasBmp;
    }

    private static Bitmap applyFrameStyle(Bitmap src, Ds2MediaProcessor.PhotoParams p) {
        int w = src.getWidth(), h = src.getHeight();
        int minSide = Math.min(w, h);
        int bw = Math.max(4, Math.round(minSide * (clamp(p.frameWidth, 1, 14) / 100f)));
        int extraBot = p.frameStyle == 5 ? Math.round(bw * 3.4f) : 0; // Polaroid bottom margin
        int outW = w + bw * 2, outH = h + bw * 2 + extraBot;
        Bitmap framed = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(framed);

        int bgColor;
        switch (p.frameStyle) {
            case 1: bgColor = 0xFFF7F6F2; break; // White Gallery
            case 2: bgColor = 0xFF06070A; break; // Cinema Black
            case 3: bgColor = 0xFF0B0E17; break; // Obsidian Gold
            case 4: bgColor = 0xFF0D1322; break; // Glass Neon
            case 5: bgColor = 0xFFF5F3EC; break; // Polaroid Card
            case 6: bgColor = p.frameColor; break; // Double Hairline
            case 7: bgColor = 0xFF0C0C0E; break; // Film Strip
            default: bgColor = p.frameColor; break;
        }
        if (p.frameCustomColor) bgColor = p.frameColor;
        c.drawColor(bgColor);

        // Clip rounded photo inside frame if radius > 0
        c.save();
        if (p.frameRadius > 0) {
            Path clip = new Path();
            float r = p.frameRadius * (minSide / 720f);
            clip.addRoundRect(new RectF(bw, bw, bw + w, bw + h), r, r, Path.Direction.CW);
            c.clipPath(clip);
        }
        c.drawBitmap(src, bw, bw, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        c.restore();

        // Decorative strokes per frame style
        Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        st.setStyle(Paint.Style.STROKE);
        if (p.frameStyle == 3) { // Obsidian Gold
            st.setColor(0xFFDFC07A);
            st.setStrokeWidth(Math.max(2f, bw * 0.14f));
            c.drawRect(bw * 0.45f, bw * 0.45f, outW - bw * 0.45f, outH - bw * 0.45f, st);
        } else if (p.frameStyle == 4) { // Glass Neon
            st.setColor(0xFF4ED4C6);
            st.setStrokeWidth(Math.max(3f, bw * 0.18f));
            c.drawRect(bw * 0.5f, bw * 0.5f, outW - bw * 0.5f, outH - bw * 0.5f, st);
        } else if (p.frameStyle == 6) { // Double Hairline
            st.setColor(bgColor == 0xFFF6F6F6 ? 0xFF222222 : 0xFFDFC07A);
            st.setStrokeWidth(Math.max(2f, minSide * 0.003f));
            c.drawRect(bw * 0.35f, bw * 0.35f, outW - bw * 0.35f, outH - bw * 0.35f, st);
            c.drawRect(bw * 0.72f, bw * 0.72f, outW - bw * 0.72f, outH - bw * 0.72f, st);
        } else if (p.frameStyle == 7) { // Film Strip Sprockets
            Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
            sp.setColor(0xFFECEAE4);
            float holeW = Math.max(6f, bw * 0.56f), holeH = Math.max(4f, bw * 0.42f);
            float step = holeW * 1.9f;
            for (float x = bw; x < outW - bw - holeW; x += step) {
                c.drawRoundRect(new RectF(x, (bw - holeH) * 0.5f, x + holeW, (bw + holeH) * 0.5f), 3f, 3f, sp);
                c.drawRoundRect(new RectF(x, outH - (bw + holeH) * 0.5f, x + holeW, outH - (bw - holeH) * 0.5f), 3f, 3f, sp);
            }
        }
        src.recycle();
        return framed;
    }

    private static void drawCaption(Canvas canvas, int w, int h, String text, Ds2MediaProcessor.PhotoParams p) {
        float pxSize = Math.max(18f, (p.textSize / 720f) * Math.min(w, h) * 1.35f);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
        tp.setTextSize(pxSize);
        tp.setColor(Ds2MediaProcessor.TEXT_COLORS[Math.max(0, Math.min(Ds2MediaProcessor.TEXT_COLORS.length - 1, p.textColorIdx))]);
        tp.setShadowLayer(pxSize * 0.18f, 0f, pxSize * 0.08f, 0xCC000000);
        float tw = tp.measureText(text);
        Paint.FontMetrics fm = tp.getFontMetrics();
        float th = fm.descent - fm.ascent;
        float pad = Math.min(w, h) * 0.04f;
        float x, y;
        switch (p.textPos) {
            case 1: x = w - tw - pad; y = h - pad - fm.descent; break;
            case 2: x = pad; y = pad - fm.ascent; break;
            case 3: x = w - tw - pad; y = pad - fm.ascent; break;
            case 4: x = (w - tw) * 0.5f; y = (h + th) * 0.5f - fm.descent; break;
            default: x = pad; y = h - pad - fm.descent; break;
        }
        if (p.textStyle == 1 || p.textStyle == 3) {
            Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            bg.setColor(0xA6080A12);
            RectF box = new RectF(x - pxSize * 0.45f, y + fm.ascent - pxSize * 0.2f,
                    x + tw + pxSize * 0.45f, y + fm.descent + pxSize * 0.2f);
            canvas.drawRoundRect(box, pxSize * 0.35f, pxSize * 0.35f, bg);
        } else if (p.textStyle == 2) {
            Paint st = new Paint(tp);
            st.setStyle(Paint.Style.STROKE);
            st.setStrokeWidth(pxSize * 0.12f);
            st.setColor(0xEE050609);
            canvas.drawText(text, x, y, st);
        }
        canvas.drawText(text, x, y, tp);
    }

    private static int lumOf(int c) {
        return (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8;
    }

    private static int lerpRgb(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000
                | (clamp(Math.round(ar + (br - ar) * t), 0, 255) << 16)
                | (clamp(Math.round(ag + (bg - ag) * t), 0, 255) << 8)
                | clamp(Math.round(ab + (bb - ab) * t), 0, 255);
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
