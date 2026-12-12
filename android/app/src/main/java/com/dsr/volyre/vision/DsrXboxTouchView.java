package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import java.util.Locale;

/**
 * Volvision DSR Multi-Theme Touch Controller & Grouped Layout Editor (DS2 Style × MW3 Precision Aim Engine).
 */
final class DsrXboxTouchView extends View {
    static final long N_A = 1L, N_B = 1L << 1, N_X = 1L << 2, N_Y = 1L << 3,
            N_L3 = 1L << 4, N_R3 = 1L << 5, N_L = 1L << 6, N_R = 1L << 7,
            N_ZL = 1L << 8, N_ZR = 1L << 9, N_PLUS = 1L << 10, N_MINUS = 1L << 11,
            N_LEFT = 1L << 12, N_UP = 1L << 13, N_RIGHT = 1L << 14, N_DOWN = 1L << 15;
    private static final long PAUSE_TAG = -12L;

    static final int STYLE_ANDROID = 0, STYLE_XBOX = 1, STYLE_PS = 2, STYLE_SWITCH = 3;
    static final int CURVE_LINEAR = 0, CURVE_PRECISION = 1, CURVE_DYNAMIC = 2;

    private static final int IC_NONE = 0, IC_ATTACK = 1, IC_HEAVY = 2, IC_SHIELD = 3, IC_PARRY = 4,
            IC_DODGE = 5, IC_INTERACT = 6, IC_FLASK = 7, IC_TWOHAND = 8, IC_LOCKON = 9, IC_JUMP = 10,
            IC_MENU = 11, IC_GESTURE = 12, IC_PAUSE = 13, IC_UP = 14, IC_DOWN = 15, IC_LEFT = 16, IC_RIGHT = 17;

    private static final int PS_NONE = 0, PS_CROSS = 1, PS_CIRCLE = 2, PS_SQUARE = 3, PS_TRIANGLE = 4;

    private static final int COL_XBOX_A = 0xFF38D15A;
    private static final int COL_XBOX_B = 0xFFF04E4E;
    private static final int COL_XBOX_X = 0xFF3B9EFF;
    private static final int COL_XBOX_Y = 0xFFF7C948;
    private static final int COL_PS_X   = 0xFF4DA3FF;
    private static final int COL_PS_O   = 0xFFFF5C6C;
    private static final int COL_PS_SQ  = 0xFFF075B8;
    private static final int COL_PS_TRI = 0xFF3AD9A3;
    private static final int COL_SW_A   = 0xFFFF5C6C;
    private static final int COL_SW_B   = 0xFFF7C948;
    private static final int COL_SW_X   = 0xFF4DA3FF;
    private static final int COL_SW_Y   = 0xFF38D15A;
    private static final int COL_BUMPER = 0xFF8AA8D6;
    private static final int COL_TRIG   = 0xFFE5B869;
    private static final int COL_STICK_CLICK = 0xFF9E8CFF;

    private static final int NONE = -1, STICK = 1000, CAMERA = 1001;
    private static final int GRP_SINGLE = 0, GRP_DPAD = 1, GRP_FACE = 2;
    private static final int MAX_PTR = 12;
    private static final float MIN_SCALE = 0.5f, MAX_SCALE = 2.0f, MIN_ALPHA = 0.2f;

    interface Host {
        void onPausePressed();
        void onEditorSelectionChanged(String label, float scale, float alpha);
        default void onTouchWhileHidden() { }
    }

    static final class Btn {
        final String id;
        final long mask;
        final String xboxText, psText, swText, purpose;
        final int icon, psSymbol, xboxColor, psColor, swColor;
        final boolean pill, primary, isDpad, isFace;
        float baseR, defX, defY;
        boolean custom;
        float nx, ny, bs = 1f, ba = 1f, cx, cy, r;
        boolean down;

        Btn(String id, long mask, String xboxText, String psText, String swText, String purpose,
            int icon, int psSymbol, int xboxColor, int psColor, int swColor,
            boolean pill, boolean primary, boolean isDpad, boolean isFace) {
            this.id = id; this.mask = mask; this.xboxText = xboxText; this.psText = psText; this.swText = swText;
            this.purpose = purpose; this.icon = icon; this.psSymbol = psSymbol;
            this.xboxColor = xboxColor; this.psColor = psColor; this.swColor = swColor;
            this.pill = pill; this.primary = primary; this.isDpad = isDpad; this.isFace = isFace;
        }
    }

    private final Btn[] btns = {
            new Btn("RB", N_R, "RB", "R1", "R", "Light Attack", IC_ATTACK, PS_NONE, COL_BUMPER, COL_BUMPER, COL_BUMPER, false, true, false, false),
            new Btn("RT", N_ZR, "RT", "R2", "ZR", "Heavy Attack", IC_HEAVY, PS_NONE, COL_TRIG, COL_TRIG, COL_TRIG, false, false, false, false),
            new Btn("B", N_A, "B", "O", "A", "Dodge / Sprint", IC_DODGE, PS_CIRCLE, COL_XBOX_B, COL_PS_O, COL_SW_A, false, true, false, true),
            new Btn("A", N_B, "A", "X", "B", "Interact", IC_INTERACT, PS_CROSS, COL_XBOX_A, COL_PS_X, COL_SW_B, false, false, false, true),
            new Btn("X", N_Y, "X", "SQ", "Y", "Use Item", IC_FLASK, PS_SQUARE, COL_XBOX_X, COL_PS_SQ, COL_SW_Y, false, false, false, true),
            new Btn("Y", N_X, "Y", "TRI", "X", "Two-Hand", IC_TWOHAND, PS_TRIANGLE, COL_XBOX_Y, COL_PS_TRI, COL_SW_X, false, false, false, true),
            new Btn("LB", N_L, "LB", "L1", "L", "Guard", IC_SHIELD, PS_NONE, COL_BUMPER, COL_BUMPER, COL_BUMPER, false, false, false, false),
            new Btn("LT", N_ZL, "LT", "L2", "ZL", "Parry", IC_PARRY, PS_NONE, COL_TRIG, COL_TRIG, COL_TRIG, false, false, false, false),
            new Btn("RS", N_R3, "RS", "R3", "R3", "Lock-On", IC_LOCKON, PS_NONE, COL_STICK_CLICK, COL_STICK_CLICK, COL_STICK_CLICK, false, false, false, false),
            new Btn("LS", N_L3, "LS", "L3", "L3", "Jump", IC_JUMP, PS_NONE, COL_STICK_CLICK, COL_STICK_CLICK, COL_STICK_CLICK, false, false, false, false),
            new Btn("UP", N_UP, "UP", "UP", "UP", "Spell", IC_UP, PS_NONE, 0, 0, 0, false, false, true, false),
            new Btn("DOWN", N_DOWN, "DN", "DN", "DN", "Item", IC_DOWN, PS_NONE, 0, 0, 0, false, false, true, false),
            new Btn("LEFT", N_LEFT, "LT", "LT", "LT", "Left Hand", IC_LEFT, PS_NONE, 0, 0, 0, false, false, true, false),
            new Btn("RIGHT", N_RIGHT, "RT", "RT", "RT", "Right Hand", IC_RIGHT, PS_NONE, 0, 0, 0, false, false, true, false),
            new Btn("VIEW", N_MINUS, "VIEW", "SHARE", "\u2212", "Gestures", IC_GESTURE, PS_NONE, 0, 0, 0, true, false, false, false),
            new Btn("PAUSE", PAUSE_TAG, "PAUSE", "PAUSE", "PAUSE", "Pause", IC_PAUSE, PS_NONE, 0, 0, 0, true, false, false, false),
            new Btn("MENU", N_PLUS, "MENU", "OPTIONS", "+", "Game Menu", IC_MENU, PS_NONE, 0, 0, 0, true, false, false, false),
    };
    private final Btn stickItem = new Btn("STICK", 0L, "L", "L", "L", "Move", IC_NONE, PS_NONE, 0, 0, 0, false, false, false, false);

    private boolean dpadCustom = false, faceCustom = false;
    private float dpadNx = 0.25f, dpadNy = 0.78f, dpadScale = 1f, dpadAlpha = 1f;
    private float faceNx = 0.84f, faceNy = 0.68f, faceScale = 1f, faceAlpha = 1f;
    private float dpadCx, dpadCy, dpadRadius, faceCx, faceCy, faceRadius;

    private Config cfg;
    private final Host host;
    private final boolean liveOutput;
    private final float dp;

    private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTxtP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint purposeBgP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint purposeTxtP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF pillRect = new RectF();
    private final RectF subRect = new RectF();

    private boolean touchVisible = true, haptics = false, hiddenByPad = false;
    private boolean floatingStick = true, showPurposeLabels = true, showBadges = true, coloredButtons = true;
    private int ctrlStyle = STYLE_ANDROID;
    private float globalOpacity = 0.74f, globalScale = 1f;

    private float camSensX = 1.4f, camSensY = 1.26f, camDeadzone = 0.22f;
    private int camCurve = CURVE_PRECISION;
    private boolean camFilter = true, camSmooth = true, camInvertX = false, camInvertY = false;
    private float camSmoothAlpha = 0.45f;

    private int gyroMode = 0;
    private float gyroSensX = 1.0f, gyroSensY = 0.85f;
    private boolean gyroInvX = false, gyroInvY = false;
    private volatile float gyroYawRate = 0f, gyroPitchRate = 0f;

    private int safeL, safeT, safeR, safeB;

    private final int[] ptrId = new int[MAX_PTR];
    private final int[] ptrRole = new int[MAX_PTR];
    private final float[] ptrLastX = new float[MAX_PTR];
    private final float[] ptrLastY = new float[MAX_PTR];

    private int stickPtr = -1;
    private float stickBaseX, stickBaseY, stickDx = 0f, stickDy = 0f;

    private int camPtr = -1;
    private float pendingCamDxDp = 0f, pendingCamDyDp = 0f;
    private long lastCamFrameNs = 0L, lastTouchDeltaNs = 0L;
    private boolean camFiltInit = false;
    private float filtVx = 0f, filtVy = 0f, derivVx = 0f, derivVy = 0f;
    private float camOutRx = 0f, camOutRy = 0f;
    private boolean camTickRunning = false;

    private final Runnable camFrameTick = new Runnable() {
        @Override public void run() {
            stepCameraFrame();
            boolean activeGyro = isGyroActiveNow() && (Math.abs(gyroYawRate) > 0.004f || Math.abs(gyroPitchRate) > 0.004f);
            boolean keep = camPtr >= 0 || Math.abs(camOutRx) > 0.008f || Math.abs(camOutRy) > 0.008f
                    || Math.abs(pendingCamDxDp) > 0.01f || Math.abs(pendingCamDyDp) > 0.01f || activeGyro;
            if (keep && liveOutput && !editMode) {
                postOnAnimation(this);
            } else {
                camTickRunning = false;
                camOutRx = 0f; camOutRy = 0f;
                resetCamFilter();
                publishInput();
            }
        }
    };

    private long kbButtons = 0L;
    private float kbLx = 0f, kbLy = 0f, kbRx = 0f, kbRy = 0f;

    private boolean editMode = false;
    private int editGroup = GRP_SINGLE;
    private Btn selected = null;
    private int editPtr = -1;
    private float editOffX, editOffY;

    DsrXboxTouchView(Context c, Config cfg, Host host, boolean liveOutput) {
        super(c);
        this.cfg = cfg;
        this.host = host;
        this.liveOutput = liveOutput;
        this.dp = Math.max(1f, c.getResources().getDisplayMetrics().density);
        for (int i = 0; i < MAX_PTR; i++) { ptrId[i] = -1; ptrRole[i] = NONE; }

        strokeP.setStyle(Paint.Style.STROKE);
        iconP.setStyle(Paint.Style.STROKE);
        iconP.setStrokeCap(Paint.Cap.ROUND);
        iconP.setStrokeJoin(Paint.Join.ROUND);

        textP.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        textP.setTextAlign(Paint.Align.CENTER);

        badgeTxtP.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        badgeTxtP.setTextAlign(Paint.Align.CENTER);

        purposeTxtP.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        purposeTxtP.setTextAlign(Paint.Align.CENTER);

        selP.setStyle(Paint.Style.STROKE);
        selP.setColor(DsGlassKit.GOLD_BRIGHT);
        selP.setStrokeWidth(2.2f * dp);
        selP.setPathEffect(new DashPathEffect(new float[] {6 * dp, 4 * dp}, 0));

        setFocusable(false);
        reloadConfig(cfg);
    }

    private String layoutPrefKey() {
        return ctrlStyle == STYLE_ANDROID ? "touch_layout_android" : "touch_layout_pad";
    }

    private boolean isFaceClusterGrouped() {
        return ctrlStyle != STYLE_ANDROID;
    }

    void setSafeInsets(int l, int t, int r, int b) {
        safeL = l; safeT = t; safeR = r; safeB = b;
        layoutButtons();
        invalidate();
    }

    void setShown(boolean show) {
        boolean hide = !show;
        if (hiddenByPad == hide) return;
        hiddenByPad = hide;
        if (hide) clearTouches();
        invalidate();
    }

    boolean isShown2() {
        return !hiddenByPad && touchVisible;
    }

    void onGyroRate(float yawRadPerSec, float pitchRadPerSec) {
        gyroYawRate = yawRadPerSec;
        gyroPitchRate = pitchRadPerSec;
        if (liveOutput && !editMode && isGyroActiveNow()
                && (Math.abs(yawRadPerSec) > 0.004f || Math.abs(pitchRadPerSec) > 0.004f)) {
            startCamTick();
        }
    }

    private boolean isGyroActiveNow() {
        if (gyroMode == 0) return false;
        if (gyroMode == 1) return true;
        for (Btn b : btns) {
            if (b.down && (b.mask == N_L || b.mask == N_ZL)) return true;
        }
        return (kbButtons & (N_L | N_ZL)) != 0L;
    }

    void reloadConfig(Config freshCfg) {
        if (freshCfg != null) this.cfg = freshCfg;
        touchVisible = cfg.getBool("touch_controls", true);
        haptics = cfg.getBool("touch_haptics", false);
        floatingStick = cfg.getBool("floating_stick", true);
        ctrlStyle = Config.clamp(cfg.getInt("ctrl_style", STYLE_ANDROID), 4);
        showPurposeLabels = cfg.getBool("ctrl_action_labels", true);
        showBadges = cfg.getBool("ctrl_btn_badges", true);
        coloredButtons = cfg.getBool("ctrl_colored", true);
        globalOpacity = Math.max(0.20f, Math.min(1f, cfg.getInt("touch_opacity", 74) / 100f));
        globalScale = Math.max(0.60f, Math.min(1.50f, cfg.getInt("touch_scale", 100) / 100f));

        float base = Math.max(0.50f, Math.min(4.0f, cfg.getInt("cam_sens", 140) / 100f));
        camSensX = base * (cfg.getInt("cam_sens_x", 100) / 100f);
        camSensY = base * (cfg.getInt("cam_sens_y", 90) / 100f);
        camDeadzone = Math.max(0.08f, Math.min(0.35f, cfg.getInt("cam_deadzone", 22) / 100f));
        camCurve = Config.clamp(cfg.getInt("cam_curve", CURVE_PRECISION), 3);
        camFilter = cfg.getBool("cam_filter", true);
        camSmooth = cfg.getBool("cam_smooth", true);
        int smStr = Math.max(10, Math.min(85, cfg.getInt("cam_smooth_strength", 45)));
        camSmoothAlpha = clamp(1.0f - (smStr / 100f) * 0.72f, 0.18f, 0.85f);
        camInvertX = cfg.getBool("cam_invert_x", false);
        camInvertY = cfg.getBool("cam_invert_y", false);

        gyroMode = Config.clamp(cfg.getInt("gyro_mode", 0), 3);
        gyroSensX = Math.max(0.25f, Math.min(3.5f, cfg.getInt("gyro_sens_x", 100) / 100f));
        gyroSensY = Math.max(0.25f, Math.min(3.5f, cfg.getInt("gyro_sens_y", 85) / 100f));
        gyroInvX = cfg.getBool("gyro_invert_x", false);
        gyroInvY = cfg.getBool("gyro_invert_y", false);

        loadLayoutString(cfg.getStr(layoutPrefKey(), ""));
        layoutButtons();
        invalidate();
    }

    void setEditMode(boolean on) {
        editMode = on;
        clearTouches();
        if (on) {
            if (isFaceClusterGrouped()) {
                editGroup = GRP_FACE;
                selected = null;
            } else {
                editGroup = GRP_SINGLE;
                selected = btns[0];
            }
            notifyEditor();
        } else {
            selected = null;
            editGroup = GRP_SINGLE;
            saveLayoutString();
        }
        invalidate();
    }

    boolean isEditMode() { return editMode; }

    void setSelectedScale(float sc) {
        float clamped = Math.max(MIN_SCALE, Math.min(MAX_SCALE, sc));
        if (editGroup == GRP_DPAD) dpadScale = clamped;
        else if (editGroup == GRP_FACE && isFaceClusterGrouped()) faceScale = clamped;
        else if (selected != null) selected.bs = clamped;
        else return;
        layoutButtons();
        notifyEditor();
        invalidate();
    }

    void setSelectedAlpha(float a) {
        float clamped = Math.max(MIN_ALPHA, Math.min(1f, a));
        if (editGroup == GRP_DPAD) dpadAlpha = clamped;
        else if (editGroup == GRP_FACE && isFaceClusterGrouped()) faceAlpha = clamped;
        else if (selected != null) selected.ba = clamped;
        else return;
        notifyEditor();
        invalidate();
    }

    void resetLayout() {
        for (Btn b : btns) { b.custom = false; b.bs = 1f; b.ba = 1f; }
        stickItem.custom = false; stickItem.bs = 1f; stickItem.ba = 1f;
        dpadCustom = false; dpadScale = 1f; dpadAlpha = 1f;
        faceCustom = false; faceScale = 1f; faceAlpha = 1f;
        cfg.setStr(layoutPrefKey(), "");
        layoutButtons();
        notifyEditor();
        invalidate();
    }

    void clearTouches() {
        removeCallbacks(camFrameTick);
        camTickRunning = false;
        for (int i = 0; i < MAX_PTR; i++) { ptrId[i] = -1; ptrRole[i] = NONE; }
        for (Btn b : btns) b.down = false;
        stickPtr = -1; stickDx = 0f; stickDy = 0f;
        stickBaseX = stickItem.cx; stickBaseY = stickItem.cy;
        camPtr = -1;
        pendingCamDxDp = 0f; pendingCamDyDp = 0f;
        camOutRx = 0f; camOutRy = 0f;
        resetCamFilter();
        publishInput();
        invalidate();
    }

    private void resetCamFilter() {
        lastCamFrameNs = 0L;
        camFiltInit = false;
        filtVx = 0f; filtVy = 0f; derivVx = 0f; derivVy = 0f;
    }

    boolean handleKeyEvent(KeyEvent e) {
        if (!liveOutput || editMode) return false;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (!down && e.getAction() != KeyEvent.ACTION_UP) return false;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_W: kbLy = down ? 1f : (kbLy > 0 ? 0f : kbLy); break;
            case KeyEvent.KEYCODE_S: kbLy = down ? -1f : (kbLy < 0 ? 0f : kbLy); break;
            case KeyEvent.KEYCODE_A: kbLx = down ? -1f : (kbLx < 0 ? 0f : kbLx); break;
            case KeyEvent.KEYCODE_D: kbLx = down ? 1f : (kbLx > 0 ? 0f : kbLx); break;
            case KeyEvent.KEYCODE_I: case KeyEvent.KEYCODE_DPAD_UP: kbRy = down ? 1f : (kbRy > 0 ? 0f : kbRy); break;
            case KeyEvent.KEYCODE_K: case KeyEvent.KEYCODE_DPAD_DOWN: kbRy = down ? -1f : (kbRy < 0 ? 0f : kbRy); break;
            case KeyEvent.KEYCODE_J: case KeyEvent.KEYCODE_DPAD_LEFT: kbRx = down ? -1f : (kbRx < 0 ? 0f : kbRx); break;
            case KeyEvent.KEYCODE_L: case KeyEvent.KEYCODE_DPAD_RIGHT: kbRx = down ? 1f : (kbRx > 0 ? 0f : kbRx); break;
            case KeyEvent.KEYCODE_E: setKbBit(N_B, down); break;
            case KeyEvent.KEYCODE_SPACE: setKbBit(N_A, down); break;
            case KeyEvent.KEYCODE_Q: setKbBit(N_Y, down); break;
            case KeyEvent.KEYCODE_F: setKbBit(N_X, down); break;
            case KeyEvent.KEYCODE_SHIFT_LEFT: setKbBit(N_L, down); break;
            case KeyEvent.KEYCODE_ENTER: setKbBit(N_R, down); break;
            case KeyEvent.KEYCODE_U: setKbBit(N_ZL, down); break;
            case KeyEvent.KEYCODE_O: setKbBit(N_ZR, down); break;
            case KeyEvent.KEYCODE_TAB: setKbBit(N_MINUS, down); break;
            case KeyEvent.KEYCODE_M: setKbBit(N_PLUS, down); break;
            case KeyEvent.KEYCODE_R: setKbBit(N_R3, down); break;
            default: return false;
        }
        publishInput();
        return true;
    }

    private void setKbBit(long bit, boolean down) {
        if (down) kbButtons |= bit; else kbButtons &= ~bit;
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutButtons();
    }

    private void layoutButtons() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w, h);
        float left = safeL + s * 0.045f;
        float right = w - safeR - s * 0.045f;
        float top = safeT + s * 0.038f;
        float bot = h - safeB - s * 0.055f;
        float stickR = s * 0.145f;
        float topR = s * 0.044f;

        stickItem.baseR = stickR;
        stickItem.defX = left + stickR * 1.25f;
        stickItem.defY = bot - stickR * 1.12f;

        float midX = w * 0.5f;
        setDef("VIEW", midX - topR * 2.95f, top + topR * 0.95f, topR);
        setDef("PAUSE", midX, top + topR * 0.95f, topR);
        setDef("MENU", midX + topR * 2.95f, top + topR * 0.95f, topR);

        float dpadBtnBase = s * 0.048f;
        float defDpadCx = left + stickR * 3.30f;
        float defDpadCy = bot - dpadBtnBase * 2.25f;
        dpadCx = dpadCustom ? dpadNx * w : defDpadCx;
        dpadCy = dpadCustom ? dpadNy * h : defDpadCy;
        float dR = dpadBtnBase * globalScale * dpadScale;
        float dSp = dR * 1.82f;
        dpadRadius = dSp + dR * 1.15f;
        placeClusterBtn("UP", dpadCx, dpadCy - dSp, dR, dpadAlpha);
        placeClusterBtn("DOWN", dpadCx, dpadCy + dSp, dR, dpadAlpha);
        placeClusterBtn("LEFT", dpadCx - dSp, dpadCy, dR, dpadAlpha);
        placeClusterBtn("RIGHT", dpadCx + dSp, dpadCy, dR, dpadAlpha);

        if (isFaceClusterGrouped()) {
            float faceBase = s * 0.062f;
            float shBase = s * 0.058f;
            float smBase = s * 0.048f;

            float defFaceCx = right - faceBase * 2.65f;
            float defFaceCy = bot - faceBase * 2.55f;
            faceCx = faceCustom ? faceNx * w : defFaceCx;
            faceCy = faceCustom ? faceNy * h : defFaceCy;
            float fR = faceBase * globalScale * faceScale;
            float fSp = fR * 2.08f;
            faceRadius = fSp + fR * 1.18f;
            placeClusterBtn("A", faceCx, faceCy + fSp, fR, faceAlpha);
            placeClusterBtn("B", faceCx + fSp, faceCy, fR, faceAlpha);
            placeClusterBtn("X", faceCx - fSp, faceCy, fR, faceAlpha);
            placeClusterBtn("Y", faceCx, faceCy - fSp, fR, faceAlpha);

            setDef("LB", left + shBase * 1.20f, top + shBase * 2.45f, shBase);
            setDef("LT", left + shBase * 1.20f, top + shBase * 4.35f, shBase);
            setDef("RB", right - shBase * 1.20f, top + shBase * 1.55f, shBase);
            setDef("RT", right - shBase * 1.20f, top + shBase * 3.45f, shBase);

            setDef("LS", left + shBase * 3.20f, top + shBase * 2.45f, smBase);
            setDef("RS", right - shBase * 3.20f, top + shBase * 1.55f, smBase);
        } else {
            float atkR = s * 0.084f;
            float actR = s * 0.064f;
            float auxR = s * 0.054f;

            setDef("LB", left + auxR * 1.25f, bot - stickR * 2.85f, actR);
            setDef("LT", left + auxR * 3.10f, bot - stickR * 2.75f, auxR);
            setDef("LS", left + auxR * 1.25f, bot - stickR * 4.15f, auxR * 0.92f);

            float atkX = right - atkR * 1.25f;
            float atkY = bot - atkR * 1.32f;
            setDef("RB", atkX, atkY, atkR);
            setDef("B", atkX - atkR * 2.02f, atkY + atkR * 0.10f, actR);
            setDef("RT", atkX - atkR * 1.48f, atkY - atkR * 1.52f, actR);
            setDef("A", atkX + atkR * 0.05f, atkY - atkR * 2.08f, actR);
            setDef("X", atkX - atkR * 2.95f, atkY - atkR * 1.15f, auxR);
            setDef("Y", atkX - atkR * 1.65f, atkY - atkR * 2.95f, auxR);
            setDef("RS", atkX - atkR * 0.05f, atkY - atkR * 3.68f, auxR);
        }

        resolvePos(stickItem, w, h);
        if (stickPtr < 0) { stickBaseX = stickItem.cx; stickBaseY = stickItem.cy; }
        for (Btn b : btns) {
            if (b.isDpad) continue;
            if (b.isFace && isFaceClusterGrouped()) continue;
            resolvePos(b, w, h);
        }
    }

    private void placeClusterBtn(String id, float cx, float cy, float r, float alpha) {
        Btn b = findBtn(id);
        if (b == null) return;
        b.cx = cx; b.cy = cy; b.r = r; b.ba = alpha;
    }

    private void setDef(String id, float x, float y, float r) {
        for (Btn b : btns) if (b.id.equals(id)) { b.defX = x; b.defY = y; b.baseR = r; return; }
    }

    private void resolvePos(Btn b, int w, int h) {
        b.r = b.baseR * globalScale * b.bs;
        b.cx = b.custom ? b.nx * w : b.defX;
        b.cy = b.custom ? b.ny * h : b.defY;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!editMode && (hiddenByPad || !touchVisible)) {
            Btn pause = findBtn("PAUSE");
            if (pause != null) drawButton(canvas, pause, 0.38f);
            return;
        }
        drawStick(canvas);
        for (Btn b : btns) drawButton(canvas, b, globalOpacity * b.ba);

        if (editMode) {
            if (editGroup == GRP_DPAD) {
                canvas.drawCircle(dpadCx, dpadCy, dpadRadius, selP);
            } else if (editGroup == GRP_FACE && isFaceClusterGrouped()) {
                canvas.drawCircle(faceCx, faceCy, faceRadius, selP);
            }
        }
    }

    private void drawStick(Canvas c) {
        float alpha = globalOpacity * stickItem.ba;
        float bx = (stickPtr >= 0 && !editMode) ? stickBaseX : stickItem.cx;
        float by = (stickPtr >= 0 && !editMode) ? stickBaseY : stickItem.cy;
        boolean active = stickPtr >= 0;

        fillP.setColor((Math.round(alpha * (active ? 105 : 72)) << 24) | 0x0D1220);
        c.drawCircle(bx, by, stickItem.r, fillP);

        fillP.setColor((Math.round(alpha * (active ? 44 : 24)) << 24) | 0xFFFFFF);
        c.drawCircle(bx, by, stickItem.r * 0.84f, fillP);

        float travel = stickItem.r * 0.56f;
        float kx = bx + stickDx * travel;
        float ky = by - stickDy * travel;
        int knobRgb = active ? 0xF3D99B : 0xDCE3F2;
        fillP.setColor((Math.round(alpha * (active ? 225 : 152)) << 24) | knobRgb);
        c.drawCircle(kx, ky, stickItem.r * 0.37f, fillP);

        if (editMode && editGroup == GRP_SINGLE && selected == stickItem) {
            c.drawCircle(bx, by, stickItem.r + 4 * dp, selP);
        }
    }

    private void drawButton(Canvas c, Btn b, float alpha) {
        alpha = Math.max(0.18f, Math.min(1f, alpha));
        boolean isPause = b.mask == PAUSE_TAG;
        int accent = ctrlStyle == STYLE_PS ? b.psColor : (ctrlStyle == STYLE_SWITCH ? b.swColor : b.xboxColor);
        boolean useColor = coloredButtons && accent != 0 && (ctrlStyle != STYLE_ANDROID || b.isFace);

        int bgRgb, fgRgb;
        if (b.down) {
            bgRgb = useColor ? (accent & 0x00FFFFFF) : 0xF3D99B;
            fgRgb = 0x080C16;
        } else {
            bgRgb = b.primary ? 0x151D30 : 0x0D1220;
            fgRgb = isPause ? 0xF3D99B : (useColor && ctrlStyle != STYLE_ANDROID ? (accent & 0x00FFFFFF) : 0xF3F6FB);
        }
        int bgA = Math.round(alpha * (b.down ? 235 : (b.primary ? 148 : 118)));
        int fgA = Math.round(alpha * 246);

        fillP.setColor((bgA << 24) | bgRgb);
        if (b.pill) {
            float hw = b.r * 1.28f, hh = b.r * 0.62f;
            pillRect.set(b.cx - hw, b.cy - hh, b.cx + hw, b.cy + hh);
            c.drawRoundRect(pillRect, hh, hh, fillP);
            if (!b.down) {
                fillP.setColor((Math.round(alpha * 24) << 24) | 0xFFFFFF);
                c.drawRoundRect(pillRect, hh, hh, fillP);
            }
            if (editMode && editGroup == GRP_SINGLE && selected == b) {
                pillRect.inset(-3.5f * dp, -3.5f * dp);
                c.drawRoundRect(pillRect, hh + 3.5f * dp, hh + 3.5f * dp, selP);
            }
        } else {
            c.drawCircle(b.cx, b.cy, b.r, fillP);
            if (!b.down) {
                int tintRgb = (useColor && ctrlStyle != STYLE_ANDROID) ? (accent & 0x00FFFFFF) : 0xFFFFFF;
                int tintA = (useColor && ctrlStyle != STYLE_ANDROID) ? Math.round(alpha * 46) : Math.round(alpha * (b.primary ? 30 : 20));
                fillP.setColor((tintA << 24) | tintRgb);
                c.drawCircle(b.cx, b.cy, b.r * 0.90f, fillP);
                if (useColor && ctrlStyle != STYLE_ANDROID) {
                    strokeP.setColor((Math.round(alpha * 185) << 24) | (accent & 0x00FFFFFF));
                    strokeP.setStrokeWidth(Math.max(1.5f * dp, b.r * 0.075f));
                    c.drawCircle(b.cx, b.cy, b.r * 0.93f, strokeP);
                }
            }
            if (editMode && editGroup == GRP_SINGLE && selected == b) {
                c.drawCircle(b.cx, b.cy, b.r + 3.5f * dp, selP);
            }
        }

        int fg = (fgA << 24) | fgRgb;
        if (b.isDpad) {
            drawNativeIcon(c, b.cx, b.cy, b.r * 0.70f, b.icon, fg);
        } else if (ctrlStyle == STYLE_ANDROID) {
            drawNativeIcon(c, b.cx, b.cy, b.r * (b.pill ? 0.56f : 0.72f), b.icon, fg);
            if (showBadges && !b.pill && !b.swText.isEmpty()) {
                drawCornerBadge(c, b, b.swText, coloredButtons ? b.swColor : 0xFFD9D0BC, alpha);
            }
        } else if (ctrlStyle == STYLE_XBOX) {
            if (b.pill) drawPillLabel(c, b.cx, b.cy, b.r, b.xboxText, fg);
            else drawCenterGlyph(c, b.cx, b.cy, b.r, b.xboxText, fg);
        } else if (ctrlStyle == STYLE_SWITCH) {
            if (b.pill) drawPillLabel(c, b.cx, b.cy, b.r, b.swText, fg);
            else drawCenterGlyph(c, b.cx, b.cy, b.r, b.swText, fg);
        } else {
            if (b.psSymbol != PS_NONE) drawPsSymbol(c, b.cx, b.cy, b.r * 0.44f, b.psSymbol, fg);
            else if (b.pill) drawPillLabel(c, b.cx, b.cy, b.r, b.psText, fg);
            else drawCenterGlyph(c, b.cx, b.cy, b.r, b.psText, fg);
        }

        if (showPurposeLabels && !b.purpose.isEmpty() && (!b.isDpad || editMode || b.r >= 18f * dp)) {
            drawPurposeCaption(c, b, alpha);
        }
    }

    private void drawCenterGlyph(Canvas c, float cx, float cy, float r, String txt, int color) {
        textP.setColor(color);
        textP.setTextSize(r * (txt.length() > 1 ? 0.58f : 0.78f));
        Paint.FontMetrics fm = textP.getFontMetrics();
        c.drawText(txt, cx, cy - (fm.ascent + fm.descent) * 0.5f, textP);
    }

    private void drawPillLabel(Canvas c, float cx, float cy, float r, String txt, int color) {
        textP.setColor(color);
        float sz = r * (txt.length() >= 6 ? 0.34f : (txt.length() >= 5 ? 0.38f : 0.44f));
        textP.setTextSize(sz);
        Paint.FontMetrics fm = textP.getFontMetrics();
        c.drawText(txt, cx, cy - (fm.ascent + fm.descent) * 0.5f, textP);
    }

    private void drawCornerBadge(Canvas c, Btn b, String txt, int badgeColor, float alpha) {
        float br = Math.max(7.5f * dp, b.r * 0.32f);
        float bx = b.cx + b.r * 0.70f;
        float by = b.cy - b.r * 0.68f;
        int rgb = badgeColor != 0 ? (badgeColor & 0x00FFFFFF) : 0xDFC07A;
        badgeBgP.setColor((Math.round(alpha * 238) << 24) | rgb);
        float hw = txt.length() > 1 ? br * 1.25f : br;
        subRect.set(bx - hw, by - br, bx + hw, by + br);
        c.drawRoundRect(subRect, br, br, badgeBgP);
        badgeTxtP.setColor((Math.round(alpha * 255) << 24) | 0x080C16);
        badgeTxtP.setTextSize(br * (txt.length() > 1 ? 1.05f : 1.25f));
        Paint.FontMetrics fm = badgeTxtP.getFontMetrics();
        c.drawText(txt, bx, by - (fm.ascent + fm.descent) * 0.5f, badgeTxtP);
    }

    private void drawPurposeCaption(Canvas c, Btn b, float alpha) {
        float textSp = Math.max(8.5f * dp, Math.min(11f * dp, b.r * 0.34f));
        purposeTxtP.setTextSize(textSp);
        float tw = purposeTxtP.measureText(b.purpose);
        Paint.FontMetrics fm = purposeTxtP.getFontMetrics();
        float th = fm.descent - fm.ascent;
        float padX = 5.5f * dp, padY = 2.0f * dp;
        float pillW = tw + padX * 2f;
        float pillH = th + padY * 2f;

        float bottomEdge = b.pill ? (b.cy + b.r * 0.62f) : (b.cy + b.r);
        float cy = bottomEdge + pillH * 0.5f + 2.5f * dp;
        float cx = clamp(b.cx, pillW * 0.5f + 3 * dp, Math.max(pillW * 0.5f + 3 * dp, getWidth() - pillW * 0.5f - 3 * dp));
        if (cy + pillH * 0.5f > getHeight() - 2 * dp) {
            cy = (b.pill ? (b.cy - b.r * 0.62f) : (b.cy - b.r)) - pillH * 0.5f - 2.5f * dp;
        }

        purposeBgP.setColor((Math.round(alpha * 168) << 24) | 0x060912);
        subRect.set(cx - pillW * 0.5f, cy - pillH * 0.5f, cx + pillW * 0.5f, cy + pillH * 0.5f);
        c.drawRoundRect(subRect, pillH * 0.5f, pillH * 0.5f, purposeBgP);

        purposeTxtP.setColor((Math.round(alpha * 245) << 24) | 0xF3F6FB);
        c.drawText(b.purpose, cx, cy - (fm.ascent + fm.descent) * 0.5f, purposeTxtP);
    }

    /** Crisp geometric PlayStation DualSense Cross / Circle / Square / Triangle vector symbols. */
    private void drawPsSymbol(Canvas c, float cx, float cy, float rad, int sym, int color) {
        iconP.setColor(color);
        iconP.setStyle(Paint.Style.STROKE);
        iconP.setStrokeWidth(Math.max(2.0f * dp, rad * 0.22f));
        path.reset();
        switch (sym) {
            case PS_CROSS:
                float d = rad * 0.78f;
                c.drawLine(cx - d, cy - d, cx + d, cy + d, iconP);
                c.drawLine(cx + d, cy - d, cx - d, cy + d, iconP);
                break;
            case PS_CIRCLE:
                c.drawCircle(cx, cy, rad * 0.84f, iconP);
                break;
            case PS_SQUARE:
                float q = rad * 0.76f;
                c.drawRect(cx - q, cy - q, cx + q, cy + q, iconP);
                break;
            case PS_TRIANGLE:
                path.moveTo(cx, cy - rad * 0.88f);
                path.lineTo(cx + rad * 0.86f, cy + rad * 0.72f);
                path.lineTo(cx - rad * 0.86f, cy + rad * 0.72f);
                path.close();
                c.drawPath(path, iconP);
                break;
            default:
                break;
        }
    }

    /** Upgraded high-clarity 24-unit native Dark Souls action vector iconography. */
    private void drawNativeIcon(Canvas c, float cx, float cy, float size, int icon, int color) {
        c.save();
        c.translate(cx - size, cy - size);
        c.scale((size * 2f) / 24f, (size * 2f) / 24f);
        iconP.setColor(color);
        iconP.setStyle(Paint.Style.STROKE);
        iconP.setStrokeWidth(1.85f);
        path.reset();

        switch (icon) {
            case IC_ATTACK: // Broadsword with double-edged blade, crossguard & pommel
                path.moveTo(19, 5); path.lineTo(15.2f, 5.8f); path.lineTo(8.5f, 12.5f);
                path.lineTo(11.5f, 15.5f); path.lineTo(18.2f, 8.8f); path.close();
                path.moveTo(7.2f, 11.2f); path.lineTo(12.8f, 16.8f); // crossguard
                path.moveTo(9.2f, 14.8f); path.lineTo(5.8f, 18.2f);  // grip
                c.drawPath(path, iconP);
                iconP.setStyle(Paint.Style.FILL);
                c.drawCircle(5.2f, 18.8f, 1.3f, iconP);              // pommel
                break;
            case IC_HEAVY: // Heavy Greatsword Cleave + sweeping slash motion arc
                path.moveTo(18.5f, 4.5f); path.lineTo(13.5f, 6.0f); path.lineTo(7.5f, 12.0f);
                path.lineTo(11.0f, 15.5f); path.lineTo(17.0f, 9.5f); path.close();
                path.moveTo(6.2f, 10.8f); path.lineTo(12.2f, 16.8f);
                path.moveTo(8.2f, 14.8f); path.lineTo(5.2f, 17.8f);
                c.drawPath(path, iconP);
                // Sweeping heavy slash arc
                path.reset();
                path.moveTo(12.5f, 19.2f); path.quadTo(19.5f, 18.2f, 20.2f, 11.2f);
                path.moveTo(15.5f, 17.0f); path.quadTo(18.2f, 15.5f, 18.5f, 12.2f);
                c.drawPath(path, iconP);
                break;
            case IC_SHIELD: // Knight Kite Shield with vertical ridge & crest
                path.moveTo(12, 4.0f); path.lineTo(18.5f, 6.8f); path.lineTo(18.5f, 12.0f);
                path.quadTo(18.5f, 17.2f, 12, 20.0f); path.quadTo(5.5f, 17.2f, 5.5f, 12.0f);
                path.lineTo(5.5f, 6.8f); path.close();
                path.moveTo(12, 4.5f); path.lineTo(12, 19.5f);
                path.moveTo(6.2f, 10.8f); path.lineTo(17.8f, 10.8f);
                c.drawPath(path, iconP);
                break;
            case IC_PARRY: // Buckler deflection arc + crisp parry spark burst
                path.moveTo(5.5f, 17.5f); path.quadTo(9.0f, 7.0f, 15.5f, 6.0f);
                path.moveTo(8.2f, 18.2f); path.quadTo(10.8f, 10.2f, 15.5f, 9.2f);
                // Spark burst
                path.moveTo(16.5f, 10.5f); path.lineTo(19.8f, 7.2f);
                path.moveTo(17.2f, 13.0f); path.lineTo(20.5f, 13.0f);
                path.moveTo(16.5f, 15.5f); path.lineTo(19.5f, 18.5f);
                c.drawPath(path, iconP);
                break;
            case IC_DODGE: // Dynamic Dodge-Roll circular arc + speed trails
                path.moveTo(16.5f, 8.2f);
                path.quadTo(11.5f, 4.5f, 7.5f, 8.8f);
                path.quadTo(5.0f, 12.5f, 8.2f, 16.5f);
                path.quadTo(11.8f, 19.5f, 16.8f, 16.2f);
                // Arrowhead on roll arc
                path.moveTo(14.0f, 15.5f); path.lineTo(17.5f, 16.0f); path.lineTo(16.2f, 19.2f);
                // Speed lines
                path.moveTo(4.0f, 10.5f); path.lineTo(6.2f, 10.5f);
                path.moveTo(3.5f, 13.5f); path.lineTo(5.8f, 13.5f);
                c.drawPath(path, iconP);
                break;
            case IC_INTERACT: // Crisp Interact Hand / Prompt Ring
                path.moveTo(12, 4.8f); path.lineTo(19.2f, 12); path.lineTo(12, 19.2f); path.lineTo(4.8f, 12); path.close();
                c.drawPath(path, iconP);
                iconP.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 12, 2.5f, iconP);
                break;
            case IC_FLASK: // Iconic Estus Flask with cork, neck, and golden fill wave
                path.moveTo(9.5f, 4.8f); path.lineTo(14.5f, 4.8f);   // cork top
                path.moveTo(10.5f, 4.8f); path.lineTo(10.5f, 8.5f);
                path.lineTo(6.6f, 13.8f); path.quadTo(6.2f, 18.8f, 12, 18.8f);
                path.quadTo(17.8f, 18.8f, 17.4f, 13.8f); path.lineTo(13.5f, 8.5f);
                path.lineTo(13.5f, 4.8f);
                // Liquid wave line inside Estus bottle
                path.moveTo(7.4f, 14.2f); path.quadTo(10.0f, 13.0f, 12.0f, 14.2f);
                path.quadTo(14.0f, 15.4f, 16.6f, 14.2f);
                c.drawPath(path, iconP);
                break;
            case IC_TWOHAND: // Two-Handed Vertical Sword + Twin Grip Exchange Arcs
                path.moveTo(12, 4.2f); path.lineTo(12, 19.8f);       // upright sword
                path.moveTo(10.2f, 6.8f); path.lineTo(12, 4.2f); path.lineTo(13.8f, 6.8f);
                path.moveTo(8.5f, 14.8f); path.lineTo(15.5f, 14.8f); // crossguard
                // Two-hand stance brackets
                path.moveTo(5.8f, 9.0f); path.quadTo(4.2f, 12.0f, 5.8f, 15.0f);
                path.moveTo(18.2f, 9.0f); path.quadTo(19.8f, 12.0f, 18.2f, 15.0f);
                c.drawPath(path, iconP);
                break;
            case IC_LOCKON: // Souls Target Reticle + glowing center dot
                c.drawCircle(12, 12, 6.0f, iconP);
                c.drawLine(12, 3.5f, 12, 7.2f, iconP); c.drawLine(12, 16.8f, 12, 20.5f, iconP);
                c.drawLine(3.5f, 12, 7.2f, 12, iconP); c.drawLine(16.8f, 12, 20.5f, 12, iconP);
                iconP.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 12, 2.0f, iconP);
                break;
            case IC_JUMP: // Upward leap arc + ground line
                path.moveTo(6.5f, 16.5f); path.quadTo(12, 5.0f, 17.5f, 13.5f);
                path.moveTo(14.5f, 13.2f); path.lineTo(17.8f, 13.8f); path.lineTo(17.2f, 10.5f);
                path.moveTo(5.5f, 19.0f); path.lineTo(18.5f, 19.0f);
                c.drawPath(path, iconP);
                break;
            case IC_PAUSE:
                iconP.setStrokeWidth(2.4f);
                c.drawLine(9.2f, 6.5f, 9.2f, 17.5f, iconP);
                c.drawLine(14.8f, 6.5f, 14.8f, 17.5f, iconP);
                break;
            case IC_MENU:
                c.drawLine(6.0f, 7.8f, 18.0f, 7.8f, iconP);
                c.drawLine(6.0f, 12.0f, 18.0f, 12.0f, iconP);
                c.drawLine(6.0f, 16.2f, 18.0f, 16.2f, iconP);
                break;
            case IC_GESTURE: // Praise / Emote sunburst star
                path.moveTo(12, 5.2f); path.lineTo(13.8f, 10.2f); path.lineTo(18.8f, 12);
                path.lineTo(13.8f, 13.8f); path.lineTo(12, 18.8f); path.lineTo(10.2f, 13.8f);
                path.lineTo(5.2f, 12); path.lineTo(10.2f, 10.2f); path.close();
                c.drawPath(path, iconP);
                break;
            case IC_UP:
                path.moveTo(7.2f, 14.6f); path.lineTo(12, 9.0f); path.lineTo(16.8f, 14.6f);
                c.drawPath(path, iconP);
                break;
            case IC_DOWN:
                path.moveTo(7.2f, 9.4f); path.lineTo(12, 15.0f); path.lineTo(16.8f, 9.4f);
                c.drawPath(path, iconP);
                break;
            case IC_LEFT:
                path.moveTo(14.6f, 7.2f); path.lineTo(9.0f, 12); path.lineTo(14.6f, 16.8f);
                c.drawPath(path, iconP);
                break;
            case IC_RIGHT:
                path.moveTo(9.4f, 7.2f); path.lineTo(15.0f, 12); path.lineTo(9.4f, 16.8f);
                c.drawPath(path, iconP);
                break;
            default:
                break;
        }
        c.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (editMode) return handleEditTouch(e);
        if (hiddenByPad || !touchVisible) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                Btn pause = findBtn("PAUSE");
                if (pause != null && hit(pause, e.getX(), e.getY())) {
                    if (host != null) host.onPausePressed();
                    return true;
                }
                if (hiddenByPad && touchVisible && host != null) {
                    host.onTouchWhileHidden();
                }
            }
            return false;
        }

        int act = e.getActionMasked();
        int idx = e.getActionIndex();
        int pid = e.getPointerId(idx);

        if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
            float x = e.getX(idx), y = e.getY(idx);
            int bi = hitButtonIndex(x, y);

            int slot = freeSlot();
            if (slot < 0) return true;
            ptrId[slot] = pid;
            ptrLastX[slot] = x;
            ptrLastY[slot] = y;

            if (bi >= 0) {
                if (btns[bi].mask == PAUSE_TAG) {
                    ptrId[slot] = -1;
                    if (host != null) host.onPausePressed();
                    return true;
                }
                ptrRole[slot] = bi;
                btns[bi].down = true;
                pulseHaptic();
            } else if (stickPtr < 0 && isInStickZone(x, y)) {
                ptrRole[slot] = STICK;
                stickPtr = pid;
                if (floatingStick) {
                    stickBaseX = clamp(x, safeL + stickItem.r * 0.9f, getWidth() * 0.44f);
                    stickBaseY = clamp(y, safeT + stickItem.r * 0.9f, getHeight() - safeB - stickItem.r * 0.9f);
                } else {
                    stickBaseX = stickItem.cx;
                    stickBaseY = stickItem.cy;
                }
                updateStick(x, y);
            } else if (camPtr < 0) {
                ptrRole[slot] = CAMERA;
                camPtr = pid;
                pendingCamDxDp = 0f;
                pendingCamDyDp = 0f;
                lastTouchDeltaNs = System.nanoTime();
                resetCamFilter();
                startCamTick();
            } else {
                ptrRole[slot] = NONE;
            }
            publishInput();
            invalidate();
            return true;
        }

        if (act == MotionEvent.ACTION_MOVE) {
            boolean needRedraw = false;
            int hist = e.getHistorySize();
            for (int p = 0; p < e.getPointerCount(); p++) {
                int id = e.getPointerId(p);
                int slot = findSlot(id);
                if (slot < 0) continue;
                int role = ptrRole[slot];
                float x = e.getX(p), y = e.getY(p);
                if (role == STICK) {
                    updateStick(x, y);
                    needRedraw = true;
                } else if (role == CAMERA) {
                    float dxPx = 0f, dyPx = 0f;
                    float px = ptrLastX[slot], py = ptrLastY[slot];
                    for (int h = 0; h < hist; h++) {
                        float hx = e.getHistoricalX(p, h), hy = e.getHistoricalY(p, h);
                        dxPx += (hx - px);
                        dyPx += (py - hy);
                        px = hx; py = hy;
                    }
                    dxPx += (x - px);
                    dyPx += (py - y);
                    if (Math.abs(dxPx) > 0.05f || Math.abs(dyPx) > 0.05f) {
                        pendingCamDxDp += dxPx / dp;
                        pendingCamDyDp += dyPx / dp;
                        lastTouchDeltaNs = System.nanoTime();
                        startCamTick();
                    }
                }
                ptrLastX[slot] = x;
                ptrLastY[slot] = y;
            }
            publishInput();
            if (needRedraw) invalidate();
            return true;
        }

        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_POINTER_UP || act == MotionEvent.ACTION_CANCEL) {
            if (act == MotionEvent.ACTION_CANCEL) { clearTouches(); return true; }
            int slot = findSlot(pid);
            if (slot >= 0) {
                int role = ptrRole[slot];
                if (role >= 0 && role < btns.length) {
                    btns[role].down = false;
                } else if (role == STICK) {
                    stickPtr = -1;
                    stickDx = 0f; stickDy = 0f;
                    stickBaseX = stickItem.cx; stickBaseY = stickItem.cy;
                } else if (role == CAMERA) {
                    camPtr = -1;
                    pendingCamDxDp = 0f;
                    pendingCamDyDp = 0f;
                }
                ptrId[slot] = -1; ptrRole[slot] = NONE;
            }
            publishInput();
            invalidate();
            return true;
        }
        return true;
    }

    private boolean isInStickZone(float x, float y) {
        if (hypot(x - stickItem.cx, y - stickItem.cy) <= stickItem.r * 1.45f) return true;
        return floatingStick && x < getWidth() * 0.42f && y > getHeight() * 0.36f;
    }

    private static float oneEuroAlpha(float dt, float cutoffHz) {
        float c = Math.max(0.5f, cutoffHz);
        float rc = 1.0f / (2.0f * (float) Math.PI * c);
        return clamp(dt / (rc + dt), 0.02f, 1.0f);
    }

    private void stepCameraFrame() {
        long nowNs = System.nanoTime();
        float dtSec = (lastCamFrameNs > 0L && nowNs > lastCamFrameNs)
                ? clamp((nowNs - lastCamFrameNs) * 1e-9f, 0.004f, 0.050f)
                : (1f / 60f);
        lastCamFrameNs = nowNs;

        float dxDp = pendingCamDxDp;
        float dyDp = pendingCamDyDp;
        pendingCamDxDp = 0f;
        pendingCamDyDp = 0f;

        float rawVx = 0f, rawVy = 0f;
        if (camPtr >= 0) {
            boolean stale = (nowNs - lastTouchDeltaNs) > 45_000_000L;
            if (!stale) {
                rawVx = dxDp / dtSec;
                rawVy = dyDp / dtSec;
            }
        }

        float vx = rawVx, vy = rawVy;
        if (camFilter) {
            if (!camFiltInit) {
                camFiltInit = true;
                filtVx = rawVx; filtVy = rawVy;
                derivVx = 0f; derivVy = 0f;
            } else {
                float dA = oneEuroAlpha(dtSec, 4.0f);
                derivVx += (((rawVx - filtVx) / dtSec) - derivVx) * dA;
                derivVy += (((rawVy - filtVy) / dtSec) - derivVy) * dA;
                float cutX = 6.0f + 0.012f * Math.abs(derivVx);
                float cutY = 6.0f + 0.012f * Math.abs(derivVy);
                filtVx += (rawVx - filtVx) * oneEuroAlpha(dtSec, cutX);
                filtVy += (rawVy - filtVy) * oneEuroAlpha(dtSec, cutY);
            }
            vx = filtVx;
            vy = filtVy;
        }

        float sx = (vx / 520f) * camSensX * (camInvertX ? -1f : 1f);
        float sy = (vy / 520f) * camSensY * (camInvertY ? -1f : 1f);

        float targetRx = 0f, targetRy = 0f;
        float mag = hypot(sx, sy);
        if (mag > 0.008f) {
            float norm = Math.min(1f, mag);
            float curved;
            if (camCurve == CURVE_LINEAR) {
                curved = norm;
            } else if (camCurve == CURVE_DYNAMIC) {
                curved = norm < 0.5f ? (2f * norm * norm) : (1f - 2f * (1f - norm) * (1f - norm));
            } else {
                curved = (float) Math.pow(norm, 1.18);
            }
            float dzBlend = Math.min(1f, norm / 0.14f);
            float outMag = clamp(camDeadzone * dzBlend + curved * (1f - camDeadzone), 0f, 1f);
            targetRx = (sx / mag) * outMag;
            targetRy = (sy / mag) * outMag;
        }

        if (isGyroActiveNow()) {
            float gyX = (gyroYawRate / 2.2f) * gyroSensX * (gyroInvX ? -1f : 1f);
            float gyY = (gyroPitchRate / 2.2f) * gyroSensY * (gyroInvY ? -1f : 1f);
            targetRx = clamp(targetRx + gyX, -1f, 1f);
            targetRy = clamp(targetRy + gyY, -1f, 1f);
        }

        if (camSmooth) {
            float frameAlpha = 1f - (float) Math.pow(1f - camSmoothAlpha, dtSec * 60f);
            camOutRx += (targetRx - camOutRx) * frameAlpha;
            camOutRy += (targetRy - camOutRy) * frameAlpha;
        } else {
            camOutRx = targetRx;
            camOutRy = targetRy;
        }
        if (Math.abs(camOutRx) < 0.008f && targetRx == 0f) camOutRx = 0f;
        if (Math.abs(camOutRy) < 0.008f && targetRy == 0f) camOutRy = 0f;

        publishInput();
    }

    private void startCamTick() {
        if (!camTickRunning && liveOutput && !editMode) {
            camTickRunning = true;
            removeCallbacks(camFrameTick);
            postOnAnimation(camFrameTick);
        }
    }

    private void updateStick(float x, float y) {
        float radius = Math.max(1f, stickItem.r * 0.78f);
        float dx = (x - stickBaseX) / radius;
        float dy = (stickBaseY - y) / radius;
        float mag = hypot(dx, dy);
        if (mag > 1f) { dx /= mag; dy /= mag; }
        if (mag < 0.06f) { dx = 0f; dy = 0f; }
        stickDx = dx;
        stickDy = dy;
    }

    private boolean handleEditTouch(MotionEvent e) {
        int act = e.getActionMasked();
        float x = e.getX(), y = e.getY();
        if (act == MotionEvent.ACTION_DOWN) {
            int bi = hitButtonIndex(x, y);
            if ((bi >= 0 && btns[bi].isDpad) || hypot(x - dpadCx, y - dpadCy) <= dpadRadius * 0.92f) {
                editGroup = GRP_DPAD;
                selected = null;
                editPtr = e.getPointerId(0);
                editOffX = dpadCx - x;
                editOffY = dpadCy - y;
                notifyEditor();
                invalidate();
                return true;
            }
            if (isFaceClusterGrouped() && ((bi >= 0 && btns[bi].isFace) || hypot(x - faceCx, y - faceCy) <= faceRadius * 0.92f)) {
                editGroup = GRP_FACE;
                selected = null;
                editPtr = e.getPointerId(0);
                editOffX = faceCx - x;
                editOffY = faceCy - y;
                notifyEditor();
                invalidate();
                return true;
            }
            Btn hitB = null;
            if (hypot(x - stickItem.cx, y - stickItem.cy) <= stickItem.r * 1.15f) hitB = stickItem;
            else if (bi >= 0) hitB = btns[bi];
            if (hitB != null) {
                editGroup = GRP_SINGLE;
                selected = hitB;
                editPtr = e.getPointerId(0);
                editOffX = hitB.cx - x;
                editOffY = hitB.cy - y;
                notifyEditor();
                invalidate();
                return true;
            }
            return false;
        }
        if (act == MotionEvent.ACTION_MOVE && editPtr >= 0) {
            int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
            float nx = clamp((x + editOffX) / w, 0.05f, 0.95f);
            float ny = clamp((y + editOffY) / h, 0.06f, 0.94f);
            if (editGroup == GRP_DPAD) {
                dpadCustom = true;
                dpadNx = nx;
                dpadNy = ny;
                layoutButtons();
            } else if (editGroup == GRP_FACE && isFaceClusterGrouped()) {
                faceCustom = true;
                faceNx = nx;
                faceNy = ny;
                layoutButtons();
            } else if (selected != null) {
                selected.custom = true;
                selected.nx = nx;
                selected.ny = ny;
                resolvePos(selected, w, h);
                if (selected == stickItem) { stickBaseX = stickItem.cx; stickBaseY = stickItem.cy; }
            }
            invalidate();
            return true;
        }
        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            editPtr = -1;
            saveLayoutString();
            return true;
        }
        return true;
    }

    private void notifyEditor() {
        if (host == null) return;
        if (editGroup == GRP_DPAD) {
            host.onEditorSelectionChanged("D-Pad (All 4 Grouped)", dpadScale, dpadAlpha);
        } else if (editGroup == GRP_FACE && isFaceClusterGrouped()) {
            String title = ctrlStyle == STYLE_PS ? "Face Buttons (\u2715 \u00B7 \u25CB \u00B7 \u25A1 \u00B7 \u25B3)"
                    : (ctrlStyle == STYLE_SWITCH ? "Switch Face Diamond (A \u00B7 B \u00B7 X \u00B7 Y)"
                    : "Face Buttons (A \u00B7 B \u00B7 X \u00B7 Y)");
            host.onEditorSelectionChanged(title, faceScale, faceAlpha);
        } else if (selected != null) {
            String tag = ctrlStyle == STYLE_PS ? selected.psText
                    : (ctrlStyle == STYLE_SWITCH ? selected.swText : selected.xboxText);
            String title = selected == stickItem ? "Left Joystick"
                    : (selected.purpose + (!tag.isEmpty() ? (" [" + tag + "]") : ""));
            host.onEditorSelectionChanged(title, selected.bs, selected.ba);
        }
    }

    private void publishInput() {
        if (!liveOutput) return;
        boolean live = !hiddenByPad && touchVisible && !editMode;
        long mask = live ? kbButtons : 0L;
        if (live) {
            for (Btn b : btns) {
                if (b.down && b.mask > 0L) mask |= b.mask;
            }
        }
        float lx = live ? (Math.abs(stickDx) > 0.01f ? stickDx : kbLx) : 0f;
        float ly = live ? (Math.abs(stickDy) > 0.01f ? stickDy : kbLy) : 0f;
        float rx = live ? (Math.abs(camOutRx) > 0.008f ? camOutRx : kbRx) : 0f;
        float ry = live ? (Math.abs(camOutRy) > 0.008f ? camOutRy : kbRy) : 0f;

        GameActivity.sTouchButtons = mask;
        GameActivity.sTouchLX = Math.round(clamp(lx, -1f, 1f) * 32767f);
        GameActivity.sTouchLY = Math.round(clamp(ly, -1f, 1f) * 32767f);
        GameActivity.sTouchRX = Math.round(clamp(rx, -1f, 1f) * 32767f);
        GameActivity.sTouchRY = Math.round(clamp(ry, -1f, 1f) * 32767f);
    }

    private void pulseHaptic() {
        if (!haptics) return;
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
    }

    private int hitButtonIndex(float x, float y) {
        int best = -1;
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < btns.length; i++) {
            Btn b = btns[i];
            if (hit(b, x, y)) {
                float d = hypot(x - b.cx, y - b.cy);
                if (d < bestDist) { bestDist = d; best = i; }
            }
        }
        return best;
    }

    private boolean hit(Btn b, float x, float y) {
        if (b.pill) return Math.abs(x - b.cx) <= b.r * 1.32f && Math.abs(y - b.cy) <= b.r * 0.80f;
        return hypot(x - b.cx, y - b.cy) <= b.r * 1.15f;
    }

    private Btn findBtn(String id) {
        for (Btn b : btns) if (b.id.equals(id)) return b;
        return null;
    }

    private int freeSlot() { for (int i = 0; i < MAX_PTR; i++) if (ptrId[i] < 0) return i; return -1; }
    private int findSlot(int id) { for (int i = 0; i < MAX_PTR; i++) if (ptrId[i] == id) return i; return -1; }
    private static float hypot(float a, float b) { return (float) Math.hypot(a, b); }
    private static float clamp(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }

    private void saveLayoutString() {
        StringBuilder sb = new StringBuilder();
        appendGroup(sb, "DPAD_GRP", dpadCustom, dpadNx, dpadNy, dpadScale, dpadAlpha);
        if (isFaceClusterGrouped()) {
            appendGroup(sb, "FACE_GRP", faceCustom, faceNx, faceNy, faceScale, faceAlpha);
        }
        appendLayout(sb, stickItem);
        for (Btn b : btns) {
            if (b.isDpad) continue;
            if (b.isFace && isFaceClusterGrouped()) continue;
            appendLayout(sb, b);
        }
        cfg.setStr(layoutPrefKey(), sb.toString());
    }

    private static void appendGroup(StringBuilder sb, String id, boolean custom, float nx, float ny, float sc, float al) {
        if (!custom && Math.abs(sc - 1f) < 0.01f && Math.abs(al - 1f) < 0.01f) return;
        if (sb.length() > 0) sb.append(';');
        sb.append(id).append('=')
                .append(custom ? String.format(Locale.ROOT, "%.4f,%.4f", nx, ny) : "def,def")
                .append(String.format(Locale.ROOT, ",%.2f,%.2f", sc, al));
    }

    private static void appendLayout(StringBuilder sb, Btn b) {
        if (!b.custom && Math.abs(b.bs - 1f) < 0.01f && Math.abs(b.ba - 1f) < 0.01f) return;
        if (sb.length() > 0) sb.append(';');
        sb.append(b.id).append('=')
                .append(b.custom ? String.format(Locale.ROOT, "%.4f,%.4f", b.nx, b.ny) : "def,def")
                .append(String.format(Locale.ROOT, ",%.2f,%.2f", b.bs, b.ba));
    }

    private void loadLayoutString(String s) {
        for (Btn b : btns) { b.custom = false; b.bs = 1f; b.ba = 1f; }
        stickItem.custom = false; stickItem.bs = 1f; stickItem.ba = 1f;
        dpadCustom = false; dpadScale = 1f; dpadAlpha = 1f;
        faceCustom = false; faceScale = 1f; faceAlpha = 1f;
        if (s == null || s.isEmpty()) return;
        for (String entry : s.split(";")) {
            int eq = entry.indexOf('=');
            if (eq <= 0) continue;
            String id = entry.substring(0, eq);
            String[] parts = entry.substring(eq + 1).split(",");
            if (parts.length < 4) continue;
            try {
                boolean hasPos = !"def".equals(parts[0]) && !"def".equals(parts[1]);
                float nx = hasPos ? Float.parseFloat(parts[0]) : 0f;
                float ny = hasPos ? Float.parseFloat(parts[1]) : 0f;
                float sc = clamp(Float.parseFloat(parts[2]), MIN_SCALE, MAX_SCALE);
                float al = clamp(Float.parseFloat(parts[3]), MIN_ALPHA, 1f);
                if ("DPAD_GRP".equals(id)) {
                    dpadCustom = hasPos; dpadNx = nx; dpadNy = ny; dpadScale = sc; dpadAlpha = al;
                } else if ("FACE_GRP".equals(id)) {
                    faceCustom = hasPos; faceNx = nx; faceNy = ny; faceScale = sc; faceAlpha = al;
                } else {
                    Btn target = "STICK".equals(id) ? stickItem : findBtn(id);
                    if (target != null) {
                        target.custom = hasPos;
                        if (hasPos) { target.nx = nx; target.ny = ny; }
                        target.bs = sc;
                        target.ba = al;
                    }
                }
            } catch (NumberFormatException ignored) { }
        }
    }
}
