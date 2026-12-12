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
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.LruCache;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Volvision Studio v2 Interactive Layer Engine:
 *  - Unlimited draggable / scalable / rotatable TextLayer items (16 font styles, 8 curated palettes,
 *    linear/radial gradients, curved arc text, 8 blend modes, stroke, neon glow, shadow, 5 box styles).
 *  - Unlimited OverlayLayer items (imported photos, Studio captures & 16 crisp vector stickers/shapes) with:
 *      * Offline Auto Remove BG (Smart Edge-Flood Cutout, Chroma Key w/ Spill Suppress, Luma Dark/Light Key,
 *        Edge Feather & Choke, Invert Cutout, plus interactive Erase/Restore Brush strokes!)
 *      * 10 Blend Modes, 8 Shape Masks, Tint, Border & Drop Shadow.
 *  - Shared by live 60fps canvas preview AND full-res Photo/Video exports for 100% WYSIWYG accuracy.
 */
final class Ds2StudioLayers {
    private Ds2StudioLayers() { }

    static final int LAYER_TEXT = 1, LAYER_OVERLAY = 2;

    static final String[] FONT_NAMES = {
            "Sans Bold", "Sans Light", "Sans Medium", "Condensed Bold",
            "Serif Classic", "Serif Bold", "Serif Italic", "Monospace",
            "Mono Bold", "Cursive Script", "Casual Marker", "Small Caps",
            "Thin Modern", "Black Heavy", "Condensed Light", "Souls Title"
    };

    static final String[] ALIGN_NAMES = {"Left", "Center", "Right"};
    static final String[] ANIM_NAMES = {"None", "Fade", "Pop Zoom", "Slide Up", "Slide Left"};
    static final String[] GRAD_MODES = {"Solid Color", "Linear Horiz", "Linear Vert", "Linear Diag", "Radial Glow"};
    static final String[] BG_STYLES = {"None", "Rounded Pill", "Sharp Box", "Underline Bar", "Ribbon Tag"};
    static final String[] BLEND_NAMES = {"Normal", "Screen", "Multiply", "Overlay", "Add", "Darken", "Lighten", "Soft Tint"};
    static final String[] MASK_NAMES = {"None", "Circle", "Rounded", "Star", "Heart", "Diamond", "Hexagon", "Arch"};
    static final String[] BG_REMOVE_MODES = {"Off (Original)", "Smart Auto Cutout", "Chroma Key", "Remove Black (Luma)", "Remove White (Luma)"};

    static final String[] PALETTE_NAMES = {
            "Souls Gold", "Neon Cyber", "Pastel Pop", "Fire & Ember",
            "Ice & Ocean", "Vintage Ink", "Mono Pro", "Royal Jewel"
    };
    static final int[][] PALETTES = {
            {0xFFFFFFFF, 0xFFF3D99B, 0xFFDFC07A, 0xFFB8863B, 0xFFE07A5F, 0xFF8C2F39, 0xFF2B2D42, 0xFF0A0C12},
            {0xFF00F5D4, 0xFF00BBF9, 0xFF9B5DE5, 0xFFF15BB5, 0xFFFEE440, 0xFFFF2A85, 0xFF39FF14, 0xFF120826},
            {0xFFFFB5E8, 0xFFB28DFF, 0xFF85E3FF, 0xFFBFFCC6, 0xFFFFF5BA, 0xFFFFABAB, 0xFFFBE4FF, 0xFF2D2A3E},
            {0xFFFFF1C1, 0xFFFFD166, 0xFFFF9F1C, 0xFFFF5A1F, 0xFFE63946, 0xFF9D0208, 0xFF370617, 0xFF0B0507},
            {0xFFE0FBFC, 0xFF98C1D9, 0xFF4ED4C6, 0xFF00A8E8, 0xFF007EA7, 0xFF003459, 0xFF1D3557, 0xFF07111F},
            {0xFFF4EDE1, 0xFFE6CCB2, 0xFFDDB892, 0xFFB08968, 0xFF7F5539, 0xFF6B705C, 0xFF3A5A40, 0xFF1B1917},
            {0xFFFFFFFF, 0xFFE5E7EB, 0xFFC0C6D4, 0xFF8E96A8, 0xFF525A6B, 0xFF272C38, 0xFF11141C, 0xFF000000},
            {0xFFFFE5EC, 0xFFFF4D6D, 0xFFC9184A, 0xFF7209B7, 0xFF3A0CA3, 0xFF4361EE, 0xFF2EC4B6, 0xFFFFBE0B}
    };

    static final String[] STICKER_NAMES = {
            "Star", "Heart", "Crown", "Lightning",
            "Ember Flame", "Bonfire Sword", "Arrow Right", "Speech Bubble",
            "Ribbon Seal", "Crosshair", "Diamond", "Sparkles",
            "Verified", "Warning", "Cinema Frame", "Volvision Crest"
    };

    static final int[] CHROMA_PRESETS = {0xFF00FF00, 0xFF0047FF, 0xFF000000, 0xFFFFFFFF, 0xFFFF0033, 0xFF00FFFF};
    static final String[] CHROMA_NAMES = {"Green", "Blue", "Black", "White", "Red", "Cyan"};

    private static int sNextId = 1;
    private static final LruCache<String, Bitmap> SRC_CACHE = new LruCache<String, Bitmap>(16) {
        @Override protected int sizeOf(String k, Bitmap v) { return 1; }
    };
    private static final LruCache<String, Bitmap> PROC_CACHE = new LruCache<String, Bitmap>(16) {
        @Override protected int sizeOf(String k, Bitmap v) { return 1; }
    };

    static final class BrushStroke {
        final boolean erase;
        final float radiusNorm;
        final List<Float> pts = new ArrayList<>(); // pairs of normalized x, y in [0..1]
        BrushStroke(boolean erase, float radiusNorm) { this.erase = erase; this.radiusNorm = radiusNorm; }
        BrushStroke copy() {
            BrushStroke c = new BrushStroke(erase, radiusNorm);
            c.pts.addAll(pts);
            return c;
        }
    }

    static final class TextLayer {
        int id = sNextId++;
        String text = "DARK SOULS II";
        float x = 0.5f, y = 0.5f;
        float scale = 1.0f, rotation = 0f;
        int opacity = 100;
        boolean visible = true, locked = false;

        int fontIdx = 15; // Souls Title default
        String customFontPath = null;
        int align = 1; // 0=L, 1=C, 2=R
        int fontSize = 48;
        int letterSpacing = 8; // /100f
        int lineSpacing = 115; // %
        int curve = 0; // -100..100
        int skewX = 0; // -40..40
        boolean allCaps = false, underline = false, strike = false;

        int color = 0xFFF3D99B;
        int gradMode = 0; // 0=solid, 1..4=gradient
        int color2 = 0xFFFF7A3D;
        int gradAngle = 0;
        int blendMode = 0;

        int strokeWidth = 4;
        int strokeColor = 0xFF080A12;
        int glowRadius = 0;
        int glowColor = 0xFFF3D99B;
        int shadowBlur = 8, shadowDx = 0, shadowDy = 4;
        int shadowColor = 0xCC000000;

        int bgStyle = 0; // 0..4
        int bgColor = 0xFF0A0D16;
        int bgOpacity = 72;
        int bgPad = 14;
        int bgRadius = 14;

        // For Video Studio timed layers (Part 4/5): 0..end = whole video
        long startMs = 0L, endMs = Long.MAX_VALUE;
        int animIn = 0, animOut = 0;

        TextLayer copy() {
            TextLayer c = new TextLayer();
            c.id = id; c.text = text; c.x = x; c.y = y; c.scale = scale; c.rotation = rotation;
            c.opacity = opacity; c.visible = visible; c.locked = locked;
            c.fontIdx = fontIdx; c.customFontPath = customFontPath; c.align = align; c.fontSize = fontSize;
            c.letterSpacing = letterSpacing; c.lineSpacing = lineSpacing; c.curve = curve; c.skewX = skewX;
            c.allCaps = allCaps; c.underline = underline; c.strike = strike;
            c.color = color; c.gradMode = gradMode; c.color2 = color2; c.gradAngle = gradAngle; c.blendMode = blendMode;
            c.strokeWidth = strokeWidth; c.strokeColor = strokeColor;
            c.glowRadius = glowRadius; c.glowColor = glowColor;
            c.shadowBlur = shadowBlur; c.shadowDx = shadowDx; c.shadowDy = shadowDy; c.shadowColor = shadowColor;
            c.bgStyle = bgStyle; c.bgColor = bgColor; c.bgOpacity = bgOpacity; c.bgPad = bgPad; c.bgRadius = bgRadius;
            c.startMs = startMs; c.endMs = endMs; c.animIn = animIn; c.animOut = animOut;
            return c;
        }
    }

    static final class OverlayLayer {
        int id = sNextId++;
        boolean isSticker = false;
        int stickerIdx = 0;
        String name = "Overlay";
        String imagePath = null;
        float x = 0.5f, y = 0.5f;
        float scale = 1.0f, rotation = 0f;
        int opacity = 100;
        boolean flipH = false, flipV = false, visible = true, locked = false;

        int blendMode = 0;
        int maskShape = 0;
        int cornerRadius = 0;
        int tintColor = 0xFFF3D99B;
        int tintAmount = 0;
        int borderWidth = 0;
        int borderColor = 0xFFF3D99B;
        int shadowRadius = 0, shadowDx = 0, shadowDy = 4, shadowColor = 0xBB000000;

        // Per-layer Crop, Auto-Trim Cutout Bounds, Light/Color, Blur & Alpha Silhouette Outline
        float cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f;
        boolean autoTrimBounds = true;
        int brightness = 0, contrast = 100, saturation = 100, warmth = 0, hue = 0, blur = 0;
        int cutoutOutlineWidth = 0;
        int cutoutOutlineColor = 0xFFFFFFFF;

        // Offline Auto Remove BG controls
        int bgMode = 0; // 0=Off, 1=Smart Auto, 2=Chroma, 3=Luma Dark, 4=Luma Light
        int bgTolerance = 32;
        int bgFeather = 2;
        int bgChoke = 0; // -4..4
        int bgKeyColor = 0xFF00FF00;
        int bgSpill = 35;
        boolean bgInvert = false;
        int brushRev = 0;
        final List<BrushStroke> brushStrokes = new ArrayList<>();

        // Sticker color controls
        int stickerColor = 0xFFF3D99B;
        int stickerStrokeColor = 0xFF080A12;
        int stickerStrokeWidth = 3;

        // Video Overlay (Picture-in-Picture / PIP) support
        boolean isVideo = false;
        String videoPath = null;
        long videoTrimInMs = 0L;
        long videoDurationMs = 5000L;
        boolean videoLoop = true;
        boolean videoMuted = false;
        int videoVolume = 100;

        // For Video Studio timed layers
        long startMs = 0L, endMs = Long.MAX_VALUE;
        int animIn = 0, animOut = 0;

        boolean hasCrop() {
            return cropL > 0.004f || cropT > 0.004f || cropR < 0.996f || cropB < 0.996f;
        }

        boolean hasAdjustments() {
            return brightness != 0 || contrast != 100 || saturation != 100 || warmth != 0 || hue != 0
                    || blur > 0 || cutoutOutlineWidth > 0;
        }

        String cacheKey(boolean preview) {
            return id + "|" + imagePath + "|" + bgMode + "|" + bgTolerance + "|" + bgFeather
                    + "|" + bgChoke + "|" + bgKeyColor + "|" + bgSpill + "|" + bgInvert
                    + "|" + brushRev + "|" + Math.round(cropL * 1000) + "," + Math.round(cropT * 1000)
                    + "," + Math.round(cropR * 1000) + "," + Math.round(cropB * 1000)
                    + "|" + autoTrimBounds + "|" + brightness + "|" + contrast + "|" + saturation
                    + "|" + warmth + "|" + hue + "|" + blur + "|" + cutoutOutlineWidth + "|" + cutoutOutlineColor
                    + "|" + (preview ? "p" : "f");
        }

        OverlayLayer copy() {
            OverlayLayer c = new OverlayLayer();
            c.id = id; c.isSticker = isSticker; c.stickerIdx = stickerIdx; c.name = name; c.imagePath = imagePath;
            c.x = x; c.y = y; c.scale = scale; c.rotation = rotation; c.opacity = opacity;
            c.flipH = flipH; c.flipV = flipV; c.visible = visible; c.locked = locked;
            c.blendMode = blendMode; c.maskShape = maskShape; c.cornerRadius = cornerRadius;
            c.tintColor = tintColor; c.tintAmount = tintAmount;
            c.borderWidth = borderWidth; c.borderColor = borderColor; c.shadowRadius = shadowRadius;
            c.shadowDx = shadowDx; c.shadowDy = shadowDy; c.shadowColor = shadowColor;
            c.cropL = cropL; c.cropT = cropT; c.cropR = cropR; c.cropB = cropB; c.autoTrimBounds = autoTrimBounds;
            c.brightness = brightness; c.contrast = contrast; c.saturation = saturation; c.warmth = warmth; c.hue = hue; c.blur = blur;
            c.cutoutOutlineWidth = cutoutOutlineWidth; c.cutoutOutlineColor = cutoutOutlineColor;
            c.bgMode = bgMode; c.bgTolerance = bgTolerance; c.bgFeather = bgFeather; c.bgChoke = bgChoke;
            c.bgKeyColor = bgKeyColor; c.bgSpill = bgSpill; c.bgInvert = bgInvert; c.brushRev = brushRev;
            for (BrushStroke bs : brushStrokes) c.brushStrokes.add(bs.copy());
            c.stickerColor = stickerColor; c.stickerStrokeColor = stickerStrokeColor; c.stickerStrokeWidth = stickerStrokeWidth;
            c.isVideo = isVideo; c.videoPath = videoPath; c.videoTrimInMs = videoTrimInMs;
            c.videoDurationMs = videoDurationMs; c.videoLoop = videoLoop;
            c.videoMuted = videoMuted; c.videoVolume = videoVolume;
            c.startMs = startMs; c.endMs = endMs; c.animIn = animIn; c.animOut = animOut;
            return c;
        }
    }

    static Typeface resolveTypeface(int idx) {
        switch (idx) {
            case 0: return Typeface.create("sans-serif", Typeface.BOLD);
            case 1: return Typeface.create("sans-serif-light", Typeface.NORMAL);
            case 2: return Typeface.create("sans-serif-medium", Typeface.NORMAL);
            case 3: return Typeface.create("sans-serif-condensed", Typeface.BOLD);
            case 4: return Typeface.create(Typeface.SERIF, Typeface.NORMAL);
            case 5: return Typeface.create(Typeface.SERIF, Typeface.BOLD);
            case 6: return Typeface.create(Typeface.SERIF, Typeface.ITALIC);
            case 7: return Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL);
            case 8: return Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
            case 9: return Typeface.create("cursive", Typeface.BOLD);
            case 10: return Typeface.create("casual", Typeface.BOLD);
            case 11: return Typeface.create("sans-serif-smallcaps", Typeface.BOLD);
            case 12: return Typeface.create("sans-serif-thin", Typeface.NORMAL);
            case 13: return Typeface.create("sans-serif-black", Typeface.NORMAL);
            case 14: return Typeface.create("sans-serif-condensed-light", Typeface.NORMAL);
            case 15: return Typeface.create(Typeface.SERIF, Typeface.BOLD); // Souls Title
            default: return Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
        }
    }

    static PorterDuff.Mode resolveBlend(int idx) {
        switch (idx) {
            case 1: return PorterDuff.Mode.SCREEN;
            case 2: return PorterDuff.Mode.MULTIPLY;
            case 3: return PorterDuff.Mode.OVERLAY;
            case 4: return PorterDuff.Mode.ADD;
            case 5: return PorterDuff.Mode.DARKEN;
            case 6: return PorterDuff.Mode.LIGHTEN;
            case 7: return PorterDuff.Mode.SRC_OVER;
            default: return PorterDuff.Mode.SRC_OVER;
        }
    }

    static void evictCaches() {
        SRC_CACHE.evictAll();
        PROC_CACHE.evictAll();
    }

    /** Renders all visible overlays (bottom) then text layers (top) onto target canvas of size w x h. */
    static void drawAllLayers(Canvas c, int w, int h, List<TextLayer> texts, List<OverlayLayer> overlays,
                              long timeMs, boolean filterByTime, boolean preview) {
        drawAllLayers(c, w, h, texts, overlays, timeMs, filterByTime, preview, null);
    }

    static void drawAllLayers(Canvas c, int w, int h, List<TextLayer> texts, List<OverlayLayer> overlays,
                              long timeMs, boolean filterByTime, boolean preview, Runnable onAsyncFrameReady) {
        if (overlays != null) {
            for (OverlayLayer ov : overlays) {
                if (!ov.visible) continue;
                if (filterByTime && (timeMs < ov.startMs || timeMs > ov.endMs)) continue;
                float[] anim = filterByTime ? evalLayerAnim(timeMs, ov.startMs, ov.endMs, ov.animIn, ov.animOut) : null;
                if (anim != null) {
                    int savedOp = ov.opacity; float savedSc = ov.scale; float savedX = ov.x; float savedY = ov.y;
                    ov.opacity = Math.max(0, Math.min(100, Math.round(savedOp * anim[0])));
                    ov.scale = savedSc * anim[1]; ov.x = savedX + anim[2]; ov.y = savedY + anim[3];
                    drawOverlayLayer(c, w, h, ov, timeMs, preview, onAsyncFrameReady);
                    ov.opacity = savedOp; ov.scale = savedSc; ov.x = savedX; ov.y = savedY;
                } else {
                    drawOverlayLayer(c, w, h, ov, timeMs, preview, onAsyncFrameReady);
                }
            }
        }
        if (texts != null) {
            for (TextLayer tl : texts) {
                if (!tl.visible || tl.text == null || tl.text.trim().isEmpty()) continue;
                if (filterByTime && (timeMs < tl.startMs || timeMs > tl.endMs)) continue;
                float[] anim = filterByTime ? evalLayerAnim(timeMs, tl.startMs, tl.endMs, tl.animIn, tl.animOut) : null;
                if (anim != null) {
                    int savedOp = tl.opacity; float savedSc = tl.scale; float savedX = tl.x; float savedY = tl.y;
                    tl.opacity = Math.max(0, Math.min(100, Math.round(savedOp * anim[0])));
                    tl.scale = savedSc * anim[1]; tl.x = savedX + anim[2]; tl.y = savedY + anim[3];
                    drawTextLayer(c, w, h, tl);
                    tl.opacity = savedOp; tl.scale = savedSc; tl.x = savedX; tl.y = savedY;
                } else {
                    drawTextLayer(c, w, h, tl);
                }
            }
        }
    }

    /** Returns [alphaMul, scaleMul, dxNorm, dyNorm] for smooth 450ms entrance/exit animations (or null if idle). */
    private static float[] evalLayerAnim(long tMs, long startMs, long endMs, int animIn, int animOut) {
        if (animIn <= 0 && animOut <= 0) return null;
        float alpha = 1f, sc = 1f, dx = 0f, dy = 0f;
        boolean active = false;
        long dur = 450L;
        if (animIn > 0 && tMs >= startMs && tMs < startMs + dur) {
            float u = Math.max(0f, Math.min(1f, (tMs - startMs) / (float) dur));
            float ease = 1f - (1f - u) * (1f - u);
            active = true;
            if (animIn == 1) alpha *= ease;
            else if (animIn == 2) { alpha *= ease; sc *= (0.45f + 0.55f * ease); }
            else if (animIn == 3) { alpha *= ease; dy += (1f - ease) * 0.14f; }
            else if (animIn == 4) { alpha *= ease; dx += (1f - ease) * 0.18f; }
        }
        if (animOut > 0 && endMs < Long.MAX_VALUE / 2 && tMs <= endMs && tMs > endMs - dur) {
            float u = Math.max(0f, Math.min(1f, (endMs - tMs) / (float) dur));
            float ease = 1f - (1f - u) * (1f - u);
            active = true;
            if (animOut == 1) alpha *= ease;
            else if (animOut == 2) { alpha *= ease; sc *= (0.45f + 0.55f * ease); }
            else if (animOut == 3) { alpha *= ease; dy -= (1f - ease) * 0.14f; }
            else if (animOut == 4) { alpha *= ease; dx -= (1f - ease) * 0.18f; }
        }
        return active ? new float[] {alpha, sc, dx, dy} : null;
    }

    /** Measures local (unrotated, unscaled-around-center) bounding box of a TextLayer for canvas selection handles. */
    static RectF measureTextLocalBounds(int w, int h, TextLayer tl) {
        float unit = Math.min(w, h) / 720f;
        Paint p = makeTextPaint(tl, unit);
        String raw = (tl.allCaps || tl.fontIdx == 15) ? tl.text.toUpperCase(Locale.ROOT) : tl.text;
        String[] lines = raw.split("\\n");
        float maxW = 0f;
        for (String ln : lines) maxW = Math.max(maxW, p.measureText(ln));
        Paint.FontMetrics fm = p.getFontMetrics();
        float lineH = (fm.descent - fm.ascent) * (tl.lineSpacing / 100f);
        float totalH = lineH * Math.max(1, lines.length);
        float pad = (tl.bgStyle > 0 ? tl.bgPad * unit : 10f * unit) + tl.strokeWidth * unit;
        if (Math.abs(tl.curve) > 5) {
            float extra = Math.abs(tl.curve) * 0.65f * unit;
            return new RectF(-maxW * 0.56f - pad, -totalH * 0.55f - extra - pad,
                    maxW * 0.56f + pad, totalH * 0.55f + extra + pad);
        }
        return new RectF(-maxW * 0.5f - pad, -totalH * 0.5f - pad, maxW * 0.5f + pad, totalH * 0.5f + pad);
    }

    /** Measures local bounding box of an OverlayLayer around its center. */
    static RectF measureOverlayLocalBounds(int w, int h, OverlayLayer ov, boolean preview) {
        float base = Math.min(w, h) * 0.36f;
        if (ov.isSticker) {
            return new RectF(-base * 0.5f, -base * 0.5f, base * 0.5f, base * 0.5f);
        }
        Bitmap bmp = ov.isVideo
                ? Ds2PipFrameCache.getPreviewFrame(ov.videoPath, ov.videoTrimInMs, null)
                : loadProcessedOverlay(ov, preview);
        if (bmp == null) return new RectF(-base * 0.5f, -base * 0.5f, base * 0.5f, base * 0.5f);
        float aspect = bmp.getWidth() / (float) Math.max(1, bmp.getHeight());
        float dw, dh;
        if (aspect >= 1f) { dw = base; dh = base / aspect; }
        else { dh = base; dw = base * aspect; }
        return new RectF(-dw * 0.5f, -dh * 0.5f, dw * 0.5f, dh * 0.5f);
    }

    private static Paint makeTextPaint(TextLayer tl, float unit) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(Ds2CustomLibrary.loadTypeface(tl.customFontPath, tl.fontIdx));
        p.setTextSize(Math.max(12f, tl.fontSize * unit * 1.15f));
        float ls = tl.letterSpacing / 100f;
        if (tl.fontIdx == 15 && tl.letterSpacing == 8) ls = 0.18f;
        p.setLetterSpacing(ls);
        if (tl.skewX != 0) p.setTextSkewX(-tl.skewX / 100f);
        p.setUnderlineText(tl.underline);
        p.setStrikeThruText(tl.strike);
        return p;
    }

    static void drawTextLayer(Canvas canvas, int w, int h, TextLayer tl) {
        float unit = Math.min(w, h) / 720f;
        Paint tp = makeTextPaint(tl, unit);
        String raw = (tl.allCaps || tl.fontIdx == 15) ? tl.text.toUpperCase(Locale.ROOT) : tl.text;
        String[] lines = raw.split("\\n");
        float maxW = 0f;
        for (String ln : lines) maxW = Math.max(maxW, tp.measureText(ln));
        Paint.FontMetrics fm = tp.getFontMetrics();
        float singleH = fm.descent - fm.ascent;
        float lineH = singleH * (tl.lineSpacing / 100f);
        float totalH = lineH * lines.length;

        canvas.save();
        canvas.translate(tl.x * w, tl.y * h);
        canvas.rotate(tl.rotation);
        canvas.scale(tl.scale, tl.scale);

        int masterAlpha = clamp(Math.round(tl.opacity * 2.55f), 0, 255);
        int layerCount = -1;
        if (tl.blendMode > 0 && tl.blendMode < 7) {
            Paint lp = new Paint();
            lp.setAlpha(masterAlpha);
            lp.setXfermode(new PorterDuffXfermode(resolveBlend(tl.blendMode)));
            RectF b = measureTextLocalBounds(w, h, tl);
            b.inset(-40f * unit, -40f * unit);
            layerCount = canvas.saveLayer(b, lp);
        }

        // Background box / pill / underline / ribbon
        if (tl.bgStyle > 0 && tl.bgOpacity > 0) {
            float pad = tl.bgPad * unit;
            RectF bgR = new RectF(-maxW * 0.5f - pad, -totalH * 0.5f - pad * 0.65f,
                    maxW * 0.5f + pad, totalH * 0.5f + pad * 0.65f);
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
            int ba = clamp(Math.round((tl.bgOpacity / 100f) * masterAlpha), 0, 255);
            bp.setColor((tl.bgColor & 0x00FFFFFF) | (ba << 24));
            if (tl.bgStyle == 1) {
                float rad = Math.max(bgR.height() * 0.5f, tl.bgRadius * unit);
                canvas.drawRoundRect(bgR, rad, rad, bp);
            } else if (tl.bgStyle == 2) {
                canvas.drawRoundRect(bgR, tl.bgRadius * unit, tl.bgRadius * unit, bp);
            } else if (tl.bgStyle == 3) {
                canvas.drawRoundRect(new RectF(bgR.left, bgR.bottom - Math.max(4f, 6f * unit), bgR.right, bgR.bottom),
                        3f * unit, 3f * unit, bp);
            } else if (tl.bgStyle == 4) {
                Path rib = new Path();
                float cut = 14f * unit;
                rib.moveTo(bgR.left - cut, bgR.top);
                rib.lineTo(bgR.right + cut, bgR.top);
                rib.lineTo(bgR.right, bgR.centerY());
                rib.lineTo(bgR.right + cut, bgR.bottom);
                rib.lineTo(bgR.left - cut, bgR.bottom);
                rib.lineTo(bgR.left, bgR.centerY());
                rib.close();
                canvas.drawPath(rib, bp);
            }
        }

        // Curved arc text vs multi-line straight text
        boolean curved = Math.abs(tl.curve) >= 5;
        if (curved) {
            String single = raw.replace('\n', ' ');
            float tw = Math.max(20f, tp.measureText(single));
            float bend = tl.curve / 100f; // -1..1
            float sweep = Math.min(280f, Math.max(18f, Math.abs(bend) * 200f));
            float radius = (float) ((tw * 180.0) / (Math.PI * sweep));
            Path arc = new Path();
            if (bend > 0) {
                RectF oval = new RectF(-radius, -radius * 0.15f, radius, radius * 1.85f);
                arc.addArc(oval, 270f - sweep * 0.5f, sweep);
            } else {
                RectF oval = new RectF(-radius, -radius * 1.85f, radius, radius * 0.15f);
                arc.addArc(oval, 90f + sweep * 0.5f, -sweep);
            }
            tp.setTextAlign(Paint.Align.CENTER);
            drawStyledTextPath(canvas, single, arc, tp, tl, unit, masterAlpha, maxW, totalH);
        } else {
            tp.setTextAlign(tl.align == 0 ? Paint.Align.LEFT : (tl.align == 2 ? Paint.Align.RIGHT : Paint.Align.CENTER));
            float drawX = tl.align == 0 ? -maxW * 0.5f : (tl.align == 2 ? maxW * 0.5f : 0f);
            float startY = -totalH * 0.5f - fm.ascent + (lineH - singleH) * 0.5f;
            for (int i = 0; i < lines.length; i++) {
                float ly = startY + i * lineH;
                drawStyledTextLine(canvas, lines[i], drawX, ly, tp, tl, unit, masterAlpha, maxW, totalH);
            }
        }

        if (layerCount >= 0) canvas.restoreToCount(layerCount);
        canvas.restore();
    }

    private static Shader buildTextShader(TextLayer tl, float w, float h) {
        if (tl.gradMode == 0) return null;
        float hw = Math.max(10f, w * 0.5f), hh = Math.max(10f, h * 0.5f);
        if (tl.gradMode == 1) {
            return new LinearGradient(-hw, 0, hw, 0, tl.color, tl.color2, Shader.TileMode.CLAMP);
        } else if (tl.gradMode == 2) {
            return new LinearGradient(0, -hh, 0, hh, tl.color, tl.color2, Shader.TileMode.CLAMP);
        } else if (tl.gradMode == 3) {
            double rad = Math.toRadians(tl.gradAngle + 45);
            float dx = (float) Math.cos(rad) * hw, dy = (float) Math.sin(rad) * hh;
            return new LinearGradient(-dx, -dy, dx, dy, tl.color, tl.color2, Shader.TileMode.CLAMP);
        } else {
            return new RadialGradient(0, 0, Math.max(hw, hh) * 1.1f, tl.color, tl.color2, Shader.TileMode.CLAMP);
        }
    }

    private static void drawStyledTextLine(Canvas c, String line, float x, float y, Paint base, TextLayer tl,
                                           float unit, int masterAlpha, float maxW, float totalH) {
        if (tl.glowRadius > 0) {
            Paint gp = new Paint(base);
            gp.setColor((tl.glowColor & 0x00FFFFFF) | (masterAlpha << 24));
            gp.setShadowLayer(tl.glowRadius * unit * 1.2f, 0, 0, tl.glowColor);
            c.drawText(line, x, y, gp);
            c.drawText(line, x, y, gp);
        }
        if (tl.strokeWidth > 0) {
            Paint sp = new Paint(base);
            sp.setStyle(Paint.Style.STROKE);
            sp.setStrokeJoin(Paint.Join.ROUND);
            sp.setStrokeCap(Paint.Cap.ROUND);
            sp.setStrokeWidth(tl.strokeWidth * unit * 1.35f);
            sp.setColor((tl.strokeColor & 0x00FFFFFF) | (masterAlpha << 24));
            if (tl.shadowBlur > 0) sp.setShadowLayer(tl.shadowBlur * unit, tl.shadowDx * unit, tl.shadowDy * unit, tl.shadowColor);
            c.drawText(line, x, y, sp);
        }
        Paint fp = new Paint(base);
        fp.setColor((tl.color & 0x00FFFFFF) | (masterAlpha << 24));
        Shader sh = buildTextShader(tl, maxW, totalH);
        if (sh != null) { fp.setShader(sh); fp.setAlpha(masterAlpha); }
        if (tl.strokeWidth == 0 && tl.shadowBlur > 0) {
            fp.setShadowLayer(tl.shadowBlur * unit, tl.shadowDx * unit, tl.shadowDy * unit, tl.shadowColor);
        }
        c.drawText(line, x, y, fp);
    }

    private static void drawStyledTextPath(Canvas c, String line, Path path, Paint base, TextLayer tl,
                                           float unit, int masterAlpha, float maxW, float totalH) {
        if (tl.glowRadius > 0) {
            Paint gp = new Paint(base);
            gp.setColor((tl.glowColor & 0x00FFFFFF) | (masterAlpha << 24));
            gp.setShadowLayer(tl.glowRadius * unit * 1.2f, 0, 0, tl.glowColor);
            c.drawTextOnPath(line, path, 0, 0, gp);
        }
        if (tl.strokeWidth > 0) {
            Paint sp = new Paint(base);
            sp.setStyle(Paint.Style.STROKE);
            sp.setStrokeJoin(Paint.Join.ROUND);
            sp.setStrokeWidth(tl.strokeWidth * unit * 1.35f);
            sp.setColor((tl.strokeColor & 0x00FFFFFF) | (masterAlpha << 24));
            c.drawTextOnPath(line, path, 0, 0, sp);
        }
        Paint fp = new Paint(base);
        fp.setColor((tl.color & 0x00FFFFFF) | (masterAlpha << 24));
        Shader sh = buildTextShader(tl, maxW, totalH);
        if (sh != null) { fp.setShader(sh); fp.setAlpha(masterAlpha); }
        if (tl.shadowBlur > 0) fp.setShadowLayer(tl.shadowBlur * unit, tl.shadowDx * unit, tl.shadowDy * unit, tl.shadowColor);
        c.drawTextOnPath(line, path, 0, 0, fp);
    }

    // ---- Overlay Layer Rendering (Image Overlays + Live Video PIP Overlays + 16 Stickers + 8 Shape Masks) ----
    static void drawOverlayLayer(Canvas canvas, int w, int h, OverlayLayer ov, boolean preview) {
        drawOverlayLayer(canvas, w, h, ov, 0L, preview, null);
    }

    static void drawOverlayLayer(Canvas canvas, int w, int h, OverlayLayer ov, long timeMs,
                                 boolean preview, Runnable onAsyncFrameReady) {
        float unit = Math.min(w, h) / 720f;
        Bitmap pipBmp = null;
        if (ov.isVideo && ov.videoPath != null) {
            long relMs = Math.max(0L, timeMs - ov.startMs);
            long avail = Math.max(250L, ov.videoDurationMs - ov.videoTrimInMs);
            long srcMs = ov.videoTrimInMs + (ov.videoLoop ? (relMs % avail) : Math.min(Math.max(0L, avail - 33L), relMs));
            pipBmp = preview
                    ? Ds2PipFrameCache.getPreviewFrame(ov.videoPath, srcMs, onAsyncFrameReady)
                    : Ds2PipFrameCache.getExportFrame(ov.videoPath, srcMs);
        }
        RectF local;
        if (ov.isVideo && pipBmp != null && !pipBmp.isRecycled()) {
            float base = Math.min(w, h) * 0.36f;
            float aspect = pipBmp.getWidth() / (float) Math.max(1, pipBmp.getHeight());
            float dw = aspect >= 1f ? base : base * aspect;
            float dh = aspect >= 1f ? base / aspect : base;
            local = new RectF(-dw * 0.5f, -dh * 0.5f, dw * 0.5f, dh * 0.5f);
        } else {
            local = measureOverlayLocalBounds(w, h, ov, preview);
        }
        int masterAlpha = clamp(Math.round(ov.opacity * 2.55f), 0, 255);

        canvas.save();
        canvas.translate(ov.x * w, ov.y * h);
        canvas.rotate(ov.rotation);
        canvas.scale(ov.scale * (ov.flipH ? -1f : 1f), ov.scale * (ov.flipV ? -1f : 1f));

        int layerId = -1;
        if (ov.blendMode > 0 && ov.blendMode < 7) {
            Paint lp = new Paint();
            lp.setAlpha(masterAlpha);
            lp.setXfermode(new PorterDuffXfermode(resolveBlend(ov.blendMode)));
            RectF padR = new RectF(local);
            padR.inset(-30f * unit, -30f * unit);
            layerId = canvas.saveLayer(padR, lp);
        }

        if (ov.isSticker) {
            drawVectorSticker(canvas, local, ov, unit, layerId >= 0 ? 255 : masterAlpha);
        } else {
            Bitmap bmp = ov.isVideo ? pipBmp : loadProcessedOverlay(ov, preview);
            if (bmp != null) {
                Path maskPath = buildMaskPath(ov.maskShape, local, ov.cornerRadius * unit * 2.2f);
                if (ov.shadowRadius > 0) {
                    Paint shp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    shp.setColor(0x01000000);
                    shp.setShadowLayer(ov.shadowRadius * unit, ov.shadowDx * unit, ov.shadowDy * unit, ov.shadowColor);
                    if (maskPath != null) canvas.drawPath(maskPath, shp);
                    else canvas.drawRect(local, shp);
                }
                canvas.save();
                if (maskPath != null) canvas.clipPath(maskPath);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                p.setAlpha(layerId >= 0 ? 255 : masterAlpha);
                if (ov.tintAmount > 0) {
                    int ta = clamp(Math.round(ov.tintAmount * 2.1f), 0, 220);
                    p.setColorFilter(new PorterDuffColorFilter((ov.tintColor & 0x00FFFFFF) | (ta << 24), PorterDuff.Mode.SRC_ATOP));
                }
                canvas.drawBitmap(bmp, null, local, p);
                canvas.restore();

                if (ov.borderWidth > 0) {
                    Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    bp.setStyle(Paint.Style.STROKE);
                    bp.setStrokeWidth(ov.borderWidth * unit * 1.4f);
                    bp.setColor((ov.borderColor & 0x00FFFFFF) | ((layerId >= 0 ? 255 : masterAlpha) << 24));
                    if (maskPath != null) canvas.drawPath(maskPath, bp);
                    else canvas.drawRect(local, bp);
                }
            }
        }

        if (layerId >= 0) canvas.restoreToCount(layerId);
        canvas.restore();
    }

    private static Path buildMaskPath(int maskShape, RectF r, float customRad) {
        if (maskShape == 0 && customRad <= 1f) return null;
        Path p = new Path();
        float cx = r.centerX(), cy = r.centerY();
        float rx = r.width() * 0.5f, ry = r.height() * 0.5f;
        float rad = Math.min(rx, ry);
        switch (maskShape) {
            case 0: // custom rounded corners
                p.addRoundRect(r, customRad, customRad, Path.Direction.CW);
                return p;
            case 1: // Circle
                p.addCircle(cx, cy, rad, Path.Direction.CW);
                return p;
            case 2: // Rounded
                p.addRoundRect(r, rad * 0.35f, rad * 0.35f, Path.Direction.CW);
                return p;
            case 3: // 5-point Star
                for (int i = 0; i < 10; i++) {
                    double a = Math.toRadians(i * 36.0 - 90.0);
                    float d = (i % 2 == 0) ? rad : rad * 0.44f;
                    float px = cx + (float) Math.cos(a) * d, py = cy + (float) Math.sin(a) * d;
                    if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
                }
                p.close();
                return p;
            case 4: // Heart
                p.moveTo(cx, cy + rad * 0.85f);
                p.cubicTo(cx - rad * 1.15f, cy + rad * 0.15f, cx - rad * 0.95f, cy - rad * 0.95f, cx, cy - rad * 0.3f);
                p.cubicTo(cx + rad * 0.95f, cy - rad * 0.95f, cx + rad * 1.15f, cy + rad * 0.15f, cx, cy + rad * 0.85f);
                p.close();
                return p;
            case 5: // Diamond
                p.moveTo(cx, cy - ry); p.lineTo(cx + rx, cy); p.lineTo(cx, cy + ry); p.lineTo(cx - rx, cy); p.close();
                return p;
            case 6: // Hexagon
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(i * 60.0 - 30.0);
                    float px = cx + (float) Math.cos(a) * rad, py = cy + (float) Math.sin(a) * rad;
                    if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
                }
                p.close();
                return p;
            case 7: // Arch
                p.moveTo(r.left, r.bottom);
                p.lineTo(r.left, cy);
                p.arcTo(new RectF(r.left, r.top, r.right, r.top + r.width()), 180f, 180f, false);
                p.lineTo(r.right, r.bottom);
                p.close();
                return p;
            default:
                return null;
        }
    }

    private static void drawVectorSticker(Canvas c, RectF r, OverlayLayer ov, float unit, int alpha) {
        float cx = r.centerX(), cy = r.centerY(), rad = Math.min(r.width(), r.height()) * 0.45f;
        Path path = new Path();
        switch (ov.stickerIdx) {
            case 0: // Star
                path = buildMaskPath(3, r, 0); break;
            case 1: // Heart
                path = buildMaskPath(4, r, 0); break;
            case 2: // Crown
                path.moveTo(cx - rad * 0.9f, cy + rad * 0.55f);
                path.lineTo(cx - rad, cy - rad * 0.45f);
                path.lineTo(cx - rad * 0.42f, cy + rad * 0.05f);
                path.lineTo(cx, cy - rad * 0.72f);
                path.lineTo(cx + rad * 0.42f, cy + rad * 0.05f);
                path.lineTo(cx + rad, cy - rad * 0.45f);
                path.lineTo(cx + rad * 0.9f, cy + rad * 0.55f);
                path.close();
                break;
            case 3: // Lightning
                path.moveTo(cx + rad * 0.15f, cy - rad);
                path.lineTo(cx - rad * 0.55f, cy + rad * 0.05f);
                path.lineTo(cx - rad * 0.02f, cy + rad * 0.05f);
                path.lineTo(cx - rad * 0.25f, cy + rad);
                path.lineTo(cx + rad * 0.55f, cy - rad * 0.12f);
                path.lineTo(cx + rad * 0.05f, cy - rad * 0.12f);
                path.close();
                break;
            case 4: // Ember Flame
                path.moveTo(cx, cy - rad);
                path.cubicTo(cx + rad * 0.75f, cy - rad * 0.25f, cx + rad * 0.85f, cy + rad * 0.75f, cx, cy + rad);
                path.cubicTo(cx - rad * 0.85f, cy + rad * 0.75f, cx - rad * 0.75f, cy - rad * 0.25f, cx, cy - rad);
                path.close();
                break;
            case 5: // Bonfire Sword
                path.moveTo(cx, cy - rad);
                path.lineTo(cx + rad * 0.14f, cy + rad * 0.22f);
                path.lineTo(cx + rad * 0.58f, cy + rad * 0.22f);
                path.lineTo(cx + rad * 0.58f, cy + rad * 0.36f);
                path.lineTo(cx + rad * 0.10f, cy + rad * 0.36f);
                path.lineTo(cx + rad * 0.10f, cy + rad * 0.92f);
                path.lineTo(cx - rad * 0.10f, cy + rad * 0.92f);
                path.lineTo(cx - rad * 0.10f, cy + rad * 0.36f);
                path.lineTo(cx - rad * 0.58f, cy + rad * 0.36f);
                path.lineTo(cx - rad * 0.58f, cy + rad * 0.22f);
                path.lineTo(cx - rad * 0.14f, cy + rad * 0.22f);
                path.close();
                break;
            case 6: // Arrow Right
                path.moveTo(cx - rad, cy - rad * 0.28f);
                path.lineTo(cx + rad * 0.15f, cy - rad * 0.28f);
                path.lineTo(cx + rad * 0.15f, cy - rad * 0.72f);
                path.lineTo(cx + rad, cy);
                path.lineTo(cx + rad * 0.15f, cy + rad * 0.72f);
                path.lineTo(cx + rad * 0.15f, cy + rad * 0.28f);
                path.lineTo(cx - rad, cy + rad * 0.28f);
                path.close();
                break;
            case 7: // Speech Bubble
                path.addRoundRect(new RectF(cx - rad, cy - rad * 0.75f, cx + rad, cy + rad * 0.45f), rad * 0.28f, rad * 0.28f, Path.Direction.CW);
                path.moveTo(cx - rad * 0.35f, cy + rad * 0.42f);
                path.lineTo(cx - rad * 0.65f, cy + rad * 0.92f);
                path.lineTo(cx + rad * 0.05f, cy + rad * 0.42f);
                path.close();
                break;
            case 8: // Ribbon Seal
                for (int i = 0; i < 24; i++) {
                    double a = Math.toRadians(i * 15.0);
                    float d = (i % 2 == 0) ? rad : rad * 0.82f;
                    float px = cx + (float) Math.cos(a) * d, py = cy + (float) Math.sin(a) * d;
                    if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                path.close();
                break;
            case 9: // Crosshair
                path.addCircle(cx, cy, rad * 0.68f, Path.Direction.CW);
                path.moveTo(cx - rad, cy); path.lineTo(cx + rad, cy);
                path.moveTo(cx, cy - rad); path.lineTo(cx, cy + rad);
                break;
            case 10: // Diamond
                path = buildMaskPath(5, r, 0); break;
            case 11: // 4-Point Sparkle
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(i * 45.0 - 90.0);
                    float d = (i % 2 == 0) ? rad : rad * 0.26f;
                    float px = cx + (float) Math.cos(a) * d, py = cy + (float) Math.sin(a) * d;
                    if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                path.close();
                break;
            case 12: // Verified Check
                path.moveTo(cx - rad * 0.78f, cy + rad * 0.04f);
                path.lineTo(cx - rad * 0.22f, cy + rad * 0.58f);
                path.lineTo(cx + rad * 0.82f, cy - rad * 0.56f);
                break;
            case 13: // Warning Triangle
                path.moveTo(cx, cy - rad * 0.88f);
                path.lineTo(cx + rad * 0.94f, cy + rad * 0.78f);
                path.lineTo(cx - rad * 0.94f, cy + rad * 0.78f);
                path.close();
                break;
            case 14: // Cinema Viewfinder Corners
                float cLen = rad * 0.48f;
                path.moveTo(cx - rad, cy - rad + cLen); path.lineTo(cx - rad, cy - rad); path.lineTo(cx - rad + cLen, cy - rad);
                path.moveTo(cx + rad - cLen, cy - rad); path.lineTo(cx + rad, cy - rad); path.lineTo(cx + rad, cy - rad + cLen);
                path.moveTo(cx + rad, cy + rad - cLen); path.lineTo(cx + rad, cy + rad); path.lineTo(cx + rad - cLen, cy + rad);
                path.moveTo(cx - rad + cLen, cy + rad); path.lineTo(cx - rad, cy + rad); path.lineTo(cx - rad, cy + rad - cLen);
                break;
            default: // Volvision V Crest
                path.moveTo(cx - rad * 0.88f, cy - rad * 0.62f);
                path.lineTo(cx - rad * 0.42f, cy - rad * 0.62f);
                path.lineTo(cx, cy + rad * 0.35f);
                path.lineTo(cx + rad * 0.42f, cy - rad * 0.62f);
                path.lineTo(cx + rad * 0.88f, cy - rad * 0.62f);
                path.lineTo(cx + rad * 0.14f, cy + rad * 0.82f);
                path.lineTo(cx - rad * 0.14f, cy + rad * 0.82f);
                path.close();
                break;
        }
        boolean strokeOnly = (ov.stickerIdx == 9 || ov.stickerIdx == 12 || ov.stickerIdx == 14);
        Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
        fp.setColor((ov.stickerColor & 0x00FFFFFF) | (alpha << 24));
        if (ov.shadowRadius > 0) fp.setShadowLayer(ov.shadowRadius * unit, 0, 3f * unit, 0xCC000000);
        if (strokeOnly) {
            fp.setStyle(Paint.Style.STROKE);
            fp.setStrokeWidth(Math.max(5f * unit, ov.stickerStrokeWidth * unit * 2.5f));
            fp.setStrokeCap(Paint.Cap.ROUND);
            fp.setStrokeJoin(Paint.Join.ROUND);
            c.drawPath(path, fp);
        } else {
            fp.setStyle(Paint.Style.FILL);
            c.drawPath(path, fp);
            if (ov.stickerStrokeWidth > 0) {
                Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
                sp.setStyle(Paint.Style.STROKE);
                sp.setStrokeWidth(ov.stickerStrokeWidth * unit * 1.4f);
                sp.setStrokeJoin(Paint.Join.ROUND);
                sp.setColor((ov.stickerStrokeColor & 0x00FFFFFF) | (alpha << 24));
                c.drawPath(path, sp);
            }
        }
    }

    // ---- Offline Auto Remove BG Engine (Smart Border Flood Cutout + Chroma Key + Luma Key + Feather/Choke + Brush) ----
    static Bitmap loadProcessedOverlay(OverlayLayer ov, boolean preview) {
        if (ov == null || ov.imagePath == null) return null;
        String pk = ov.cacheKey(preview);
        Bitmap cached = PROC_CACHE.get(pk);
        if (cached != null && !cached.isRecycled()) return cached;

        Bitmap src = loadSourceOverlay(ov.imagePath, preview ? 560 : 1280);
        if (src == null) return null;

        boolean hasCutout = (ov.bgMode != 0 || !ov.brushStrokes.isEmpty() || ov.bgInvert);
        if (!hasCutout && !ov.hasCrop() && !ov.hasAdjustments()) {
            PROC_CACHE.put(pk, src);
            return src;
        }

        Bitmap cut = buildCutoutBitmap(src, ov);
        int cw = cut.getWidth(), ch = cut.getHeight();

        // 1. Apply manual interactive overlay crop (cropL..cropB)
        int x0 = 0, y0 = 0, x1 = cw, y1 = ch;
        if (ov.hasCrop()) {
            x0 = clamp(Math.round(ov.cropL * cw), 0, cw - 2);
            y0 = clamp(Math.round(ov.cropT * ch), 0, ch - 2);
            x1 = clamp(Math.round(ov.cropR * cw), x0 + 2, cw);
            y1 = clamp(Math.round(ov.cropB * ch), y0 + 2, ch);
        }

        // 2. Auto-Trim empty transparent padding after Auto Remove BG so selection box hugs the subject tightly!
        if (ov.autoTrimBounds && hasCutout) {
            int[] px = new int[cw * ch];
            cut.getPixels(px, 0, cw, 0, 0, cw, ch);
            int minX = x1, minY = y1, maxX = x0, maxY = y0;
            for (int y = y0; y < y1; y++) {
                int row = y * cw;
                for (int x = x0; x < x1; x++) {
                    if (((px[row + x] >>> 24) & 255) > 14) {
                        if (x < minX) minX = x;
                        if (x > maxX) maxX = x;
                        if (y < minY) minY = y;
                        if (y > maxY) maxY = y;
                    }
                }
            }
            if (maxX > minX + 2 && maxY > minY + 2) {
                int pad = Math.max(2, ov.cutoutOutlineWidth + 2);
                x0 = Math.max(x0, minX - pad);
                y0 = Math.max(y0, minY - pad);
                x1 = Math.min(x1, maxX + pad + 1);
                y1 = Math.min(y1, maxY + pad + 1);
            }
        }

        Bitmap working = (x0 > 0 || y0 > 0 || x1 < cw || y1 < ch)
                ? Bitmap.createBitmap(cut, x0, y0, Math.max(2, x1 - x0), Math.max(2, y1 - y0))
                : cut;
        if (working != cut && cut != src) cut.recycle();

        // 3. Per-layer Light & Color Matrix adjustments (Brightness, Contrast, Saturation, Warmth, Hue)
        if (ov.brightness != 0 || ov.contrast != 100 || ov.saturation != 100 || ov.warmth != 0 || ov.hue != 0) {
            Bitmap graded = Bitmap.createBitmap(working.getWidth(), working.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas gc = new Canvas(graded);
            Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            gp.setColorFilter(new ColorMatrixColorFilter(buildOverlayColorMatrix(ov)));
            gc.drawBitmap(working, 0, 0, gp);
            if (working != src) working.recycle();
            working = graded;
        }

        // 4. Per-layer Soft Blur (RGBA alpha-preserving)
        if (ov.blur > 0) {
            int bw = working.getWidth(), bh = working.getHeight();
            int[] bpx = new int[bw * bh];
            working.getPixels(bpx, 0, bw, 0, 0, bw, bh);
            blurRgbaInPlace(bpx, bw, bh, Math.min(12, Math.max(1, preview ? ov.blur : ov.blur * 2)));
            Bitmap bl = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            bl.setPixels(bpx, 0, bw, 0, 0, bw, bh);
            if (working != src) working.recycle();
            working = bl;
        }

        // 5. Alpha Silhouette Cutout Outline (PicsArt sticker outline around the actual cutout subject shape!)
        if (ov.cutoutOutlineWidth > 0) {
            int rad = Math.max(1, Math.min(18, preview ? ov.cutoutOutlineWidth : Math.round(ov.cutoutOutlineWidth * 1.6f)));
            Bitmap outlined = applyAlphaSilhouetteOutline(working, rad, ov.cutoutOutlineColor);
            if (working != src) working.recycle();
            working = outlined;
        }

        PROC_CACHE.put(pk, working);
        return working;
    }

    /** Returns the uncropped cutout preview for Ds2OverlayWorkshopModal (Crop & Zoom Brush). */
    static Bitmap loadUncroppedCutoutPreview(OverlayLayer ov, boolean preview) {
        if (ov == null || ov.imagePath == null) return null;
        Bitmap src = loadSourceOverlay(ov.imagePath, preview ? 640 : 1280);
        if (src == null) return null;
        return buildCutoutBitmap(src, ov);
    }

    /** Detects tight normalized [L, T, R, B] bounds around non-transparent cutout pixels for 1-tap Fit Cutout. */
    static float[] detectNonTransparentBounds(OverlayLayer ov) {
        Bitmap cut = loadUncroppedCutoutPreview(ov, true);
        if (cut == null) return null;
        int w = cut.getWidth(), h = cut.getHeight();
        int[] px = new int[w * h];
        cut.getPixels(px, 0, w, 0, 0, w, h);
        int minX = w, minY = h, maxX = 0, maxY = 0;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                if (((px[row + x] >>> 24) & 255) > 14) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX <= minX + 2 || maxY <= minY + 2) return null;
        float padX = 3f / Math.max(1, w), padY = 3f / Math.max(1, h);
        return new float[] {
                Math.max(0f, minX / (float) w - padX),
                Math.max(0f, minY / (float) h - padY),
                Math.min(1f, (maxX + 1) / (float) w + padX),
                Math.min(1f, (maxY + 1) / (float) h + padY)
        };
    }

    private static Bitmap buildCutoutBitmap(Bitmap src, OverlayLayer ov) {
        if (ov.bgMode == 0 && ov.brushStrokes.isEmpty() && !ov.bgInvert) return src;
        int w = src.getWidth(), h = src.getHeight();
        int[] srcPx = new int[w * h];
        src.getPixels(srcPx, 0, w, 0, 0, w, h);
        int[] outPx = srcPx.clone();
        byte[] alpha = new byte[w * h];
        for (int i = 0; i < w * h; i++) alpha[i] = (byte) ((srcPx[i] >>> 24) & 255);

        if (ov.bgMode == 1) applySmartAutoCutout(srcPx, alpha, w, h, ov.bgTolerance);
        else if (ov.bgMode == 2) applyChromaKey(outPx, alpha, ov.bgKeyColor, ov.bgTolerance, ov.bgSpill);
        else if (ov.bgMode == 3) applyLumaKey(srcPx, alpha, true, ov.bgTolerance);
        else if (ov.bgMode == 4) applyLumaKey(srcPx, alpha, false, ov.bgTolerance);

        if (ov.bgInvert) for (int i = 0; i < alpha.length; i++) alpha[i] = (byte) (255 - (alpha[i] & 255));
        if (ov.bgChoke != 0) morphAlpha(alpha, w, h, ov.bgChoke);
        if (ov.bgFeather > 0) featherAlpha(alpha, w, h, Math.min(8, ov.bgFeather));
        if (!ov.brushStrokes.isEmpty()) applyBrushStrokesToAlpha(srcPx, alpha, w, h, ov.brushStrokes);

        for (int i = 0; i < w * h; i++) outPx[i] = ((alpha[i] & 255) << 24) | (outPx[i] & 0x00FFFFFF);
        Bitmap result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        result.setPixels(outPx, 0, w, 0, 0, w, h);
        return result;
    }

    private static ColorMatrix buildOverlayColorMatrix(OverlayLayer ov) {
        ColorMatrix cm = new ColorMatrix();
        if (ov.saturation != 100) {
            ColorMatrix sm = new ColorMatrix();
            sm.setSaturation(Math.max(0f, ov.saturation / 100f));
            cm.postConcat(sm);
        }
        if (ov.hue != 0) {
            double rad = Math.toRadians(ov.hue);
            float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
            float lr = 0.213f, lg = 0.715f, lb = 0.072f;
            cm.postConcat(new ColorMatrix(new float[] {
                    lr + cos * (1 - lr) + sin * (-lr), lg + cos * (-lg) + sin * (-lg), lb + cos * (-lb) + sin * (1 - lb), 0, 0,
                    lr + cos * (-lr) + sin * (0.143f), lg + cos * (1 - lg) + sin * (0.140f), lb + cos * (-lb) + sin * (-0.283f), 0, 0,
                    lr + cos * (-lr) + sin * (-(1 - lr)), lg + cos * (-lg) + sin * (lg), lb + cos * (1 - lb) + sin * (lb), 0, 0,
                    0, 0, 0, 1, 0}));
        }
        float c = ov.contrast / 100f;
        float t = 128f * (1f - c) + ov.brightness * 1.35f;
        float rS = 1f + ov.warmth * 0.004f;
        float bS = 1f - ov.warmth * 0.004f;
        cm.postConcat(new ColorMatrix(new float[] {
                c * rS, 0, 0, 0, t,
                0, c, 0, 0, t,
                0, 0, c * bS, 0, t,
                0, 0, 0, 1, 0}));
        return cm;
    }

    private static void blurRgbaInPlace(int[] px, int w, int h, int r) {
        if (r < 1 || w < 3 || h < 3) return;
        int[] tmp = new int[w * h];
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w, sa = 0, sr = 0, sg = 0, sb = 0;
            for (int x = -r; x <= r; x++) {
                int c = px[row + clamp(x, 0, w - 1)];
                sa += (c >>> 24) & 255; sr += (c >> 16) & 255; sg += (c >> 8) & 255; sb += c & 255;
            }
            for (int x = 0; x < w; x++) {
                tmp[row + x] = ((sa / div) << 24) | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int cOut = px[row + clamp(x - r, 0, w - 1)];
                int cIn = px[row + clamp(x + r + 1, 0, w - 1)];
                sa += ((cIn >>> 24) & 255) - ((cOut >>> 24) & 255);
                sr += ((cIn >> 16) & 255) - ((cOut >> 16) & 255);
                sg += ((cIn >> 8) & 255) - ((cOut >> 8) & 255);
                sb += (cIn & 255) - (cOut & 255);
            }
        }
        for (int x = 0; x < w; x++) {
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int y = -r; y <= r; y++) {
                int c = tmp[clamp(y, 0, h - 1) * w + x];
                sa += (c >>> 24) & 255; sr += (c >> 16) & 255; sg += (c >> 8) & 255; sb += c & 255;
            }
            for (int y = 0; y < h; y++) {
                px[y * w + x] = ((sa / div) << 24) | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int cOut = tmp[clamp(y - r, 0, h - 1) * w + x];
                int cIn = tmp[clamp(y + r + 1, 0, h - 1) * w + x];
                sa += ((cIn >>> 24) & 255) - ((cOut >>> 24) & 255);
                sr += ((cIn >> 16) & 255) - ((cOut >> 16) & 255);
                sg += ((cIn >> 8) & 255) - ((cOut >> 8) & 255);
                sb += (cIn & 255) - (cOut & 255);
            }
        }
    }

    private static Bitmap applyAlphaSilhouetteOutline(Bitmap src, int radius, int outlineColor) {
        int sw = src.getWidth(), sh = src.getHeight();
        int ow = sw + radius * 2, oh = sh + radius * 2;
        Bitmap out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint sil = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        sil.setColorFilter(new PorterDuffColorFilter(0xFF000000 | (outlineColor & 0xFFFFFF), PorterDuff.Mode.SRC_IN));
        // Stamp 16-angle ring around subject silhouette for crisp smooth sticker outline!
        final int steps = 16;
        for (int i = 0; i < steps; i++) {
            double ang = (2.0 * Math.PI * i) / steps;
            float dx = (float) Math.cos(ang) * radius;
            float dy = (float) Math.sin(ang) * radius;
            c.drawBitmap(src, radius + dx, radius + dy, sil);
        }
        c.drawBitmap(src, radius, radius, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    private static Bitmap loadSourceOverlay(String path, int maxDim) {
        String key = path + "@" + maxDim;
        Bitmap cached = SRC_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        try {
            File f = new File(path);
            if (!f.isFile()) return null;
            BitmapFactory.Options b = new BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, b);
            int maxSide = Math.max(b.outWidth, b.outHeight);
            int sample = 1;
            while (maxSide / (sample * 2) >= maxDim) sample *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeFile(path, o);
            if (bmp != null) SRC_CACHE.put(key, bmp);
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Offline Smart Auto Cutout:
     *  Samples 4 border strips to estimate dominant background color(s), then runs a fast 4-connected BFS
     *  flood-fill from every image edge with gradient-aware soft boundary alpha so subjects stay sharp!
     */
    private static void applySmartAutoCutout(int[] px, byte[] alpha, int w, int h, int tol) {
        // Sample 4 corner clusters (top-left, top-right, bot-left, bot-right)
        int[] seeds = {
                px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1],
                px[w / 2], px[(h - 1) * w + w / 2], px[(h / 2) * w], px[(h / 2) * w + w - 1]
        };
        float maxDist = 14f + tol * 2.4f;
        float maxDistSq = maxDist * maxDist;
        float softBand = Math.max(12f, maxDist * 0.35f);
        float edgeStopSq = Math.max(400f, maxDistSq * 0.42f);

        boolean[] visited = new boolean[w * h];
        int[] queue = new int[w * h];
        int qh = 0, qt = 0;

        // Seed all 4 borders
        for (int x = 0; x < w; x++) {
            int top = x, bot = (h - 1) * w + x;
            if (!visited[top] && minColorDistSq(px[top], seeds) <= maxDistSq) { visited[top] = true; queue[qt++] = top; }
            if (!visited[bot] && minColorDistSq(px[bot], seeds) <= maxDistSq) { visited[bot] = true; queue[qt++] = bot; }
        }
        for (int y = 1; y < h - 1; y++) {
            int l = y * w, r = y * w + (w - 1);
            if (!visited[l] && minColorDistSq(px[l], seeds) <= maxDistSq) { visited[l] = true; queue[qt++] = l; }
            if (!visited[r] && minColorDistSq(px[r], seeds) <= maxDistSq) { visited[r] = true; queue[qt++] = r; }
        }

        while (qh < qt) {
            int idx = queue[qh++];
            int curC = px[idx];
            float d = (float) Math.sqrt(minColorDistSq(curC, seeds));
            if (d <= maxDist - softBand) {
                alpha[idx] = 0;
            } else {
                float keep = Math.max(0f, Math.min(1f, (d - (maxDist - softBand)) / softBand));
                alpha[idx] = (byte) Math.round((alpha[idx] & 255) * keep);
            }
            int x = idx % w, y = idx / w;
            if (x > 0) tryPush(idx - 1, curC, px, seeds, visited, queue, maxDistSq, edgeStopSq, qt);
            if (x > 0 && visited[idx - 1] && qt < queue.length && queue[qt] == idx - 1) qt++;
            if (x + 1 < w) {
                int ni = idx + 1;
                if (!visited[ni] && (minColorDistSq(px[ni], seeds) <= maxDistSq || colorDistSq(curC, px[ni]) <= edgeStopSq * 0.35f)
                        && minColorDistSq(px[ni], seeds) <= maxDistSq * 1.25f) {
                    visited[ni] = true; queue[qt++] = ni;
                }
            }
            if (y > 0) {
                int ni = idx - w;
                if (!visited[ni] && minColorDistSq(px[ni], seeds) <= maxDistSq) {
                    visited[ni] = true; queue[qt++] = ni;
                }
            }
            if (y + 1 < h) {
                int ni = idx + w;
                if (!visited[ni] && minColorDistSq(px[ni], seeds) <= maxDistSq) {
                    visited[ni] = true; queue[qt++] = ni;
                }
            }
        }
    }

    private static void tryPush(int ni, int curC, int[] px, int[] seeds, boolean[] visited,
                                int[] queue, float maxDistSq, float edgeStopSq, int qt) {
        if (!visited[ni] && minColorDistSq(px[ni], seeds) <= maxDistSq) {
            visited[ni] = true;
            queue[qt] = ni;
        }
    }

    private static void applyChromaKey(int[] px, byte[] alpha, int keyColor, int tol, int spill) {
        int kr = (keyColor >> 16) & 255, kg = (keyColor >> 8) & 255, kb = keyColor & 255;
        float maxD = 18f + tol * 2.3f;
        float soft = Math.max(14f, maxD * 0.38f);
        float spF = spill / 100f;
        boolean greenDom = kg > kr + 25 && kg > kb + 25;
        boolean blueDom = kb > kr + 25 && kb > kg + 25;

        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            float dr = r - kr, dg = g - kg, db = b - kb;
            float dist = (float) Math.sqrt(dr * dr * 0.30f + dg * dg * 0.59f + db * db * 0.11f) * 1.75f;
            if (dist <= maxD - soft) {
                alpha[i] = 0;
            } else if (dist < maxD) {
                float keep = (dist - (maxD - soft)) / soft;
                alpha[i] = (byte) Math.round((alpha[i] & 255) * keep);
            }
            if (spF > 0f && (alpha[i] & 255) > 0) {
                if (greenDom) {
                    int lim = Math.max(r, b);
                    if (g > lim) g = Math.round(g - (g - lim) * spF);
                } else if (blueDom) {
                    int lim = Math.max(r, g);
                    if (b > lim) b = Math.round(b - (b - lim) * spF);
                }
                px[i] = (c & 0xFF000000) | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static void applyLumaKey(int[] px, byte[] alpha, boolean removeDark, int tol) {
        float thr = tol * 2.55f;
        float soft = Math.max(18f, thr * 0.45f);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int lum = (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8;
            float val = removeDark ? lum : (255 - lum);
            if (val <= thr - soft) {
                alpha[i] = 0;
            } else if (val < thr) {
                float keep = (val - (thr - soft)) / soft;
                alpha[i] = (byte) Math.round((alpha[i] & 255) * keep);
            }
        }
    }

    private static void morphAlpha(byte[] alpha, int w, int h, int steps) {
        boolean erode = steps < 0;
        int iters = Math.min(4, Math.abs(steps));
        byte[] tmp = new byte[w * h];
        for (int it = 0; it < iters; it++) {
            for (int y = 0; y < h; y++) {
                int row = y * w;
                for (int x = 0; x < w; x++) {
                    int best = alpha[row + x] & 255;
                    if (x > 0) best = erode ? Math.min(best, alpha[row + x - 1] & 255) : Math.max(best, alpha[row + x - 1] & 255);
                    if (x + 1 < w) best = erode ? Math.min(best, alpha[row + x + 1] & 255) : Math.max(best, alpha[row + x + 1] & 255);
                    if (y > 0) best = erode ? Math.min(best, alpha[row - w + x] & 255) : Math.max(best, alpha[row - w + x] & 255);
                    if (y + 1 < h) best = erode ? Math.min(best, alpha[row + w + x] & 255) : Math.max(best, alpha[row + w + x] & 255);
                    tmp[row + x] = (byte) best;
                }
            }
            System.arraycopy(tmp, 0, alpha, 0, w * h);
        }
    }

    private static void featherAlpha(byte[] alpha, int w, int h, int r) {
        if (r < 1 || w < 3 || h < 3) return;
        byte[] tmp = new byte[w * h];
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w, sum = 0;
            for (int x = -r; x <= r; x++) sum += alpha[row + clamp(x, 0, w - 1)] & 255;
            for (int x = 0; x < w; x++) {
                tmp[row + x] = (byte) (sum / div);
                sum += (alpha[row + clamp(x + r + 1, 0, w - 1)] & 255) - (alpha[row + clamp(x - r, 0, w - 1)] & 255);
            }
        }
        for (int x = 0; x < w; x++) {
            int sum = 0;
            for (int y = -r; y <= r; y++) sum += tmp[clamp(y, 0, h - 1) * w + x] & 255;
            for (int y = 0; y < h; y++) {
                alpha[y * w + x] = (byte) (sum / div);
                sum += (tmp[clamp(y + r + 1, 0, h - 1) * w + x] & 255) - (tmp[clamp(y - r, 0, h - 1) * w + x] & 255);
            }
        }
    }

    private static void applyBrushStrokesToAlpha(int[] srcPx, byte[] alpha, int w, int h, List<BrushStroke> strokes) {
        float minD = Math.min(w, h);
        for (BrushStroke st : strokes) {
            float rad = Math.max(3f, st.radiusNorm * minD);
            float r2 = rad * rad;
            for (int i = 0; i + 1 < st.pts.size(); i += 2) {
                float cx = st.pts.get(i) * w;
                float cy = st.pts.get(i + 1) * h;
                int x0 = clamp((int) (cx - rad), 0, w - 1), x1 = clamp((int) (cx + rad), 0, w - 1);
                int y0 = clamp((int) (cy - rad), 0, h - 1), y1 = clamp((int) (cy + rad), 0, h - 1);
                for (int y = y0; y <= y1; y++) {
                    float dy = y - cy;
                    int row = y * w;
                    for (int x = x0; x <= x1; x++) {
                        float dx = x - cx;
                        float d2 = dx * dx + dy * dy;
                        if (d2 <= r2) {
                            float edge = 1f - (float) Math.sqrt(d2 / r2);
                            float wgt = Math.min(1f, edge * 2.5f);
                            int curA = alpha[row + x] & 255;
                            int target = st.erase ? 0 : ((srcPx[row + x] >>> 24) & 255);
                            alpha[row + x] = (byte) Math.round(curA + (target - curA) * wgt);
                        }
                    }
                }
            }
        }
    }

    private static float colorDistSq(int a, int b) {
        int dr = ((a >> 16) & 255) - ((b >> 16) & 255);
        int dg = ((a >> 8) & 255) - ((b >> 8) & 255);
        int db = (a & 255) - (b & 255);
        return dr * dr * 0.30f + dg * dg * 0.59f + db * db * 0.11f;
    }

    private static float minColorDistSq(int c, int[] seeds) {
        float best = Float.MAX_VALUE;
        for (int s : seeds) {
            float d = colorDistSq(c, s);
            if (d < best) best = d;
        }
        return best * 2.8f;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
