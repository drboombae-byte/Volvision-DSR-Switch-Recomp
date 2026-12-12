package com.dsr.volyre.vision;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Volvision DSR Controls Studio (MW3 3-Tab Glass Layout × DS2 Multi-Theme Touch Controls):
 *   0. Style & Layout    — Android Souls Icons, Xbox Series, PlayStation DualSense, Nintendo Switch,
 *                          Full Action Labels, Colored Accents, Floating Left Stick, Grouped HUD Editor
 *   1. Aim & Sensitivity — Frame-Accumulated Sensitivity, X/Y Split, 1-Euro Anti-Spike Filter,
 *                          Response Curve (Linear / Precision / Dynamic), Smooth Glide Strength, Deadzone
 *   2. Gyroscope & Pad   — 1-Euro Hardware Gyroscope (Off / Always On / While Guarding-Aiming),
 *                          Gyro X/Y Sensitivity & Invert, Physical Gamepad Face Button Mapping, Keyboard Guide
 */
final class DsrControlsPage {
    private static final String[] SUB_TABS = {"Style & Layout", "Aim & Sensitivity", "Gyroscope & Pad"};
    private static final String[] STYLE_SHORT = {"Android Icons", "Xbox Series", "PlayStation", "Switch"};
    private static final String[] STYLE_LABELS = {
            "Native Android Souls Icons (Sword / Shield / Roll / Estus)",
            "Xbox Series Controller (Colored A · B · X · Y & LB / LT / RB / RT)",
            "PlayStation DualSense (Colored \u2715 · \u25CB · \u25A1 · \u25B3 & L1 / L2 / R1 / R2)",
            "Nintendo Switch (Colored A · B · X · Y & L / ZL / R / ZR)"
    };
    private static final String[] CURVE_SHORT = {"Linear", "Precision", "Dynamic"};
    private static final String[] CURVE_LABELS = {
            "Linear (1:1 constant speed)",
            "Precision (Balanced power curve · Recommended)",
            "Dynamic (Ultra-fine micro aim + fast 180° turns)"
    };
    private static final String[] GYRO_SHORT = {"Off", "Always On", "Guard / Aim"};
    private static final String[] GYRO_LABELS = {
            "Off (Touch camera only)",
            "Always On (Continuous 1-Euro gyro camera)",
            "While Guarding / Aiming (Active when holding L / ZL)"
    };
    private static final String[] FACE_VALS = {"label", "position"};
    private static final String[] FACE_SHORT = {"By Label", "By Position"};
    private static final String[] FACE_LABELS = {
            "By Label (Android A = Switch A)",
            "By Position (Xbox physical bottom/right layout)"
    };

    private int subTab = 0;

    View build(final Activity a, final DsGlassKit k, final Config cfg,
               final FrameLayout overlayHost, final Runnable refresh) {
        LinearLayout wrap = k.column();
        wrap.addView(k.subTabs(SUB_TABS, subTab, idx -> {
            subTab = idx;
            refresh.run();
        }), k.match());

        View body;
        if (subTab == 1) body = buildAimTab(k, cfg, overlayHost, refresh);
        else if (subTab == 2) body = buildGyroPadTab(a, k, cfg, overlayHost, refresh);
        else body = buildStyleLayoutTab(a, k, cfg, overlayHost, refresh);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = k.dp(8);
        wrap.addView(body, lp);
        return wrap;
    }

    private View buildStyleLayoutTab(final Activity a, final DsGlassKit k, final Config cfg,
                                     final FrameLayout overlayHost, final Runnable refresh) {
        DsGlassKit.Panel left = k.scrollPanel("Controller Theme");
        left.body.addView(k.row("Show touch controls", "On-screen overlay while playing",
                k.toggle(cfg.getBool("touch_controls", true), on -> cfg.setBool("touch_controls", on == 1))));

        int st = Config.clamp(cfg.getInt("ctrl_style", DsrXboxTouchView.STYLE_ANDROID), STYLE_SHORT.length);
        left.body.addView(k.chooserRow("Controller style", "Android Action Icons, Xbox Series, DualSense, or Switch",
                STYLE_SHORT[st], STYLE_LABELS, st,
                () -> k.showPicker(overlayHost, "Controller Style", STYLE_LABELS, st, i -> {
                    cfg.setInt("ctrl_style", i);
                    refresh.run();
                })));

        left.body.addView(k.section("Clarity & Labels"));
        left.body.addView(k.row("Show action labels", "Full non-cut purpose text below every button (Light Attack, Parry, etc.)",
                k.toggle(cfg.getBool("ctrl_action_labels", true), on -> cfg.setBool("ctrl_action_labels", on == 1))));
        left.body.addView(k.row("Colored controller buttons", "Xbox Series, DualSense & Switch colored accents",
                k.toggle(cfg.getBool("ctrl_colored", true), on -> cfg.setBool("ctrl_colored", on == 1))));
        if (st == DsrXboxTouchView.STYLE_ANDROID) {
            left.body.addView(k.row("Show Switch button badges", "Small colored A/B/X/Y/R badges on Android icons for prompts",
                    k.toggle(cfg.getBool("ctrl_btn_badges", true), on -> cfg.setBool("ctrl_btn_badges", on == 1))));
        }

        DsGlassKit.Panel right = k.scrollPanel("Ergonomics & Layout");
        right.body.addView(k.row("Floating left joystick", "Centers smoothly under your thumb anywhere on the left side",
                k.toggle(cfg.getBool("floating_stick", true), on -> cfg.setBool("floating_stick", on == 1))));
        right.body.addView(k.row("Auto-hide with gamepad", "Hides touch overlay while a physical controller is active",
                k.toggle(cfg.getBool("touch_auto", true), on -> cfg.setBool("touch_auto", on == 1))));
        right.body.addView(k.row("Haptic feedback", "Subtle vibration on action button tap",
                k.toggle(cfg.getBool("touch_haptics", false), on -> cfg.setBool("touch_haptics", on == 1))));
        right.body.addView(k.stacked("Global opacity", null,
                k.slider(20, 100, cfg.getInt("touch_opacity", 74), DsGlassKit.PERCENT, v -> cfg.setInt("touch_opacity", v))));
        right.body.addView(k.stacked("Global button scale", null,
                k.slider(60, 150, cfg.getInt("touch_scale", 100), DsGlassKit.PERCENT, v -> cfg.setInt("touch_scale", v))));
        right.body.addView(k.button("Edit Controls Layout", true,
                () -> openLayoutEditor(a, k, cfg, overlayHost, null)), k.gap(k.match(), 10));
        right.body.addView(k.button("Reset Default Layout", false, () -> {
            cfg.setStr("touch_layout_android", "");
            cfg.setStr("touch_layout_pad", "");
            cfg.setStr("touch_layout", "");
            Toast.makeText(a, "Touch layouts reset to defaults", Toast.LENGTH_SHORT).show();
        }), k.gap(k.match(), 6));

        return k.twoScrollCols(left, right);
    }

    private View buildAimTab(final DsGlassKit k, final Config cfg,
                             final FrameLayout overlayHost, final Runnable refresh) {
        DsGlassKit.Panel left = k.scrollPanel("Touch Camera Sensitivity");
        left.body.addView(k.stacked("Overall sensitivity", "Frame-locked speed — consistent across 60/120/240 Hz screens",
                k.slider(50, 400, cfg.getInt("cam_sens", 140), DsGlassKit.PERCENT, v -> cfg.setInt("cam_sens", v))));
        left.body.addView(k.stacked("Horizontal (X) speed", null,
                k.slider(50, 200, cfg.getInt("cam_sens_x", 100), DsGlassKit.PERCENT, v -> cfg.setInt("cam_sens_x", v))));
        left.body.addView(k.stacked("Vertical (Y) speed", null,
                k.slider(50, 200, cfg.getInt("cam_sens_y", 90), DsGlassKit.PERCENT, v -> cfg.setInt("cam_sens_y", v))));
        left.body.addView(k.stacked("Deadzone compensation", "Removes micro-drag lag without sudden jumps (22% recommended)",
                k.slider(8, 35, cfg.getInt("cam_deadzone", 22), DsGlassKit.PERCENT, v -> cfg.setInt("cam_deadzone", v))));

        DsGlassKit.Panel right = k.scrollPanel("Precision & Smoothing");
        int cv = Config.clamp(cfg.getInt("cam_curve", DsrXboxTouchView.CURVE_PRECISION), CURVE_SHORT.length);
        right.body.addView(k.chooserRow("Response curve", "Controls micro-turn precision vs quick camera flicks",
                CURVE_SHORT[cv], CURVE_LABELS, cv,
                () -> k.showPicker(overlayHost, "Camera Response Curve", CURVE_LABELS, cv, i -> {
                    cfg.setInt("cam_curve", i);
                    refresh.run();
                })));
        right.body.addView(k.row("1-Euro anti-spike filter", "Eliminates random high/low sensitivity spikes during FPS swings",
                k.toggle(cfg.getBool("cam_filter", true), on -> cfg.setBool("cam_filter", on == 1))));
        right.body.addView(k.row("Smooth camera glide", "Frame-rate independent exponential camera smoothing",
                k.toggle(cfg.getBool("cam_smooth", true), on -> cfg.setBool("cam_smooth", on == 1))));
        right.body.addView(k.stacked("Glide strength", "Higher = silkier camera deceleration",
                k.slider(10, 85, cfg.getInt("cam_smooth_strength", 45), DsGlassKit.PERCENT, v -> cfg.setInt("cam_smooth_strength", v))));
        right.body.addView(k.row("Invert camera X", null,
                k.toggle(cfg.getBool("cam_invert_x", false), on -> cfg.setBool("cam_invert_x", on == 1))));
        right.body.addView(k.row("Invert camera Y", null,
                k.toggle(cfg.getBool("cam_invert_y", false), on -> cfg.setBool("cam_invert_y", on == 1))));

        return k.twoScrollCols(left, right);
    }

    private View buildGyroPadTab(final Activity a, final DsGlassKit k, final Config cfg,
                                 final FrameLayout overlayHost, final Runnable refresh) {
        DsGlassKit.Panel left = k.scrollPanel("1-Euro Hardware Gyroscope");
        DsrGyroController probe = new DsrGyroController(a, null);
        if (!probe.isAvailable()) {
            left.body.addView(k.chip("No hardware gyroscope detected on this device", DsGlassKit.EMBER), k.wrap());
        }
        int gm = Config.clamp(cfg.getInt("gyro_mode", 0), GYRO_SHORT.length);
        left.body.addView(k.chooserRow("Gyroscope mode", "Smooth tilt camera control powered by MW3 1-Euro filter",
                GYRO_SHORT[gm], GYRO_LABELS, gm,
                () -> k.showPicker(overlayHost, "Gyroscope Mode", GYRO_LABELS, gm, i -> {
                    cfg.setInt("gyro_mode", i);
                    refresh.run();
                })));
        left.body.addView(k.stacked("Gyro horizontal (X)", null,
                k.slider(25, 300, cfg.getInt("gyro_sens_x", 100), DsGlassKit.PERCENT, v -> cfg.setInt("gyro_sens_x", v))));
        left.body.addView(k.stacked("Gyro vertical (Y)", null,
                k.slider(25, 300, cfg.getInt("gyro_sens_y", 85), DsGlassKit.PERCENT, v -> cfg.setInt("gyro_sens_y", v))));
        left.body.addView(k.row("Invert gyro X", null,
                k.toggle(cfg.getBool("gyro_invert_x", false), on -> cfg.setBool("gyro_invert_x", on == 1))));
        left.body.addView(k.row("Invert gyro Y", null,
                k.toggle(cfg.getBool("gyro_invert_y", false), on -> cfg.setBool("gyro_invert_y", on == 1))));

        DsGlassKit.Panel right = k.scrollPanel("Gamepad & Keyboard");
        int fbIdx = "position".equals(cfg.get("face_buttons")) ? 1 : 0;
        right.body.addView(k.chooserRow("Physical gamepad A/B/X/Y", "Switch label matching vs Xbox physical layout",
                FACE_SHORT[fbIdx], FACE_LABELS, fbIdx,
                () -> k.showPicker(overlayHost, "Gamepad Face Buttons", FACE_LABELS, fbIdx, i -> {
                    cfg.setStr("face_buttons", FACE_VALS[i]);
                    refresh.run();
                })));
        right.body.addView(k.section("Keyboard Controls"));
        right.body.addView(k.note(
                "WASD Move  ·  IJKL / Arrows Camera\n"
                + "Space Dodge/Sprint  ·  E Interact  ·  Q Use Item  ·  F Two-Hand\n"
                + "Enter Light Attack  ·  O Heavy Attack  ·  Shift Guard  ·  U Parry\n"
                + "R Lock-On  ·  M Game Menu  ·  Tab Gestures", 4));

        return k.twoScrollCols(left, right);
    }

    static void openLayoutEditor(final Activity a, final DsGlassKit k, final Config cfg,
                                 final FrameLayout host, final Runnable onDone) {
        final FrameLayout wrap = new FrameLayout(a);
        wrap.setBackgroundColor(0xD8050811);
        wrap.setClickable(true);

        final TextView selLbl = k.text("Tap & drag any button or group (D-Pad & Face Diamond stay grouped)", 12f, 2, DsGlassKit.GOLD_BRIGHT);
        final SeekBar[] sizeBarRef = new SeekBar[1];
        final SeekBar[] alphaBarRef = new SeekBar[1];
        final TextView[] sizeValRef = new TextView[1];
        final TextView[] alphaValRef = new TextView[1];
        final boolean[] syncing = {false};

        final DsrXboxTouchView editor = new DsrXboxTouchView(a, cfg, new DsrXboxTouchView.Host() {
            @Override public void onPausePressed() { }
            @Override public void onEditorSelectionChanged(String label, float scale, float alpha) {
                int sPct = Math.round(scale * 100);
                int aPct = Math.round(alpha * 100);
                selLbl.setText(label + "  ·  " + sPct + "% · " + aPct + "%");
                syncing[0] = true;
                if (sizeBarRef[0] != null) sizeBarRef[0].setProgress(Math.max(0, Math.min(150, sPct - 50)));
                if (alphaBarRef[0] != null) alphaBarRef[0].setProgress(Math.max(0, Math.min(80, aPct - 20)));
                if (sizeValRef[0] != null) sizeValRef[0].setText(sPct + "%");
                if (alphaValRef[0] != null) alphaValRef[0].setText(aPct + "%");
                syncing[0] = false;
            }
        }, false);
        wrap.addView(editor, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = k.column();
        bar.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 18));
        bar.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10));
        bar.setClickable(true);
        bar.addView(selLbl, k.match());

        LinearLayout sliders = k.rowLayout();
        LinearLayout sRow = k.slider(50, 200, 100, DsGlassKit.PERCENT, v -> {
            if (!syncing[0]) editor.setSelectedScale(v / 100f);
        });
        sizeBarRef[0] = (SeekBar) sRow.getChildAt(0);
        sizeValRef[0] = (TextView) sRow.getChildAt(1);
        sliders.addView(k.stacked("Size", null, sRow), k.weight(1));

        LinearLayout aRow = k.slider(20, 100, 100, DsGlassKit.PERCENT, v -> {
            if (!syncing[0]) editor.setSelectedAlpha(v / 100f);
        });
        alphaBarRef[0] = (SeekBar) aRow.getChildAt(0);
        alphaValRef[0] = (TextView) aRow.getChildAt(1);
        LinearLayout.LayoutParams sl2 = k.weight(1);
        sl2.leftMargin = k.dp(10);
        sliders.addView(k.stacked("Opacity", null, aRow), sl2);
        bar.addView(sliders, k.gap(k.match(), 4));

        LinearLayout acts = k.rowLayout();
        acts.addView(k.button("Reset", false, editor::resetLayout), k.weight(1));
        LinearLayout.LayoutParams dlp = k.weight(1);
        dlp.leftMargin = k.dp(8);
        acts.addView(k.button("Save & Close", true, () -> {
            editor.setEditMode(false);
            host.removeView(wrap);
            if (onDone != null) onDone.run();
        }), dlp);
        bar.addView(acts, k.gap(k.match(), 6));

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                Math.min(k.dp(380), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.54f)),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        blp.topMargin = k.dp(10);
        wrap.addView(bar, blp);

        host.addView(wrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        editor.setEditMode(true);
    }
}
