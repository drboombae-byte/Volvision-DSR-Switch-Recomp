package com.dsr.volyre.vision;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NativeActivity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The game screen (runs in its own process, started from LauncherActivity).
 *
 * NativeActivity hands the window's surface to the native runtime, so ordinary views added to the activity are
 * never drawn. Everything that has to be seen (touch controls, FPS counter, pause button, pause menu, layout
 * editor) therefore lives in one separate overlay window (an application panel attached to the activity), which
 * is not focusable, so physical controller input keeps flowing to the game.
 *
 * Full screen (setting "fullscreen"): immersive, drawn under the display cut-out. Without it the system bars
 * stay and the cut-out is avoided. Either way the native presenter fits the 16:9 picture without stretching.
 */
public class GameActivity extends NativeActivity {
    // Access to Download/DSRNative (game files, saves, settings): 0 = waiting for the player's answer,
    // 1 = granted, 2 = refused (the game then falls back to the app's private folder). Read by native code.
    private static volatile int sStorage = 0;
    private boolean mAsked = false, mPausedSinceAsk = false;

    // On-screen controls: written by TouchControlsView, polled by native code (android_main.cpp).
    public static volatile boolean sTouchOn = false;
    public static volatile long sTouchButtons = 0;
    public static volatile int sTouchLX = 0, sTouchLY = 0, sTouchRX = 0, sTouchRY = 0;
    // Pause: set here, read by native code (the game stops advancing and the audio stops being consumed).
    public static volatile boolean sPaused = false;
    // Written by native code about 4 times a second: game frames counted so far, and a counter that goes up
    // whenever a physical controller button / stick is used.
    public static volatile long sFrames = 0;
    // Time (System.nanoTime base is not used: native steady clock) at which sFrames was read; the FPS counter divides by it.
    public static volatile long sFramesNs = 0;
    // Frame rate lock (30..60): written by the pause menu, read by native code, which applies it at once.
    public static volatile int sFps = 30;
    public static volatile long sPadActivity = 0;
    // Display mode (0 fit 16:9, 1 21:9, 2 stretch): the native presenter follows this while the game runs.
    public static volatile int sDisplayMode = 0;
    // Offset finder (pause menu > OFFSET FINDER): commands go to native code, which answers in sScanMsg / sScanCount.
    // sScanCmd: 1 first scan, 2 next scan, 3 write report, 4 dump main data, 5 clear. Bump sScanSeq to send.
    public static volatile int sScanSeq = 0, sScanCmd = 0, sScanType = 0, sScanMode = 0;
    public static volatile double sScanValue = 0;
    public static volatile long sScanCount = 0;
    public static volatile boolean sScanBusy = false;
    public static volatile String sScanMsg = "";

    public static int storageAccess() {
        return sStorage;
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Config cfg;
    private boolean fullscreen = true;
    private FrameLayout overlay;
    private TouchControlsView touch;
    private FpsCounterView fps;
    private TextView pauseButton;
    private PauseMenuView menu;
    private LinearLayout editBar;
    private WindowManager.LayoutParams overlayParams;
    private boolean overlayAdded = false;
    private boolean controllerConnected = false, touchForced = false, editing = false;
    private long lastPadActivity = 0;
    private int safeL, safeT, safeR, safeB;
    private InputManager inputManager;
    private InputManager.InputDeviceListener deviceListener;

    private static int displayModeOf(Config c) {
        String m = c.get("display_mode");
        return m.equals("ultrawide") ? 1 : m.equals("stretch") ? 2 : 0;
    }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestStorageAccess() {
        if (hasStorageAccess()) {
            sStorage = 1;
            return;
        }
        mAsked = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (Exception e2) {
                    sStorage = 2;
                }
            }
        } else {
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        sStorage = hasStorageAccess() ? 1 : 2;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mAsked) mPausedSinceAsk = true;
        // Leaving the app (home button, another app): pause the game; the menu is waiting when the player is back.
        if (overlayAdded && sStorage != 0 && !editing) setPaused(true);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        sTouchOn = false;
        sTouchButtons = 0;
        sPaused = false;
        sFrames = 0;
        sFramesNs = 0;
        super.onCreate(savedInstanceState);
        requestStorageAccess();
        cfg = Config.open(this);
        fullscreen = !cfg.get("fullscreen").equals("0");
        sDisplayMode = displayModeOf(cfg);
        sFps = Math.max(30, Math.min(60, cfg.getInt("fps", 30)));
        Strings.setLanguage(cfg.get("ui_language"));
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyDisplayMode();
        buildOverlay();
        attachOverlay(0);
        watchControllers();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back from the "All files access" settings screen: the answer is final for this launch.
        if (mAsked && mPausedSinceAsk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            sStorage = hasStorageAccess() ? 1 : 2;
        applyDisplayMode();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyDisplayMode();
    }

    @Override
    public void onBackPressed() {
        if (editing) {
            cancelEdit();
        } else if (!sPaused) {
            setPaused(true);
        } else if (menu == null || !menu.onBack()) {
            setPaused(false);
        }
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (inputManager != null && deviceListener != null) inputManager.unregisterInputDeviceListener(deviceListener);
        if (overlayAdded) {
            try {
                getWindowManager().removeViewImmediate(overlay);
            } catch (Exception ignored) {
            }
            overlayAdded = false;
        }
        sTouchOn = false;
        sPaused = false;
        super.onDestroy();
        // The native runtime cannot be restarted inside a process: end this one (the launcher lives in another).
        if (isFinishing()) Process.killProcess(Process.myPid());
    }

    // ---- display: full screen, cut-outs, system bars -----------------------------------------------------

    @SuppressWarnings("deprecation")
    private void applyDisplayMode() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = w.getAttributes();
            int mode = !fullscreen ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
                    : Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            if (lp.layoutInDisplayCutoutMode != mode) {
                lp.layoutInDisplayCutoutMode = mode;
                w.setAttributes(lp);
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(!fullscreen);  // edge-to-edge when full screen
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                if (fullscreen) {
                    c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else {
                    c.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                }
            }
        } else {
            w.getDecorView().setSystemUiVisibility(fullscreen
                    ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    : View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    // ---- overlay window -----------------------------------------------------------------------------------

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TouchControlsView newTouchView() {
        TouchControlsView v = new TouchControlsView(this, cfg.getInt("touch_opacity", 60), cfg.getInt("touch_scale", 100),
                cfg.get("touch_layout"));
        v.setSafeInsets(safeL, safeT, safeR, safeB);
        v.setFullscreenArea(fullscreen);
        v.setAspectMode(displayModeOf(cfg));
        v.setCamera(cfg.getInt("cam_sens", 100) / 100f, cfg.getInt("cam_sens_x", 100) / 100f,
                cfg.getInt("cam_sens_y", 100) / 100f, cfg.getBool("cam_smooth"), cfg.getBool("cam_invert_x"),
                cfg.getBool("cam_invert_y"));
        v.setListener(() -> {
            if (cfg.getBool("touch_controls") && cfg.getBool("touch_auto") && controllerConnected) {
                touchForced = true;
                updateTouchVisibility();
            }
        });
        return v;
    }

    private void buildOverlay() {
        overlay = new FrameLayout(this) {
            @Override
            protected void onSizeChanged(int w, int h, int ow, int oh) {
                super.onSizeChanged(w, h, ow, oh);
                placePauseButton(w, h);
            }
        };
        overlay.setOnApplyWindowInsetsListener((v, ins) -> {
            computeSafe(ins);
            return ins;
        });

        touch = newTouchView();
        overlay.addView(touch, new FrameLayout.LayoutParams(-1, -1));

        fps = new FpsCounterView(this);
        fps.apply(cfg);
        overlay.addView(fps, new FrameLayout.LayoutParams(-1, -1));

        pauseButton = new TextView(this);
        pauseButton.setText("II");
        pauseButton.setGravity(Gravity.CENTER);
        pauseButton.setTextColor(0xFFD9D0BC);
        pauseButton.setTypeface(Typeface.create("serif", Typeface.BOLD));
        pauseButton.setTextSize(14);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x66000000);
        pauseButton.setBackground(bg);
        pauseButton.setAlpha(0.6f);
        pauseButton.setOnClickListener(v -> setPaused(true));
        overlay.addView(pauseButton, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.START));

        menu = new PauseMenuView(this, new PauseMenuView.Host() {
            @Override public void onResume() { setPaused(false); }
            @Override public void onEditControls() { startEdit(); }
            @Override public void onTouchChanged() { reloadTouch(); }
            @Override public void onResetTouchLayout() { resetSavedLayout(); }
            @Override public void onFpsChanged() {
                cfg = Config.open(GameActivity.this);
                fps.apply(cfg);
                sFps = Math.max(30, Math.min(60, cfg.getInt("fps", 30)));  // frame rate lock: live
            }
            @Override public void onDisplayChanged() {
                cfg = Config.open(GameActivity.this);
                sDisplayMode = displayModeOf(cfg);
                touch.setAspectMode(sDisplayMode);
            }
            @Override public void onScan(int cmd, int type, int mode, double value) {
                if (sScanBusy) return;
                sScanCmd = cmd;
                sScanType = type;
                sScanMode = mode;
                sScanValue = value;
                sScanMsg = "WORKING...";
                sScanBusy = true;
                sScanSeq++;
            }
            @Override public void onQuit() { confirmQuit(); }
        });
        menu.setVisibility(View.GONE);
        overlay.addView(menu, new FrameLayout.LayoutParams(-1, -1));

        editBar = buildEditBar();
        editBar.setVisibility(View.GONE);
        overlay.addView(editBar, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    }

    private void attachOverlay(int tries) {
        View decor = getWindow().getDecorView();
        if (decor.getWindowToken() == null) {  // the activity window is not attached yet
            if (tries < 100) ui.postDelayed(() -> attachOverlay(tries + 1), 50);
            return;
        }
        if (overlayAdded) return;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.token = decor.getWindowToken();
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setTitle("DSR overlay");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        overlayParams = lp;
        try {
            getWindowManager().addView(overlay, lp);
            overlayAdded = true;
        } catch (Exception e) {  // no overlay: the game still runs, with a controller
            return;
        }
        updateTouchVisibility();
        ui.post(watchPad);
    }

    @SuppressWarnings("deprecation")
    private void computeSafe(WindowInsets ins) {
        int l = 0, t = 0, r = 0, b = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            DisplayCutout dc = ins.getDisplayCutout();
            if (dc != null) {
                l = dc.getSafeInsetLeft();
                t = dc.getSafeInsetTop();
                r = dc.getSafeInsetRight();
                b = dc.getSafeInsetBottom();
            }
        }
        if (!fullscreen) {  // system bars take room too
            l = Math.max(l, ins.getSystemWindowInsetLeft());
            t = Math.max(t, ins.getSystemWindowInsetTop());
            r = Math.max(r, ins.getSystemWindowInsetRight());
            b = Math.max(b, ins.getSystemWindowInsetBottom());
        }
        safeL = l;
        safeT = t;
        safeR = r;
        safeB = b;
        if (touch != null) touch.setSafeInsets(l, t, r, b);
        if (fps != null) fps.setSafeInsets(l, t, r, b);
        placePauseButton(overlay.getWidth(), overlay.getHeight());
    }

    private void placePauseButton(int w, int h) {
        if (pauseButton == null || w == 0 || h == 0) return;
        int size = Math.max(dp(30), Math.round(Math.min(w, h) / 10f * 0.8f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START);
        lp.leftMargin = w / 2 - size / 2;
        lp.topMargin = Math.max(safeT, Math.round(Math.min(w, h) / 10f * 0.4f));
        pauseButton.setLayoutParams(lp);
    }

    // ---- touch controls: automatic show / hide ----------------------------------------------------------

    private void updateTouchVisibility() {
        boolean enabled = cfg.getBool("touch_controls");
        boolean auto = cfg.getBool("touch_auto");
        boolean want = enabled && (editing || !auto || !controllerConnected || touchForced);
        touch.setShown(want);
        sTouchOn = want && !sPaused;
        pauseButton.setAlpha(want ? 0.6f : 0.35f);
    }

    private static boolean isPad(InputDevice d) {
        if (d == null || d.isVirtual()) return false;
        int s = d.getSources();
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    private boolean scanControllers() {
        for (int id : InputDevice.getDeviceIds()) if (isPad(InputDevice.getDevice(id))) return true;
        return false;
    }

    /** Connect / disconnect while the game runs: the controls hide or come back at once, no restart needed. */
    private void watchControllers() {
        controllerConnected = scanControllers();
        inputManager = (InputManager) getSystemService(INPUT_SERVICE);
        if (inputManager == null) return;
        deviceListener = new InputManager.InputDeviceListener() {
            @Override public void onInputDeviceAdded(int id) { refreshControllers(); }
            @Override public void onInputDeviceRemoved(int id) { refreshControllers(); }
            @Override public void onInputDeviceChanged(int id) { refreshControllers(); }
        };
        inputManager.registerInputDeviceListener(deviceListener, ui);
    }

    private void refreshControllers() {
        boolean now = scanControllers();
        if (now == controllerConnected) return;
        controllerConnected = now;
        touchForced = false;  // connecting or disconnecting starts from the plain rule
        if (overlayAdded) updateTouchVisibility();
    }

    /** Physical buttons or sticks (counted by native code) hide a temporarily shown touch overlay again. */
    private final Runnable watchPad = new Runnable() {
        @Override
        public void run() {
            long n = sPadActivity;
            if (n != lastPadActivity) {
                lastPadActivity = n;
                if (touchForced && !editing && !sPaused) {
                    touchForced = false;
                    updateTouchVisibility();
                }
            }
            ui.postDelayed(this, 100);
        }
    };

    // ---- pause / resume ---------------------------------------------------------------------------------

    private void setPaused(boolean p) {
        if (!overlayAdded || sPaused == p) return;
        sPaused = p;
        touch.releaseAll();
        sTouchOn = !p && touch.isShown2();
        if (p) {
            pauseButton.setVisibility(View.GONE);
            menu.open();
            menu.setVisibility(View.VISIBLE);
        } else {
            menu.setVisibility(View.GONE);
            pauseButton.setVisibility(View.VISIBLE);
            cfg = Config.open(this);
            fps.apply(cfg);
            fps.resetBaseline();
            updateTouchVisibility();
            applyDisplayMode();
        }
    }

    private void reloadTouch() {
        cfg = Config.open(this);
        int idx = overlay.indexOfChild(touch);
        overlay.removeView(touch);
        touch = newTouchView();
        overlay.addView(touch, idx, new FrameLayout.LayoutParams(-1, -1));
        updateTouchVisibility();
    }

    private void resetSavedLayout() {
        Config c = Config.open(this);
        c.set("touch_layout", "");
        c.save();
        reloadTouch();
    }

    private void confirmQuit() {
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setMessage("Return to the launcher? Unsaved progress is lost.")
                .setPositiveButton("QUIT", (d, i) -> finish())
                .setNegativeButton("STAY", null)
                .show();
    }

    // ---- touch layout editor (works while the game is paused) --------------------------------------------

    private TextView barButton(String s, Runnable action) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(14);
        t.setTextColor(0xFFD9D0BC);
        t.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        t.setLetterSpacing(0.08f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setOnClickListener(v -> action.run());
        return t;
    }

    private LinearLayout buildEditBar() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setBackgroundColor(0xB0000000);
        col.setPadding(dp(8), dp(6), dp(8), dp(6));
        col.setClickable(true);
        TextView hint = new TextView(this);
        hint.setText("DRAG TO MOVE  \u00B7  TAP TO SELECT");
        hint.setTextSize(11);
        hint.setTextColor(0xFF8C8574);
        hint.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        hint.setGravity(Gravity.CENTER);
        col.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.addView(barButton("SIZE \u2212", () -> touch.adjustSelected(-0.1f, 0f)));
        r1.addView(barButton("SIZE +", () -> touch.adjustSelected(0.1f, 0f)));
        r1.addView(barButton("FADE \u2212", () -> touch.adjustSelected(0f, -0.1f)));
        r1.addView(barButton("FADE +", () -> touch.adjustSelected(0f, 0.1f)));
        col.addView(r1);
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER);
        r2.addView(barButton("RESET", () -> touch.resetLayout()));
        r2.addView(barButton("SAVE", this::saveEdit));
        r2.addView(barButton("CANCEL", this::cancelEdit));
        col.addView(r2);
        return col;
    }

    private void startEdit() {
        editing = true;
        menu.setVisibility(View.GONE);
        pauseButton.setVisibility(View.GONE);
        touch.setShown(true);
        touch.setEditing(true);
        editBar.setVisibility(View.VISIBLE);
        sTouchOn = false;
    }

    private void endEdit() {
        editing = false;
        editBar.setVisibility(View.GONE);
        touch.setEditing(false);
        menu.open();
        menu.setVisibility(View.VISIBLE);  // back in the pause menu; the game stays paused
    }

    private void saveEdit() {
        Config c = Config.open(this);
        c.set("touch_layout", touch.layoutString());
        c.save();
        cfg = c;
        endEdit();
    }

    private void cancelEdit() {
        endEdit();
        reloadTouch();  // drops unsaved changes
    }
}
