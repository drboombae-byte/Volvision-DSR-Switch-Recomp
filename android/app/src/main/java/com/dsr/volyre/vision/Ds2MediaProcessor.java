package com.dsr.volyre.vision;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.view.Surface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Volvision Pro Media Engine (vv-rec-studio-v2):
 *  - Photo Engine: Exposure, Brightness, Contrast, Highlights, Shadows, Gamma, Fade, Saturation, Vibrance,
 *    Temperature, Tint, Hue Shift, RGB Channel Mixer, 14 Pro LUT Looks w/ Intensity, Unsharp Mask Sharpen,
 *    Box Blur, Chromatic Aberration, Film Grain, Vignette, Posterize, Letterbox, Frame Borders,
 *    Interactive Crop, Free Straighten (-45..+45 deg), Rotate 90, Flip H/V, Text/Watermark, PNG/JPEG/WEBP.
 *  - Video Engine: Lossless fast trim OR OpenGL ES 2.0 GPU shader transcode with interactive UV crop, rotate,
 *    flip, 10 GPU looks, tone/vignette/sharpen/grain/CA/letterbox, 0.25x..3.0x speed, H.264/H.265, Frame Snapshot.
 *  - Pro Audio DSP: Float32 Stereo 5-Band Parametric EQ (60/230/910/3.6k/12kHz) + 7 EQ Presets + Compressor +
 *    Noise Gate + Stereo Width + Schroeder Hall Reverb + Fade In/Out + Peak Auto-Normalize + Soft Limiter.
 */
final class Ds2MediaProcessor {
    private Ds2MediaProcessor() { }

    interface Progress {
        void onProgress(int percent, String stage);
        boolean cancelled();
    }

    static final String[] PHOTO_LOOKS = {
            "Original", "Majula Sunset", "Vice Neon", "Cinematic Teal", "Noir High-Key",
            "Cyberpunk", "Vibrant HDR", "Vintage 70s", "Cool Midnight", "Matte Film",
            "Desert Heat", "Emerald Matrix", "Bleach Bypass", "Infrared"
    };
    static final String[] CROP_LABELS = {"Freeform", "16:9 Wide", "21:9 Cinema", "4:3 Classic", "1:1 Square", "4:5 Portrait", "9:16 Vertical"};
    static final float[] CROP_RATIOS = {0f, 16f / 9f, 21f / 9f, 4f / 3f, 1f, 4f / 5f, 9f / 16f};
    static final String[] FRAME_LABELS = {"None", "White Gallery", "Cinema Black", "Glass Neon"};
    static final String[] TEXT_POS_LABELS = {"Bottom-Left", "Bottom-Right", "Top-Left", "Top-Right", "Center"};
    static final String[] TEXT_STYLE_LABELS = {"Bold Shadow", "Glass Pill", "Clean Outline", "Volvision Tag"};
    static final int[] TEXT_COLORS = {0xFFFFFFFF, 0xFFC9A55C, 0xFF2BC4E0, 0xFFFFD166, 0xFFFF5C77, 0xFF111111};
    static final String[] TEXT_COLOR_NAMES = {"White", "Gold", "Cyan", "Gold", "Red", "Black"};
    static final String[] PHOTO_FORMAT_LABELS = {"PNG (Lossless)", "JPEG (95% Small)", "WEBP (92% Modern)"};

    static final class DrawStroke {
        final int mode;
        final int color;
        final float sizeNorm;
        final int opacity;
        final List<Float> pts = new ArrayList<>();
        DrawStroke(int mode, int color, float sizeNorm, int opacity) {
            this.mode = mode; this.color = color; this.sizeNorm = sizeNorm; this.opacity = opacity;
        }
        DrawStroke copy() {
            DrawStroke c = new DrawStroke(mode, color, sizeNorm, opacity);
            c.pts.addAll(pts);
            return c;
        }
    }

    static final class PhotoParams {
        // Light: Basic + Levels/Curves + Clarity/HDR
        int exposure = 0, brightness = 0, contrast = 100, highlights = 0, shadows = 0, whites = 0, blacks = 0;
        int gamma = 100, fade = 0;
        int levelBlack = 0, levelMid = 0, levelWhite = 255, outBlack = 0, outWhite = 255;
        int sCurve = 0, highlightRolloff = 0, shadowLift = 0;
        final int[] toneCurveY = {0, 64, 128, 192, 255};
        int clarity = 0, structure = 0, hdrTone = 0, dehaze = 0, localContrast = 0, ambientGlow = 0;

        // Color: Balance + 8-Band HSL (24 channels) + RGB/Split Tone + B&W/Style
        int saturation = 100, vibrance = 0, warmth = 0, tint = 0, hue = 0;
        int colorBoost = 0, warmProtect = 0, sepia = 0;
        final int[] hslHue = new int[8], hslSat = new int[8], hslLum = new int[8];
        int redGain = 100, greenGain = 100, blueGain = 100;
        int splitHiHue = 40, splitHiStr = 0, splitShHue = 215, splitShStr = 0, splitBalance = 0;
        boolean bwMode = false, invertColors = false;
        int bwRed = 100, bwYellow = 100, bwGreen = 100, bwCyan = 100, bwBlue = 100;
        int bleachBypass = 0, crossProcess = 0, solarize = 0, duotoneMode = 0, duotoneStrength = 85;

        // Looks (32 grades + Custom .cube 3D LUT)
        int look = 0, lookIntensity = 100, lookFade = 0;
        String customLutPath = null;
        int customLutIntensity = 100;

        // FX: Blur/Lens + Glitch/Stylize + Light/Glow + Frames/Canvas
        int sharpen = 0, sharpenRadius = 1, blur = 0, motionBlur = 0, motionAngle = 0;
        int radialBlur = 0, tiltShift = 0, tiltShiftY = 50;
        int vignette = 0, vignetteFeather = 55, vignetteRoundness = 50;
        int chromaAb = 0, rgbSplit = 0, rgbSplitAngle = 0, scanlines = 0, vhsGlitch = 0;
        int pixelate = 0, halftone = 0, sketchEdge = 0, posterize = 0, oilSmooth = 0;
        int grain = 0, grainSize = 1;
        int bloom = 0, bloomThreshold = 68, ortonGlow = 0, halation = 0;
        int lightLeakPreset = 0, lightLeakOpacity = 70;
        boolean letterbox = false;
        int canvasFitIdx = 0, canvasBlur = 12;
        int frameStyle = 0, frameWidth = 4, frameRadius = 0, frameColor = 0xFFF6F6F6;
        boolean frameCustomColor = false;

        // Crop & Geometry
        int cropPreset = 0, mirrorMode = 0;
        float cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f;
        int rotateDeg = 0, straightenDeg = 0, tiltH = 0, tiltV = 0, canvasZoom = 100;
        boolean flipH = false, flipV = false;

        // Text & Export
        String caption = "";
        int textPos = 0, textStyle = 0, textColorIdx = 0, textSize = 36;
        boolean showWatermark = false;
        int formatIdx = 0, exportQuality = 100, exportResIdx = 0;
        final List<Ds2StudioLayers.TextLayer> textLayers = new ArrayList<>();
        final List<Ds2StudioLayers.OverlayLayer> overlayLayers = new ArrayList<>();
        final List<DrawStroke> drawStrokes = new ArrayList<>();

        boolean hasHslEdits() {
            for (int i = 0; i < 8; i++) if (hslHue[i] != 0 || hslSat[i] != 0 || hslLum[i] != 0) return true;
            return false;
        }

        void resetHsl() {
            for (int i = 0; i < 8; i++) { hslHue[i] = 0; hslSat[i] = 0; hslLum[i] = 0; }
        }

        boolean hasToneCurveEdits() {
            return toneCurveY[0] != 0 || toneCurveY[1] != 64 || toneCurveY[2] != 128 || toneCurveY[3] != 192 || toneCurveY[4] != 255;
        }

        void resetToneCurve() {
            toneCurveY[0] = 0; toneCurveY[1] = 64; toneCurveY[2] = 128; toneCurveY[3] = 192; toneCurveY[4] = 255;
        }

        void resetLight() {
            exposure = 0; brightness = 0; contrast = 100; highlights = 0; shadows = 0; whites = 0; blacks = 0;
            gamma = 100; fade = 0; levelBlack = 0; levelMid = 0; levelWhite = 255; outBlack = 0; outWhite = 255;
            sCurve = 0; highlightRolloff = 0; shadowLift = 0;
            resetToneCurve();
            clarity = 0; structure = 0; hdrTone = 0; dehaze = 0; localContrast = 0; ambientGlow = 0;
        }

        PhotoParams copy() {
            PhotoParams c = new PhotoParams();
            c.exposure = exposure; c.brightness = brightness; c.contrast = contrast;
            c.highlights = highlights; c.shadows = shadows; c.whites = whites; c.blacks = blacks;
            c.gamma = gamma; c.fade = fade;
            c.levelBlack = levelBlack; c.levelMid = levelMid; c.levelWhite = levelWhite;
            c.outBlack = outBlack; c.outWhite = outWhite;
            c.sCurve = sCurve; c.highlightRolloff = highlightRolloff; c.shadowLift = shadowLift;
            System.arraycopy(toneCurveY, 0, c.toneCurveY, 0, 5);
            c.clarity = clarity; c.structure = structure; c.hdrTone = hdrTone;
            c.dehaze = dehaze; c.localContrast = localContrast; c.ambientGlow = ambientGlow;

            c.saturation = saturation; c.vibrance = vibrance; c.warmth = warmth; c.tint = tint; c.hue = hue;
            c.colorBoost = colorBoost; c.warmProtect = warmProtect; c.sepia = sepia;
            System.arraycopy(hslHue, 0, c.hslHue, 0, 8);
            System.arraycopy(hslSat, 0, c.hslSat, 0, 8);
            System.arraycopy(hslLum, 0, c.hslLum, 0, 8);
            c.redGain = redGain; c.greenGain = greenGain; c.blueGain = blueGain;
            c.splitHiHue = splitHiHue; c.splitHiStr = splitHiStr;
            c.splitShHue = splitShHue; c.splitShStr = splitShStr; c.splitBalance = splitBalance;
            c.bwMode = bwMode; c.invertColors = invertColors;
            c.bwRed = bwRed; c.bwYellow = bwYellow; c.bwGreen = bwGreen; c.bwCyan = bwCyan; c.bwBlue = bwBlue;
            c.bleachBypass = bleachBypass; c.crossProcess = crossProcess; c.solarize = solarize;
            c.duotoneMode = duotoneMode; c.duotoneStrength = duotoneStrength;

            c.look = look; c.lookIntensity = lookIntensity; c.lookFade = lookFade;
            c.customLutPath = customLutPath; c.customLutIntensity = customLutIntensity;

            c.sharpen = sharpen; c.sharpenRadius = sharpenRadius; c.blur = blur;
            c.motionBlur = motionBlur; c.motionAngle = motionAngle;
            c.radialBlur = radialBlur; c.tiltShift = tiltShift; c.tiltShiftY = tiltShiftY;
            c.vignette = vignette; c.vignetteFeather = vignetteFeather; c.vignetteRoundness = vignetteRoundness;
            c.chromaAb = chromaAb; c.rgbSplit = rgbSplit; c.rgbSplitAngle = rgbSplitAngle;
            c.scanlines = scanlines; c.vhsGlitch = vhsGlitch; c.pixelate = pixelate;
            c.halftone = halftone; c.sketchEdge = sketchEdge; c.posterize = posterize; c.oilSmooth = oilSmooth;
            c.grain = grain; c.grainSize = grainSize;
            c.bloom = bloom; c.bloomThreshold = bloomThreshold; c.ortonGlow = ortonGlow; c.halation = halation;
            c.lightLeakPreset = lightLeakPreset; c.lightLeakOpacity = lightLeakOpacity;
            c.letterbox = letterbox; c.canvasFitIdx = canvasFitIdx; c.canvasBlur = canvasBlur;
            c.frameStyle = frameStyle; c.frameWidth = frameWidth; c.frameRadius = frameRadius;
            c.frameColor = frameColor; c.frameCustomColor = frameCustomColor;

            c.cropPreset = cropPreset; c.mirrorMode = mirrorMode;
            c.cropL = cropL; c.cropT = cropT; c.cropR = cropR; c.cropB = cropB;
            c.rotateDeg = rotateDeg; c.straightenDeg = straightenDeg;
            c.tiltH = tiltH; c.tiltV = tiltV; c.canvasZoom = canvasZoom;
            c.flipH = flipH; c.flipV = flipV;

            c.caption = caption; c.textPos = textPos; c.textStyle = textStyle; c.textColorIdx = textColorIdx;
            c.textSize = textSize; c.showWatermark = showWatermark;
            c.formatIdx = formatIdx; c.exportQuality = exportQuality; c.exportResIdx = exportResIdx;
            for (Ds2StudioLayers.TextLayer tl : textLayers) c.textLayers.add(tl.copy());
            for (Ds2StudioLayers.OverlayLayer ov : overlayLayers) c.overlayLayers.add(ov.copy());
            for (DrawStroke ds : drawStrokes) c.drawStrokes.add(ds.copy());
            return c;
        }
    }

    static ColorMatrix buildPhotoMatrix(PhotoParams p) {
        ColorMatrix cm = new ColorMatrix();
        if (p.look > 0 && p.lookIntensity > 0) {
            ColorMatrix lk = lookMatrix(p.look);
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
        float lift = p.fade * 0.35f + p.shadows * 0.28f;
        float t = 128f * (1f - (p.contrast / 100f)) + p.brightness * 1.35f + lift;
        float rScale = (p.redGain / 100f) * (1f + p.warmth * 0.004f) * (1f + p.tint * 0.002f);
        float gScale = (p.greenGain / 100f) * (1f - p.tint * 0.0035f);
        float bScale = (p.blueGain / 100f) * (1f - p.warmth * 0.004f) * (1f + p.tint * 0.002f);
        cm.postConcat(new ColorMatrix(new float[] {
                c * rScale, 0, 0, 0, t,
                0, c * gScale, 0, 0, t,
                0, 0, c * bScale, 0, t,
                0, 0, 0, 1, 0}));
        return cm;
    }

    private static ColorMatrix lookMatrix(int look) {
        ColorMatrix lk = new ColorMatrix();
        switch (look) {
            case 1: lk.set(new float[] {1.12f,0.05f,0,0,6, 0,1.05f,0,0,2, 0,0,0.88f,0,-5, 0,0,0,1,0}); break;
            case 2: lk.set(new float[] {1.16f,0,0.10f,0,4, 0,0.94f,0.08f,0,0, 0.08f,0.04f,1.22f,0,10, 0,0,0,1,0}); break;
            case 3: lk.set(new float[] {1.10f,0.02f,-0.04f,0,-4, 0,1.02f,0.03f,0,-2, -0.04f,0.05f,1.14f,0,5, 0,0,0,1,0}); break;
            case 4: lk.setSaturation(0f); lk.postConcat(new ColorMatrix(new float[] {1.35f,0,0,0,-35, 0,1.35f,0,0,-35, 0,0,1.35f,0,-35, 0,0,0,1,0})); break;
            case 5: lk.set(new float[] {1.22f,-0.04f,0.12f,0,-8, -0.02f,1.05f,0.10f,0,-6, 0.14f,0.04f,1.28f,0,6, 0,0,0,1,0}); break;
            case 6: lk.setSaturation(1.45f); lk.postConcat(new ColorMatrix(new float[] {1.08f,0,0,0,-6, 0,1.08f,0,0,-6, 0,0,1.08f,0,-6, 0,0,0,1,0})); break;
            case 7: lk.set(new float[] {0.96f,0.16f,0.05f,0,12, 0.04f,0.92f,0.04f,0,7, 0,0.06f,0.74f,0,2, 0,0,0,1,0}); break;
            case 8: lk.set(new float[] {0.86f,0,0,0,-8, 0,0.96f,0.05f,0,-2, 0.03f,0.08f,1.22f,0,10, 0,0,0,1,0}); break;
            case 9: lk.set(new float[] {0.90f,0,0,0,22, 0,0.90f,0,0,20, 0,0,0.90f,0,24, 0,0,0,1,0}); break;
            case 10: lk.set(new float[] {1.20f,0.06f,0,0,8, 0.02f,1.04f,0,0,2, 0,0,0.78f,0,-10, 0,0,0,1,0}); break;
            case 11: lk.set(new float[] {0.75f,0.05f,0,0,-6, 0.06f,1.22f,0.04f,0,4, 0,0.05f,0.82f,0,-6, 0,0,0,1,0}); break;
            case 12: lk.setSaturation(0.35f); lk.postConcat(new ColorMatrix(new float[] {1.28f,0,0,0,-26, 0,1.28f,0,0,-26, 0,0,1.28f,0,-26, 0,0,0,1,0})); break;
            case 13: lk.set(new float[] {0.2f,1.1f,-0.2f,0,0, 0.7f,0.2f,0.1f,0,0, -0.1f,0.1f,1.1f,0,0, 0,0,0,1,0}); break;
            default: break;
        }
        return lk;
    }

    static Bitmap renderPhoto(Bitmap src, PhotoParams p, boolean applyCrop) {
        return Ds2PhotoEngine.renderPhoto(src, p, applyCrop, true);
    }

    private static Bitmap renderPhotoLegacy(Bitmap src, PhotoParams p, boolean applyCrop) {
        if (src == null) return null;
        Matrix m = new Matrix();
        float totalRot = p.rotateDeg + p.straightenDeg;
        if (Math.abs(totalRot) > 0.01f) m.postRotate(totalRot);
        if (p.flipH || p.flipV) m.postScale(p.flipH ? -1f : 1f, p.flipV ? -1f : 1f);
        Bitmap oriented = (Math.abs(totalRot) > 0.01f || p.flipH || p.flipV)
                ? Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true)
                : src;

        int ow = oriented.getWidth(), oh = oriented.getHeight();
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
        paint.setColorFilter(new ColorMatrixColorFilter(buildPhotoMatrix(p)));
        canvas.drawBitmap(oriented, new Rect(cx, cy, cx + cw, cy + ch), new Rect(0, 0, cw, ch), paint);
        if (oriented != src) oriented.recycle();

        boolean needLut = (p.highlights != 0 || p.shadows != 0 || p.gamma != 100 || p.posterize >= 3);
        if (needLut || p.sharpen > 0 || p.blur > 0 || p.chromaAb > 0 || p.grain > 0) {
            int[] px = new int[cw * ch];
            out.getPixels(px, 0, cw, 0, 0, cw, ch);
            if (needLut) {
                int[] lut = buildToneLut(p.highlights, p.shadows, p.gamma, p.posterize);
                for (int i = 0; i < px.length; i++) {
                    int c = px[i];
                    px[i] = 0xFF000000 | (lut[(c >>> 16) & 255] << 16) | (lut[(c >>> 8) & 255] << 8) | lut[c & 255];
                }
            }
            if (p.blur > 0) px = fastBoxBlur(px, cw, ch, Math.max(1, p.blur / 2));
            if (p.sharpen > 0) px = unsharpMask(px, cw, ch, p.sharpen / 100f * 1.4f);
            if (p.chromaAb > 0) px = applyChromaticAb(px, cw, ch, Math.max(1, Math.round(p.chromaAb / 100f * Math.max(2f, cw / 180f))));
            if (p.grain > 0) applyFilmGrain(px, p.grain);
            out.setPixels(px, 0, cw, 0, 0, cw, ch);
        }

        if (p.vignette > 0) {
            float alpha = Math.min(0.88f, p.vignette / 100f * 0.82f);
            int dark = (Math.round(alpha * 255) << 24);
            float rad = (float) Math.hypot(cw * 0.5f, ch * 0.5f);
            Paint vp = new Paint(Paint.ANTI_ALIAS_FLAG);
            vp.setShader(new RadialGradient(cw * 0.5f, ch * 0.5f, rad,
                    new int[] {0x00000000, 0x00000000, dark}, new float[] {0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, cw, ch, vp);
        }

        if (p.letterbox) {
            float targetH = cw / 2.35f;
            if (ch > targetH + 4f) {
                float bar = (ch - targetH) * 0.5f;
                Paint bp = new Paint();
                bp.setColor(0xFF000000);
                canvas.drawRect(0, 0, cw, bar, bp);
                canvas.drawRect(0, ch - bar, cw, ch, bp);
            }
        }

        if (p.frameStyle > 0) {
            int pad = Math.max(6, Math.round(Math.min(cw, ch) * 0.032f));
            Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
            fp.setStyle(Paint.Style.STROKE);
            fp.setStrokeWidth(pad * 2f);
            fp.setColor(p.frameStyle == 1 ? 0xFFF4F6FA : (p.frameStyle == 2 ? 0xFF06080C : 0xFFC9A55C));
            canvas.drawRect(0, 0, cw, ch, fp);
        }

        String text = (p.caption != null && !p.caption.trim().isEmpty()) ? p.caption.trim()
                : (p.showWatermark ? "VOLVISION DSR RECOMP" : "");
        if (!text.isEmpty()) drawTextOverlay(canvas, cw, ch, text, p);
        return out;
    }

    private static void drawTextOverlay(Canvas canvas, int w, int h, String text, PhotoParams p) {
        float scale = Math.max(0.5f, Math.min(w, h) / 720f);
        float ts = Math.max(14f, p.textSize * scale);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(ts);
        tp.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        int col = TEXT_COLORS[Math.max(0, Math.min(TEXT_COLORS.length - 1, p.textColorIdx))];
        tp.setColor(col);
        float tw = tp.measureText(text);
        Paint.FontMetrics fm = tp.getFontMetrics();
        float th = fm.descent - fm.ascent;
        float margin = 24f * scale;
        float x, y;
        switch (p.textPos) {
            case 1: x = w - tw - margin; y = h - margin; break;
            case 2: x = margin; y = margin + th; break;
            case 3: x = w - tw - margin; y = margin + th; break;
            case 4: x = (w - tw) * 0.5f; y = (h + th) * 0.5f; break;
            default: x = margin; y = h - margin; break;
        }
        if (p.textStyle == 1 || p.textStyle == 3) {
            Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            bg.setColor(0xC8090E18);
            float px = 14f * scale, py = 8f * scale;
            RectF box = new RectF(x - px, y + fm.ascent - py, x + tw + px, y + fm.descent + py);
            canvas.drawRoundRect(box, 10f * scale, 10f * scale, bg);
            Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
            st.setStyle(Paint.Style.STROKE);
            st.setStrokeWidth(1.5f * scale);
            st.setColor(p.textStyle == 3 ? 0xCCC9A55C : 0x55FFFFFF);
            canvas.drawRoundRect(box, 10f * scale, 10f * scale, st);
        } else if (p.textStyle == 2) {
            Paint out = new Paint(tp);
            out.setStyle(Paint.Style.STROKE);
            out.setStrokeWidth(4f * scale);
            out.setColor(0xCC000000);
            canvas.drawText(text, x, y, out);
        } else {
            tp.setShadowLayer(6f * scale, 0f, 2f * scale, 0xCC000000);
        }
        canvas.drawText(text, x, y, tp);
    }

    private static int[] buildToneLut(int highlights, int shadows, int gammaPct, int posterize) {
        int[] lut = new int[256];
        double g = 100.0 / Math.max(40, gammaPct);
        double hi = highlights / 100.0 * 0.35;
        double sh = shadows / 100.0 * 0.35;
        for (int i = 0; i < 256; i++) {
            double x = Math.pow(i / 255.0, g);
            x += sh * (1.0 - x) * (1.0 - x) * x * 3.0;
            x += hi * x * x * (1.0 - x) * 3.0;
            if (posterize >= 3) {
                double lv = posterize - 1.0;
                x = Math.round(x * lv) / lv;
            }
            lut[i] = (int) Math.round(Math.max(0.0, Math.min(1.0, x)) * 255.0);
        }
        return lut;
    }

    private static int[] fastBoxBlur(int[] src, int w, int h, int r) {
        int[] tmp = new int[src.length], dst = new int[src.length];
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w, sr = 0, sg = 0, sb = 0;
            for (int k = -r; k <= r; k++) {
                int c = src[row + Math.max(0, Math.min(w - 1, k))];
                sr += (c >>> 16) & 255; sg += (c >>> 8) & 255; sb += c & 255;
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int cOut = src[row + Math.max(0, x - r)];
                int cIn = src[row + Math.min(w - 1, x + r + 1)];
                sr += ((cIn >>> 16) & 255) - ((cOut >>> 16) & 255);
                sg += ((cIn >>> 8) & 255) - ((cOut >>> 8) & 255);
                sb += (cIn & 255) - (cOut & 255);
            }
        }
        for (int x = 0; x < w; x++) {
            int sr = 0, sg = 0, sb = 0;
            for (int k = -r; k <= r; k++) {
                int c = tmp[Math.max(0, Math.min(h - 1, k)) * w + x];
                sr += (c >>> 16) & 255; sg += (c >>> 8) & 255; sb += c & 255;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int cOut = tmp[Math.max(0, y - r) * w + x];
                int cIn = tmp[Math.min(h - 1, y + r + 1) * w + x];
                sr += ((cIn >>> 16) & 255) - ((cOut >>> 16) & 255);
                sg += ((cIn >>> 8) & 255) - ((cOut >>> 8) & 255);
                sb += (cIn & 255) - (cOut & 255);
            }
        }
        return dst;
    }

    private static int[] unsharpMask(int[] src, int w, int h, float amount) {
        int[] blurred = fastBoxBlur(src, w, h, 1);
        int[] dst = new int[src.length];
        for (int i = 0; i < src.length; i++) {
            int s = src[i], b = blurred[i];
            int r = clamp255(Math.round(((s >>> 16) & 255) + (((s >>> 16) & 255) - ((b >>> 16) & 255)) * amount));
            int g = clamp255(Math.round(((s >>> 8) & 255) + (((s >>> 8) & 255) - ((b >>> 8) & 255)) * amount));
            int bl = clamp255(Math.round((s & 255) + ((s & 255) - (b & 255)) * amount));
            dst[i] = 0xFF000000 | (r << 16) | (g << 8) | bl;
        }
        return dst;
    }

    private static int[] applyChromaticAb(int[] src, int w, int h, int shift) {
        int[] dst = new int[src.length];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int r = (src[row + Math.min(w - 1, x + shift)] >>> 16) & 255;
                int g = (src[row + x] >>> 8) & 255;
                int b = src[row + Math.max(0, x - shift)] & 255;
                dst[row + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        return dst;
    }

    private static void applyFilmGrain(int[] px, int strength) {
        int amp = Math.max(4, Math.round(strength * 0.55f));
        Random rng = new Random(1337);
        for (int i = 0; i < px.length; i++) {
            int n = rng.nextInt(amp * 2 + 1) - amp;
            int c = px[i];
            px[i] = 0xFF000000 | (clamp255(((c >>> 16) & 255) + n) << 16)
                    | (clamp255(((c >>> 8) & 255) + n) << 8) | clamp255((c & 255) + n);
        }
    }

    private static int clamp255(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

    static String photoExt(int formatIdx) { return formatIdx == 1 ? "jpg" : (formatIdx == 2 ? "webp" : "png"); }

    static File exportPhoto(File input, File output, PhotoParams p) throws IOException {
        return Ds2PhotoEngine.exportPhotoWithProgress(input, output, p, null);
    }

    private static File exportPhotoLegacy(File input, File output, PhotoParams p) throws IOException {
        Bitmap src = BitmapFactory.decodeFile(input.getAbsolutePath());
        if (src == null) throw new IOException("Cannot decode photo");
        Bitmap out = null;
        try {
            out = renderPhoto(src, p, true);
            File parent = output.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            File tmp = new File(output.getAbsolutePath() + ".part");
            Bitmap.CompressFormat fmt = p.formatIdx == 1 ? Bitmap.CompressFormat.JPEG
                    : (p.formatIdx == 2 ? Bitmap.CompressFormat.WEBP : Bitmap.CompressFormat.PNG);
            int q = p.formatIdx == 1 ? 95 : (p.formatIdx == 2 ? 92 : 100);
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                out.compress(fmt, q, fos);
                fos.getFD().sync();
            }
            if (output.exists()) output.delete();
            if (!tmp.renameTo(output)) throw new IOException("Could not save edited photo");
            return output;
        } finally {
            if (out != null && out != src) out.recycle();
            src.recycle();
        }
    }

    static File snapshotVideoFrame(File videoFile, long timeMs, File outPng) throws IOException {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        Bitmap bmp = null;
        try {
            mmr.setDataSource(videoFile.getAbsolutePath());
            bmp = mmr.getFrameAtTime(Math.max(0L, timeMs) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST);
            if (bmp == null) bmp = mmr.getFrameAtTime(Math.max(0L, timeMs) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (bmp == null) throw new IOException("Could not extract frame");
            File parent = outPng.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            try (FileOutputStream fos = new FileOutputStream(outPng)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.getFD().sync();
            }
            return outPng;
        } finally {
            if (bmp != null) bmp.recycle();
            try { mmr.release(); } catch (Throwable ignored) { }
        }
    }

    static final String[] VIDEO_LOOKS = {
            "Original", "Cinematic Teal", "Majula Sunset", "Vice Neon", "Vibrant HDR",
            "Noir High-Key", "Warm Sunset", "Cool Night", "High Contrast", "Bleach Bypass"
    };
    static final String[] SPEED_LABELS = {"0.25x Ultra Slow", "0.5x Slow-Mo", "0.75x", "1.0x Normal", "1.25x", "1.5x Fast", "2.0x Double", "3.0x Timelapse"};
    static final float[] SPEED_VALUES = {0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f};
    static final String[] RES_LABELS = {"Original", "1080p Full HD", "720p HD", "480p Light"};
    static final String[] BITRATE_LABELS = {"Original Quality (Auto)", "18 Mbps (Master)", "12 Mbps (High)", "8 Mbps (Balanced)", "4 Mbps (Compact)"};
    static final int[] BITRATE_VALUES = {0, 18_000_000, 12_000_000, 8_000_000, 4_000_000};
    static final String[] AUDIO_MODES = {"Keep original", "Pro Audio DSP", "Mute (strip audio)"};
    static final String[] EQ_PRESET_NAMES = {
            "Flat", "Bass Boost", "Cinema Punch", "Voice Clarity", "Lo-Fi Radio", "Podcast", "Bright Crisp",
            "Sub-Bass Drop", "Gaming Footsteps", "Phonk / Trap", "Studio Vocal", "Warm Vinyl", "Concert Hall", "Telephone FX"
    };
    static final int[][] EQ_PRESET_VALUES = {
            {0, 0, 0, 0, 0}, {9, 4, 0, 1, 2}, {6, 2, -2, 4, 5}, {-4, -2, 4, 6, 3},
            {-10, 3, 6, -4, -10}, {-3, 2, 3, 5, 2}, {0, -1, 1, 5, 8},
            {12, 6, -3, 0, 2}, {-6, -2, 3, 8, 6}, {10, 5, -2, 3, 6}, {-3, 1, 4, 5, 4},
            {3, 4, 1, -3, -6}, {4, 2, 0, 3, 5}, {-12, -8, 10, 6, -12}
    };

    static final class VideoParams {
        long startMs = 0, endMs = 0;
        int speedIdx = 3, resIdx = 0, bitrateIdx = 0, fpsIdx = 0;
        boolean useHevc = false;
        int lookIdx = 0, exposure = 0, brightness = 0, contrast = 100, saturation = 100, warmth = 0, tint = 0, fade = 0;
        int vignette = 0, sharpen = 0, blur = 0, grain = 0, chromaAb = 0, scanlines = 0, glitch = 0, pixelate = 0;
        int beatShake = 0, zoomPulse = 0, flashPulse = 0, prism = 0, filmBurn = 0, dreamyGlow = 0, radialBlur = 0;
        String customLutPath = null;
        int customLutIntensity = 100;
        boolean invert = false, letterbox = false;
        int cropPreset = 0;
        float cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f;
        int canvasAspectIdx = 0, canvasBgMode = 0;
        final List<Long> beatMarkersMs = new ArrayList<>();
        int rotateDeg = 0;
        boolean flipH = false, flipV = false;
        int audioMode = 0, audioVolume = 100;
        int eq60 = 0, eq230 = 0, eq910 = 0, eq3600 = 0, eq12000 = 0, eqPresetIdx = 0;
        int compressor = 0, noiseGate = 0, stereoWidth = 100, reverb = 0;
        int fadeInDs = 0, fadeOutDs = 0;
        boolean normalize = false, audioOnlyExtract = false;

        // Volvision Studio v2 Multi-Track Timeline & BGM
        String bgmPath = null, bgmName = null;
        int bgmVolume = 70;
        boolean bgmLoop = true, bgmReplaceOriginal = false;
        final List<Ds2VideoProject.Segment> segments = new ArrayList<>();
        final List<Ds2VideoProject.EffectClip> fxClips = new ArrayList<>();
        final List<Ds2StudioLayers.TextLayer> textLayers = new ArrayList<>();
        final List<Ds2StudioLayers.OverlayLayer> overlayLayers = new ArrayList<>();
        final List<Ds2VideoProject.AudioClip> audioClips = new ArrayList<>();

        VideoParams copy() {
            VideoParams c = new VideoParams();
            c.copyFrom(this);
            return c;
        }

        void copyFrom(VideoParams o) {
            if (o == null) return;
            startMs = o.startMs; endMs = o.endMs;
            speedIdx = o.speedIdx; resIdx = o.resIdx; bitrateIdx = o.bitrateIdx; fpsIdx = o.fpsIdx;
            useHevc = o.useHevc;
            lookIdx = o.lookIdx; exposure = o.exposure; brightness = o.brightness;
            contrast = o.contrast; saturation = o.saturation; warmth = o.warmth; tint = o.tint; fade = o.fade;
            vignette = o.vignette; sharpen = o.sharpen; blur = o.blur; grain = o.grain;
            chromaAb = o.chromaAb; scanlines = o.scanlines; glitch = o.glitch; pixelate = o.pixelate;
            beatShake = o.beatShake; zoomPulse = o.zoomPulse; flashPulse = o.flashPulse; prism = o.prism;
            filmBurn = o.filmBurn; dreamyGlow = o.dreamyGlow; radialBlur = o.radialBlur;
            customLutPath = o.customLutPath; customLutIntensity = o.customLutIntensity;
            invert = o.invert; letterbox = o.letterbox;
            cropPreset = o.cropPreset; cropL = o.cropL; cropT = o.cropT; cropR = o.cropR; cropB = o.cropB;
            canvasAspectIdx = o.canvasAspectIdx; canvasBgMode = o.canvasBgMode;
            beatMarkersMs.clear(); beatMarkersMs.addAll(o.beatMarkersMs);
            rotateDeg = o.rotateDeg; flipH = o.flipH; flipV = o.flipV;
            audioMode = o.audioMode; audioVolume = o.audioVolume;
            eq60 = o.eq60; eq230 = o.eq230; eq910 = o.eq910; eq3600 = o.eq3600; eq12000 = o.eq12000; eqPresetIdx = o.eqPresetIdx;
            compressor = o.compressor; noiseGate = o.noiseGate; stereoWidth = o.stereoWidth; reverb = o.reverb;
            fadeInDs = o.fadeInDs; fadeOutDs = o.fadeOutDs;
            normalize = o.normalize; audioOnlyExtract = o.audioOnlyExtract;
            bgmPath = o.bgmPath; bgmName = o.bgmName; bgmVolume = o.bgmVolume;
            bgmLoop = o.bgmLoop; bgmReplaceOriginal = o.bgmReplaceOriginal;
            segments.clear(); for (Ds2VideoProject.Segment sg : o.segments) segments.add(sg.copy());
            fxClips.clear(); for (Ds2VideoProject.EffectClip fx : o.fxClips) fxClips.add(fx.copy());
            textLayers.clear(); for (Ds2StudioLayers.TextLayer tl : o.textLayers) textLayers.add(tl.copy());
            overlayLayers.clear(); for (Ds2StudioLayers.OverlayLayer ov : o.overlayLayers) overlayLayers.add(ov.copy());
            audioClips.clear(); for (Ds2VideoProject.AudioClip ac : o.audioClips) audioClips.add(ac.copy());
        }
    }

    static File processVideo(File input, File output, VideoParams p, Progress cb) throws Exception {
        return Ds2VideoExporter.processVideo(input, output, p, cb);
    }

    private static File processVideoLegacy(File input, File output, VideoParams p, Progress cb) throws Exception {
        File parent = output.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File part = new File(output.getAbsolutePath() + ".part");
        if (part.exists()) part.delete();

        float speed = SPEED_VALUES[Math.max(0, Math.min(SPEED_VALUES.length - 1, p.speedIdx))];
        boolean hasCrop = (p.cropL > 0.005f || p.cropT > 0.005f || p.cropR < 0.995f || p.cropB < 0.995f);
        boolean hasVideoFx = (p.lookIdx != 0 || p.brightness != 0 || p.contrast != 100 || p.saturation != 100
                || p.warmth != 0 || p.vignette > 0 || p.sharpen > 0 || p.grain > 0 || p.chromaAb > 0 || p.letterbox
                || hasCrop || p.rotateDeg != 0 || p.flipH || p.flipV || p.useHevc);
        boolean needVideoTranscode = hasVideoFx || p.resIdx != 0 || Math.abs(speed - 1.0f) > 0.01f;
        boolean needAudioDsp = (p.audioMode == 1) || (p.audioMode == 0 && Math.abs(speed - 1.0f) > 0.01f);

        if (p.audioOnlyExtract) extractAudioM4a(input, part, p, cb);
        else if (!needVideoTranscode && !needAudioDsp) fastRemuxTrim(input, part, p, cb);
        else fullProcessMp4(input, part, p, speed, needVideoTranscode, cb);

        if (cb != null && cb.cancelled()) { part.delete(); throw new IOException("Cancelled"); }
        if (output.exists()) output.delete();
        if (!part.renameTo(output)) throw new IOException("Could not finalize exported file");
        return output;
    }

    static void fastRemuxTrim(File input, File outPart, VideoParams p, Progress cb) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        try {
            ex.setDataSource(input.getAbsolutePath());
            int vSrc = findTrack(ex, "video/");
            int aSrc = p.audioMode == 2 ? -1 : findTrack(ex, "audio/");
            if (vSrc < 0) throw new IOException("No video track found");
            mux = new MediaMuxer(outPart.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int vDst = mux.addTrack(ex.getTrackFormat(vSrc));
            int aDst = aSrc >= 0 ? mux.addTrack(ex.getTrackFormat(aSrc)) : -1;
            mux.start();
            long startUs = Math.max(0L, p.startMs * 1000L);
            long endUs = p.endMs > p.startMs ? p.endMs * 1000L : Long.MAX_VALUE;
            long spanUs = Math.max(1L, endUs < Long.MAX_VALUE ? (endUs - startUs) : 10_000_000L);
            ByteBuffer buf = ByteBuffer.allocateDirect(512 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            if (cb != null) cb.onProgress(10, "Trimming video (lossless)…");
            copyTrackRange(ex, vSrc, mux, vDst, startUs, endUs, spanUs, buf, info, cb, 10, aDst >= 0 ? 75 : 95);
            if (aDst >= 0 && (cb == null || !cb.cancelled())) {
                if (cb != null) cb.onProgress(78, "Copying internal audio…");
                copyTrackRange(ex, aSrc, mux, aDst, startUs, endUs, spanUs, buf, info, cb, 78, 98);
            }
            if (cb != null) cb.onProgress(100, "Done");
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (mux != null) { try { mux.stop(); } catch (Throwable ignored) { } try { mux.release(); } catch (Throwable ignored) { } }
        }
    }

    static void copyTrackRange(MediaExtractor ex, int srcTrack, MediaMuxer mux, int dstTrack,
            long startUs, long endUs, long spanUs, ByteBuffer buf, MediaCodec.BufferInfo info,
            Progress cb, int p0, int p1) {
        ex.selectTrack(srcTrack);
        ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        long basePts = -1, lastPts = -1;
        while (cb == null || !cb.cancelled()) {
            buf.clear();
            int n = ex.readSampleData(buf, 0);
            if (n < 0) break;
            long pts = ex.getSampleTime();
            if (pts > endUs) break;
            if (pts >= startUs || basePts >= 0) {
                if (basePts < 0) basePts = pts;
                long outPts = Math.max(0L, pts - basePts);
                if (outPts <= lastPts) outPts = lastPts + 100L;
                lastPts = outPts;
                info.offset = 0; info.size = n; info.presentationTimeUs = outPts;
                info.flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                mux.writeSampleData(dstTrack, buf, info);
                if (cb != null) cb.onProgress(p0 + (int) Math.min(p1 - p0, (outPts * (p1 - p0)) / spanUs), null);
            }
            ex.advance();
        }
        ex.unselectTrack(srcTrack);
    }

    private static void extractAudioM4a(File input, File outPart, VideoParams p, Progress cb) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        try {
            ex.setDataSource(input.getAbsolutePath());
            int aSrc = findTrack(ex, "audio/");
            if (aSrc < 0) throw new IOException("This video has no audio track");
            if (cb != null) cb.onProgress(10, "Running 5-Band EQ & Audio DSP…");
            short[] pcm = decodeAndDspAudio(input, aSrc, p, 1.0f, cb, 10, 65);
            if (cb != null && cb.cancelled()) return;
            if (cb != null) cb.onProgress(68, "Encoding studio AAC (.m4a)…");
            mux = new MediaMuxer(outPart.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            encodeAacIntoMuxer(pcm, 48000, 2, 192_000, mux, cb, 68, 98);
            if (cb != null) cb.onProgress(100, "Done");
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (mux != null) { try { mux.stop(); } catch (Throwable ignored) { } try { mux.release(); } catch (Throwable ignored) { } }
        }
    }

    private static void fullProcessMp4(File input, File outPart, VideoParams p, float speed,
            boolean transcodeVideo, Progress cb) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        try {
            ex.setDataSource(input.getAbsolutePath());
            int vSrc = findTrack(ex, "video/");
            int aSrc = p.audioMode == 2 ? -1 : findTrack(ex, "audio/");
            if (vSrc < 0) throw new IOException("No video track found");

            File tempAudio = null;
            if (aSrc >= 0 && (p.audioMode == 1 || Math.abs(speed - 1.0f) > 0.01f)) {
                if (cb != null) cb.onProgress(5, "Processing 5-Band EQ & Audio DSP…");
                short[] pcm = decodeAndDspAudio(input, aSrc, p, speed, cb, 5, 30);
                if (cb != null && cb.cancelled()) return;
                tempAudio = new File(outPart.getParentFile(), ".aud-" + System.nanoTime() + ".m4a");
                MediaMuxer am = new MediaMuxer(tempAudio.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                try { encodeAacIntoMuxer(pcm, 48000, 2, 192_000, am, cb, 30, 42); }
                finally { try { am.stop(); } catch (Throwable ignored) { } try { am.release(); } catch (Throwable ignored) { } }
            }

            File tempVideo = null;
            if (transcodeVideo) {
                if (cb != null) cb.onProgress(44, "GPU rendering crop, grade & FX…");
                tempVideo = new File(outPart.getParentFile(), ".vid-" + System.nanoTime() + ".mp4");
                transcodeVideoGl(input, vSrc, tempVideo, p, speed, cb, 44, 90);
            }

            if (cb != null && cb.cancelled()) {
                if (tempAudio != null) tempAudio.delete();
                if (tempVideo != null) tempVideo.delete();
                return;
            }

            if (cb != null) cb.onProgress(92, "Finalizing MP4…");
            mux = new MediaMuxer(outPart.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaExtractor vx = new MediaExtractor();
            MediaExtractor ax = null;
            try {
                File vFile = tempVideo != null ? tempVideo : input;
                vx.setDataSource(vFile.getAbsolutePath());
                int vt = findTrack(vx, "video/");
                int dstV = mux.addTrack(vx.getTrackFormat(vt));
                int dstA = -1, at = -1;
                if (p.audioMode != 2 && (tempAudio != null || aSrc >= 0)) {
                    ax = new MediaExtractor();
                    ax.setDataSource((tempAudio != null ? tempAudio : input).getAbsolutePath());
                    at = findTrack(ax, "audio/");
                    if (at >= 0) dstA = mux.addTrack(ax.getTrackFormat(at));
                }
                mux.start();
                ByteBuffer buf = ByteBuffer.allocateDirect(512 * 1024);
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                long vStart = tempVideo != null ? 0L : Math.max(0L, p.startMs * 1000L);
                long vEnd = tempVideo != null ? Long.MAX_VALUE : (p.endMs > p.startMs ? p.endMs * 1000L : Long.MAX_VALUE);
                copyTrackRange(vx, vt, mux, dstV, vStart, vEnd, 10_000_000L, buf, info, null, 92, 96);
                if (dstA >= 0 && ax != null) {
                    long aStart = tempAudio != null ? 0L : Math.max(0L, p.startMs * 1000L);
                    long aEnd = tempAudio != null ? Long.MAX_VALUE : (p.endMs > p.startMs ? p.endMs * 1000L : Long.MAX_VALUE);
                    copyTrackRange(ax, at, mux, dstA, aStart, aEnd, 10_000_000L, buf, info, null, 96, 99);
                }
            } finally {
                try { vx.release(); } catch (Throwable ignored) { }
                if (ax != null) try { ax.release(); } catch (Throwable ignored) { }
                if (tempAudio != null) tempAudio.delete();
                if (tempVideo != null) tempVideo.delete();
            }
            if (cb != null) cb.onProgress(100, "Done");
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (mux != null) { try { mux.stop(); } catch (Throwable ignored) { } try { mux.release(); } catch (Throwable ignored) { } }
        }
    }

    private static short[] decodeAndDspAudio(File input, int audioTrack, VideoParams p, float speed,
            Progress cb, int p0, int p1) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(input.getAbsolutePath());
            ex.selectTrack(audioTrack);
            MediaFormat fmt = ex.getTrackFormat(audioTrack);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            int srcRate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 48000;
            int srcCh = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            long startUs = Math.max(0L, p.startMs * 1000L);
            long endUs = p.endMs > p.startMs ? p.endMs * 1000L : Long.MAX_VALUE;
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            dec = MediaCodec.createDecoderByType(mime);
            dec.configure(fmt, null, null, 0);
            dec.start();

            List<short[]> chunks = new ArrayList<short[]>();
            int totalSamples = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            while (!outDone && (cb == null || !cb.cancelled())) {
                if (!inDone) {
                    int inIdx = dec.dequeueInputBuffer(10_000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(inIdx);
                        int n = ex.readSampleData(ib, 0);
                        long pts = ex.getSampleTime();
                        if (n < 0 || pts > endUs) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(inIdx, 0, n, pts, 0);
                            ex.advance();
                        }
                    }
                }
                int outIdx = dec.dequeueOutputBuffer(info, 10_000);
                if (outIdx >= 0) {
                    ByteBuffer ob = dec.getOutputBuffer(outIdx);
                    if (ob != null && info.size > 0 && info.presentationTimeUs >= startUs - 50_000L) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ShortBuffer sb = ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                        int count = sb.remaining();
                        short[] raw = new short[count];
                        sb.get(raw);
                        if (srcCh == 1) {
                            short[] stereo = new short[count * 2];
                            for (int i = 0; i < count; i++) { stereo[i * 2] = raw[i]; stereo[i * 2 + 1] = raw[i]; }
                            chunks.add(stereo); totalSamples += stereo.length;
                        } else {
                            chunks.add(raw); totalSamples += raw.length;
                        }
                    }
                    dec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }

            int srcFrames = totalSamples / 2;
            if (srcFrames <= 0) return new short[0];
            float[] stereoIn = new float[srcFrames * 2];
            int pos = 0;
            for (short[] c : chunks) for (short s : c) if (pos < stereoIn.length) stereoIn[pos++] = s / 32768f;
            chunks.clear();

            double step = (srcRate / 48000.0) * speed;
            int outFrames = Math.max(1, (int) (srcFrames / step));
            float[] fbuf = new float[outFrames * 2];
            for (int i = 0; i < outFrames; i++) {
                double srcPos = i * step;
                int i0 = Math.min(srcFrames - 1, (int) srcPos);
                int i1 = Math.min(srcFrames - 1, i0 + 1);
                float frac = (float) (srcPos - i0);
                fbuf[i * 2] = stereoIn[i0 * 2] * (1f - frac) + stereoIn[i1 * 2] * frac;
                fbuf[i * 2 + 1] = stereoIn[i0 * 2 + 1] * (1f - frac) + stereoIn[i1 * 2 + 1] * frac;
            }

            if (p.eq60 != 0) applyBiquad(fbuf, outFrames, 60.0, p.eq60, 0);
            if (p.eq230 != 0) applyBiquad(fbuf, outFrames, 230.0, p.eq230, 1);
            if (p.eq910 != 0) applyBiquad(fbuf, outFrames, 910.0, p.eq910, 1);
            if (p.eq3600 != 0) applyBiquad(fbuf, outFrames, 3600.0, p.eq3600, 1);
            if (p.eq12000 != 0) applyBiquad(fbuf, outFrames, 12000.0, p.eq12000, 2);

            if (p.noiseGate > 0) {
                float thresh = (p.noiseGate / 100f) * 0.045f, env = 0f, gate = 0f;
                for (int i = 0; i < outFrames; i++) {
                    float lvl = Math.max(Math.abs(fbuf[i * 2]), Math.abs(fbuf[i * 2 + 1]));
                    env = env * 0.992f + lvl * 0.008f;
                    gate = gate * 0.985f + (env >= thresh ? 1f : 0f) * 0.015f;
                    fbuf[i * 2] *= gate; fbuf[i * 2 + 1] *= gate;
                }
            }

            if (p.compressor > 0) {
                float amt = p.compressor / 100f, thresh = 0.45f - amt * 0.28f, ratio = 1f + amt * 4.5f, makeup = 1f + amt * 0.85f, env = 0f;
                for (int i = 0; i < outFrames; i++) {
                    float lvl = Math.max(Math.abs(fbuf[i * 2]), Math.abs(fbuf[i * 2 + 1]));
                    env = lvl > env ? (env * 0.92f + lvl * 0.08f) : (env * 0.9985f + lvl * 0.0015f);
                    float g = (env > thresh ? (thresh + (env - thresh) / ratio) / Math.max(1e-5f, env) : 1f) * makeup;
                    fbuf[i * 2] *= g; fbuf[i * 2 + 1] *= g;
                }
            }

            if (p.stereoWidth != 100) {
                float w = p.stereoWidth / 100f;
                for (int i = 0; i < outFrames; i++) {
                    float l = fbuf[i * 2], r = fbuf[i * 2 + 1], mid = (l + r) * 0.5f, side = (l - r) * 0.5f * w;
                    fbuf[i * 2] = mid + side; fbuf[i * 2 + 1] = mid - side;
                }
            }

            if (p.reverb > 0) {
                float wet = (p.reverb / 100f) * 0.42f, fb = 0.72f + (p.reverb / 100f) * 0.14f;
                int[] delays = {1557, 1617, 1491, 1422}, idx = new int[4];
                float[][] combs = new float[4][];
                for (int k = 0; k < 4; k++) combs[k] = new float[delays[k]];
                for (int i = 0; i < outFrames; i++) {
                    float mono = (fbuf[i * 2] + fbuf[i * 2 + 1]) * 0.5f, sumL = 0f, sumR = 0f;
                    for (int k = 0; k < 4; k++) {
                        float d = combs[k][idx[k]];
                        combs[k][idx[k]] = mono + d * fb;
                        if (++idx[k] >= delays[k]) idx[k] = 0;
                        if ((k & 1) == 0) sumL += d; else sumR += d;
                    }
                    fbuf[i * 2] = fbuf[i * 2] * (1f - wet * 0.35f) + sumL * wet * 0.5f;
                    fbuf[i * 2 + 1] = fbuf[i * 2 + 1] * (1f - wet * 0.35f) + sumR * wet * 0.5f;
                }
            }

            float gain = p.audioVolume / 100f;
            if (p.normalize) {
                float peak = 0.001f;
                for (float v : fbuf) peak = Math.max(peak, Math.abs(v));
                gain *= Math.min(3.5f, 0.92f / peak);
            }
            int fadeInF = (int) (p.fadeInDs * 4800L), fadeOutF = (int) (p.fadeOutDs * 4800L);
            short[] out = new short[outFrames * 2];
            for (int i = 0; i < outFrames; i++) {
                float env = gain;
                if (fadeInF > 0 && i < fadeInF) env *= (i / (float) fadeInF);
                if (fadeOutF > 0 && i >= outFrames - fadeOutF) env *= Math.max(0f, (outFrames - i) / (float) fadeOutF);
                for (int c = 0; c < 2; c++) {
                    float x = fbuf[i * 2 + c] * env, ax = Math.abs(x);
                    if (ax > 0.9f) x = Math.copySign(0.9f + 0.1f * (float) Math.tanh((ax - 0.9f) / 0.1f), x);
                    if (x > 1f) x = 1f; else if (x < -1f) x = -1f;
                    out[i * 2 + c] = (short) Math.round(x * 32767f);
                }
            }
            if (cb != null) cb.onProgress(p1, null);
            return out;
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (dec != null) { try { dec.stop(); } catch (Throwable ignored) { } try { dec.release(); } catch (Throwable ignored) { } }
        }
    }

    static void applyBiquad(float[] stereo, int frames, double freqHz, double gainDb, int type) {
        double A = Math.pow(10.0, gainDb / 40.0);
        double w0 = 2.0 * Math.PI * freqHz / 48000.0;
        double cw = Math.cos(w0), sw = Math.sin(w0);
        double alpha = type == 1 ? (sw / (2.0 * 1.1)) : (sw / 2.0 * Math.sqrt((A + 1.0 / A) * (1.0 / 0.85 - 1.0) + 2.0));
        double sa = 2.0 * Math.sqrt(A) * alpha;
        double a0, b0, b1, b2, a1, a2;
        if (type == 0) {
            a0 = (A + 1) + (A - 1) * cw + sa;
            b0 = A * ((A + 1) - (A - 1) * cw + sa) / a0;
            b1 = 2 * A * ((A - 1) - (A + 1) * cw) / a0;
            b2 = A * ((A + 1) - (A - 1) * cw - sa) / a0;
            a1 = -2 * ((A - 1) + (A + 1) * cw) / a0;
            a2 = ((A + 1) + (A - 1) * cw - sa) / a0;
        } else if (type == 2) {
            a0 = (A + 1) - (A - 1) * cw + sa;
            b0 = A * ((A + 1) + (A - 1) * cw + sa) / a0;
            b1 = -2 * A * ((A - 1) + (A + 1) * cw) / a0;
            b2 = A * ((A + 1) + (A - 1) * cw - sa) / a0;
            a1 = 2 * ((A - 1) - (A + 1) * cw) / a0;
            a2 = ((A + 1) - (A - 1) * cw - sa) / a0;
        } else {
            a0 = 1.0 + alpha / A;
            b0 = (1.0 + alpha * A) / a0;
            b1 = (-2.0 * cw) / a0;
            b2 = (1.0 - alpha * A) / a0;
            a1 = (-2.0 * cw) / a0;
            a2 = (1.0 - alpha / A) / a0;
        }
        double[] z1 = new double[2], z2 = new double[2];
        for (int i = 0; i < frames; i++) {
            for (int c = 0; c < 2; c++) {
                double x = stereo[i * 2 + c], y = b0 * x + z1[c];
                z1[c] = b1 * x - a1 * y + z2[c];
                z2[c] = b2 * x - a2 * y;
                stereo[i * 2 + c] = (float) y;
            }
        }
    }

    static void encodeAacIntoMuxer(short[] pcm, int sampleRate, int ch, int bitrate, MediaMuxer mux,
            Progress cb, int p0, int p1) throws Exception {
        MediaFormat af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, ch);
        af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        af.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        MediaCodec enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        enc.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();
        try {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int track = -1, offset = 0;
            boolean started = false, inDone = false, outDone = false;
            long framesFed = 0;
            while (!outDone && (cb == null || !cb.cancelled())) {
                if (!inDone) {
                    int inIdx = enc.dequeueInputBuffer(10_000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = enc.getInputBuffer(inIdx);
                        ib.clear();
                        if (offset >= pcm.length) {
                            enc.queueInputBuffer(inIdx, 0, 0, framesFed * 1_000_000L / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            int shorts = Math.min(pcm.length - offset, Math.min(2048, ib.remaining() / 2));
                            for (int i = 0; i < shorts; i++) {
                                short s = pcm[offset + i];
                                ib.put((byte) (s & 0xFF));
                                ib.put((byte) ((s >>> 8) & 0xFF));
                            }
                            long ptsUs = framesFed * 1_000_000L / sampleRate;
                            framesFed += shorts / ch; offset += shorts;
                            enc.queueInputBuffer(inIdx, 0, shorts * 2, ptsUs, 0);
                        }
                    }
                }
                int outIdx = enc.dequeueOutputBuffer(info, 10_000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(enc.getOutputFormat()); mux.start(); started = true;
                } else if (outIdx >= 0) {
                    ByteBuffer ob = enc.getOutputBuffer(outIdx);
                    if (started && ob != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        ob.position(info.offset); ob.limit(info.offset + info.size);
                        mux.writeSampleData(track, ob, info);
                    }
                    enc.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
                if (cb != null && pcm.length > 0) cb.onProgress(p0 + (int) ((long) offset * (p1 - p0) / pcm.length), null);
            }
        } finally {
            try { enc.stop(); } catch (Throwable ignored) { }
            try { enc.release(); } catch (Throwable ignored) { }
        }
    }

    private static void transcodeVideoGl(File input, int vSrc, File outMp4, VideoParams p, float speed,
            Progress cb, int p0, int p1) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null, enc = null;
        MediaMuxer mux = null;
        GlTranscoder gl = null;
        try {
            ex.setDataSource(input.getAbsolutePath());
            ex.selectTrack(vSrc);
            MediaFormat inFmt = ex.getTrackFormat(vSrc);
            int srcW = inFmt.getInteger(MediaFormat.KEY_WIDTH), srcH = inFmt.getInteger(MediaFormat.KEY_HEIGHT);
            float cw = Math.max(0.08f, p.cropR - p.cropL), ch = Math.max(0.08f, p.cropB - p.cropT);
            int baseW = Math.round(srcW * cw), baseH = Math.round(srcH * ch);
            if (p.rotateDeg == 90 || p.rotateDeg == 270) { int tmp = baseW; baseW = baseH; baseH = tmp; }

            int maxShort = p.resIdx == 1 ? 1080 : (p.resIdx == 2 ? 720 : (p.resIdx == 3 ? 480 : 0));
            int outW = baseW, outH = baseH;
            if (maxShort > 0) {
                int minDim = Math.min(outW, outH);
                if (minDim > maxShort) {
                    float sc = maxShort / (float) minDim;
                    outW = Math.round(outW * sc); outH = Math.round(outH * sc);
                }
            }
            outW = Math.max(64, outW & ~15);
            outH = Math.max(64, outH & ~1);

            int rawBr = BITRATE_VALUES[Math.max(0, Math.min(BITRATE_VALUES.length - 1, p.bitrateIdx))];
            int bitrate = rawBr > 0 ? rawBr : 16_000_000;
            int fps = inFmt.containsKey(MediaFormat.KEY_FRAME_RATE) ? inFmt.getInteger(MediaFormat.KEY_FRAME_RATE) : 30;
            long startUs = Math.max(0L, p.startMs * 1000L);
            long endUs = p.endMs > p.startMs ? p.endMs * 1000L : Long.MAX_VALUE;
            long spanUs = Math.max(1L, endUs < Long.MAX_VALUE ? (endUs - startUs) : 10_000_000L);

            String mime = p.useHevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
            MediaFormat outFmt = MediaFormat.createVideoFormat(mime, outW, outH);
            outFmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            outFmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            outFmt.setInteger(MediaFormat.KEY_FRAME_RATE, Math.max(15, Math.min(60, fps)));
            outFmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

            try {
                enc = MediaCodec.createEncoderByType(mime);
                enc.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            } catch (Throwable hevcErr) {
                if (p.useHevc) {
                    outFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH);
                    outFmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                    outFmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
                    outFmt.setInteger(MediaFormat.KEY_FRAME_RATE, Math.max(15, Math.min(60, fps)));
                    outFmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                    enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                    enc.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                } else throw hevcErr;
            }
            Surface encSurface = enc.createInputSurface();
            enc.start();

            gl = new GlTranscoder(encSurface, outW, outH, p);
            dec = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME));
            dec.configure(inFmt, gl.decoderSurface(), null, 0);
            dec.start();

            mux = new MediaMuxer(outMp4.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            MediaCodec.BufferInfo decInfo = new MediaCodec.BufferInfo(), encInfo = new MediaCodec.BufferInfo();
            int track = -1, frameNum = 0;
            boolean muxStarted = false, inDone = false, decDone = false, encDone = false;
            long basePts = -1, lastOutPts = -1;

            while (!encDone && (cb == null || !cb.cancelled())) {
                if (!inDone) {
                    int inIdx = dec.dequeueInputBuffer(5_000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(inIdx);
                        int n = ex.readSampleData(ib, 0);
                        long pts = ex.getSampleTime();
                        if (n < 0 || pts > endUs) { dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                        else { dec.queueInputBuffer(inIdx, 0, n, pts, 0); ex.advance(); }
                    }
                }
                if (!decDone) {
                    int dIdx = dec.dequeueOutputBuffer(decInfo, 5_000);
                    if (dIdx >= 0) {
                        boolean render = decInfo.size > 0 && decInfo.presentationTimeUs >= startUs;
                        dec.releaseOutputBuffer(dIdx, render);
                        if (render) {
                            if (basePts < 0) basePts = decInfo.presentationTimeUs;
                            long outPtsUs = Math.round((decInfo.presentationTimeUs - basePts) / (double) speed);
                            if (outPtsUs <= lastOutPts) outPtsUs = lastOutPts + 1000L;
                            lastOutPts = outPtsUs;
                            gl.awaitAndDraw(outPtsUs * 1000L, ++frameNum);
                            if (cb != null) cb.onProgress(p0 + (int) Math.min(p1 - p0, ((decInfo.presentationTimeUs - basePts) * (p1 - p0)) / spanUs), null);
                        }
                        if ((decInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) { decDone = true; enc.signalEndOfInputStream(); }
                    }
                }
                int eIdx = enc.dequeueOutputBuffer(encInfo, 5_000);
                if (eIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(enc.getOutputFormat()); mux.start(); muxStarted = true;
                } else if (eIdx >= 0) {
                    ByteBuffer ob = enc.getOutputBuffer(eIdx);
                    if (muxStarted && ob != null && encInfo.size > 0 && (encInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        ob.position(encInfo.offset); ob.limit(encInfo.offset + encInfo.size);
                        mux.writeSampleData(track, ob, encInfo);
                    }
                    enc.releaseOutputBuffer(eIdx, false);
                    if ((encInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encDone = true;
                }
            }
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (dec != null) { try { dec.stop(); } catch (Throwable ignored) { } try { dec.release(); } catch (Throwable ignored) { } }
            if (enc != null) { try { enc.stop(); } catch (Throwable ignored) { } try { enc.release(); } catch (Throwable ignored) { } }
            if (gl != null) gl.release();
            if (mux != null) { try { mux.stop(); } catch (Throwable ignored) { } try { mux.release(); } catch (Throwable ignored) { } }
        }
    }

    static int findTrack(MediaExtractor ex, String prefix) {
        int n = ex.getTrackCount();
        for (int i = 0; i < n; i++) {
            String m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith(prefix)) return i;
        }
        return -1;
    }

    private static final class GlTranscoder implements SurfaceTexture.OnFrameAvailableListener {
        private final EGLDisplay dpy;
        private final EGLContext ctx;
        private final EGLSurface surf;
        private final int texId, prog, aPos, aUv, uMat, uLook, uTone, uFx, uRes;
        private final FloatBuffer quad;
        private final float[] stMat = new float[16];
        private final SurfaceTexture st;
        private final Surface decSurf;
        private final Object frameLock = new Object();
        private boolean frameAvail;
        private final int width, height;
        private final VideoParams p;

        GlTranscoder(Surface encSurface, int w, int h, VideoParams p) {
            this.width = w; this.height = h; this.p = p;
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            EGL14.eglInitialize(dpy, ver, 0, ver, 1);
            int[] attr = {
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE
            };
            EGLConfig[] cfgs = new EGLConfig[1];
            int[] n = new int[1];
            EGL14.eglChooseConfig(dpy, attr, 0, cfgs, 0, 1, n, 0);
            ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            surf = EGL14.eglCreateWindowSurface(dpy, cfgs[0], encSurface, new int[] {EGL14.EGL_NONE}, 0);
            EGL14.eglMakeCurrent(dpy, surf, surf, ctx);

            int[] t = new int[1];
            GLES20.glGenTextures(1, t, 0);
            texId = t[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

            String vs = "attribute vec2 aPos; attribute vec2 aUv; uniform mat4 uMat; varying vec2 vUv; varying vec2 vScr;"
                    + "void main(){ gl_Position=vec4(aPos,0.0,1.0); vScr=aPos*0.5+0.5; vUv=(uMat*vec4(aUv,0.0,1.0)).xy; }";
            String fs = "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float; varying vec2 vUv; varying vec2 vScr; uniform samplerExternalOES sTex;"
                    + "uniform int uLook; uniform vec4 uTone; uniform vec4 uFx; uniform vec4 uRes;"
                    + "float rnd(vec2 co){ return fract(sin(dot(co, vec2(12.9898,78.233)))*43758.5453); }"
                    + "void main(){"
                    + " if(uRes.w > 0.5 && (vScr.y < 0.12 || vScr.y > 0.88)){ gl_FragColor=vec4(0.0,0.0,0.0,1.0); return; }"
                    + " vec2 px = vec2(uRes.x, uRes.y); vec3 c;"
                    + " if(uFx.w > 0.001){ float s = uFx.w * 4.0 * px.x; c.r=texture2D(sTex,vUv+vec2(s,0.0)).r; c.g=texture2D(sTex,vUv).g; c.b=texture2D(sTex,vUv-vec2(s,0.0)).b; }"
                    + " else { c = texture2D(sTex, vUv).rgb; }"
                    + " if(uFx.y > 0.001){ vec3 n=(texture2D(sTex,vUv+vec2(px.x,0.0)).rgb+texture2D(sTex,vUv-vec2(px.x,0.0)).rgb+texture2D(sTex,vUv+vec2(0.0,px.y)).rgb+texture2D(sTex,vUv-vec2(0.0,px.y)).rgb)*0.25; c = c + (c - n) * (uFx.y * 1.4); }"
                    + " float l = dot(c, vec3(0.299,0.587,0.114));"
                    + " if(uLook==1){ c=mix(vec3(l),c,1.15); c=(c-0.5)*1.12+0.5; c*=vec3(1.06,1.01,0.95); }"
                    + " else if(uLook==2){ c*=vec3(1.12,1.04,0.88); c+=vec3(0.02,0.01,-0.02); }"
                    + " else if(uLook==3){ c*=vec3(1.16,0.95,1.22); c=mix(vec3(l),c,1.25); }"
                    + " else if(uLook==4){ c=mix(vec3(l),c,1.42); c=(c-0.5)*1.08+0.5; }"
                    + " else if(uLook==5){ c=vec3(clamp((l-0.5)*1.32+0.5,0.0,1.0)); }"
                    + " else if(uLook==6){ c*=vec3(1.18,1.04,0.84); }"
                    + " else if(uLook==7){ c*=vec3(0.88,0.96,1.20); }"
                    + " else if(uLook==8){ c=(c-0.5)*1.30+0.5; }"
                    + " else if(uLook==9){ c=mix(vec3(l),c,0.35); c=(c-0.5)*1.28+0.5; }"
                    + " l = dot(c, vec3(0.299,0.587,0.114));"
                    + " c = mix(vec3(l), c, uTone.z);"
                    + " c = (c - 0.5) * uTone.y + 0.5 + uTone.x;"
                    + " c *= vec3(1.0 + uTone.w*0.25, 1.0, 1.0 - uTone.w*0.25);"
                    + " if(uFx.x > 0.001){ float d=distance(vScr, vec2(0.5)); c *= clamp(1.0 - smoothstep(0.35,0.82,d)*uFx.x, 0.0, 1.0); }"
                    + " if(uFx.z > 0.001){ c += (rnd(vScr*500.0 + uRes.z) - 0.5) * uFx.z * 0.22; }"
                    + " gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);"
                    + "}";
            prog = linkProgram(vs, fs);
            aPos = GLES20.glGetAttribLocation(prog, "aPos");
            aUv = GLES20.glGetAttribLocation(prog, "aUv");
            uMat = GLES20.glGetUniformLocation(prog, "uMat");
            uLook = GLES20.glGetUniformLocation(prog, "uLook");
            uTone = GLES20.glGetUniformLocation(prog, "uTone");
            uFx = GLES20.glGetUniformLocation(prog, "uFx");
            uRes = GLES20.glGetUniformLocation(prog, "uRes");

            float u0 = p.flipH ? p.cropR : p.cropL, u1 = p.flipH ? p.cropL : p.cropR;
            float vTop = 1f - p.cropT, vBot = 1f - p.cropB;
            float v0 = p.flipV ? vTop : vBot, v1 = p.flipV ? vBot : vTop;

            float[][] uvs = {{u0, v0}, {u1, v0}, {u0, v1}, {u1, v1}};
            int rotSteps = ((p.rotateDeg % 360) + 360) % 360 / 90;
            for (int r = 0; r < rotSteps; r++) {
                float[] bl = uvs[0], br = uvs[1], tl = uvs[2], tr = uvs[3];
                uvs = new float[][] {tl, bl, tr, br};
            }
            float[] verts = {
                    -1f, -1f, uvs[0][0], uvs[0][1],
                     1f, -1f, uvs[1][0], uvs[1][1],
                    -1f,  1f, uvs[2][0], uvs[2][1],
                     1f,  1f, uvs[3][0], uvs[3][1]
            };
            quad = ByteBuffer.allocateDirect(verts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(verts).position(0);

            st = new SurfaceTexture(texId);
            st.setOnFrameAvailableListener(this);
            decSurf = new Surface(st);
        }

        Surface decoderSurface() { return decSurf; }

        @Override public void onFrameAvailable(SurfaceTexture s) {
            synchronized (frameLock) { frameAvail = true; frameLock.notifyAll(); }
        }

        void awaitAndDraw(long ptsNs, int frameNum) {
            synchronized (frameLock) {
                long end = System.currentTimeMillis() + 1500;
                while (!frameAvail && System.currentTimeMillis() < end) {
                    try { frameLock.wait(250); } catch (InterruptedException ignored) { break; }
                }
                frameAvail = false;
            }
            st.updateTexImage();
            st.getTransformMatrix(stMat);
            GLES20.glViewport(0, 0, width, height);
            GLES20.glUseProgram(prog);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
            GLES20.glUniformMatrix4fv(uMat, 1, false, stMat, 0);
            GLES20.glUniform1i(uLook, p.lookIdx);
            GLES20.glUniform4f(uTone, p.brightness / 100f, p.contrast / 100f, p.saturation / 100f, p.warmth / 50f);
            GLES20.glUniform4f(uFx, p.vignette / 100f, p.sharpen / 100f, p.grain / 100f, p.chromaAb / 100f);
            GLES20.glUniform4f(uRes, 1f / width, 1f / height, (frameNum % 1024) * 0.13f, p.letterbox ? 1f : 0f);
            quad.position(0);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(aPos);
            quad.position(2);
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(aUv);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            EGLExt.eglPresentationTimeANDROID(dpy, surf, ptsNs);
            EGL14.eglSwapBuffers(dpy, surf);
        }

        void release() {
            try { decSurf.release(); } catch (Throwable ignored) { }
            try { st.release(); } catch (Throwable ignored) { }
            try { EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); } catch (Throwable ignored) { }
            try { EGL14.eglDestroySurface(dpy, surf); } catch (Throwable ignored) { }
            try { EGL14.eglDestroyContext(dpy, ctx); } catch (Throwable ignored) { }
            try { EGL14.eglTerminate(dpy); } catch (Throwable ignored) { }
        }

        private static int linkProgram(String vs, String fs) {
            int v = compile(GLES20.GL_VERTEX_SHADER, vs);
            int f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
            int p = GLES20.glCreateProgram();
            GLES20.glAttachShader(p, v); GLES20.glAttachShader(p, f); GLES20.glLinkProgram(p);
            return p;
        }

        private static int compile(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src); GLES20.glCompileShader(s);
            return s;
        }
    }
}
