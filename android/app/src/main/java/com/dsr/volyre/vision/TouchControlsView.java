package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * On-screen controller drawn over the game: left stick, d-pad, face buttons, shoulders, + / - and stick clicks.
 * Dragging on empty screen space moves the camera (right stick). Flat dark shapes, no outlines or glows.
 * The state is published to GameActivity's static fields, which the native runtime polls.
 */
final class TouchControlsView extends View {
    // nn::hid::NpadButton bits (same as dsr::input::Button)
    private static final long A = 1L, B = 1L << 1, X = 1L << 2, Y = 1L << 3, L3 = 1L << 4, R3 = 1L << 5,
            L = 1L << 6, R = 1L << 7, ZL = 1L << 8, ZR = 1L << 9, PLUS = 1L << 10, MINUS = 1L << 11,
            LEFT = 1L << 12, UP = 1L << 13, RIGHT = 1L << 14, DOWN = 1L << 15;

    private static final int NONE = -1, STICK = 1000, CAMERA = 1001;
    private static final int MAX_POINTERS = 12;

    private static final class Btn {
        float cx, cy, r;
        long mask;
        String label;
        int arrow;  // 0 none, 1 up, 2 down, 3 left, 4 right
        boolean down;
        Btn(long mask, String label, int arrow) {
            this.mask = mask;
            this.label = label;
            this.arrow = arrow;
        }
    }

    private final Btn[] buttons = {
        new Btn(A, "A", 0), new Btn(B, "B", 0), new Btn(X, "X", 0), new Btn(Y, "Y", 0),
        new Btn(L, "L", 0), new Btn(R, "R", 0), new Btn(ZL, "ZL", 0), new Btn(ZR, "ZR", 0),
        new Btn(PLUS, "+", 0), new Btn(MINUS, "\u2212", 0), new Btn(L3, "L3", 0), new Btn(R3, "R3", 0),
        new Btn(UP, "", 1), new Btn(DOWN, "", 2), new Btn(LEFT, "", 3), new Btn(RIGHT, "", 4),
    };

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final float opacity, scale;
    private final int[] owner = new int[MAX_POINTERS];

    // left stick
    private float stickCx, stickCy, stickR, stickDx, stickDy;
    private int stickPointer = NONE;
    // camera drag (anchor follows the finger when it goes beyond the radius)
    private float camAx, camAy, camDx, camDy, camR;
    private int camPointer = NONE;
    private float unit;

    TouchControlsView(Context c, int opacityPercent, int scalePercent) {
        super(c);
        opacity = Math.max(0.15f, Math.min(1f, opacityPercent / 100f));
        scale = Math.max(0.6f, Math.min(1.4f, scalePercent / 100f));
        text.setTypeface(Typeface.create("serif", Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < MAX_POINTERS; i++) owner[i] = NONE;
        setFocusable(false);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        unit = Math.min(w, h) / 10f;
        final float u = unit;
        place(A, w - 3.3f * u + 1.45f * u, 7.2f * u, 0.95f * u);
        place(B, w - 3.3f * u, 7.2f * u + 1.45f * u, 0.95f * u);
        place(X, w - 3.3f * u, 7.2f * u - 1.45f * u, 0.95f * u);
        place(Y, w - 3.3f * u - 1.45f * u, 7.2f * u, 0.95f * u);
        place(ZL, 1.3f * u, 1.1f * u, 0.85f * u);
        place(L, 3.4f * u, 1.1f * u, 0.8f * u);
        place(ZR, w - 1.3f * u, 1.1f * u, 0.85f * u);
        place(R, w - 3.4f * u, 1.1f * u, 0.8f * u);
        place(MINUS, w / 2f - 1.1f * u, 0.8f * u, 0.5f * u);
        place(PLUS, w / 2f + 1.1f * u, 0.8f * u, 0.5f * u);
        place(UP, 2.7f * u, 2.85f * u, 0.6f * u);
        place(DOWN, 2.7f * u, 4.95f * u, 0.6f * u);
        place(LEFT, 1.65f * u, 3.9f * u, 0.6f * u);
        place(RIGHT, 3.75f * u, 3.9f * u, 0.6f * u);
        place(L3, 6.2f * u, 9.0f * u, 0.6f * u);
        place(R3, w - 6.4f * u, 9.0f * u, 0.6f * u);
        stickCx = 3.3f * u;
        stickCy = 7.6f * u;
        stickR = 1.9f * u * scale;
        camR = 2.0f * u;
    }

    private void place(long mask, float cx, float cy, float r) {
        for (Btn b : buttons)
            if (b.mask == mask) {
                b.cx = cx;
                b.cy = cy;
                b.r = r * scale;
            }
    }

    private int hitButton(float x, float y) {
        int best = NONE;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < buttons.length; i++) {
            Btn b = buttons[i];
            float d = (float) Math.hypot(x - b.cx, y - b.cy);
            if (d <= b.r * 1.25f && d < bestD) {
                best = i;
                bestD = d;
            }
        }
        return best;
    }

    private boolean inStick(float x, float y) {
        return Math.hypot(x - stickCx, y - stickCy) <= stickR * 1.5f;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        final int action = e.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = e.getActionIndex();
                down(e.getPointerId(idx), e.getX(idx), e.getY(idx));
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) move(e.getPointerId(i), e.getX(i), e.getY(i));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int idx = e.getActionIndex();
                up(e.getPointerId(idx));
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                for (int i = 0; i < MAX_POINTERS; i++) up(i);
                break;
            default:
                break;
        }
        publish();
        invalidate();
        return true;
    }

    private void down(int id, float x, float y) {
        if (id >= MAX_POINTERS) return;
        int b = hitButton(x, y);
        if (b != NONE) {
            owner[id] = b;
        } else if (stickPointer == NONE && inStick(x, y)) {
            owner[id] = STICK;
            stickPointer = id;
            moveStick(x, y);
        } else if (camPointer == NONE && x > getWidth() * 0.28f) {
            owner[id] = CAMERA;
            camPointer = id;
            camAx = x;
            camAy = y;
            camDx = camDy = 0;
        }
    }

    private void move(int id, float x, float y) {
        if (id >= MAX_POINTERS) return;
        if (owner[id] == STICK) {
            moveStick(x, y);
        } else if (owner[id] == CAMERA) {
            float dx = x - camAx, dy = y - camAy;
            float d = (float) Math.hypot(dx, dy);
            if (d > camR) {  // drag the anchor along so the camera can keep turning
                camAx += dx / d * (d - camR);
                camAy += dy / d * (d - camR);
                dx = x - camAx;
                dy = y - camAy;
            }
            camDx = dx / camR;
            camDy = dy / camR;
        } else if (owner[id] >= 0 && owner[id] < buttons.length) {
            owner[id] = hitButton(x, y);  // sliding from one button to the next works
        }
    }

    private void up(int id) {
        if (id >= MAX_POINTERS) return;
        if (owner[id] == STICK) {
            stickPointer = NONE;
            stickDx = stickDy = 0;
        } else if (owner[id] == CAMERA) {
            camPointer = NONE;
            camDx = camDy = 0;
        }
        owner[id] = NONE;
    }

    private void moveStick(float x, float y) {
        float dx = x - stickCx, dy = y - stickCy;
        float d = (float) Math.hypot(dx, dy);
        if (d > stickR) {
            dx = dx / d * stickR;
            dy = dy / d * stickR;
        }
        stickDx = dx;
        stickDy = dy;
    }

    private static int axis(float v) {
        float m = Math.abs(v);
        if (m < 0.12f) return 0;
        m = Math.min(1f, (m - 0.12f) / 0.88f);
        return Math.round(Math.signum(v) * m * 32767f);
    }

    private void publish() {
        long mask = 0;
        for (Btn b : buttons) b.down = false;
        for (int i = 0; i < MAX_POINTERS; i++)
            if (owner[i] >= 0 && owner[i] < buttons.length) buttons[owner[i]].down = true;
        for (Btn b : buttons) if (b.down) mask |= b.mask;
        GameActivity.sTouchLX = axis(stickDx / stickR);
        GameActivity.sTouchLY = -axis(stickDy / stickR);
        GameActivity.sTouchRX = axis(camDx);
        GameActivity.sTouchRY = -axis(camDy);
        GameActivity.sTouchButtons = mask;
    }

    private static int argb(float alpha, int rgb) {
        return ((int) (Math.max(0f, Math.min(1f, alpha)) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    @Override
    protected void onDraw(Canvas c) {
        final int bone = 0xD9D0BC;
        // left stick: dark base, lighter thumb
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(argb(opacity * 0.55f, 0x000000));
        c.drawCircle(stickCx, stickCy, stickR, fill);
        fill.setColor(argb(opacity * (stickPointer != NONE ? 0.85f : 0.55f), bone));
        c.drawCircle(stickCx + stickDx, stickCy + stickDy, stickR * 0.45f, fill);

        for (Btn b : buttons) {
            fill.setColor(argb(opacity * (b.down ? 0.75f : 0.5f), b.down ? bone : 0x000000));
            c.drawCircle(b.cx, b.cy, b.r, fill);
            if (b.arrow != 0) {
                float s = b.r * 0.5f;
                arrow.reset();
                switch (b.arrow) {
                    case 1: arrow.moveTo(b.cx, b.cy - s); arrow.lineTo(b.cx - s, b.cy + s * 0.6f); arrow.lineTo(b.cx + s, b.cy + s * 0.6f); break;
                    case 2: arrow.moveTo(b.cx, b.cy + s); arrow.lineTo(b.cx - s, b.cy - s * 0.6f); arrow.lineTo(b.cx + s, b.cy - s * 0.6f); break;
                    case 3: arrow.moveTo(b.cx - s, b.cy); arrow.lineTo(b.cx + s * 0.6f, b.cy - s); arrow.lineTo(b.cx + s * 0.6f, b.cy + s); break;
                    default: arrow.moveTo(b.cx + s, b.cy); arrow.lineTo(b.cx - s * 0.6f, b.cy - s); arrow.lineTo(b.cx - s * 0.6f, b.cy + s); break;
                }
                arrow.close();
                fill.setColor(argb(Math.min(1f, opacity + 0.25f), b.down ? 0x000000 : bone));
                c.drawPath(arrow, fill);
            } else if (!b.label.isEmpty()) {
                text.setColor(argb(Math.min(1f, opacity + 0.3f), b.down ? 0x000000 : bone));
                text.setTextSize(b.label.length() > 1 ? b.r * 0.8f : b.r * 1.0f);
                c.drawText(b.label, b.cx, b.cy + text.getTextSize() * 0.35f, text);
            }
        }
    }
}
