package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

/**
 * Interactive 5-Point Tone Curve Editor (Blacks, Shadows, Midtones, Highlights, Whites)
 * with smooth monotone cubic interpolation and touch-scroll lock.
 */
final class Ds2ToneCurveView extends View {
    interface Listener {
        void onBeginEdit();
        void onCurveChanged(int[] curveY);
    }

    private static final String[] PT_LABELS = {"BLK", "SHD", "MID", "HLT", "WHT"};
    private final float density;
    private final int[] ptsY = {0, 64, 128, 192, 255};
    private Listener listener;
    private int dragIdx = -1;
    private boolean notifiedBegin = false;

    private final Paint bgP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint diagP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curveP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lblP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path curvePath = new Path();
    private final Path fillPath = new Path();
    private final RectF box = new RectF();

    Ds2ToneCurveView(Context ctx) {
        super(ctx);
        this.density = ctx.getResources().getDisplayMetrics().density;

        bgP.setColor(0xFF0C101B);
        gridP.setColor(0x28D8DFEE);
        gridP.setStrokeWidth(dp(1));
        diagP.setColor(0x44D8DFEE);
        diagP.setStrokeWidth(dp(1));

        curveP.setColor(DsGlassKit.GOLD_BRIGHT);
        curveP.setStyle(Paint.Style.STROKE);
        curveP.setStrokeWidth(dp(2.3f));
        curveP.setStrokeCap(Paint.Cap.ROUND);
        curveP.setStrokeJoin(Paint.Join.ROUND);

        fillP.setColor(0x22DFC07A);
        fillP.setStyle(Paint.Style.FILL);

        dotP.setColor(DsGlassKit.GOLD_BRIGHT);
        haloP.setColor(0x48DFC07A);

        lblP.setColor(0xB8D8DFEE);
        lblP.setTextSize(dp(8.5f));
        lblP.setTextAlign(Paint.Align.CENTER);
        lblP.setFakeBoldText(true);
    }

    void setCurve(int[] y) {
        if (y != null && y.length >= 5) {
            for (int i = 0; i < 5; i++) ptsY[i] = Math.max(0, Math.min(255, y[i]));
            invalidate();
        }
    }

    void setListener(Listener l) { this.listener = l; }

    /** Evaluates the smooth 5-point Catmull-Rom / monotone spline at x in [0..255]. */
    static float evalCurve(int[] y, float x255) {
        float t = Math.max(0f, Math.min(4f, (x255 / 255f) * 4f));
        int seg = Math.min(3, (int) Math.floor(t));
        float u = t - seg;
        float y0 = y[Math.max(0, seg - 1)];
        float y1 = y[seg];
        float y2 = y[seg + 1];
        float y3 = y[Math.min(4, seg + 2)];
        float m1 = (seg == 0) ? (y2 - y1) : 0.5f * (y2 - y0);
        float m2 = (seg == 3) ? (y2 - y1) : 0.5f * (y3 - y1);
        float u2 = u * u, u3 = u2 * u;
        float v = (2f * u3 - 3f * u2 + 1f) * y1
                + (u3 - 2f * u2 + u) * m1
                + (-2f * u3 + 3f * u2) * y2
                + (u3 - u2) * m2;
        return Math.max(0f, Math.min(255f, v));
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = Math.round(dp(156));
        setMeasuredDimension(w, h);
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        float padL = dp(12), padR = dp(12), padT = dp(10), padB = dp(20);
        box.set(padL, padT, w - padR, h - padB);
        c.drawRoundRect(new RectF(0, 0, w, h), dp(12), dp(12), bgP);

        for (int i = 0; i <= 4; i++) {
            float gx = box.left + (box.width() * i) / 4f;
            float gy = box.top + (box.height() * i) / 4f;
            c.drawLine(gx, box.top, gx, box.bottom, gridP);
            c.drawLine(box.left, gy, box.right, gy, gridP);
        }
        c.drawLine(box.left, box.bottom, box.right, box.top, diagP);

        curvePath.reset();
        fillPath.reset();
        int steps = 48;
        for (int i = 0; i <= steps; i++) {
            float x255 = (i * 255f) / steps;
            float y255 = evalCurve(ptsY, x255);
            float px = box.left + (x255 / 255f) * box.width();
            float py = box.bottom - (y255 / 255f) * box.height();
            if (i == 0) {
                curvePath.moveTo(px, py);
                fillPath.moveTo(px, box.bottom);
                fillPath.lineTo(px, py);
            } else {
                curvePath.lineTo(px, py);
                fillPath.lineTo(px, py);
            }
        }
        fillPath.lineTo(box.right, box.bottom);
        fillPath.close();
        c.drawPath(fillPath, fillP);
        c.drawPath(curvePath, curveP);

        for (int i = 0; i < 5; i++) {
            float px = box.left + (i / 4f) * box.width();
            float py = box.bottom - (ptsY[i] / 255f) * box.height();
            boolean active = (i == dragIdx);
            c.drawCircle(px, py, active ? dp(11) : dp(7.5f), haloP);
            dotP.setColor(active ? 0xFFFFFFFF : DsGlassKit.GOLD_BRIGHT);
            c.drawCircle(px, py, active ? dp(5.5f) : dp(4.5f), dotP);
            c.drawText(active ? String.valueOf(ptsY[i]) : PT_LABELS[i], px, h - dp(5), lblP);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int act = e.getActionMasked();
        float x = e.getX(), y = e.getY();
        if (act == MotionEvent.ACTION_DOWN) {
            ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(true);
            float bestD = dp(34);
            dragIdx = -1;
            for (int i = 0; i < 5; i++) {
                float px = box.left + (i / 4f) * box.width();
                float py = box.bottom - (ptsY[i] / 255f) * box.height();
                float d = (float) Math.hypot(x - px, y - py);
                if (d < bestD) { bestD = d; dragIdx = i; }
            }
            if (dragIdx < 0) {
                float frac = Math.max(0f, Math.min(1f, (x - box.left) / Math.max(1f, box.width())));
                dragIdx = Math.max(0, Math.min(4, Math.round(frac * 4f)));
            }
            notifiedBegin = false;
            updateDragY(y);
            return true;
        }
        if (act == MotionEvent.ACTION_MOVE && dragIdx >= 0) {
            updateDragY(y);
            return true;
        }
        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(false);
            dragIdx = -1;
            invalidate();
            return true;
        }
        return true;
    }

    private void updateDragY(float y) {
        if (dragIdx < 0 || box.height() <= 1f) return;
        float normY = 1f - ((y - box.top) / box.height());
        int ny = Math.max(0, Math.min(255, Math.round(normY * 255f)));
        if (!notifiedBegin) {
            notifiedBegin = true;
            if (listener != null) listener.onBeginEdit();
        }
        if (ptsY[dragIdx] != ny) {
            ptsY[dragIdx] = ny;
            invalidate();
            if (listener != null) listener.onCurveChanged(ptsY.clone());
        }
    }

    private float dp(float v) { return v * density; }
}
