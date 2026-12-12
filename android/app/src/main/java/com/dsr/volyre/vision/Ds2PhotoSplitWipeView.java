package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

/**
 * Interactive Before / After Split-Wipe Comparison Overlay for Photo Studio:
 *  - Draws the Original photo on the left of a draggable vertical gold divider so the user can swipe
 *    smoothly across the image to compare Original (Before) vs Edited (After) live!
 */
final class Ds2PhotoSplitWipeView extends View {
    private final float density;
    private Bitmap originalBmp;
    private float splitFrac = 0.5f;
    private boolean dragging = false;

    private final Paint bmpP = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint lineP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobBgP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobRingP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobArrowP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillBgP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillTxtP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dstRect = new RectF();

    Ds2PhotoSplitWipeView(Context ctx) {
        super(ctx);
        this.density = ctx.getResources().getDisplayMetrics().density;

        lineP.setColor(DsGlassKit.GOLD_BRIGHT);
        lineP.setStrokeWidth(dp(2.2f));

        knobBgP.setColor(0xEE0C101B);
        knobRingP.setStyle(Paint.Style.STROKE);
        knobRingP.setStrokeWidth(dp(1.8f));
        knobRingP.setColor(DsGlassKit.GOLD_BRIGHT);

        knobArrowP.setColor(DsGlassKit.GOLD_BRIGHT);
        knobArrowP.setStrokeWidth(dp(1.8f));
        knobArrowP.setStyle(Paint.Style.STROKE);
        knobArrowP.setStrokeCap(Paint.Cap.ROUND);
        knobArrowP.setStrokeJoin(Paint.Join.ROUND);

        pillBgP.setColor(0xCC0A0D16);
        pillTxtP.setColor(0xFFFFFFFF);
        pillTxtP.setTextSize(dp(9.5f));
        pillTxtP.setFakeBoldText(true);
        pillTxtP.setTextAlign(Paint.Align.CENTER);
    }

    void setOriginalBitmap(Bitmap bmp) {
        this.originalBmp = bmp;
        invalidate();
    }

    void resetDivider() {
        splitFrac = 0.5f;
        invalidate();
    }

    private void computeFitRect(int w, int h) {
        if (originalBmp == null || originalBmp.isRecycled()) {
            dstRect.set(0, 0, w, h);
            return;
        }
        float bw = Math.max(1f, originalBmp.getWidth());
        float bh = Math.max(1f, originalBmp.getHeight());
        float sc = Math.min(w / bw, h / bh);
        float dw = bw * sc, dh = bh * sc;
        dstRect.set((w - dw) * 0.5f, (h - dh) * 0.5f, (w + dw) * 0.5f, (h + dh) * 0.5f);
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || originalBmp == null || originalBmp.isRecycled()) return;
        computeFitRect(w, h);

        float divX = dstRect.left + splitFrac * dstRect.width();

        c.save();
        c.clipRect(dstRect.left, dstRect.top, divX, dstRect.bottom);
        c.drawBitmap(originalBmp, null, dstRect, bmpP);
        c.restore();

        c.drawLine(divX, dstRect.top, divX, dstRect.bottom, lineP);

        float cy = dstRect.centerY();
        float r = dp(15);
        c.drawCircle(divX, cy, r, knobBgP);
        c.drawCircle(divX, cy, r, knobRingP);

        float a = dp(4.5f), gap = dp(3.5f);
        c.drawLine(divX - gap - a, cy, divX - gap, cy - a, knobArrowP);
        c.drawLine(divX - gap - a, cy, divX - gap, cy + a, knobArrowP);
        c.drawLine(divX + gap + a, cy, divX + gap, cy - a, knobArrowP);
        c.drawLine(divX + gap + a, cy, divX + gap, cy + a, knobArrowP);

        float py = dstRect.bottom - dp(24);
        if (divX - dstRect.left > dp(58)) {
            RectF lb = new RectF(dstRect.left + dp(8), py, dstRect.left + dp(62), py + dp(18));
            c.drawRoundRect(lb, dp(9), dp(9), pillBgP);
            c.drawText("BEFORE", lb.centerX(), lb.bottom - dp(5), pillTxtP);
        }
        if (dstRect.right - divX > dp(58)) {
            RectF rb = new RectF(dstRect.right - dp(60), py, dstRect.right - dp(8), py + dp(18));
            c.drawRoundRect(rb, dp(9), dp(9), pillBgP);
            pillTxtP.setColor(DsGlassKit.GOLD_BRIGHT);
            c.drawText("AFTER", rb.centerX(), rb.bottom - dp(5), pillTxtP);
            pillTxtP.setColor(0xFFFFFFFF);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (getVisibility() != VISIBLE) return false;
        int act = e.getActionMasked();
        float x = e.getX();
        if (act == MotionEvent.ACTION_DOWN) {
            dragging = true;
            ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(true);
            updateSplit(x);
            return true;
        }
        if (act == MotionEvent.ACTION_MOVE && dragging) {
            updateSplit(x);
            return true;
        }
        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(false);
            return true;
        }
        return true;
    }

    private void updateSplit(float x) {
        if (dstRect.width() <= 1f) computeFitRect(getWidth(), getHeight());
        splitFrac = Math.max(0.02f, Math.min(0.98f, (x - dstRect.left) / Math.max(1f, dstRect.width())));
        invalidate();
    }

    private float dp(float v) { return v * density; }
}
