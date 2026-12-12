package com.dsr.volyre.vision;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.DoubleConsumer;

/**
 * Volvision DSR — MW3-Style Compact Frosted-Glass In-Game Pause Card:
 *  - Resume, Screenshot + Record/Stop (Volvision Studio live capture),
 *  - Live FPS Lock, Display Mode, Controller Style, Gyroscope Mode, Touch Camera Sensitivity,
 *  - FPS Counter toggle, Touch Controls toggle, Edit Controls, Offset Finder, and Confirm Quit.
 */
final class PauseMenuView extends FrameLayout {
    interface Host {
        void onResume();
        void onScreenshot();
        void onToggleRecord();
        boolean isRecording();
        void onEditControls();
        void onTouchChanged();
        void onResetTouchLayout();
        void onFpsChanged();
        void onDisplayChanged();
        void onScan(int cmd, int type, int mode, double value);
        void onQuit();
    }

    private static final String[] STYLE_SHORT = {"Android", "Xbox", "PS5", "Switch"};
    private static final String[] GYRO_SHORT = {"Off", "Always", "Guard"};
    private static final String[] CURVE_SHORT = {"Linear", "Precision", "Dynamic"};

    private final Host host;
    private final DsGlassKit k;
    private final FrameLayout content;
    private Config cfg;
    private int screen = 0; // 0 = Main card, 1 = Camera/Touch, 2 = Offset Finder

    PauseMenuView(Context c, Host host) {
        super(c);
        this.host = host;
        this.k = new DsGlassKit(c);
        setBackgroundColor(0xA6050811);
        setClickable(true);
        content = new FrameLayout(c);
        addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void open() {
        cfg = Config.open(getContext());
        showMain();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return true;
    }

    boolean onBack() {
        if (screen != 0) {
            showMain();
            return true;
        }
        return false;
    }

    private void showCard(LinearLayout inner, int widthDp) {
        content.removeAllViews();
        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(14));
        card.setClickable(true);

        ScrollView sv = k.wrapScrollWithShadows(inner);
        int maxH = Math.round(getResources().getDisplayMetrics().heightPixels * 0.88f);
        card.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int w = Math.min(k.dp(widthDp), Math.round(getResources().getDisplayMetrics().widthPixels * 0.84f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        content.addView(card, lp);
        card.post(() -> {
            if (card.getHeight() > maxH) {
                ViewGroup.LayoutParams clp = card.getLayoutParams();
                clp.height = maxH;
                card.setLayoutParams(clp);
            }
        });
    }

    private View compactTile(String title, String val, int accent, Runnable action) {
        LinearLayout tile = k.column();
        tile.setBackground(k.fill(0x1CFFFFFF, 12));
        tile.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
        tile.addView(k.text(title, 10.5f, 1, DsGlassKit.DIM), k.match());
        TextView vt = k.text(val, 12.5f, 2, accent);
        vt.setSingleLine(true);
        tile.addView(vt, k.gap(k.match(), 2));
        k.clickable(tile, action);
        return tile;
    }

    private LinearLayout twoRow(View left, View right) {
        LinearLayout r = k.rowLayout();
        r.addView(left, k.weight(1));
        LinearLayout.LayoutParams rlp = k.weight(1);
        rlp.leftMargin = k.dp(8);
        r.addView(right, rlp);
        return r;
    }

    private static int indexOf(String[] arr, String val, int def) {
        if (val != null) for (int i = 0; i < arr.length; i++) if (arr[i].equals(val)) return i;
        return def;
    }

    private void showMain() {
        screen = 0;
        removeCallbacks(finderRefresh);
        LinearLayout col = k.column();

        LinearLayout hdr = k.rowLayout();
        TextView title = k.title("DARK SOULS REMASTERED", 14.5f);
        hdr.addView(title, k.weight(1));
        hdr.addView(k.chip(host.isRecording() ? "REC " + Ds2ScreenRecorder.elapsedText() : "PAUSED",
                host.isRecording() ? DsGlassKit.EMBER : DsGlassKit.GOLD_BRIGHT), k.wrap());
        col.addView(hdr, k.match());

        col.addView(k.button("Resume Game", true, host::onResume), k.gap(k.match(), 10));

        // Capture row: Screenshot + Record/Stop
        View shotBtn = k.button("Screenshot", false, host::onScreenshot);
        View recBtn = k.button(host.isRecording() ? "Stop Recording" : "Record Video", false, () -> {
            host.onToggleRecord();
            postDelayed(this::showMain, 120);
        });
        col.addView(twoRow(shotBtn, recBtn), k.gap(k.match(), 8));

        // Live Quick Tiles Row 1: FPS Lock + Display Mode
        int fpsIdx = indexOf(Options.FPS, cfg.get("fps"), 0);
        View fpsTile = compactTile("FPS Lock", Options.FPS_SHOWN[fpsIdx], DsGlassKit.GOLD_BRIGHT, () -> {
            int next = (fpsIdx + 1) % Options.FPS.length;
            cfg.setStr("fps", Options.FPS[next]);
            host.onFpsChanged();
            showMain();
        });
        int dispIdx = indexOf(Options.DISPLAY, cfg.get("display_mode"), 2);
        String dispShort = dispIdx == 0 ? "16:9 Fit" : (dispIdx == 1 ? "21:9 Box" : "Stretch");
        View dispTile = compactTile("Display Mode", dispShort, DsGlassKit.CYAN, () -> {
            int next = (dispIdx + 1) % Options.DISPLAY.length;
            cfg.setStr("display_mode", Options.DISPLAY[next]);
            host.onDisplayChanged();
            showMain();
        });
        col.addView(twoRow(fpsTile, dispTile), k.gap(k.match(), 8));

        // Live Quick Tiles Row 2: Controller Style + Gyroscope Mode
        int stIdx = Config.clamp(cfg.getInt("ctrl_style", 0), STYLE_SHORT.length);
        View styleTile = compactTile("Touch Theme", STYLE_SHORT[stIdx], DsGlassKit.GOLD_BRIGHT, () -> {
            cfg.setInt("ctrl_style", (stIdx + 1) % STYLE_SHORT.length);
            host.onTouchChanged();
            showMain();
        });
        int gmIdx = Config.clamp(cfg.getInt("gyro_mode", 0), GYRO_SHORT.length);
        View gyroTile = compactTile("Gyroscope", GYRO_SHORT[gmIdx], gmIdx > 0 ? DsGlassKit.OK : DsGlassKit.BONE, () -> {
            cfg.setInt("gyro_mode", (gmIdx + 1) % GYRO_SHORT.length);
            host.onTouchChanged();
            showMain();
        });
        col.addView(twoRow(styleTile, gyroTile), k.gap(k.match(), 8));

        // Live Quick Tiles Row 3: FPS Counter + Touch Controls
        boolean fpsOn = cfg.getBool("fps_counter", true);
        View fpsCntTile = compactTile("FPS Counter", fpsOn ? "ON" : "OFF", fpsOn ? DsGlassKit.OK : DsGlassKit.DIM, () -> {
            cfg.setBool("fps_counter", !fpsOn);
            host.onFpsChanged();
            showMain();
        });
        boolean tchOn = cfg.getBool("touch_controls", true);
        View tchTile = compactTile("Touch Controls", tchOn ? "ON" : "OFF", tchOn ? DsGlassKit.OK : DsGlassKit.DIM, () -> {
            cfg.setBool("touch_controls", !tchOn);
            host.onTouchChanged();
            showMain();
        });
        col.addView(twoRow(fpsCntTile, tchTile), k.gap(k.match(), 8));

        // Tools row: Camera & Aim + Edit Controls
        View aimBtn = k.button("Aim & Camera", false, this::showCameraSub);
        View editBtn = k.button("Edit Controls", false, host::onEditControls);
        col.addView(twoRow(aimBtn, editBtn), k.gap(k.match(), 8));

        // Bottom row: Offset Finder + Quit
        View finderBtn = k.button("Offset Finder", false, this::showFinder);
        TextView quitBtn = k.button("Quit to Launcher", false, host::onQuit);
        quitBtn.setTextColor(DsGlassKit.EMBER);
        col.addView(twoRow(finderBtn, quitBtn), k.gap(k.match(), 8));

        showCard(col, 420);
    }

    private void showCameraSub() {
        screen = 1;
        LinearLayout col = k.column();
        LinearLayout hdr = k.rowLayout();
        hdr.addView(k.title("AIM & TOUCH TUNING", 14f), k.weight(1));
        hdr.addView(k.button("Back", false, this::showMain), k.wrap());
        col.addView(hdr, k.match());

        col.addView(k.stacked("Camera sensitivity", null,
                k.slider(50, 400, cfg.getInt("cam_sens", 140), DsGlassKit.PERCENT, v -> {
                    cfg.setInt("cam_sens", v);
                    host.onTouchChanged();
                })), k.gap(k.match(), 6));
        col.addView(k.stacked("Horizontal (X)", null,
                k.slider(50, 200, cfg.getInt("cam_sens_x", 100), DsGlassKit.PERCENT, v -> {
                    cfg.setInt("cam_sens_x", v);
                    host.onTouchChanged();
                })), k.match());
        col.addView(k.stacked("Vertical (Y)", null,
                k.slider(50, 200, cfg.getInt("cam_sens_y", 90), DsGlassKit.PERCENT, v -> {
                    cfg.setInt("cam_sens_y", v);
                    host.onTouchChanged();
                })), k.match());
        col.addView(k.stacked("Deadzone compensation", null,
                k.slider(8, 35, cfg.getInt("cam_deadzone", 22), DsGlassKit.PERCENT, v -> {
                    cfg.setInt("cam_deadzone", v);
                    host.onTouchChanged();
                })), k.match());

        int cv = Config.clamp(cfg.getInt("cam_curve", 1), CURVE_SHORT.length);
        col.addView(compactTile("Response Curve", CURVE_SHORT[cv], DsGlassKit.GOLD_BRIGHT, () -> {
            cfg.setInt("cam_curve", (cv + 1) % CURVE_SHORT.length);
            host.onTouchChanged();
            showCameraSub();
        }), k.gap(k.match(), 6));

        col.addView(k.row("1-Euro anti-spike filter", "Prevents high/low sensitivity spikes",
                k.toggle(cfg.getBool("cam_filter", true), on -> {
                    cfg.setBool("cam_filter", on == 1);
                    host.onTouchChanged();
                })), k.match());
        col.addView(k.row("Smooth camera glide", null,
                k.toggle(cfg.getBool("cam_smooth", true), on -> {
                    cfg.setBool("cam_smooth", on == 1);
                    host.onTouchChanged();
                })), k.match());
        col.addView(k.row("Show action labels", null,
                k.toggle(cfg.getBool("ctrl_action_labels", true), on -> {
                    cfg.setBool("ctrl_action_labels", on == 1);
                    host.onTouchChanged();
                })), k.match());
        col.addView(k.button("Reset Touch Layout", false, () -> {
            host.onResetTouchLayout();
            showCameraSub();
        }), k.gap(k.match(), 8));

        showCard(col, 430);
    }

    // ---- Offset Finder (preserved from DSR) ----
    private TextView finderStatus;
    private final Runnable finderRefresh = new Runnable() {
        @Override public void run() {
            if (screen != 2 || finderStatus == null) return;
            finderStatus.setText((GameActivity.sScanBusy ? "WORKING... " : "") + GameActivity.sScanMsg
                    + "   [" + GameActivity.sScanCount + " ADDRESSES]");
            postDelayed(this, 300);
        }
    };

    private void askNumber(String title, boolean decimal, DoubleConsumer then) {
        final EditText edit = new EditText(getContext());
        edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED
                | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        new AlertDialog.Builder(getContext(), AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                .setTitle(title)
                .setView(edit)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    try { then.accept(Double.parseDouble(edit.getText().toString().trim())); }
                    catch (NumberFormatException ignored) { }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showFinder() {
        screen = 2;
        LinearLayout col = k.column();
        LinearLayout hdr = k.rowLayout();
        hdr.addView(k.title("OFFSET FINDER", 14f), k.weight(1));
        hdr.addView(k.button("Back", false, this::showMain), k.wrap());
        col.addView(hdr, k.match());

        finderStatus = k.text("", 12f, 2, DsGlassKit.GOLD_BRIGHT);
        col.addView(finderStatus, k.gap(k.match(), 6));

        col.addView(twoRow(
                k.button("First: Int", true, () -> askNumber("Whole number (e.g. HP)", false, v -> host.onScan(1, 0, 0, v))),
                k.button("First: Float", false, () -> askNumber("Decimal value", true, v -> host.onScan(1, 1, 0, v)))
        ), k.gap(k.match(), 6));
        col.addView(twoRow(
                k.button("Next: Value", false, () -> askNumber("New value", true, v -> host.onScan(2, 0, 0, v))),
                k.button("Changed", false, () -> host.onScan(2, 0, 1, 0))
        ), k.gap(k.match(), 6));
        col.addView(twoRow(
                k.button("Unchanged", false, () -> host.onScan(2, 0, 2, 0)),
                k.button("Increased", false, () -> host.onScan(2, 0, 3, 0))
        ), k.gap(k.match(), 6));
        col.addView(twoRow(
                k.button("Decreased", false, () -> host.onScan(2, 0, 4, 0)),
                k.button("Write Report", true, () -> host.onScan(3, 0, 0, 0))
        ), k.gap(k.match(), 6));
        // VOLVISION_DSR_P2_4_HP_FREEZE_UI_V1
        col.addView(twoRow(
                k.button("Freeze HP", true, () -> askNumber("Freeze HP value (0 = current)", false, v -> host.onScan(6, 0, 0, v))),
                k.button("Max HP Lock", true, () -> host.onScan(6, 0, 1, 0))
        ), k.gap(k.match(), 6));
        col.addView(twoRow(
                k.button("Dump Main", false, () -> host.onScan(4, 0, 0, 0)),
                k.button("Unfreeze / Clear", false, () -> { host.onScan(6, 0, -1, 0); host.onScan(5, 0, 0, 0); })
        ), k.gap(k.match(), 6));

        // VOLVISION_DSR_P2_8_HP_FREEZE_UI_V1
        col.addView(twoRow(
                k.button("Freeze HP", true, () -> askNumber("Freeze HP value (0 = current)", false, v -> host.onScan(6, 0, 0, v))),
                k.button("Max HP Lock", true, () -> host.onScan(6, 0, 1, 0))
        ), k.gap(k.match(), 6));
        col.addView(twoRow(
                k.button("Unfreeze HP", false, () -> host.onScan(6, 0, -1, 0)),
                k.button("Clear All", false, () -> { host.onScan(6, 0, -1, 0); host.onScan(5, 0, 0, 0); })
        ), k.gap(k.match(), 6));
        // VOLVISION_DSR_P2_9_HP_FREEZE_UI_V1
        col.addView(twoRow(
                k.button("Freeze HP", true, () -> askNumber("Freeze HP value (0 = current)", false, v -> host.onScan(6, 0, 0, v))),
                k.button("Max HP Lock", true, () -> host.onScan(6, 0, 1, 0))
        ), k.gap(k.match(), 6));
        col.addView(twoRow(
                k.button("Unfreeze HP", false, () -> host.onScan(6, 0, -1, 0)),
                k.button("Clear All", false, () -> { host.onScan(6, 0, -1, 0); host.onScan(5, 0, 0, 0); })
        ), k.gap(k.match(), 6));
        showCard(col, 430);
        removeCallbacks(finderRefresh);
        post(finderRefresh);
    }
}
