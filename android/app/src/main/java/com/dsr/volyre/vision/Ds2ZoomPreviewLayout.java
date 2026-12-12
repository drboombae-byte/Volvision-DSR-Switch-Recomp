package com.dsr.volyre.vision;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.Locale;

/**
 * Volvision Studio v3 Pro Zoomable Preview Viewport (100% – 800%) + Pure Long-Press Original Compare:
 *  - Clean, zero-clutter viewport: NO manual +/- zoom buttons and NO permanent "Hold: Orig" button!
 *  - Direct raw 2-finger pointer-ID pinch-to-zoom with ZERO activation slop: every single 1% (100%..800%)
 *    is smoothly controllable while keeping the exact pixel between your fingertips mathematically anchored
 *    (simultaneous pinch + 2-finger pan, clean single-finger handoff on ACTION_POINTER_UP with zero jump!).
 *  - Media-aspect-aware pan clamping prevents the image from ever shifting up or down into letterbox bars.
 *  - Floating zoom percentage pill (e.g., "142%") appears ONLY while zooming and auto-fades out smoothly.
 *  - Original compare triggers ONLY on long-press directly on the preview and stops immediately on release.
 */
final class Ds2ZoomPreviewLayout extends FrameLayout {
    interface CompareListener {
        void onCompareChanged(boolean showingOriginal);
    }

    private static final float MIN_ZOOM = 1.0f;
    private static final float MAX_ZOOM = 8.0f;
    private static final int MODE_NONE = 0, MODE_TRACK = 1, MODE_PAN = 2, MODE_PINCH = 3;

    private final DsGlassKit k;
    private final FrameLayout contentHost;
    private final TextView zoomBadge;
    private final TextView compareBanner;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private CompareListener compareListener;
    private float zoom = 1.0f;
    private float panX = 0f, panY = 0f;
    private int mediaW = 0, mediaH = 0;
    private boolean comparing = false;
    private boolean gesturesEnabled = true;

    // Raw pointer-ID gesture state (zero slop, zero jump on pointer lift)
    private int mode = MODE_NONE;
    private int ptrId0 = MotionEvent.INVALID_POINTER_ID;
    private int ptrId1 = MotionEvent.INVALID_POINTER_ID;
    private float downX = 0f, downY = 0f;
    private float lastX = 0f, lastY = 0f;
    private float prevDist = 0f, prevMidX = 0f, prevMidY = 0f;
    private long lastTapMs = 0L;
    private float lastTapX = 0f, lastTapY = 0f;

    private final Runnable longPressFire = this::fireLongPress;
    private final Runnable hideZoomBadge = this::fadeOutZoomBadge;

    private void fireLongPress() {
        if (mode == MODE_TRACK && !comparing) {
            setComparing(true);
        }
    }

    private void fadeOutZoomBadge() {
        if (zoomBadge != null && zoomBadge.getVisibility() == VISIBLE) {
            zoomBadge.animate().alpha(0f).setDuration(220L).withEndAction(() -> {
                if (zoomBadge.getAlpha() <= 0.02f) zoomBadge.setVisibility(GONE);
            }).start();
        }
    }

    Ds2ZoomPreviewLayout(Context ctx, DsGlassKit k) {
        super(ctx);
        this.k = k;
        setBackgroundColor(0xFF000000);
        setClipChildren(true);
        setClipToPadding(true);

        contentHost = new FrameLayout(ctx);
        addView(contentHost, new FrameLayout.LayoutParams(-1, -1));

        // Top-right Original Compare Banner (appears ONLY while long-pressing the preview)
        compareBanner = k.text("ORIGINAL", 10.5f, 2, DsGlassKit.INK);
        compareBanner.setBackground(k.fill(DsGlassKit.GOLD_BRIGHT, 999));
        compareBanner.setPadding(k.dp(10), k.dp(4), k.dp(10), k.dp(4));
        compareBanner.setVisibility(GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        blp.setMargins(0, k.dp(8), k.dp(8), 0);
        addView(compareBanner, blp);

        // Read-only floating Zoom Percentage Pill (appears ONLY while actively zooming; no buttons!)
        zoomBadge = k.text("100%", 11f, 2, DsGlassKit.GOLD_BRIGHT);
        zoomBadge.setBackground(k.fill(0xCC0A0D16, 999));
        zoomBadge.setPadding(k.dp(11), k.dp(4), k.dp(11), k.dp(4));
        zoomBadge.setVisibility(GONE);
        zoomBadge.setAlpha(0f);
        FrameLayout.LayoutParams zlp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        zlp.setMargins(0, 0, 0, k.dp(10));
        addView(zoomBadge, zlp);
    }

    FrameLayout contentHost() { return contentHost; }

    void addContentView(View child, FrameLayout.LayoutParams lp) {
        contentHost.addView(child, lp);
    }

    void addHudView(View hud, FrameLayout.LayoutParams lp) {
        addView(hud, lp);
    }

    void setCompareListener(CompareListener l) { this.compareListener = l; }

    void setGesturesEnabled(boolean enabled) { this.gesturesEnabled = enabled; }

    /** Updates actual displayed photo/video aspect so pan clamps to real media edges (never black letterbox bars!). */
    void setMediaAspect(int w, int h) {
        if (w > 0 && h > 0 && (w != mediaW || h != mediaH)) {
            mediaW = w;
            mediaH = h;
            applyTransform(false);
        }
    }

    float getZoom() { return zoom; }

    void resetZoom() {
        zoom = 1.0f;
        panX = 0f;
        panY = 0f;
        applyTransform(false);
        ui.removeCallbacks(hideZoomBadge);
        zoomBadge.animate().cancel();
        zoomBadge.setVisibility(GONE);
        zoomBadge.setAlpha(0f);
    }

    void setZoom(float z) {
        zoom = clamp(z, MIN_ZOOM, MAX_ZOOM);
        if (zoom <= 1.004f) { zoom = 1.0f; panX = 0f; panY = 0f; }
        applyTransform(true);
    }

    private void setComparing(boolean on) {
        if (comparing == on) return;
        comparing = on;
        compareBanner.setVisibility(on ? VISIBLE : GONE);
        if (compareListener != null) compareListener.onCompareChanged(on);
    }

    private void showZoomIndicator() {
        int pct = Math.round(zoom * 100f);
        zoomBadge.setText(String.format(Locale.ROOT, "%d%%", pct));
        zoomBadge.setTextColor(pct > 100 ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        ui.removeCallbacks(hideZoomBadge);
        zoomBadge.animate().cancel();
        if (zoomBadge.getVisibility() != VISIBLE) {
            zoomBadge.setVisibility(VISIBLE);
            zoomBadge.setAlpha(0f);
        }
        zoomBadge.setAlpha(1f);
        ui.postDelayed(hideZoomBadge, pct <= 100 ? 600L : 1000L);
    }

    private void applyTransform(boolean showIndicator) {
        float w = getWidth(), h = getHeight();
        if (w > 0f && h > 0f) {
            // Compute actual FIT_CENTER media box inside contentHost so wide/tall media stays centered cleanly!
            float fitW = w, fitH = h;
            if (mediaW > 0 && mediaH > 0) {
                float sc = Math.min(w / (float) mediaW, h / (float) mediaH);
                fitW = mediaW * sc;
                fitH = mediaH * sc;
            }
            float maxX = Math.max(0f, (fitW * zoom - w) * 0.5f);
            float maxY = Math.max(0f, (fitH * zoom - h) * 0.5f);
            panX = clamp(panX, -maxX, maxX);
            panY = clamp(panY, -maxY, maxY);
            contentHost.setPivotX(w * 0.5f);
            contentHost.setPivotY(h * 0.5f);
        }
        contentHost.setScaleX(zoom);
        contentHost.setScaleY(zoom);
        contentHost.setTranslationX(panX);
        contentHost.setTranslationY(panY);
        if (showIndicator) showZoomIndicator();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        applyTransform(false);
    }

    private void beginPinch(MotionEvent e) {
        ui.removeCallbacks(longPressFire);
        if (comparing) setComparing(false);
        if (e.getPointerCount() < 2) return;
        mode = MODE_PINCH;
        ptrId0 = e.getPointerId(0);
        ptrId1 = e.getPointerId(1);
        float x0 = e.getX(0), y0 = e.getY(0);
        float x1 = e.getX(1), y1 = e.getY(1);
        prevDist = (float) Math.hypot(x1 - x0, y1 - y0);
        prevMidX = (x0 + x1) * 0.5f;
        prevMidY = (y0 + y1) * 0.5f;
        showZoomIndicator();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!gesturesEnabled) return false;
        int act = e.getActionMasked();

        if (act == MotionEvent.ACTION_DOWN) {
            mode = MODE_TRACK;
            ptrId0 = e.getPointerId(0);
            ptrId1 = MotionEvent.INVALID_POINTER_ID;
            downX = e.getX(0); downY = e.getY(0);
            lastX = downX; lastY = downY;
            ui.removeCallbacks(longPressFire);
            ui.postDelayed(longPressFire, 270L);
            return true;
        }

        if (act == MotionEvent.ACTION_POINTER_DOWN) {
            if (e.getPointerCount() >= 2) {
                beginPinch(e);
            }
            return true;
        }

        if (act == MotionEvent.ACTION_MOVE) {
            if (mode == MODE_PINCH) {
                int i0 = e.findPointerIndex(ptrId0);
                int i1 = e.findPointerIndex(ptrId1);
                if (i0 >= 0 && i1 >= 0) {
                    float x0 = e.getX(i0), y0 = e.getY(i0);
                    float x1 = e.getX(i1), y1 = e.getY(i1);
                    float dist = (float) Math.hypot(x1 - x0, y1 - y0);
                    float midX = (x0 + x1) * 0.5f;
                    float midY = (y0 + y1) * 0.5f;

                    if (prevDist > 12f && dist > 12f) {
                        float oldZ = zoom;
                        float factor = clamp(dist / prevDist, 0.86f, 1.16f);
                        float newZ = clamp(oldZ * factor, MIN_ZOOM, MAX_ZOOM);
                        if (newZ < 1.003f) newZ = 1.0f;

                        // Exact focal-point + simultaneous 2-finger midpoint pan math (zero drift / zero jump!)
                        float cx = getWidth() * 0.5f, cy = getHeight() * 0.5f;
                        float prevFx = prevMidX - cx, prevFy = prevMidY - cy;
                        float fx = midX - cx, fy = midY - cy;
                        float ratio = newZ / Math.max(0.01f, oldZ);

                        panX = fx - (prevFx - panX) * ratio;
                        panY = fy - (prevFy - panY) * ratio;
                        zoom = newZ;
                        if (zoom <= 1.0f) { panX = 0f; panY = 0f; }
                        applyTransform(true);
                    }
                    prevDist = dist;
                    prevMidX = midX;
                    prevMidY = midY;
                }
                return true;
            }

            if (mode == MODE_TRACK || mode == MODE_PAN) {
                int idx = e.findPointerIndex(ptrId0);
                if (idx < 0) idx = 0;
                float x = e.getX(idx), y = e.getY(idx);
                if (mode == MODE_TRACK) {
                    float distFromDown = (float) Math.hypot(x - downX, y - downY);
                    if (distFromDown > k.dp(8)) {
                        ui.removeCallbacks(longPressFire);
                        if (!comparing && zoom > 1.005f) {
                            mode = MODE_PAN;
                            panX += (x - lastX);
                            panY += (y - lastY);
                            applyTransform(false);
                        }
                    }
                } else {
                    if (!comparing && zoom > 1.005f) {
                        panX += (x - lastX);
                        panY += (y - lastY);
                        applyTransform(false);
                    }
                }
                lastX = x; lastY = y;
                return true;
            }
            return true;
        }

        if (act == MotionEvent.ACTION_POINTER_UP) {
            int upIdx = e.getActionIndex();
            int upId = e.getPointerId(upIdx);
            if (mode == MODE_PINCH) {
                int remainIdx = -1;
                for (int i = 0; i < e.getPointerCount(); i++) {
                    if (i != upIdx) { remainIdx = i; break; }
                }
                if (remainIdx >= 0 && e.getPointerCount() == 2) {
                    ptrId0 = e.getPointerId(remainIdx);
                    ptrId1 = MotionEvent.INVALID_POINTER_ID;
                    lastX = e.getX(remainIdx);
                    lastY = e.getY(remainIdx);
                    downX = lastX; downY = lastY;
                    mode = zoom > 1.005f ? MODE_PAN : MODE_NONE;
                } else if (e.getPointerCount() > 2) {
                    int p0 = -1, p1 = -1;
                    for (int i = 0; i < e.getPointerCount(); i++) {
                        if (i == upIdx) continue;
                        if (p0 < 0) p0 = i; else { p1 = i; break; }
                    }
                    if (p0 >= 0 && p1 >= 0) {
                        ptrId0 = e.getPointerId(p0);
                        ptrId1 = e.getPointerId(p1);
                        float x0 = e.getX(p0), y0 = e.getY(p0);
                        float x1 = e.getX(p1), y1 = e.getY(p1);
                        prevDist = (float) Math.hypot(x1 - x0, y1 - y0);
                        prevMidX = (x0 + x1) * 0.5f;
                        prevMidY = (y0 + y1) * 0.5f;
                    }
                }
            } else if (upId == ptrId0) {
                mode = MODE_NONE;
            }
            return true;
        }

        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            ui.removeCallbacks(longPressFire);
            boolean wasComparing = comparing;
            if (comparing) setComparing(false);
            if (act == MotionEvent.ACTION_UP && mode == MODE_TRACK && !wasComparing) {
                long now = SystemClock.uptimeMillis();
                if (now - lastTapMs < 290L && Math.hypot(e.getX() - lastTapX, e.getY() - lastTapY) < k.dp(32)) {
                    lastTapMs = 0L;
                    if (zoom > 1.05f) {
                        resetZoom();
                        showZoomIndicator();
                    } else {
                        float cx = getWidth() * 0.5f, cy = getHeight() * 0.5f;
                        zoom = 2.0f;
                        panX = (cx - e.getX());
                        panY = (cy - e.getY());
                        applyTransform(true);
                    }
                } else {
                    lastTapMs = now;
                    lastTapX = e.getX();
                    lastTapY = e.getY();
                }
            }
            mode = MODE_NONE;
            ptrId0 = MotionEvent.INVALID_POINTER_ID;
            ptrId1 = MotionEvent.INVALID_POINTER_ID;
            return true;
        }
        return true;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
