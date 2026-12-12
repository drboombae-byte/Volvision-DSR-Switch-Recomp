package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Interactive touch-draggable & resizable crop box with gold corner brackets, rule-of-thirds & live pixel readout. */
final class Ds2CropOverlayView extends View {
    interface Listener { void onCropChanged(float left, float top, float right, float bottom); }

    private static final int NONE = 0, MOVE = 1, TL = 2, TR = 3, BL = 4, BR = 5, L = 6, R = 7, T = 8, B = 9;
    private final Paint scrimP = new Paint(), borderP = new Paint(Paint.ANTI_ALIAS_FLAG),
            gridP = new Paint(Paint.ANTI_ALIAS_FLAG), handleP = new Paint(Paint.ANTI_ALIAS_FLAG),
            badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG), badgeTxt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private int mediaW = 1280, mediaH = 720;
    private final RectF mediaRect = new RectF(), crop = new RectF(0f, 0f, 1f, 1f);
    private float aspectLock = 0f, lastX, lastY;
    private int dragMode = NONE;
    private Listener listener;

    Ds2CropOverlayView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        scrimP.setColor(0xA6000000);
        borderP.setColor(0xE6D9D0BC); borderP.setStyle(Paint.Style.STROKE); borderP.setStrokeWidth(1.5f * dp);
        gridP.setColor(0x55D9D0BC); gridP.setStyle(Paint.Style.STROKE); gridP.setStrokeWidth(1f * dp);
        handleP.setColor(DsGlassKit.GOLD_BRIGHT); handleP.setStyle(Paint.Style.STROKE);
        handleP.setStrokeWidth(3.2f * dp); handleP.setStrokeCap(Paint.Cap.SQUARE);
        badgeBg.setColor(0xD80A0C12);
        badgeTxt.setColor(DsGlassKit.GOLD_BRIGHT); badgeTxt.setTextSize(11f * dp); badgeTxt.setFakeBoldText(true);
    }

    void setListener(Listener l) { listener = l; }
    void setMediaSize(int w, int h) { mediaW = Math.max(1, w); mediaH = Math.max(1, h); computeMediaRect(); invalidate(); }

    void setCropNormalized(float l, float t, float r, float b) {
        crop.set(clamp01(l), clamp01(t), clamp01(r), clamp01(b));
        if (crop.width() < 0.08f) crop.right = Math.min(1f, crop.left + 0.08f);
        if (crop.height() < 0.08f) crop.bottom = Math.min(1f, crop.top + 0.08f);
        invalidate();
    }

    void setAspectLock(float pixelRatio) {
        aspectLock = pixelRatio;
        if (pixelRatio > 0f) {
            float normRatio = pixelRatio / (mediaW / (float) mediaH);
            float cx = crop.centerX(), cy = crop.centerY();
            float nw = crop.width(), nh = nw / normRatio;
            if (nh > 1f) { nh = 1f; nw = nh * normRatio; }
            if (nw > 1f) { nw = 1f; nh = nw / normRatio; }
            float nl = clamp(cx - nw * 0.5f, 0f, 1f - nw), nt = clamp(cy - nh * 0.5f, 0f, 1f - nh);
            crop.set(nl, nt, nl + nw, nt + nh);
            notifyChanged();
        }
        invalidate();
    }

    void resetCrop() { aspectLock = 0f; crop.set(0f, 0f, 1f, 1f); notifyChanged(); invalidate(); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); computeMediaRect(); }

    private void computeMediaRect() {
        int vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) return;
        float vr = vw / (float) vh, mr = mediaW / (float) mediaH;
        float rw = vr > mr ? vh * mr : vw, rh = vr > mr ? vh : vw / mr;
        mediaRect.set((vw - rw) * 0.5f, (vh - rh) * 0.5f, (vw + rw) * 0.5f, (vh + rh) * 0.5f);
    }

    private RectF boxPx() {
        return new RectF(mediaRect.left + crop.left * mediaRect.width(), mediaRect.top + crop.top * mediaRect.height(),
                mediaRect.left + crop.right * mediaRect.width(), mediaRect.top + crop.bottom * mediaRect.height());
    }

    @Override protected void onDraw(Canvas c) {
        if (mediaRect.width() <= 1f) computeMediaRect();
        if (mediaRect.width() <= 1f) return;
        RectF r = boxPx();
        c.drawRect(0, 0, getWidth(), r.top, scrimP);
        c.drawRect(0, r.bottom, getWidth(), getHeight(), scrimP);
        c.drawRect(0, r.top, r.left, r.bottom, scrimP);
        c.drawRect(r.right, r.top, getWidth(), r.bottom, scrimP);

        float dx = r.width() / 3f, dy = r.height() / 3f;
        c.drawLine(r.left + dx, r.top, r.left + dx, r.bottom, gridP);
        c.drawLine(r.left + 2f * dx, r.top, r.left + 2f * dx, r.bottom, gridP);
        c.drawLine(r.left, r.top + dy, r.right, r.top + dy, gridP);
        c.drawLine(r.left, r.top + 2f * dy, r.right, r.top + 2f * dy, gridP);
        c.drawRect(r, borderP);

        float len = Math.min(20f * dp, Math.min(r.width(), r.height()) * 0.35f);
        c.drawLine(r.left, r.top, r.left + len, r.top, handleP); c.drawLine(r.left, r.top, r.left, r.top + len, handleP);
        c.drawLine(r.right, r.top, r.right - len, r.top, handleP); c.drawLine(r.right, r.top, r.right, r.top + len, handleP);
        c.drawLine(r.left, r.bottom, r.left + len, r.bottom, handleP); c.drawLine(r.left, r.bottom, r.left, r.bottom - len, handleP);
        c.drawLine(r.right, r.bottom, r.right - len, r.bottom, handleP); c.drawLine(r.right, r.bottom, r.right, r.bottom - len, handleP);

        String txt = Math.max(2, Math.round(crop.width() * mediaW)) + " × " + Math.max(2, Math.round(crop.height() * mediaH));
        float tw = badgeTxt.measureText(txt), px = 7f * dp;
        float bx = clamp(r.centerX() - tw * 0.5f - px, 4f * dp, getWidth() - tw - px * 2f - 4f * dp);
        float by = r.top > 28f * dp ? (r.top - 24f * dp) : (r.top + 8f * dp);
        c.drawRoundRect(bx, by, bx + tw + px * 2f, by + 18f * dp, 4f * dp, 4f * dp, badgeBg);
        c.drawText(txt, bx + px, by + 13f * dp, badgeTxt);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (mediaRect.width() <= 1f) return false;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragMode = hitTest(x, y); lastX = x; lastY = y;
                getParent().requestDisallowInterceptTouchEvent(dragMode != NONE);
                return dragMode != NONE;
            case MotionEvent.ACTION_MOVE:
                if (dragMode == NONE) return false;
                applyDrag((x - lastX) / mediaRect.width(), (y - lastY) / mediaRect.height());
                lastX = x; lastY = y; notifyChanged(); invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragMode = NONE; return true;
            default: return false;
        }
    }

    private int hitTest(float x, float y) {
        RectF r = boxPx(); float tol = 26f * dp;
        boolean nl = Math.abs(x - r.left) <= tol, nr = Math.abs(x - r.right) <= tol;
        boolean nt = Math.abs(y - r.top) <= tol, nb = Math.abs(y - r.bottom) <= tol;
        if (nl && nt) return TL; if (nr && nt) return TR; if (nl && nb) return BL; if (nr && nb) return BR;
        if (nl && y >= r.top - tol && y <= r.bottom + tol) return L;
        if (nr && y >= r.top - tol && y <= r.bottom + tol) return R;
        if (nt && x >= r.left - tol && x <= r.right + tol) return T;
        if (nb && x >= r.left - tol && x <= r.right + tol) return B;
        return r.contains(x, y) ? MOVE : NONE;
    }

    private void applyDrag(float dx, float dy) {
        float minS = 0.08f;
        if (dragMode == MOVE) {
            float w = crop.width(), h = crop.height();
            float nl = clamp(crop.left + dx, 0f, 1f - w), nt = clamp(crop.top + dy, 0f, 1f - h);
            crop.set(nl, nt, nl + w, nt + h); return;
        }
        float l = crop.left, t = crop.top, r = crop.right, b = crop.bottom;
        if (dragMode == TL || dragMode == BL || dragMode == L) l = clamp(l + dx, 0f, r - minS);
        if (dragMode == TR || dragMode == BR || dragMode == R) r = clamp(r + dx, l + minS, 1f);
        if (dragMode == TL || dragMode == TR || dragMode == T) t = clamp(t + dy, 0f, b - minS);
        if (dragMode == BL || dragMode == BR || dragMode == B) b = clamp(b + dy, t + minS, 1f);
        if (aspectLock > 0f) {
            float nr = aspectLock / (mediaW / (float) mediaH);
            float nw = r - l, nh = b - t;
            if (dragMode == T || dragMode == B) {
                nw = nh * nr; float cx = (l + r) * 0.5f; l = clamp(cx - nw * 0.5f, 0f, 1f - nw); r = Math.min(1f, l + nw);
            } else {
                nh = nw / nr;
                if (dragMode == TL || dragMode == TR) { t = Math.max(0f, b - nh); }
                else { b = Math.min(1f, t + nh); }
            }
            if (r - l < minS || b - t < minS) return;
        }
        crop.set(clamp01(l), clamp01(t), clamp01(r), clamp01(b));
    }

    private void notifyChanged() { if (listener != null) listener.onCropChanged(crop.left, crop.top, crop.right, crop.bottom); }
    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
    private static float clamp01(float v) { return clamp(v, 0f, 1f); }
}
