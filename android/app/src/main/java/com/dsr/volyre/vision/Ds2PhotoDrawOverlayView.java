package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import java.util.List;

/**
 * Interactive Freehand Draw / Highlighter / Neon Glow / Spot-Blur / Mosaic-Censor Brush Overlay:
 *  - Captures normalized [0..1] brush paths aligned to the exact FIT_CENTER image rect.
 *  - Renders live feedback while dragging and provides `renderStrokes(...)` so Ds2PhotoEngine bakes
 *    every Pen, Highlighter, Neon, Spot-Blur & Mosaic stroke cleanly at both preview & full export resolution!
 */
final class Ds2PhotoDrawOverlayView extends View {
    static final int MODE_PEN = 0, MODE_HIGHLIGHTER = 1, MODE_NEON = 2, MODE_BLUR = 3, MODE_MOSAIC = 4;
    static final String[] MODE_NAMES = {"Pen", "Highlighter", "Neon Glow", "Spot Blur", "Mosaic Censor"};

    interface Listener {
        void onBeginStroke();
        void onStrokeFinished();
    }

    private List<Ds2MediaProcessor.DrawStroke> strokes;
    private Ds2MediaProcessor.DrawStroke activeStroke;
    private boolean drawEnabled = false;
    private int brushMode = MODE_PEN;
    private int brushColor = 0xFFF3D99B;
    private float brushSizeNorm = 0.028f;
    private int brushOpacity = 100;
    private int mediaW = 1, mediaH = 1;
    private Listener listener;

    private final RectF mediaRect = new RectF();
    private final Path livePath = new Path();
    private final Paint livePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    Ds2PhotoDrawOverlayView(Context ctx) {
        super(ctx);
        livePaint.setStyle(Paint.Style.STROKE);
        livePaint.setStrokeCap(Paint.Cap.ROUND);
        livePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    void setListener(Listener l) { this.listener = l; }
    void setStrokes(List<Ds2MediaProcessor.DrawStroke> list) { this.strokes = list; invalidate(); }
    void setMediaSize(int w, int h) { this.mediaW = Math.max(1, w); this.mediaH = Math.max(1, h); invalidate(); }

    void setBrush(boolean enabled, int mode, int color, float sizeNorm, int opacity) {
        this.drawEnabled = enabled;
        this.brushMode = mode;
        this.brushColor = color;
        this.brushSizeNorm = Math.max(0.006f, Math.min(0.14f, sizeNorm));
        this.brushOpacity = Math.max(15, Math.min(100, opacity));
        invalidate();
    }

    private void computeMediaRect() {
        int vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) { mediaRect.set(0, 0, 1, 1); return; }
        float sc = Math.min(vw / (float) mediaW, vh / (float) mediaH);
        float dw = mediaW * sc, dh = mediaH * sc;
        mediaRect.set((vw - dw) * 0.5f, (vh - dh) * 0.5f, (vw + dw) * 0.5f, (vh + dh) * 0.5f);
    }

    @Override protected void onDraw(Canvas c) {
        if (activeStroke == null || activeStroke.pts.size() < 2) return;
        computeMediaRect();
        float baseDim = Math.min(mediaRect.width(), mediaRect.height());
        float sw = Math.max(2f, activeStroke.sizeNorm * baseDim);
        livePath.reset();
        for (int i = 0; i + 1 < activeStroke.pts.size(); i += 2) {
            float px = mediaRect.left + activeStroke.pts.get(i) * mediaRect.width();
            float py = mediaRect.top + activeStroke.pts.get(i + 1) * mediaRect.height();
            if (i == 0) livePath.moveTo(px, py); else livePath.lineTo(px, py);
        }
        if (activeStroke.mode == MODE_BLUR || activeStroke.mode == MODE_MOSAIC) {
            livePaint.setColor(activeStroke.mode == MODE_MOSAIC ? 0x88F3D99B : 0x884ED4C6);
            livePaint.setStrokeWidth(sw);
            c.drawPath(livePath, livePaint);
        } else {
            int alpha = activeStroke.mode == MODE_HIGHLIGHTER
                    ? Math.round(activeStroke.opacity * 1.15f)
                    : Math.round(activeStroke.opacity * 2.55f);
            livePaint.setColor((activeStroke.color & 0x00FFFFFF) | (Math.max(10, Math.min(255, alpha)) << 24));
            livePaint.setStrokeWidth(activeStroke.mode == MODE_HIGHLIGHTER ? sw * 1.6f : sw);
            c.drawPath(livePath, livePaint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!drawEnabled || strokes == null) return false;
        if (e.getPointerCount() > 1) return false;
        int act = e.getActionMasked();
        computeMediaRect();
        float nx = Math.max(0f, Math.min(1f, (e.getX() - mediaRect.left) / Math.max(1f, mediaRect.width())));
        float ny = Math.max(0f, Math.min(1f, (e.getY() - mediaRect.top) / Math.max(1f, mediaRect.height())));

        if (act == MotionEvent.ACTION_DOWN) {
            ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(true);
            if (listener != null) listener.onBeginStroke();
            activeStroke = new Ds2MediaProcessor.DrawStroke(brushMode, brushColor, brushSizeNorm, brushOpacity);
            activeStroke.pts.add(nx); activeStroke.pts.add(ny);
            activeStroke.pts.add(nx + 0.0005f); activeStroke.pts.add(ny + 0.0005f);
            invalidate();
            return true;
        }
        if (act == MotionEvent.ACTION_MOVE && activeStroke != null) {
            int n = activeStroke.pts.size();
            float lx = activeStroke.pts.get(n - 2), ly = activeStroke.pts.get(n - 1);
            if (Math.hypot(nx - lx, ny - ly) >= 0.004f) {
                activeStroke.pts.add(nx);
                activeStroke.pts.add(ny);
                invalidate();
            }
            return true;
        }
        if ((act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) && activeStroke != null) {
            ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(false);
            strokes.add(activeStroke);
            activeStroke = null;
            invalidate();
            if (listener != null) listener.onStrokeFinished();
            return true;
        }
        return true;
    }

    /**
     * Bakes all freehand Draw, Highlighter, Neon Glow, Spot-Blur & Mosaic-Censor strokes directly onto
     * the target photo bitmap (works identically for live preview & full-resolution PNG/JPG/WebP export!).
     */
    static void renderStrokes(Bitmap target, List<Ds2MediaProcessor.DrawStroke> strokes) {
        if (target == null || strokes == null || strokes.isEmpty()) return;
        int w = target.getWidth(), h = target.getHeight();
        if (w <= 2 || h <= 2) return;

        boolean hasBlur = false, hasMosaic = false;
        for (Ds2MediaProcessor.DrawStroke st : strokes) {
            if (st.mode == MODE_BLUR) hasBlur = true;
            else if (st.mode == MODE_MOSAIC) hasMosaic = true;
        }

        Bitmap blurredSrc = null;
        Bitmap mosaicSrc = null;
        try {
            if (hasBlur) {
                int bw = Math.max(12, w / 16), bh = Math.max(12, h / 16);
                Bitmap tiny = Bitmap.createScaledBitmap(target, bw, bh, true);
                blurredSrc = Bitmap.createScaledBitmap(tiny, w, h, true);
                if (tiny != blurredSrc) tiny.recycle();
            }
            if (hasMosaic) {
                int block = Math.max(8, Math.min(w, h) / 36);
                int mw = Math.max(6, w / block), mh = Math.max(6, h / block);
                Bitmap tiny = Bitmap.createScaledBitmap(target, mw, mh, false);
                mosaicSrc = Bitmap.createScaledBitmap(tiny, w, h, false);
                if (tiny != mosaicSrc) tiny.recycle();
            }

            Canvas canvas = new Canvas(target);
            float baseDim = Math.min(w, h);
            Path path = new Path();

            for (Ds2MediaProcessor.DrawStroke st : strokes) {
                if (st == null || st.pts.size() < 2) continue;
                path.reset();
                for (int i = 0; i + 1 < st.pts.size(); i += 2) {
                    float px = st.pts.get(i) * w;
                    float py = st.pts.get(i + 1) * h;
                    if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                float sw = Math.max(2f, st.sizeNorm * baseDim);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);

                if (st.mode == MODE_BLUR && blurredSrc != null) {
                    p.setShader(new BitmapShader(blurredSrc, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                    p.setStrokeWidth(sw * 1.35f);
                    p.setAlpha(Math.max(30, Math.min(255, Math.round(st.opacity * 2.55f))));
                    canvas.drawPath(path, p);
                } else if (st.mode == MODE_MOSAIC && mosaicSrc != null) {
                    p.setShader(new BitmapShader(mosaicSrc, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                    p.setStrokeWidth(sw * 1.45f);
                    p.setAlpha(Math.max(30, Math.min(255, Math.round(st.opacity * 2.55f))));
                    canvas.drawPath(path, p);
                } else if (st.mode == MODE_NEON) {
                    int a = Math.max(20, Math.min(255, Math.round(st.opacity * 2.55f)));
                    Paint glow = new Paint(p);
                    glow.setStrokeWidth(sw * 1.9f);
                    glow.setColor((st.color & 0x00FFFFFF) | (Math.min(210, a) << 24));
                    glow.setMaskFilter(new BlurMaskFilter(Math.max(2f, sw * 0.75f), BlurMaskFilter.Blur.NORMAL));
                    canvas.drawPath(path, glow);
                    p.setStrokeWidth(Math.max(2f, sw * 0.55f));
                    p.setColor((0x00FFFFFF) | (a << 24));
                    canvas.drawPath(path, p);
                } else if (st.mode == MODE_HIGHLIGHTER) {
                    int a = Math.max(18, Math.min(185, Math.round(st.opacity * 1.15f)));
                    p.setStrokeCap(Paint.Cap.SQUARE);
                    p.setStrokeWidth(sw * 1.65f);
                    p.setColor((st.color & 0x00FFFFFF) | (a << 24));
                    canvas.drawPath(path, p);
                } else {
                    int a = Math.max(20, Math.min(255, Math.round(st.opacity * 2.55f)));
                    p.setStrokeWidth(sw);
                    p.setColor((st.color & 0x00FFFFFF) | (a << 24));
                    canvas.drawPath(path, p);
                }
            }
        } finally {
            if (blurredSrc != null && !blurredSrc.isRecycled()) blurredSrc.recycle();
            if (mosaicSrc != null && !mosaicSrc.isRecycled()) mosaicSrc.recycle();
        }
    }
}
