package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Arrays;

/**
 * In-game pause menu, drawn in the launcher's style (dark panel, serif capitals, bone / gold text). Shown over the
 * paused game: RESUME, touch control options and editor, FPS counter options, performance options, QUIT.
 * Every option is written to settings.txt immediately; the host applies the ones that can change live.
 */
final class PauseMenuView extends FrameLayout {
    private static final int BONE = 0xFFD9D0BC, DIM = 0xFF8C8574, GOLD = 0xFFC9A55C, WARN = 0xFFB0604A;

    interface Host {
        void onResume();
        void onEditControls();
        void onTouchChanged();      // touch on/off, auto-hide, opacity or size changed
        void onResetTouchLayout();  // restore the default layout
        void onFpsChanged();        // an fps_* option changed
        void onDisplayChanged();    // display_mode changed
        void onQuit();
    }

    private final Host host;
    private final Typeface serif = Typeface.create("serif", Typeface.NORMAL);
    private final FrameLayout content;
    private Config cfg;
    private int screen = 0;

    PauseMenuView(Context c, Host host) {
        super(c);
        this.host = host;
        setBackgroundColor(0xD0000000);
        setClickable(true);  // swallow touches so nothing reaches the controls underneath
        content = new FrameLayout(c);
        addView(content, new FrameLayout.LayoutParams(-1, -1));
    }

    void open() {
        cfg = Config.open(getContext());
        showMain();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return true;
    }

    // ---- building blocks (same look as the launcher) -----------------------------------------------------

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView label(String s, float sp, int color) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(serif);
        t.setLetterSpacing(0.08f);
        t.setIncludeFontPadding(false);
        return t;
    }

    private void pressable(View v, Runnable action) {
        v.setOnTouchListener((view, ev) -> {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) view.setAlpha(0.55f);
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) view.setAlpha(1f);
            return false;
        });
        v.setOnClickListener(x -> action.run());
    }

    private TextView menuItem(String s, int color, Runnable action) {
        TextView t = label(s, 22, color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(24), dp(9), dp(24), dp(9));
        pressable(t, action);
        return t;
    }

    private LinearLayout row(String name, String value, int valueColor, Runnable action) {
        LinearLayout r = new LinearLayout(getContext());
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(8), dp(11), dp(8), dp(11));
        r.addView(label(name, 15, BONE), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView v = label(value, 15, valueColor);
        v.setGravity(Gravity.END);
        v.setTag("value");
        r.addView(v, new LinearLayout.LayoutParams(-2, -2));
        if (action != null) pressable(r, action);
        return r;
    }

    private void note(LinearLayout col, String s) {
        TextView t = label(s, 12, DIM);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        col.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout panel(String title) {
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(20), dp(24), dp(20), dp(24));
        TextView t = label(title, 26, BONE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(18));
        col.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return col;
    }

    private void show(LinearLayout col, boolean withBack) {
        ScrollView sv = new ScrollView(getContext());
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(col, new ViewGroup.LayoutParams(-1, -2));
        FrameLayout wrap = new FrameLayout(getContext());
        wrap.addView(sv, new FrameLayout.LayoutParams(Math.min(dp(560), getResources().getDisplayMetrics().widthPixels),
                -1, Gravity.CENTER_HORIZONTAL));
        if (withBack) wrap.addView(menuItem("BACK", BONE, this::showMain), new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
        content.removeAllViews();
        content.addView(wrap, new FrameLayout.LayoutParams(-1, -1));
    }

    private void set(String key, String value) {
        cfg.set(key, value);
        // The launcher process may have saved other keys meanwhile: write only this one on top of the file.
        Config fresh = Config.open(getContext());
        fresh.set(key, value);
        fresh.save();
    }

    private void option(LinearLayout col, String name, String key, String[] vals, String[] shown, Runnable changed) {
        final LinearLayout[] holder = new LinearLayout[1];
        int i0 = Arrays.asList(vals).indexOf(cfg.get(key));
        holder[0] = row(name, i0 >= 0 ? shown[i0] : cfg.get(key).toUpperCase(), GOLD, () -> {
            int i = Arrays.asList(vals).indexOf(cfg.get(key));
            i = (i + 1) % vals.length;
            set(key, vals[i]);
            ((TextView) holder[0].findViewWithTag("value")).setText(shown[i]);
            if (changed != null) changed.run();
        });
        col.addView(holder[0], new LinearLayout.LayoutParams(-1, -2));
    }

    // ---- screens -----------------------------------------------------------------------------------------

    private void showMain() {
        screen = 0;
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        TextView title = label("PAUSED", 26, BONE);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(10));
        col.addView(title);
        col.addView(menuItem("RESUME", GOLD, host::onResume));
        col.addView(menuItem("TOUCH CONTROLS", BONE, this::showTouch));
        col.addView(menuItem("CAMERA", BONE, this::showCamera));
        col.addView(menuItem("DISPLAY", BONE, this::showDisplay));
        col.addView(menuItem("FPS COUNTER", BONE, this::showFps));
        col.addView(menuItem("PERFORMANCE", BONE, this::showPerf));
        col.addView(menuItem("QUIT TO LAUNCHER", WARN, host::onQuit));
        ScrollView sv = new ScrollView(getContext());
        sv.setVerticalScrollBarEnabled(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
        sv.addView(col, new ViewGroup.LayoutParams(-1, -2));
        FrameLayout wrap = new FrameLayout(getContext());
        wrap.addView(sv, lp);
        content.removeAllViews();
        content.addView(wrap, new FrameLayout.LayoutParams(-1, -1));
        // centre the column vertically when it is shorter than the screen
        col.setMinimumHeight(getResources().getDisplayMetrics().heightPixels);
    }

    private void showTouch() {
        screen = 1;
        LinearLayout c = panel("TOUCH CONTROLS");
        option(c, "TOUCH CONTROLS", "touch_controls", Options.ONOFF, Options.ONOFF_SHOWN, host::onTouchChanged);
        option(c, "HIDE WITH CONTROLLER", "touch_auto", Options.ONOFF, Options.ONOFF_SHOWN, host::onTouchChanged);
        option(c, "OPACITY", "touch_opacity", Options.TOUCH_OPACITY, Options.TOUCH_OPACITY_SHOWN, host::onTouchChanged);
        option(c, "SIZE", "touch_scale", Options.TOUCH_SCALE, Options.TOUCH_SCALE_SHOWN, host::onTouchChanged);
        c.addView(row("EDIT LAYOUT", "", GOLD, host::onEditControls), new LinearLayout.LayoutParams(-1, -2));
        c.addView(row("RESTORE DEFAULT LAYOUT", "", GOLD, () -> {
            host.onResetTouchLayout();
            showTouch();
        }), new LinearLayout.LayoutParams(-1, -2));
        note(c, "EDIT LAYOUT: drag a control to move it, tap one to select it, then change its size and opacity. "
                + "With a controller connected the on-screen controls hide by themselves; touching the screen shows them again.");
        show(c, true);
    }

    private void showCamera() {
        screen = 4;
        LinearLayout c = panel("TOUCH CAMERA");
        Runnable ch = host::onTouchChanged;
        option(c, "SENSITIVITY", "cam_sens", Options.CAM_SENS, Options.CAM_SENS_SHOWN, ch);
        option(c, "HORIZONTAL", "cam_sens_x", Options.CAM_SENS, Options.CAM_SENS_SHOWN, ch);
        option(c, "VERTICAL", "cam_sens_y", Options.CAM_SENS, Options.CAM_SENS_SHOWN, ch);
        option(c, "SMOOTHING", "cam_smooth", Options.ONOFF, Options.ONOFF_SHOWN, ch);
        option(c, "INVERT X", "cam_invert_x", Options.ONOFF, Options.ONOFF_SHOWN, ch);
        option(c, "INVERT Y", "cam_invert_y", Options.ONOFF, Options.ONOFF_SHOWN, ch);
        note(c, "Swiping on empty screen space turns the camera: the faster you swipe, the faster it turns, and it stops "
                + "when your finger stops.");
        show(c, true);
    }

    private void showDisplay() {
        screen = 5;
        LinearLayout c = panel("DISPLAY");
        option(c, "DISPLAY MODE", "display_mode", Options.DISPLAY, Options.DISPLAY_SHOWN, host::onDisplayChanged);
        note(c, "Changes at once. The game draws 16:9: 21:9 and STRETCH scale the finished picture and do not widen "
                + "the game's own camera or menus.");
        show(c, true);
    }

    private void showFps() {
        screen = 2;
        LinearLayout c = panel("FPS COUNTER");
        Runnable ch = host::onFpsChanged;
        option(c, "SHOW COUNTER", "fps_counter", Options.ONOFF, Options.ONOFF_SHOWN, ch);
        option(c, "POSITION", "fps_pos", Options.FPS_POS, Options.FPS_POS_SHOWN, ch);
        option(c, "SIZE", "fps_size", Options.FPS_SIZE, Options.FPS_SIZE_SHOWN, ch);
        option(c, "COLOR", "fps_color", Options.FPS_COLOR, Options.FPS_COLOR_SHOWN, ch);
        option(c, "OPACITY", "fps_alpha", Options.FPS_ALPHA, Options.FPS_ALPHA_SHOWN, ch);
        option(c, "TEXT STYLE", "fps_style", Options.FPS_STYLE, Options.FPS_STYLE_SHOWN, ch);
        option(c, "BACKGROUND", "fps_bg", Options.ONOFF, Options.ONOFF_SHOWN, ch);
        option(c, "REFRESH", "fps_interval", Options.FPS_INTERVAL, Options.FPS_INTERVAL_SHOWN, ch);
        show(c, true);
    }

    private void showPerf() {
        screen = 3;
        LinearLayout c = panel("PERFORMANCE");
        option(c, "FPS LOCK", "fps", Options.FPS, Options.FPS_SHOWN, null);
        option(c, "FRAME PRESENTATION", "present_mode", new String[] {"mailbox", "fifo", "fifo_relaxed", "immediate"},
                new String[] {"MAILBOX", "FIFO", "FIFO RELAXED", "IMMEDIATE"}, null);
        note(c, "These are read when the game starts: they apply the next time you press PLAY. Only 30, 45 and 60 FPS "
                + "are offered because the game's timing cannot run any faster in this port.");
        show(c, true);
    }

    boolean onBack() {
        if (screen != 0) {
            showMain();
            return true;
        }
        return false;
    }
}
