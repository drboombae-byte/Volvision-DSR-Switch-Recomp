package com.dsr.volyre.vision;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NativeActivity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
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
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Volvision DSR Game Screen (:game process):
 *  - Hosts NativeActivity's Vulkan surface while keeping DS2-style multi-theme touch controls,
 *    MW3 compact frosted-glass pause menu, live REC badge, FPS counter, and grouped HUD editor
 *    in a separate non-focusable overlay panel (so screenshots & screen recordings stay 100% HUD-free).
 *  - Connects Patch 1's lock-free native 48 kHz audio tap JNI for pure internal game audio recording.
 */
public class GameActivity extends NativeActivity {
    private static volatile int sStorage = 0;
    private boolean mAsked = false, mPausedSinceAsk = false;

    // On-screen controls polled by native code (android_main.cpp)
    public static volatile boolean sTouchOn = false;
    public static volatile long sTouchButtons = 0;
    public static volatile int sTouchLX = 0, sTouchLY = 0, sTouchRX = 0, sTouchRY = 0;
    public static volatile boolean sPaused = false;
    public static volatile long sFrames = 0;
    public static volatile long sFramesNs = 0;
    public static volatile int sFps = 30;
    public static volatile long sPadActivity = 0;
    public static volatile int sDisplayMode = 0;
    // Offset finder fields
    public static volatile int sScanSeq = 0, sScanCmd = 0, sScanType = 0, sScanMode = 0;
    public static volatile double sScanValue = 0;
    public static volatile long sScanCount = 0;
    public static volatile boolean sScanBusy = false;
    public static volatile String sScanMsg = "";

    // Patch 1 Native Internal Audio Tap JNI (src/platform/android/android_main.cpp)
    private static native boolean nativeStartAudioTap(int gainPct);
    private static native void nativeStopAudioTap();
    private static native int nativeDrainAudioTap(short[] dst, int maxShorts);

    static boolean startAudioTap(int gainPct) {
        try { return nativeStartAudioTap(gainPct); } catch (Throwable ignored) { return false; }
    }

    static void stopAudioTap() {
        try { nativeStopAudioTap(); } catch (Throwable ignored) { }
    }

    static int drainAudioTap(short[] dst, int maxShorts) {
        try { return nativeDrainAudioTap(dst, maxShorts); } catch (Throwable ignored) { return 0; }
    }

    public static int storageAccess() {
        return sStorage;
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Config cfg;
    private DsGlassKit k;
    private boolean fullscreen = true;
    private FrameLayout overlay;
    private DsrXboxTouchView touch;
    private DsrGyroController gyro;
    private FpsCounterView fps;
    private TextView recBadge;
    private PauseMenuView menu;
    private LinearLayout editBar;
    private TextView editSelLabel;
    private SeekBar editSizeBar, editAlphaBar;
    private TextView editSizeVal, editAlphaVal;
    private boolean editSyncing = false;
    private boolean overlayAdded = false;
    private boolean controllerConnected = false, touchForced = false, editing = false;
    private long lastPadActivity = 0;
    private int safeL, safeT, safeR, safeB;
    private InputManager inputManager;
    private InputManager.InputDeviceListener deviceListener;

    private final Runnable recTicker = new Runnable() {
        @Override public void run() {
            updateRecBadge();
            if (Ds2ScreenRecorder.isRecording()) ui.postDelayed(this, 500);
        }
    };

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
    protected void onCreate(Bundle savedInstanceState) {
        sTouchOn = false;
        sTouchButtons = 0;
        sPaused = false;
        sFrames = 0;
        sFramesNs = 0;
        super.onCreate(savedInstanceState);
        requestStorageAccess();
        cfg = Config.open(this);
        k = new DsGlassKit(this);
        fullscreen = !cfg.get("fullscreen").equals("0");
        sDisplayMode = displayModeOf(cfg);
        sFps = Math.max(30, Math.min(60, cfg.getInt("fps", 30)));
        Strings.setLanguage(cfg.get("ui_language"));
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyDisplayMode();

        gyro = new DsrGyroController(this, (yaw, pitch) -> {
            if (touch != null && !sPaused && !editing) touch.onGyroRate(yaw, pitch);
        });

        buildOverlay();
        attachOverlay(0);
        watchControllers();
        syncGyroState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mAsked && mPausedSinceAsk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            sStorage = hasStorageAccess() ? 1 : 2;
        applyDisplayMode();
        syncGyroState();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mAsked) mPausedSinceAsk = true;
        if (gyro != null) gyro.stop();
        if (overlayAdded && sStorage != 0 && !editing) setPaused(true);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyDisplayMode();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (touch != null && !sPaused && !editing && touch.handleKeyEvent(event)) return true;
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (touch != null && !sPaused && !editing && touch.handleKeyEvent(event)) return true;
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (editing) {
            finishEdit();
        } else if (!sPaused) {
            setPaused(true);
        } else if (menu == null || !menu.onBack()) {
            setPaused(false);
        }
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (gyro != null) gyro.stop();
        if (Ds2ScreenRecorder.isRecording()) {
            try { Ds2ScreenRecorder.stop(this); } catch (Throwable ignored) { }
        }
        if (inputManager != null && deviceListener != null) inputManager.unregisterInputDeviceListener(deviceListener);
        if (overlayAdded) {
            try { getWindowManager().removeViewImmediate(overlay); } catch (Exception ignored) { }
            overlayAdded = false;
        }
        sTouchOn = false;
        sPaused = false;
        super.onDestroy();
        if (isFinishing()) Process.killProcess(Process.myPid());
    }

    private void syncGyroState() {
        if (gyro == null || cfg == null) return;
        boolean want = !sPaused && !editing && cfg.getInt("gyro_mode", 0) > 0;
        if (want) gyro.start();
        else gyro.stop();
    }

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
            w.setDecorFitsSystemWindows(!fullscreen);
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

    private void buildOverlay() {
        overlay = new FrameLayout(this);
        overlay.setOnApplyWindowInsetsListener((v, ins) -> {
            computeSafe(ins);
            return ins;
        });

        touch = new DsrXboxTouchView(this, cfg, new DsrXboxTouchView.Host() {
            @Override public void onPausePressed() { setPaused(true); }
            @Override public void onEditorSelectionChanged(String label, float scale, float alpha) {
                updateEditBarSelection(label, scale, alpha);
            }
            @Override public void onTouchWhileHidden() {
                if (cfg.getBool("touch_controls", true) && cfg.getBool("touch_auto", true) && controllerConnected) {
                    touchForced = true;
                    updateTouchVisibility();
                }
            }
        }, true);
        overlay.addView(touch, new FrameLayout.LayoutParams(-1, -1));

        fps = new FpsCounterView(this);
        fps.apply(cfg);
        overlay.addView(fps, new FrameLayout.LayoutParams(-1, -1));

        // Live REC badge (appears only in overlay window — never burned into recorded gameplay!)
        recBadge = k.text("REC 00:00", 11.5f, 2, 0xFFFFFFFF);
        GradientDrawable rbBg = new GradientDrawable();
        rbBg.setColor(0xD8D93838);
        rbBg.setCornerRadius(k.dp(999));
        recBadge.setBackground(rbBg);
        recBadge.setPadding(k.dp(10), k.dp(4), k.dp(10), k.dp(4));
        recBadge.setVisibility(View.GONE);
        recBadge.setOnClickListener(v -> toggleRecording());
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        rlp.topMargin = k.dp(10);
        rlp.rightMargin = k.dp(12);
        overlay.addView(recBadge, rlp);

        menu = new PauseMenuView(this, new PauseMenuView.Host() {
            @Override public void onResume() { setPaused(false); }
            @Override public void onScreenshot() { takeScreenshot(); }
            @Override public void onToggleRecord() { toggleRecording(); }
            @Override public boolean isRecording() { return Ds2ScreenRecorder.isRecording(); }
            @Override public void onEditControls() { startEdit(); }
            @Override public void onTouchChanged() {
                cfg = Config.open(GameActivity.this);
                touch.reloadConfig(cfg);
                updateTouchVisibility();
                syncGyroState();
            }
            @Override public void onResetTouchLayout() {
                cfg = Config.open(GameActivity.this);
                cfg.set("touch_layout_android", "");
                cfg.set("touch_layout_pad", "");
                cfg.set("touch_layout", "");
                cfg.save();
                touch.reloadConfig(cfg);
            }
            @Override public void onFpsChanged() {
                cfg = Config.open(GameActivity.this);
                fps.apply(cfg);
                sFps = Math.max(30, Math.min(60, cfg.getInt("fps", 30)));
            }
            @Override public void onDisplayChanged() {
                cfg = Config.open(GameActivity.this);
                sDisplayMode = displayModeOf(cfg);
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
        FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(
                Math.min(k.dp(380), Math.round(getResources().getDisplayMetrics().widthPixels * 0.56f)),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        elp.topMargin = k.dp(10);
        overlay.addView(editBar, elp);
    }

    private void takeScreenshot() {
        cfg = Config.open(this);
        setPaused(false);
        ui.postDelayed(() -> Ds2ScreenCapture.takeScreenshot(GameActivity.this, cfg, (file, err) -> {
            if (file != null) {
                Toast.makeText(GameActivity.this, "Saved screenshot: " + file.getName(), Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(GameActivity.this, "Screenshot failed: " + (err != null ? err : "unknown"), Toast.LENGTH_SHORT).show();
            }
        }), 120);
    }

    private void toggleRecording() {
        cfg = Config.open(this);
        if (Ds2ScreenRecorder.isRecording()) {
            Ds2ScreenRecorder.stop(this);
            updateRecBadge();
            return;
        }
        setPaused(false);
        int timerIdx = Config.clamp(cfg.getInt("rec_timer", 0), Config.REC_TIMER_VAL.length);
        int delaySec = Config.REC_TIMER_VAL[timerIdx];
        if (delaySec > 0) {
            Toast.makeText(this, "Recording starts in " + delaySec + "s...", Toast.LENGTH_SHORT).show();
        }
        ui.postDelayed(() -> {
            boolean ok = Ds2ScreenRecorder.start(GameActivity.this, cfg, (recording, msg) -> ui.post(() -> {
                updateRecBadge();
                if (recording) {
                    ui.removeCallbacks(recTicker);
                    ui.postDelayed(recTicker, 500);
                }
                if (msg != null && !msg.isEmpty()) {
                    Toast.makeText(GameActivity.this, msg, Toast.LENGTH_SHORT).show();
                }
            }));
            if (ok) {
                updateRecBadge();
                ui.removeCallbacks(recTicker);
                ui.postDelayed(recTicker, 500);
            }
        }, delaySec * 1000L + 120L);
    }

    private void updateRecBadge() {
        if (recBadge == null) return;
        int mode = cfg != null ? Config.clamp(cfg.getInt("rec_badge", 0), 4) : 0;
        if (!Ds2ScreenRecorder.isRecording() || mode == 3) {
            recBadge.setVisibility(View.GONE);
            return;
        }
        recBadge.setText(mode == 2 ? "\u25CF" : ("REC " + Ds2ScreenRecorder.elapsedText()));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) recBadge.getLayoutParams();
        lp.gravity = mode == 1 ? (Gravity.TOP | Gravity.START) : (Gravity.TOP | Gravity.END);
        lp.topMargin = Math.max(k.dp(10), safeT + k.dp(6));
        lp.leftMargin = Math.max(k.dp(12), safeL + k.dp(6));
        lp.rightMargin = Math.max(k.dp(12), safeR + k.dp(6));
        recBadge.setLayoutParams(lp);
        recBadge.setVisibility(View.VISIBLE);
    }

    private void attachOverlay(int tries) {
        View decor = getWindow().getDecorView();
        if (decor.getWindowToken() == null) {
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
        try {
            getWindowManager().addView(overlay, lp);
            overlayAdded = true;
        } catch (Exception e) {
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
        if (!fullscreen) {
            l = Math.max(l, ins.getSystemWindowInsetLeft());
            t = Math.max(t, ins.getSystemWindowInsetTop());
            r = Math.max(r, ins.getSystemWindowInsetRight());
            b = Math.max(b, ins.getSystemWindowInsetBottom());
        }
        safeL = l; safeT = t; safeR = r; safeB = b;
        if (touch != null) touch.setSafeInsets(l, t, r, b);
        if (fps != null) fps.setSafeInsets(l, t, r, b);
        updateRecBadge();
    }

    private void updateTouchVisibility() {
        boolean enabled = cfg.getBool("touch_controls", true);
        boolean auto = cfg.getBool("touch_auto", true);
        boolean want = enabled && (editing || !auto || !controllerConnected || touchForced);
        touch.setShown(want);
        sTouchOn = want && !sPaused;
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
        touchForced = false;
        if (overlayAdded) updateTouchVisibility();
    }

    private final Runnable watchPad = new Runnable() {
        @Override public void run() {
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

    private void setPaused(boolean p) {
        if (!overlayAdded || sPaused == p) return;
        sPaused = p;
        touch.clearTouches();
        sTouchOn = !p && touch.isShown2();
        syncGyroState();
        if (p) {
            menu.open();
            menu.setVisibility(View.VISIBLE);
        } else {
            menu.setVisibility(View.GONE);
            cfg = Config.open(this);
            touch.reloadConfig(cfg);
            fps.apply(cfg);
            fps.resetBaseline();
            updateTouchVisibility();
            applyDisplayMode();
            syncGyroState();
        }
    }

    private void confirmQuit() {
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setMessage("Return to the launcher? Unsaved progress is lost.")
                .setPositiveButton("QUIT", (d, i) -> finish())
                .setNegativeButton("STAY", null)
                .show();
    }

    private LinearLayout buildEditBar() {
        LinearLayout bar = k.column();
        bar.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 18));
        bar.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10));
        bar.setClickable(true);

        editSelLabel = k.text("Drag any button or group (D-Pad & Face Diamond stay grouped)", 12f, 2, DsGlassKit.GOLD_BRIGHT);
        bar.addView(editSelLabel, k.match());

        LinearLayout sliders = k.rowLayout();
        LinearLayout sRow = k.slider(50, 200, 100, DsGlassKit.PERCENT, v -> {
            if (!editSyncing && touch != null) touch.setSelectedScale(v / 100f);
        });
        editSizeBar = (SeekBar) sRow.getChildAt(0);
        editSizeVal = (TextView) sRow.getChildAt(1);
        sliders.addView(k.stacked("Size", null, sRow), k.weight(1));

        LinearLayout aRow = k.slider(20, 100, 100, DsGlassKit.PERCENT, v -> {
            if (!editSyncing && touch != null) touch.setSelectedAlpha(v / 100f);
        });
        editAlphaBar = (SeekBar) aRow.getChildAt(0);
        editAlphaVal = (TextView) aRow.getChildAt(1);
        LinearLayout.LayoutParams sl2 = k.weight(1);
        sl2.leftMargin = k.dp(10);
        sliders.addView(k.stacked("Opacity", null, aRow), sl2);
        bar.addView(sliders, k.gap(k.match(), 4));

        LinearLayout acts = k.rowLayout();
        acts.addView(k.button("Reset", false, () -> touch.resetLayout()), k.weight(1));
        LinearLayout.LayoutParams dlp = k.weight(1);
        dlp.leftMargin = k.dp(8);
        acts.addView(k.button("Save & Done", true, this::finishEdit), dlp);
        bar.addView(acts, k.gap(k.match(), 6));
        return bar;
    }

    private void updateEditBarSelection(String label, float scale, float alpha) {
        if (editSelLabel == null) return;
        int sPct = Math.round(scale * 100);
        int aPct = Math.round(alpha * 100);
        editSelLabel.setText(label + "  \u00B7  " + sPct + "% \u00B7 " + aPct + "%");
        editSyncing = true;
        if (editSizeBar != null) editSizeBar.setProgress(Math.max(0, Math.min(150, sPct - 50)));
        if (editAlphaBar != null) editAlphaBar.setProgress(Math.max(0, Math.min(80, aPct - 20)));
        if (editSizeVal != null) editSizeVal.setText(sPct + "%");
        if (editAlphaVal != null) editAlphaVal.setText(aPct + "%");
        editSyncing = false;
    }

    private void startEdit() {
        editing = true;
        menu.setVisibility(View.GONE);
        touch.setShown(true);
        touch.setEditMode(true);
        editBar.setVisibility(View.VISIBLE);
        sTouchOn = false;
        syncGyroState();
    }

    private void finishEdit() {
        editing = false;
        editBar.setVisibility(View.GONE);
        touch.setEditMode(false);
        cfg = Config.open(this);
        menu.open();
        menu.setVisibility(View.VISIBLE);
    }
}
