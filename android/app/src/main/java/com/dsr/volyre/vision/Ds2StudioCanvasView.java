package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.util.List;

/**
 * Direct-manipulation interactive PicsArt-style overlay canvas:
 *  - Computes exact FIT_CENTER image rect inside preview viewport.
 *  - Renders all TextLayer & OverlayLayer items live at 60fps.
 *  - 1-finger drag to move anywhere (with magnetic center snap guides), 2-finger pinch/twist to scale & rotate,
 *    corner handles for 1-finger Scale+Rotate, Delete, Duplicate & Quick Edit Text, double-tap text to edit,
 *    and direct Erase/Restore Brush painting when Cutout Brush Mode is enabled on an image overlay!
 */
final class Ds2StudioCanvasView extends View {
    interface Host {
        void onSelectionChanged(int kind, int layerId);
        void onLayerChanged();
        void onDoubleTapText(Ds2StudioLayers.TextLayer tl);
        void onDeleteSelected(int kind, int layerId);
        void onDuplicateSelected(int kind, int layerId);
        void onBrushFinished();
    }

    private final float density;
    private final Paint boxP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleFillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleIconP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snapP = new Paint(Paint.ANTI_ALIAS_FLAG);

    private List<Ds2StudioLayers.TextLayer> textLayers;
    private List<Ds2StudioLayers.OverlayLayer> overlayLayers;
    private int mediaW = 1280, mediaH = 720;
    private final RectF mediaRect = new RectF();

    private int selKind = 0; // 0=none, 1=text, 2=overlay
    private int selId = -1;
    private boolean interactive = true;
    private boolean showSelectionBox = true;
    private long currentTimeMs = 0L;
    private boolean filterByTime = false;

    // Cutout brush mode (0=off, 1=erase, 2=restore)
    private int brushMode = 0;
    private float brushRadiusNorm = 0.06f;
    private Ds2StudioLayers.BrushStroke activeStroke = null;

    // Gesture state
    private static final int DRAG_NONE = 0, DRAG_MOVE = 1, DRAG_HANDLE_SR = 2, DRAG_PINCH = 3, DRAG_BRUSH = 4;
    private int dragMode = DRAG_NONE;
    private float downX, downY, startLayerX, startLayerY, startScale, startRot;
    private float startDist, startAngle;
    private boolean snapX = false, snapY = false;
    private long lastTapMs = 0L;
    private int lastTapId = -1;

    private Host host;

    Ds2StudioCanvasView(Context ctx) {
        super(ctx);
        this.density = ctx.getResources().getDisplayMetrics().density;

        boxP.setStyle(Paint.Style.STROKE);
        boxP.setColor(DsGlassKit.GOLD_BRIGHT);
        boxP.setStrokeWidth(dp(1.6f));
        boxP.setPathEffect(new DashPathEffect(new float[] {dp(6), dp(4)}, 0));

        handleFillP.setStyle(Paint.Style.FILL);
        handleIconP.setColor(DsGlassKit.INK);
        handleIconP.setTextAlign(Paint.Align.CENTER);
        handleIconP.setTextSize(dp(12));
        handleIconP.setFakeBoldText(true);

        snapP.setStyle(Paint.Style.STROKE);
        snapP.setColor(0xB8F3D99B);
        snapP.setStrokeWidth(dp(1.2f));
    }

    void setHost(Host h) { this.host = h; }

    void setLayers(List<Ds2StudioLayers.TextLayer> texts, List<Ds2StudioLayers.OverlayLayer> overlays) {
        this.textLayers = texts;
        this.overlayLayers = overlays;
        invalidate();
    }

    void setMediaSize(int w, int h) {
        if (w > 0 && h > 0) {
            this.mediaW = w;
            this.mediaH = h;
            updateMediaRect();
            invalidate();
        }
    }

    void setSelected(int kind, int id) {
        this.selKind = kind;
        this.selId = id;
        invalidate();
    }

    int getSelectedKind() { return selKind; }
    int getSelectedId() { return selId; }

    void setTimelineClock(long timeMs, boolean filter) {
        this.currentTimeMs = timeMs;
        this.filterByTime = filter;
        invalidate();
    }

    void setInteractive(boolean on, boolean showBox) {
        this.interactive = on;
        this.showSelectionBox = showBox;
        invalidate();
    }

    void setBrushMode(int mode, float radiusNorm) {
        this.brushMode = mode;
        this.brushRadiusNorm = Math.max(0.015f, Math.min(0.22f, radiusNorm));
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        updateMediaRect();
    }

    private void updateMediaRect() {
        float vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0 || mediaW <= 0 || mediaH <= 0) return;
        float s = Math.min(vw / mediaW, vh / mediaH);
        float dw = mediaW * s, dh = mediaH * s;
        float l = (vw - dw) * 0.5f, t = (vh - dh) * 0.5f;
        mediaRect.set(l, t, l + dw, t + dh);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (mediaRect.width() <= 2f || mediaRect.height() <= 2f) return;
        int cw = Math.round(mediaRect.width()), ch = Math.round(mediaRect.height());

        canvas.save();
        canvas.clipRect(mediaRect);
        canvas.translate(mediaRect.left, mediaRect.top);
        Ds2StudioLayers.drawAllLayers(canvas, cw, ch, textLayers, overlayLayers, currentTimeMs, filterByTime, true, this::postInvalidate);
        canvas.restore();

        // Magnetic center snap crosshairs while dragging
        if (dragMode == DRAG_MOVE) {
            if (snapX) canvas.drawLine(mediaRect.centerX(), mediaRect.top, mediaRect.centerX(), mediaRect.bottom, snapP);
            if (snapY) canvas.drawLine(mediaRect.left, mediaRect.centerY(), mediaRect.right, mediaRect.centerY(), snapP);
        }

        // Selection bounding box & corner handles
        if (interactive && showSelectionBox && selKind != 0 && brushMode == 0) {
            RectF local = selectedLocalBounds(cw, ch);
            float[] xf = selectedTransform();
            if (local != null && xf != null) {
                float cx = mediaRect.left + xf[0] * cw;
                float cy = mediaRect.top + xf[1] * ch;
                float sc = xf[2], rot = xf[3];

                canvas.save();
                canvas.translate(cx, cy);
                canvas.rotate(rot);
                RectF scaled = new RectF(local.left * sc, local.top * sc, local.right * sc, local.bottom * sc);
                canvas.drawRect(scaled, boxP);

                float hr = dp(12);
                // Top-Right: Delete (Red)
                drawHandle(canvas, scaled.right, scaled.top, hr, DsGlassKit.EMBER, "close", 0xFFFFFFFF);
                // Top-Left: Duplicate (Cyan)
                drawHandle(canvas, scaled.left, scaled.top, hr, DsGlassKit.ACCENT2, "copy", DsGlassKit.INK);
                // Bottom-Right: Scale & Rotate (Gold)
                drawHandle(canvas, scaled.right, scaled.bottom, hr, DsGlassKit.GOLD_BRIGHT, "rotate", DsGlassKit.INK);
                // Bottom-Left: Quick Edit Text (White)
                if (selKind == Ds2StudioLayers.LAYER_TEXT) {
                    drawHandle(canvas, scaled.left, scaled.bottom, hr, 0xF2FFFFFF, "text", DsGlassKit.INK);
                }
                canvas.restore();
            }
        }
    }

    private void drawHandle(Canvas c, float x, float y, float r, int bg, String iconKey, int fg) {
        handleFillP.setColor(bg);
        c.drawCircle(x, y, r, handleFillP);
        Ds2StudioIcons.draw(c, iconKey, x, y, r * 1.25f, fg);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!interactive || mediaRect.width() <= 2f) return false;
        int cw = Math.round(mediaRect.width()), ch = Math.round(mediaRect.height());
        int act = e.getActionMasked();

        // Cutout Brush Mode (paints directly on selected OverlayLayer!)
        if (brushMode > 0 && selKind == Ds2StudioLayers.LAYER_OVERLAY) {
            Ds2StudioLayers.OverlayLayer ov = findOverlay(selId);
            if (ov != null && !ov.isSticker && !ov.locked) {
                if (act == MotionEvent.ACTION_DOWN) {
                    activeStroke = new Ds2StudioLayers.BrushStroke(brushMode == 1, brushRadiusNorm);
                    if (addBrushPoint(ov, cw, ch, e.getX(), e.getY())) {
                        ov.brushStrokes.add(activeStroke);
                        ov.brushRev++;
                        dragMode = DRAG_BRUSH;
                        invalidate();
                    }
                    return true;
                } else if (act == MotionEvent.ACTION_MOVE && dragMode == DRAG_BRUSH && activeStroke != null) {
                    if (addBrushPoint(ov, cw, ch, e.getX(), e.getY())) {
                        ov.brushRev++;
                        invalidate();
                    }
                    return true;
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    dragMode = DRAG_NONE;
                    activeStroke = null;
                    if (host != null) host.onBrushFinished();
                    return true;
                }
            }
        }

        // 2-finger pinch scale + twist rotate on selected layer
        if (act == MotionEvent.ACTION_POINTER_DOWN && e.getPointerCount() >= 2 && selKind != 0 && !isSelectedLocked()) {
            float[] xf = selectedTransform();
            if (xf != null) {
                dragMode = DRAG_PINCH;
                startDist = Math.max(12f, dist(e.getX(0), e.getY(0), e.getX(1), e.getY(1)));
                startAngle = angleDeg(e.getX(0), e.getY(0), e.getX(1), e.getY(1));
                startScale = xf[2];
                startRot = xf[3];
                snapX = false; snapY = false;
                return true;
            }
        }

        if (act == MotionEvent.ACTION_DOWN) {
            float tx = e.getX(), ty = e.getY();
            // 1. Check handles on currently selected layer first!
            if (showSelectionBox && selKind != 0) {
                RectF local = selectedLocalBounds(cw, ch);
                float[] xf = selectedTransform();
                if (local != null && xf != null) {
                    PointF pt = toLayerLocal(tx, ty, mediaRect.left + xf[0] * cw, mediaRect.top + xf[1] * ch, xf[3]);
                    RectF sc = new RectF(local.left * xf[2], local.top * xf[2], local.right * xf[2], local.bottom * xf[2]);
                    float hitR = dp(24);
                    if (dist(pt.x, pt.y, sc.right, sc.top) <= hitR) {
                        if (host != null) host.onDeleteSelected(selKind, selId);
                        return true;
                    }
                    if (dist(pt.x, pt.y, sc.left, sc.top) <= hitR) {
                        if (host != null) host.onDuplicateSelected(selKind, selId);
                        return true;
                    }
                    if (selKind == Ds2StudioLayers.LAYER_TEXT && dist(pt.x, pt.y, sc.left, sc.bottom) <= hitR) {
                        Ds2StudioLayers.TextLayer tl = findText(selId);
                        if (tl != null && host != null) host.onDoubleTapText(tl);
                        return true;
                    }
                    if (!isSelectedLocked() && dist(pt.x, pt.y, sc.right, sc.bottom) <= hitR) {
                        dragMode = DRAG_HANDLE_SR;
                        float cx = mediaRect.left + xf[0] * cw, cy = mediaRect.top + xf[1] * ch;
                        startDist = Math.max(12f, dist(cx, cy, tx, ty));
                        startAngle = angleDeg(cx, cy, tx, ty);
                        startScale = xf[2];
                        startRot = xf[3];
                        return true;
                    }
                }
            }

            // 2. Hit test Text layers (top-most first), then Overlay layers
            int hitK = 0, hitI = -1;
            if (textLayers != null) {
                for (int i = textLayers.size() - 1; i >= 0; i--) {
                    Ds2StudioLayers.TextLayer tl = textLayers.get(i);
                    if (!tl.visible) continue;
                    if (filterByTime && (currentTimeMs < tl.startMs || currentTimeMs > tl.endMs)) continue;
                    RectF b = Ds2StudioLayers.measureTextLocalBounds(cw, ch, tl);
                    PointF pt = toLayerLocal(tx, ty, mediaRect.left + tl.x * cw, mediaRect.top + tl.y * ch, tl.rotation);
                    RectF sc = new RectF(b.left * tl.scale - dp(10), b.top * tl.scale - dp(10),
                            b.right * tl.scale + dp(10), b.bottom * tl.scale + dp(10));
                    if (sc.contains(pt.x, pt.y)) { hitK = Ds2StudioLayers.LAYER_TEXT; hitI = tl.id; break; }
                }
            }
            if (hitK == 0 && overlayLayers != null) {
                for (int i = overlayLayers.size() - 1; i >= 0; i--) {
                    Ds2StudioLayers.OverlayLayer ov = overlayLayers.get(i);
                    if (!ov.visible) continue;
                    if (filterByTime && (currentTimeMs < ov.startMs || currentTimeMs > ov.endMs)) continue;
                    RectF b = Ds2StudioLayers.measureOverlayLocalBounds(cw, ch, ov, true);
                    PointF pt = toLayerLocal(tx, ty, mediaRect.left + ov.x * cw, mediaRect.top + ov.y * ch, ov.rotation);
                    RectF sc = new RectF(b.left * ov.scale - dp(8), b.top * ov.scale - dp(8),
                            b.right * ov.scale + dp(8), b.bottom * ov.scale + dp(8));
                    if (sc.contains(pt.x, pt.y)) { hitK = Ds2StudioLayers.LAYER_OVERLAY; hitI = ov.id; break; }
                }
            }

            if (hitK != 0) {
                long now = SystemClock.uptimeMillis();
                boolean dblTap = (hitK == Ds2StudioLayers.LAYER_TEXT && hitI == lastTapId && now - lastTapMs < 320L);
                lastTapMs = now; lastTapId = hitI;
                if (selKind != hitK || selId != hitI) {
                    selKind = hitK; selId = hitI;
                    if (host != null) host.onSelectionChanged(selKind, selId);
                }
                if (dblTap) {
                    Ds2StudioLayers.TextLayer tl = findText(hitI);
                    if (tl != null && host != null) host.onDoubleTapText(tl);
                    dragMode = DRAG_NONE;
                    invalidate();
                    return true;
                }
                if (!isSelectedLocked()) {
                    float[] xf = selectedTransform();
                    dragMode = DRAG_MOVE;
                    downX = tx; downY = ty;
                    startLayerX = xf[0]; startLayerY = xf[1];
                }
                invalidate();
                return true;
            } else {
                // Tapped empty canvas -> deselect box cleanly
                if (selKind != 0) {
                    selKind = 0; selId = -1;
                    if (host != null) host.onSelectionChanged(0, -1);
                    invalidate();
                }
                return false;
            }
        }

        if (act == MotionEvent.ACTION_MOVE) {
            if (dragMode == DRAG_MOVE && e.getPointerCount() == 1) {
                float nx = clampF(startLayerX + (e.getX() - downX) / cw, 0.02f, 0.98f);
                float ny = clampF(startLayerY + (e.getY() - downY) / ch, 0.02f, 0.98f);
                snapX = Math.abs(nx - 0.5f) < 0.018f;
                snapY = Math.abs(ny - 0.5f) < 0.018f;
                if (snapX) nx = 0.5f;
                if (snapY) ny = 0.5f;
                applyPos(nx, ny);
                invalidate();
                return true;
            } else if (dragMode == DRAG_HANDLE_SR && e.getPointerCount() == 1) {
                float[] xf = selectedTransform();
                if (xf != null) {
                    float cx = mediaRect.left + xf[0] * cw, cy = mediaRect.top + xf[1] * ch;
                    float curDist = Math.max(12f, dist(cx, cy, e.getX(), e.getY()));
                    float curAng = angleDeg(cx, cy, e.getX(), e.getY());
                    float newScale = clampF(startScale * (curDist / startDist), 0.2f, 4.5f);
                    float newRot = normalizeAngle(startRot + (curAng - startAngle));
                    if (Math.abs(newRot) < 4f) newRot = 0f;
                    applyScaleRot(newScale, newRot);
                    invalidate();
                }
                return true;
            } else if (dragMode == DRAG_PINCH && e.getPointerCount() >= 2) {
                float curDist = Math.max(12f, dist(e.getX(0), e.getY(0), e.getX(1), e.getY(1)));
                float curAng = angleDeg(e.getX(0), e.getY(0), e.getX(1), e.getY(1));
                float newScale = clampF(startScale * (curDist / startDist), 0.2f, 4.5f);
                float newRot = normalizeAngle(startRot + (curAng - startAngle));
                if (Math.abs(newRot) < 3.5f) newRot = 0f;
                applyScaleRot(newScale, newRot);
                invalidate();
                return true;
            }
        }

        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            boolean wasDragging = dragMode != DRAG_NONE;
            dragMode = DRAG_NONE;
            snapX = false; snapY = false;
            invalidate();
            if (wasDragging && host != null) host.onLayerChanged();
            return true;
        }
        return false;
    }

    private boolean addBrushPoint(Ds2StudioLayers.OverlayLayer ov, int cw, int ch, float tx, float ty) {
        RectF b = Ds2StudioLayers.measureOverlayLocalBounds(cw, ch, ov, true);
        PointF pt = toLayerLocal(tx, ty, mediaRect.left + ov.x * cw, mediaRect.top + ov.y * ch, ov.rotation);
        float lx = pt.x / (ov.scale * (ov.flipH ? -1f : 1f));
        float ly = pt.y / (ov.scale * (ov.flipV ? -1f : 1f));
        float u = (lx - b.left) / Math.max(1f, b.width());
        float v = (ly - b.top) / Math.max(1f, b.height());
        if (u < -0.05f || u > 1.05f || v < -0.05f || v > 1.05f) return false;
        activeStroke.pts.add(clampF(u, 0f, 1f));
        activeStroke.pts.add(clampF(v, 0f, 1f));
        return true;
    }

    private Ds2StudioLayers.TextLayer findText(int id) {
        if (textLayers == null) return null;
        for (Ds2StudioLayers.TextLayer t : textLayers) if (t.id == id) return t;
        return null;
    }

    private Ds2StudioLayers.OverlayLayer findOverlay(int id) {
        if (overlayLayers == null) return null;
        for (Ds2StudioLayers.OverlayLayer o : overlayLayers) if (o.id == id) return o;
        return null;
    }

    private boolean isSelectedLocked() {
        if (selKind == Ds2StudioLayers.LAYER_TEXT) { Ds2StudioLayers.TextLayer t = findText(selId); return t != null && t.locked; }
        if (selKind == Ds2StudioLayers.LAYER_OVERLAY) { Ds2StudioLayers.OverlayLayer o = findOverlay(selId); return o != null && o.locked; }
        return false;
    }

    private RectF selectedLocalBounds(int cw, int ch) {
        if (selKind == Ds2StudioLayers.LAYER_TEXT) {
            Ds2StudioLayers.TextLayer t = findText(selId);
            if (t == null || !t.visible) return null;
            if (filterByTime && (currentTimeMs < t.startMs || currentTimeMs > t.endMs)) return null;
            return Ds2StudioLayers.measureTextLocalBounds(cw, ch, t);
        }
        if (selKind == Ds2StudioLayers.LAYER_OVERLAY) {
            Ds2StudioLayers.OverlayLayer o = findOverlay(selId);
            if (o == null || !o.visible) return null;
            if (filterByTime && (currentTimeMs < o.startMs || currentTimeMs > o.endMs)) return null;
            return Ds2StudioLayers.measureOverlayLocalBounds(cw, ch, o, true);
        }
        return null;
    }

    private float[] selectedTransform() {
        if (selKind == Ds2StudioLayers.LAYER_TEXT) {
            Ds2StudioLayers.TextLayer t = findText(selId);
            return t != null ? new float[] {t.x, t.y, t.scale, t.rotation} : null;
        }
        if (selKind == Ds2StudioLayers.LAYER_OVERLAY) {
            Ds2StudioLayers.OverlayLayer o = findOverlay(selId);
            return o != null ? new float[] {o.x, o.y, o.scale, o.rotation} : null;
        }
        return null;
    }

    private void applyPos(float nx, float ny) {
        if (selKind == Ds2StudioLayers.LAYER_TEXT) {
            Ds2StudioLayers.TextLayer t = findText(selId);
            if (t != null) { t.x = nx; t.y = ny; }
        } else if (selKind == Ds2StudioLayers.LAYER_OVERLAY) {
            Ds2StudioLayers.OverlayLayer o = findOverlay(selId);
            if (o != null) { o.x = nx; o.y = ny; }
        }
    }

    private void applyScaleRot(float sc, float rot) {
        if (selKind == Ds2StudioLayers.LAYER_TEXT) {
            Ds2StudioLayers.TextLayer t = findText(selId);
            if (t != null) { t.scale = sc; t.rotation = rot; }
        } else if (selKind == Ds2StudioLayers.LAYER_OVERLAY) {
            Ds2StudioLayers.OverlayLayer o = findOverlay(selId);
            if (o != null) { o.scale = sc; o.rotation = rot; }
        }
    }

    private static PointF toLayerLocal(float tx, float ty, float cx, float cy, float rotDeg) {
        float dx = tx - cx, dy = ty - cy;
        double rad = Math.toRadians(-rotDeg);
        float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
        return new PointF(dx * cos - dy * sin, dx * sin + dy * cos);
    }

    private static float dist(float x1, float y1, float x2, float y2) {
        float dx = x2 - x1, dy = y2 - y1;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private static float angleDeg(float x1, float y1, float x2, float y2) {
        return (float) Math.toDegrees(Math.atan2(y2 - y1, x2 - x1));
    }

    private static float normalizeAngle(float a) {
        while (a > 180f) a -= 360f;
        while (a < -180f) a += 360f;
        return a;
    }

    private static float clampF(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
    private float dp(float v) { return v * density; }
}
