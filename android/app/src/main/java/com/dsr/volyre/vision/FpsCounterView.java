package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;

/**
 * Frame rate counter drawn over the game. The value is the number of game frames the native runtime counted
 * (GameActivity.sFrames), averaged over the refresh interval. Position, size, colour, opacity, style, background
 * and interval come from settings.txt (fps_* keys).
 */
final class FpsCounterView extends View {
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean enabled, background, shadow;
    private int interval = 500;
    private String pos = "tr";
    private float alpha = 0.9f;
    private float padPx, marginPx;
    private int safeL, safeT, safeR, safeB;

    private long lastFrames = -1, lastTime;
    private String shown = "-- FPS";
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            sample();
            if (enabled) postDelayed(this, interval);
        }
    };

    FpsCounterView(Context c) {
        super(c);
        setFocusable(false);
        setClickable(false);
        padPx = 6 * getResources().getDisplayMetrics().density;
        marginPx = 10 * getResources().getDisplayMetrics().density;
    }

    /** Re-reads every fps_* option; safe to call at any time (also from the in-game menu). */
    void apply(Config cfg) {
        enabled = cfg.getBool("fps_counter");
        pos = cfg.get("fps_pos");
        interval = Math.max(100, cfg.getInt("fps_interval", 500));
        alpha = Math.max(0.2f, Math.min(1f, cfg.getInt("fps_alpha", 90) / 100f));
        background = cfg.getBool("fps_bg");
        String style = cfg.get("fps_style");
        shadow = style.equals("shadow");
        Typeface tf = style.equals("mono") ? Typeface.MONOSPACE
                : Typeface.create("serif", style.equals("bold") ? Typeface.BOLD : Typeface.NORMAL);
        text.setTypeface(tf);
        text.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, Math.max(8, cfg.getInt("fps_size", 16)),
                getResources().getDisplayMetrics()));
        text.setColor(0xFF000000 | Options.colorOf(cfg.get("fps_color")));
        text.setAlpha((int) (alpha * 255));
        text.setLetterSpacing(0.04f);
        box.setColor(0xFF000000);
        box.setAlpha((int) (alpha * 150));
        removeCallbacks(tick);
        lastFrames = -1;
        setVisibility(enabled ? VISIBLE : GONE);
        if (enabled && isAttachedToWindow()) post(tick);
        invalidate();
    }

    void setSafeInsets(int l, int t, int r, int b) {
        safeL = l;
        safeT = t;
        safeR = r;
        safeB = b;
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (enabled) post(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    /** Called while the game is paused so the counter does not report a false drop after resuming. */
    void resetBaseline() {
        lastFrames = -1;
    }

    private void sample() {
        // Frames and the time they were counted come from the native side together (sFramesNs): dividing by that time,
        // not by this timer's, means the irregular polling can no longer show a false drop (30 fps reading 16).
        final long ns = GameActivity.sFramesNs;
        final long frames = GameActivity.sFrames;
        if (GameActivity.sPaused) {
            lastFrames = -1;
            return;
        }
        if (ns == 0 || ns == lastTime) return;  // nothing new yet
        if (lastFrames >= 0 && ns > lastTime && frames >= lastFrames) {
            final double secs = (ns - lastTime) / 1e9;
            if (secs < 0.2) return;  // too short a window to be accurate: keep counting
            final int fps = (int) Math.round((frames - lastFrames) / secs);
            shown = Math.max(0, Math.min(999, fps)) + " FPS";
            invalidate();
        }
        lastFrames = frames;
        lastTime = ns;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!enabled) return;
        final float tw = text.measureText(shown);
        final Paint.FontMetrics fm = text.getFontMetrics();
        final float th = fm.descent - fm.ascent;
        final float bw = tw + 2 * padPx, bh = th + padPx;
        final float left, top;
        final int w = getWidth(), h = getHeight();
        if (pos.startsWith("t")) top = safeT + marginPx;
        else top = h - safeB - marginPx - bh;
        if (pos.endsWith("l")) left = safeL + marginPx;
        else if (pos.endsWith("r")) left = w - safeR - marginPx - bw;
        else left = (w - bw) / 2f;
        if (background) c.drawRoundRect(left, top, left + bw, top + bh, padPx, padPx, box);
        final float x = left + padPx, y = top + padPx / 2f - fm.ascent;
        if (shadow) {
            final int keep = text.getColor();
            text.setColor(0xFF000000);
            text.setAlpha((int) (alpha * 255));
            c.drawText(shown, x + 2, y + 2, text);
            text.setColor(keep);
            text.setAlpha((int) (alpha * 255));
        }
        c.drawText(shown, x, y, text);
    }
}
