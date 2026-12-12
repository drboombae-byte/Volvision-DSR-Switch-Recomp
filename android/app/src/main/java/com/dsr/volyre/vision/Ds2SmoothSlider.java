package com.dsr.volyre.vision;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;

/**
 * Volvision Studio v3 Silky-Smooth Direct-Tracking Slider:
 *  - True 1:1 finger-to-thumb tracking with smooth initial grab-offset blend-out: NEVER leaves behind on
 *    fast flicks, long swipes, very slow drags, or dragging all the way into negative values!
 *  - Continuous sub-pixel thumb & fill rendering at full refresh rate (zero stair-stepping during slow drags).
 *  - Fixed-width value pill with in-place drawable color mutation (ZERO requestLayout() jank while dragging!).
 *  - Exact − / + micro-step buttons with hold-to-repeat acceleration + double-tap track / tap value pill reset.
 *  - Built-in static timeMs(...) factory for exact millisecond video/audio scrubbing (MM:SS.mmm).
 */
final class Ds2SmoothSlider extends LinearLayout {
    private final DsGlassKit k;
    private final long minVal, maxVal, defVal, microStep;
    private final boolean timeMode;
    private final DsGlassKit.Format fmt;
    private final IntConsumer onIntChange;
    private final LongConsumer onLongChange;
    private final TrackView track;
    private final TextView valView;
    private final GradientDrawable valBg;
    private final Handler repeatHandler = new Handler(Looper.getMainLooper());
    private long curVal;

    Ds2SmoothSlider(Context c, DsGlassKit k, CharSequence label, int min, int max, int value,
                    int defaultValue, DsGlassKit.Format fmt, IntConsumer onChange) {
        this(c, k, label, min, Math.max(min + 1, max), value, defaultValue, 1L, false, fmt, onChange, null);
    }

    /** Creates an exact millisecond-accurate slider (MM:SS.mmm) with -10ms/-1ms/+1ms/+10ms nudges & direct timecode typing! */
    static Ds2SmoothSlider timeMs(Context c, DsGlassKit k, CharSequence label, long minMs, long maxMs,
                                  long valueMs, long defaultMs, LongConsumer onChange) {
        return new Ds2SmoothSlider(c, k, label, minMs, Math.max(minMs + 10L, maxMs),
                valueMs, defaultMs, 10L, true, null, null, onChange);
    }

    private Ds2SmoothSlider(Context c, DsGlassKit k, CharSequence label, long min, long max, long value,
                            long defaultValue, long microStep, boolean timeMode, DsGlassKit.Format fmt,
                            IntConsumer onIntChange, LongConsumer onLongChange) {
        super(c);
        this.k = k;
        this.minVal = min;
        this.maxVal = Math.max(min + 1L, max);
        this.defVal = clampL(defaultValue, this.minVal, this.maxVal);
        this.curVal = clampL(value, this.minVal, this.maxVal);
        this.microStep = Math.max(1L, microStep);
        this.timeMode = timeMode;
        this.fmt = fmt;
        this.onIntChange = onIntChange;
        this.onLongChange = onLongChange;

        setOrientation(VERTICAL);
        setPadding(0, k.dp(3), 0, k.dp(5));

        LinearLayout header = k.rowLayout();
        TextView lbl = k.text(label != null ? label : "", 12f, 1, DsGlassKit.BONE);
        header.addView(lbl, k.weight(1));

        // Fixed-width value pill with reusable GradientDrawable -> ZERO layout passes during fast dragging!
        valBg = k.fill(0x16FFFFFF, 999);
        valView = k.text(formatVal(curVal), 11.5f, 2, DsGlassKit.GOLD_BRIGHT);
        valView.setSingleLine(true);
        valView.setPadding(k.dp(6), k.dp(2), k.dp(6), k.dp(2));
        valView.setBackground(valBg);
        valView.setGravity(Gravity.CENTER);
        valView.setOnClickListener(v -> {
            if (timeMode) promptExactTimeMs(c);
            else setLongValue(defVal, true);
        });
        header.addView(valView, new LinearLayout.LayoutParams(k.dp(timeMode ? 82 : 56), k.dp(22)));
        addView(header, k.match());

        LinearLayout ctrl = k.rowLayout();
        ctrl.setGravity(Gravity.CENTER_VERTICAL);

        if (timeMode) {
            ctrl.addView(makeStepBtn("−10", -10L), new LinearLayout.LayoutParams(k.dp(34), k.dp(26)));
            LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(k.dp(28), k.dp(26));
            m1.leftMargin = k.dp(3);
            ctrl.addView(makeStepBtn("−1", -1L), m1);
        } else {
            ctrl.addView(makeStepBtn("−", -microStep), new LinearLayout.LayoutParams(k.dp(28), k.dp(28)));
        }

        track = new TrackView(c);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(0, k.dp(34), 1f);
        trLp.leftMargin = k.dp(4);
        trLp.rightMargin = k.dp(4);
        ctrl.addView(track, trLp);

        if (timeMode) {
            ctrl.addView(makeStepBtn("+1", 1L), new LinearLayout.LayoutParams(k.dp(28), k.dp(26)));
            LinearLayout.LayoutParams p10 = new LinearLayout.LayoutParams(k.dp(34), k.dp(26));
            p10.leftMargin = k.dp(3);
            ctrl.addView(makeStepBtn("+10", 10L), p10);
        } else {
            ctrl.addView(makeStepBtn("+", microStep), new LinearLayout.LayoutParams(k.dp(28), k.dp(28)));
        }

        addView(ctrl, k.gap(k.match(), 2));
        updateValueVisual();
    }

    int getValue() { return (int) curVal; }
    long getLongValue() { return curVal; }

    void setValue(int v, boolean notify) { setLongValue(v, notify); }

    void setLongValue(long v, boolean notify) {
        long clamped = clampL(v, minVal, maxVal);
        boolean changed = clamped != curVal;
        if (!changed && !notify) return;
        curVal = clamped;
        updateValueVisual();
        track.invalidate();
        if (notify && changed) {
            if (onIntChange != null) onIntChange.accept((int) curVal);
            if (onLongChange != null) onLongChange.accept(curVal);
        }
    }

    static String formatMsPrecise(long ms) {
        if (ms < 0L) ms = 0L;
        long mins = ms / 60000L;
        long secs = (ms / 1000L) % 60L;
        long rem = ms % 1000L;
        return String.format(Locale.ROOT, "%02d:%02d.%03d", mins, secs, rem);
    }

    private void promptExactTimeMs(Context c) {
        EditText et = new EditText(c);
        et.setText(formatMsPrecise(curVal));
        et.setHint("MM:SS.mmm (e.g. 00:05.250)");
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_ACTION_DONE);
        et.setSelection(et.getText().length());
        new AlertDialog.Builder(c)
                .setTitle("Exact Time (MM:SS.mmm)")
                .setView(et)
                .setPositiveButton("Set", (d, w) -> {
                    long parsed = parseTimeMs(et.getText().toString().trim());
                    if (parsed < 0L) {
                        Toast.makeText(c, "Use MM:SS.mmm or seconds (e.g. 12.345)", Toast.LENGTH_SHORT).show();
                    } else {
                        setLongValue(parsed, true);
                    }
                })
                .setNeutralButton("Reset", (d, w) -> setLongValue(defVal, true))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static long parseTimeMs(String raw) {
        if (raw == null || raw.isEmpty()) return -1L;
        try {
            if (raw.contains(":")) {
                String[] parts = raw.split(":");
                long mins = Long.parseLong(parts[0].trim());
                double secs = Double.parseDouble(parts[1].trim());
                return Math.max(0L, mins * 60000L + Math.round(secs * 1000.0));
            }
            double secs = Double.parseDouble(raw);
            return Math.max(0L, Math.round(secs * 1000.0));
        } catch (Throwable t) {
            return -1L;
        }
    }

    private void updateValueVisual() {
        valView.setText(formatVal(curVal));
        boolean isDef = curVal == defVal;
        valView.setTextColor(isDef ? DsGlassKit.DIM : DsGlassKit.GOLD_BRIGHT);
        valBg.setColor(isDef ? 0x16FFFFFF : 0x26DFC07A);
    }

    private String formatVal(long v) {
        if (timeMode) return formatMsPrecise(v);
        return fmt != null ? fmt.text((int) v) : String.valueOf(v);
    }

    private TextView makeStepBtn(String sym, final long delta) {
        final GradientDrawable bg = k.fill(0x1AFFFFFF, 999);
        TextView b = k.text(sym, timeMode ? 10.5f : 14f, 2, DsGlassKit.BONE);
        b.setGravity(Gravity.CENTER);
        b.setBackground(bg);
        final boolean[] holding = {false};
        final int[] ticks = {0};
        final Runnable repeat = new Runnable() {
            @Override public void run() {
                if (!holding[0]) return;
                ticks[0]++;
                long mult = ticks[0] > 18 ? 5L : (ticks[0] > 8 ? 2L : 1L);
                setLongValue(curVal + delta * mult, true);
                repeatHandler.postDelayed(this, 50);
            }
        };
        b.setOnTouchListener((v, e) -> {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                ViewParent p = getParent();
                if (p != null) p.requestDisallowInterceptTouchEvent(true);
                holding[0] = true;
                ticks[0] = 0;
                bg.setColor(0x38DFC07A);
                setLongValue(curVal + delta, true);
                repeatHandler.removeCallbacks(repeat);
                repeatHandler.postDelayed(repeat, 300);
                return true;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                holding[0] = false;
                repeatHandler.removeCallbacks(repeat);
                bg.setColor(0x1AFFFFFF);
                ViewParent p = getParent();
                if (p != null) p.requestDisallowInterceptTouchEvent(false);
                return true;
            }
            return true;
        });
        return b;
    }

    private static long clampL(long v, long lo, long hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private final class TrackView extends View {
        private final Paint trackP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tickP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint haloP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF fillRect = new RectF();

        private boolean dragging = false;
        private boolean horizontalLocked = false;
        private float downX, downY;
        private float grabOffsetX = 0f;
        private double visualFrac = -1.0;
        private long lastTapMs = 0L;

        TrackView(Context c) {
            super(c);
            trackP.setColor(0x2AFFFFFF);
            tickP.setColor(0x66FFFFFF);
            haloP.setColor(0x3CF3D99B);
            thumbP.setColor(DsGlassKit.GOLD_BRIGHT);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (w > 0) {
                fillP.setShader(new LinearGradient(0, 0, w, 0,
                        new int[] {0xFFC99949, 0xFFF3D99B},
                        null, Shader.TileMode.CLAMP));
            }
        }

        private float thumbPosX(float w) {
            float pad = k.dp(11);
            float usable = Math.max(1f, w - pad * 2f);
            double span = (double) (maxVal - minVal);
            double frac = (horizontalLocked && visualFrac >= 0.0) ? visualFrac : ((curVal - minVal) / span);
            return (float) (pad + frac * usable);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float pad = k.dp(11);
            float usable = Math.max(1f, w - pad * 2f);
            float cy = h * 0.5f;
            float th = k.dp(4);
            float r = th * 0.5f;

            trackRect.set(pad, cy - r, w - pad, cy + r);
            c.drawRoundRect(trackRect, r, r, trackP);

            double span = (double) (maxVal - minVal);
            float thumbX = thumbPosX(w);

            if (!timeMode && minVal < 0 && maxVal > 0) {
                float zeroX = (float) (pad + (-minVal / span) * usable);
                c.drawCircle(zeroX, cy, k.dp(3), tickP);
                fillRect.set(Math.min(zeroX, thumbX), cy - r, Math.max(zeroX, thumbX), cy + r);
                c.drawRoundRect(fillRect, r, r, fillP);
            } else {
                fillRect.set(pad, cy - r, thumbX, cy + r);
                c.drawRoundRect(fillRect, r, r, fillP);
            }

            if (horizontalLocked) {
                c.drawCircle(thumbX, cy, k.dp(12), haloP);
            }
            c.drawCircle(thumbX, cy, k.dp(horizontalLocked ? 7.8f : 6.5f), thumbP);
        }

        private void applyDirectX(float x, float pad, float usable, double span) {
            // Smoothly blend initial grab offset to 0 over 18dp of drag so thumb NEVER leaves behind at min/max!
            float blend = Math.max(0f, 1f - Math.abs(x - downX) / Math.max(1f, k.dp(18)));
            float effX = x - grabOffsetX * blend;
            double frac = (effX - pad) / usable;
            if (frac < 0.0) frac = 0.0;
            if (frac > 1.0) frac = 1.0;
            visualFrac = frac;
            long nextVal = Math.round(minVal + frac * span);
            setLongValue(nextVal, true);
            invalidate();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float w = getWidth();
            float pad = k.dp(11);
            float usable = Math.max(1f, w - pad * 2f);
            double span = (double) (maxVal - minVal);
            int act = e.getActionMasked();

            if (act == MotionEvent.ACTION_DOWN) {
                long now = SystemClock.uptimeMillis();
                if (now - lastTapMs < 280L && Math.abs(e.getX() - downX) < k.dp(24)) {
                    lastTapMs = 0L;
                    visualFrac = -1.0;
                    setLongValue(defVal, true);
                    dragging = false;
                    horizontalLocked = false;
                    return true;
                }
                lastTapMs = now;
                dragging = true;
                downX = e.getX();
                downY = e.getY();

                // Grabbing near the thumb locks immediately so even a super-fast flick into minus is never dropped!
                float thumbX = thumbPosX(w);
                if (Math.abs(downX - thumbX) <= k.dp(28)) {
                    horizontalLocked = true;
                    grabOffsetX = downX - thumbX;
                    visualFrac = (curVal - minVal) / span;
                    ViewParent p = getParent();
                    if (p != null) p.requestDisallowInterceptTouchEvent(true);
                } else {
                    horizontalLocked = false;
                    grabOffsetX = 0f;
                    visualFrac = -1.0;
                }
                invalidate();
                return true;
            }

            if (act == MotionEvent.ACTION_MOVE && dragging) {
                float x = e.getX();
                float y = e.getY();
                float totalDx = Math.abs(x - downX);
                float totalDy = Math.abs(y - downY);

                if (!horizontalLocked) {
                    if (totalDy > k.dp(14) && totalDy > totalDx * 1.6f) {
                        dragging = false;
                        visualFrac = -1.0;
                        invalidate();
                        ViewParent p = getParent();
                        if (p != null) p.requestDisallowInterceptTouchEvent(false);
                        return false;
                    }
                    if (totalDx > k.dp(3)) {
                        horizontalLocked = true;
                        grabOffsetX = 0f;
                        ViewParent p = getParent();
                        if (p != null) p.requestDisallowInterceptTouchEvent(true);
                        applyDirectX(x, pad, usable, span);
                        return true;
                    }
                    return true;
                }

                // Direct 1:1 tracking — impossible to leave behind at ANY speed (fast, slow, or deep minus)!
                applyDirectX(x, pad, usable, span);
                return true;
            }

            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (act == MotionEvent.ACTION_UP && dragging && !horizontalLocked) {
                    double frac = Math.max(0.0, Math.min(1.0, (e.getX() - pad) / usable));
                    visualFrac = -1.0;
                    setLongValue(Math.round(minVal + frac * span), true);
                }
                dragging = false;
                horizontalLocked = false;
                visualFrac = -1.0;
                ViewParent p = getParent();
                if (p != null) p.requestDisallowInterceptTouchEvent(false);
                invalidate();
                return true;
            }
            return true;
        }
    }
}
