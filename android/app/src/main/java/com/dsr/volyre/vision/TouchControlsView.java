package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * On-screen controller drawn over the game: left stick, d-pad, face buttons, shoulders, + / - and stick clicks.
 * Dragging on empty screen space moves the camera (right stick). Flat dark shapes, no outlines or glows.
 * The state is published to GameActivity's static fields, which the native runtime polls.
 *
 * Extra over the first version: the controls can be hidden (a controller is in use), and an editor mode lets
 * the player move, resize and fade every control. The layout is stored in settings.txt as touch_layout.
 * Sizes follow the shorter screen side (the game is 16:9 and is fitted inside the window), and positions are
 * kept clear of display cut-outs.
 */
final class TouchControlsView extends View {
    // nn::hid::NpadButton bits (same as dsr::input::Button)
    private static final long A = 1L, B = 1L << 1, X = 1L << 2, Y = 1L << 3, L3 = 1L << 4, R3 = 1L << 5,
            L = 1L << 6, R = 1L << 7, ZL = 1L << 8, ZR = 1L << 9, PLUS = 1L << 10, MINUS = 1L << 11,
            LEFT = 1L << 12, UP = 1L << 13, RIGHT = 1L << 14, DOWN = 1L << 15;

    private static final int NONE = -1, STICK = 1000, CAMERA = 1001;
    private static final int MAX_POINTERS = 12;
    private static final float MIN_SCALE = 0.5f, MAX_SCALE = 2.0f, MIN_ALPHA = 0.2f;

    interface Listener {
        /** The screen was touched while the controls are hidden (a controller is connected). */
        void onTouchWhileHidden();
    }

    private static final class Btn {
        final String id;
        final long mask;
        final String label;
        final int arrow;  // 0 none, 1 up, 2 down, 3 left, 4 right
        float baseR;      // radius in px at size 100 %
        float defX, defY; // default centre
        boolean custom;
        float nx, ny;     // custom centre, as a fraction of the view
        float bs = 1f;    // this control's own size factor
        float ba = 1f;    // this control's own opacity factor
        float cx, cy, r;  // resolved centre and radius
        boolean down;
        Btn(String id, long mask, String label, int arrow) {
            this.id = id;
            this.mask = mask;
            this.label = label;
            this.arrow = arrow;
        }
    }

    private final Btn[] buttons = {
        new Btn("A", A, "A", 0), new Btn("B", B, "B", 0), new Btn("X", X, "X", 0), new Btn("Y", Y, "Y", 0),
        new Btn("L", L, "L", 0), new Btn("R", R, "R", 0), new Btn("ZL", ZL, "ZL", 0), new Btn("ZR", ZR, "ZR", 0),
        new Btn("PLUS", PLUS, "+", 0), new Btn("MINUS", MINUS, "\u2212", 0), new Btn("L3", L3, "L3", 0), new Btn("R3", R3, "R3", 0),
        new Btn("UP", UP, "", 1), new Btn("DOWN", DOWN, "", 2), new Btn("LEFT", LEFT, "", 3), new Btn("RIGHT", RIGHT, "", 4),
    };
    private final Btn stickItem = new Btn("STICK", 0, "", 0);

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final float opacity, scale;
    private final int[] owner = new int[MAX_POINTERS];
    private final RectF gameRect = new RectF();

    // left stick
    private float stickCx, stickCy, stickR, stickDx, stickDy;
    private int stickPointer = NONE;
    // Camera: the finger's speed turns the camera (a swipe works like a mouse / trackpad), not its distance from a
    // fixed anchor. camOutX / camOutY (-1..1) are what the right stick reports.
    private float camLastX, camLastY, camVx, camVy, camOutX, camOutY;
    private long camLastEvent;
    private int camPointer = NONE;
    private float camSensX = 1f, camSensY = 1f;
    private boolean camSmooth = false, camInvX = false, camInvY = false;
    private int aspectMode = 0;  // display mode: 0 = 16:9 fit, 1 = 21:9 box, 2 = whole screen
    private final Runnable camTick = new Runnable() {
        @Override
        public void run() {
            updateCamera();
            if (camPointer != NONE || camOutX != 0f || camOutY != 0f) postOnAnimation(this);
        }
    };
    private float unit;

    private int safeL, safeT, safeR, safeB;
    private boolean shown = true, editing = false, fullscreenArea = true;
    private Btn selected;
    private float dragDx, dragDy;
    private Listener listener;

    TouchControlsView(Context c, int opacityPercent, int scalePercent, String layout) {
        super(c);
        opacity = Math.max(0.15f, Math.min(1f, opacityPercent / 100f));
        scale = Math.max(0.6f, Math.min(1.4f, scalePercent / 100f));
        text.setTypeface(Typeface.create("serif", Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(3f * c.getResources().getDisplayMetrics().density);
        for (int i = 0; i < MAX_POINTERS; i++) owner[i] = NONE;
        setFocusable(false);
        parseLayout(layout);
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** Camera settings: sensitivities are multipliers (1 = default). */
    void setCamera(float sens, float sensX, float sensY, boolean smooth, boolean invX, boolean invY) {
        camSensX = sens * sensX;
        camSensY = sens * sensY;
        camSmooth = smooth;
        camInvX = invX;
        camInvY = invY;
    }

    /** Shape of the game picture for the editor outline (the presenter's display mode). */
    void setAspectMode(int m) {
        aspectMode = m;
        resolve();
        invalidate();
    }

    // ---- state ------------------------------------------------------------------------------------

    void setShown(boolean s) {
        if (shown == s) return;
        shown = s;
        if (!s) releaseAll();
        invalidate();
    }

    boolean isShown2() {
        return shown;
    }

    void setEditing(boolean e) {
        editing = e;
        selected = null;
        releaseAll();
        invalidate();
    }

    void setSafeInsets(int l, int t, int r, int b) {
        safeL = l;
        safeT = t;
        safeR = r;
        safeB = b;
        resolve();
        invalidate();
    }

    /** fullscreen: the game fills the whole window; otherwise it sits inside the safe area (system bars visible). */
    void setFullscreenArea(boolean fs) {
        fullscreenArea = fs;
        resolve();
        invalidate();
    }

    /** Lets go of every control and publishes a neutral state (pause, hiding, editing). */
    void releaseAll() {
        for (int i = 0; i < MAX_POINTERS; i++) owner[i] = NONE;
        stickPointer = camPointer = NONE;
        stickDx = stickDy = 0;
        camVx = camVy = camOutX = camOutY = 0;
        publish();
        invalidate();
    }

    // ---- layout -------------------------------------------------------------------------------------

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        unit = Math.min(w, h) / 10f;
        final float u = unit;
        def("A", w - 3.3f * u + 1.45f * u, 7.2f * u, 0.95f * u);
        def("B", w - 3.3f * u, 7.2f * u + 1.45f * u, 0.95f * u);
        def("X", w - 3.3f * u, 7.2f * u - 1.45f * u, 0.95f * u);
        def("Y", w - 3.3f * u - 1.45f * u, 7.2f * u, 0.95f * u);
        def("ZL", 1.3f * u, 1.1f * u, 0.85f * u);
        def("L", 3.4f * u, 1.1f * u, 0.8f * u);
        def("ZR", w - 1.3f * u, 1.1f * u, 0.85f * u);
        def("R", w - 3.4f * u, 1.1f * u, 0.8f * u);
        def("MINUS", w / 2f - 1.1f * u, 0.8f * u, 0.5f * u);
        def("PLUS", w / 2f + 1.1f * u, 0.8f * u, 0.5f * u);
        def("UP", 2.7f * u, 2.85f * u, 0.6f * u);
        def("DOWN", 2.7f * u, 4.95f * u, 0.6f * u);
        def("LEFT", 1.65f * u, 3.9f * u, 0.6f * u);
        def("RIGHT", 3.75f * u, 3.9f * u, 0.6f * u);
        def("L3", 6.2f * u, 9.0f * u, 0.6f * u);
        def("R3", w - 6.4f * u, 9.0f * u, 0.6f * u);
        def("STICK", 3.3f * u, 7.6f * u, 1.9f * u);
        resolve();
    }

    private void def(String id, float cx, float cy, float r) {
        Btn b = byId(id);
        if (b == null) return;
        b.defX = cx;
        b.defY = cy;
        b.baseR = r;
    }

    private Btn byId(String id) {
        if (id.equals("STICK")) return stickItem;
        for (Btn b : buttons) if (b.id.equals(id)) return b;
        return null;
    }

    private void resolve() {
        final int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        for (Btn b : buttons) resolveOne(b, w, h);
        resolveOne(stickItem, w, h);
        stickCx = stickItem.cx;
        stickCy = stickItem.cy;
        stickR = stickItem.r;
        // The 16:9 game picture, fitted and centred like the native presenter does.
        final float cl = fullscreenArea ? 0 : safeL, ct = fullscreenArea ? 0 : safeT;
        final float cw = w - (fullscreenArea ? 0 : safeL + safeR), ch = h - (fullscreenArea ? 0 : safeT + safeB);
        final float ar = aspectMode == 1 ? 21f / 9f : 16f / 9f;
        float gw = cw, gh = cw / ar;
        if (aspectMode == 2) {
            gw = cw;
            gh = ch;
        } else if (gh > ch) {
            gh = ch;
            gw = ch * ar;
        }
        gameRect.set(cl + (cw - gw) / 2f, ct + (ch - gh) / 2f, cl + (cw + gw) / 2f, ct + (ch + gh) / 2f);
    }

    private void resolveOne(Btn b, int w, int h) {
        b.r = b.baseR * scale * b.bs;
        float x = b.custom ? b.nx * w : b.defX;
        float y = b.custom ? b.ny * h : b.defY;
        // keep clear of display cut-outs and the screen edges
        x = clamp(x, safeL + b.r, w - safeR - b.r);
        y = clamp(y, safeT + b.r, h - safeB - b.r);
        b.cx = x;
        b.cy = y;
    }

    private static float clamp(float v, float lo, float hi) {
        if (hi < lo) return (lo + hi) / 2f;
        return Math.max(lo, Math.min(hi, v));
    }

    // ---- stored layout: "ID:nx,ny,scale,alpha;..."  (nx, ny = 0..1 of the view, scale/alpha in percent) -----

    private void parseLayout(String s) {
        if (s == null || s.trim().isEmpty()) return;
        for (String part : s.split(";")) {
            try {
                int colon = part.indexOf(':');
                if (colon <= 0) continue;
                Btn b = byId(part.substring(0, colon).trim());
                String[] v = part.substring(colon + 1).split(",");
                if (b == null || v.length < 4) continue;
                float nx = Float.parseFloat(v[0]), ny = Float.parseFloat(v[1]);
                if (!(nx >= 0 && nx <= 1 && ny >= 0 && ny <= 1)) continue;
                b.nx = nx;
                b.ny = ny;
                b.custom = true;
                b.bs = clamp(Float.parseFloat(v[2]) / 100f, MIN_SCALE, MAX_SCALE);
                b.ba = clamp(Float.parseFloat(v[3]) / 100f, MIN_ALPHA, 1f);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    /** Layout as stored in settings.txt. Empty when nothing was customised. */
    String layoutString() {
        final int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        StringBuilder sb = new StringBuilder();
        java.util.ArrayList<Btn> all = new java.util.ArrayList<>(java.util.Arrays.asList(buttons));
        all.add(stickItem);
        for (Btn b : all) {
            boolean changed = b.custom || Math.abs(b.bs - 1f) > 0.001f || Math.abs(b.ba - 1f) > 0.001f;
            if (!changed) continue;
            float nx = b.custom ? b.nx : b.cx / w, ny = b.custom ? b.ny : b.cy / h;
            if (sb.length() > 0) sb.append(';');
            sb.append(b.id).append(':').append(String.format(java.util.Locale.US, "%.4f,%.4f,%d,%d", nx, ny,
                    Math.round(b.bs * 100f), Math.round(b.ba * 100f)));
        }
        return sb.toString();
    }

    /** Back to the built-in layout (the editor keeps it in memory until it is saved). */
    void resetLayout() {
        java.util.ArrayList<Btn> all = new java.util.ArrayList<>(java.util.Arrays.asList(buttons));
        all.add(stickItem);
        for (Btn b : all) {
            b.custom = false;
            b.bs = 1f;
            b.ba = 1f;
        }
        resolve();
        invalidate();
    }

    /** Editor: changes the selected control (or all of them when none is selected). */
    void adjustSelected(float dScale, float dAlpha) {
        java.util.ArrayList<Btn> all = new java.util.ArrayList<>(java.util.Arrays.asList(buttons));
        all.add(stickItem);
        for (Btn b : all) {
            if (selected != null && b != selected) continue;
            b.bs = clamp(b.bs + dScale, MIN_SCALE, MAX_SCALE);
            b.ba = clamp(b.ba + dAlpha, MIN_ALPHA, 1f);
        }
        resolve();
        invalidate();
    }

    String selectedName() {
        return selected == null ? "ALL" : selected == stickItem ? "STICK" : selected.label.isEmpty() ? selected.id : selected.label;
    }

    // ---- touch --------------------------------------------------------------------------------------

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
        if (editing) return editTouch(e);
        if (!shown) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && listener != null) listener.onTouchWhileHidden();
            return true;
        }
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

    private boolean editTouch(MotionEvent e) {
        final float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                Btn best = null;
                float bestD = Float.MAX_VALUE;
                java.util.ArrayList<Btn> all = new java.util.ArrayList<>(java.util.Arrays.asList(buttons));
                all.add(stickItem);
                for (Btn b : all) {
                    float d = (float) Math.hypot(x - b.cx, y - b.cy);
                    float reach = b == stickItem ? b.r : b.r * 1.25f;
                    if (d <= reach && d < bestD) {
                        best = b;
                        bestD = d;
                    }
                }
                selected = best;
                if (best != null) {
                    dragDx = best.cx - x;
                    dragDy = best.cy - y;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (selected != null) {
                    final int w = getWidth(), h = getHeight();
                    float cx = clamp(x + dragDx, safeL + selected.r, w - safeR - selected.r);
                    float cy = clamp(y + dragDy, safeT + selected.r, h - safeB - selected.r);
                    selected.custom = true;
                    selected.nx = cx / w;
                    selected.ny = cy / h;
                    selected.cx = cx;
                    selected.cy = cy;
                    if (selected == stickItem) {
                        stickCx = cx;
                        stickCy = cy;
                    }
                    invalidate();
                }
                return true;
            default:
                return true;
        }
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
            camLastX = x;
            camLastY = y;
            camLastEvent = android.os.SystemClock.uptimeMillis();
            camVx = camVy = 0;
            removeCallbacks(camTick);
            postOnAnimation(camTick);
        }
    }

    private void move(int id, float x, float y) {
        if (id >= MAX_POINTERS) return;
        if (owner[id] == STICK) {
            moveStick(x, y);
        } else if (owner[id] == CAMERA) {
            // finger speed in "units per second" (unit = a tenth of the short screen side), from the movement since
            // the last event; the per-frame tick turns it into stick values
            final long now = android.os.SystemClock.uptimeMillis();
            final float dt = Math.max(4, Math.min(50, now - camLastEvent)) / 1000f;
            if (x != camLastX || y != camLastY) {
                camVx = (x - camLastX) / unit / dt;
                camVy = (y - camLastY) / unit / dt;
                camLastEvent = now;
            }
            camLastX = x;
            camLastY = y;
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
            camVx = camVy = 0;  // lifting the finger stops the camera at once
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

    /** Full stick deflection at this finger speed (units per second) with sensitivity 1: about a screen height per second. */
    private static final float FULL_SPEED = 10f;

    private static float camCurve(float v) {
        float m = Math.min(1f, Math.abs(v));
        if (m < 0.01f) return 0f;
        m = 0.16f + 0.84f * m;  // start above the game's own stick dead zone so even slow swipes move the camera
        return Math.signum(v) * m;
    }

    /** Runs once per display frame while the camera is in use: stops when the finger stops, smooths when asked. */
    private void updateCamera() {
        final boolean fresh = android.os.SystemClock.uptimeMillis() - camLastEvent < 32;  // between two touch events: hold
        float tx = fresh && camPointer != NONE ? camVx / FULL_SPEED * camSensX : 0f;
        float ty = fresh && camPointer != NONE ? camVy / FULL_SPEED * camSensY : 0f;
        tx = camCurve(tx);
        ty = camCurve(ty);
        if (camInvX) tx = -tx;
        if (camInvY) ty = -ty;
        if (camSmooth) {
            camOutX += (tx - camOutX) * 0.35f;
            camOutY += (ty - camOutY) * 0.35f;
            if (Math.abs(camOutX) < 0.02f && tx == 0f) camOutX = 0f;
            if (Math.abs(camOutY) < 0.02f && ty == 0f) camOutY = 0f;
        } else {
            camOutX = tx;
            camOutY = ty;
        }
        publish();
    }

    private static int camAxis(float v) {
        return Math.round(Math.max(-1f, Math.min(1f, v)) * 32767f);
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
        if (shown && !editing)
            for (int i = 0; i < MAX_POINTERS; i++)
                if (owner[i] >= 0 && owner[i] < buttons.length) buttons[owner[i]].down = true;
        for (Btn b : buttons) if (b.down) mask |= b.mask;
        final boolean live = shown && !editing && stickR > 0;
        GameActivity.sTouchLX = live ? axis(stickDx / stickR) : 0;
        GameActivity.sTouchLY = live ? -axis(stickDy / stickR) : 0;
        GameActivity.sTouchRX = live ? camAxis(camOutX) : 0;
        GameActivity.sTouchRY = live ? -camAxis(camOutY) : 0;
        GameActivity.sTouchButtons = mask;
    }

    // ---- drawing ------------------------------------------------------------------------------------

    private static int argb(float alpha, int rgb) {
        return ((int) (Math.max(0f, Math.min(1f, alpha)) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!shown && !editing) return;
        final int bone = 0xD9D0BC;
        if (editing) {  // the game picture's outline, so layouts are made against the real 16:9 area
            line.setColor(argb(0.5f, bone));
            line.setPathEffect(new DashPathEffect(new float[] {18f, 14f}, 0));
            c.drawRect(gameRect, line);
            line.setPathEffect(null);
        }
        // left stick: dark base, lighter thumb
        float so = editing ? Math.max(0.5f, opacity * stickItem.ba) : opacity * stickItem.ba;
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(argb(so * 0.55f, 0x000000));
        c.drawCircle(stickCx, stickCy, stickR, fill);
        fill.setColor(argb(so * (stickPointer != NONE ? 0.85f : 0.55f), bone));
        c.drawCircle(stickCx + stickDx, stickCy + stickDy, stickR * 0.45f, fill);
        if (editing && selected == stickItem) outline(c, stickItem);

        for (Btn b : buttons) {
            float o = opacity * b.ba;
            if (editing) o = Math.max(0.5f, o);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(argb(o * (b.down ? 0.75f : 0.5f), b.down ? bone : 0x000000));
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
                fill.setColor(argb(Math.min(1f, o + 0.25f), b.down ? 0x000000 : bone));
                c.drawPath(arrow, fill);
            } else if (!b.label.isEmpty()) {
                text.setColor(argb(Math.min(1f, o + 0.3f), b.down ? 0x000000 : bone));
                text.setTextSize(b.label.length() > 1 ? b.r * 0.8f : b.r * 1.0f);
                c.drawText(b.label, b.cx, b.cy + text.getTextSize() * 0.35f, text);
            }
            if (editing && selected == b) outline(c, b);
        }
    }

    private void outline(Canvas c, Btn b) {
        line.setColor(0xFFC9A55C);
        c.drawCircle(b.cx, b.cy, b.r + line.getStrokeWidth() * 1.5f, line);
    }
}
