package com.dsr.volyre.vision;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Volvision Five × Dark Souls Smooth Borderless Glass Design System:
 *  - Pure animated Aurora multi-radial dark gradient backdrop (no static image).
 *  - Fixed-height scrollable glass panels with dynamic top/bottom inner scroll shadows & fading edges
 *    (matching Volvision Five Recomp so long option lists glide cleanly without awkward hard clipping).
 *  - Crisp 24dp vector Canvas icons.
 */
final class DsGlassKit {
    static final int BG = 0xFF060912;
    static final int PANEL_TOP = 0x1EFFFFFF;
    static final int PANEL_BOT = 0x0BFFFFFF;
    static final int PANEL_SOLID = 0xF5111624;
    static final int PANEL = 0x1AFFFFFF;
    static final int BORDER = 0x00000000;
    static final int BORDER_SOFT = 0x00000000;
    static final int GOLD = 0xFFDFC07A;
    static final int GOLD_BRIGHT = 0xFFF3D99B;
    static final int ACCENT2 = 0xFF4ED4C6;
    static final int BONE = 0xFFF2F4F8;
    static final int DIM = 0x99D8DFEE;
    static final int INK = 0xFF080C16;
    static final int EMBER = 0xFFFF756B;
    static final int OK = 0xFF5EE3A4;
    static final int CYAN = 0xFF53CCE8;

    static final int ICON_HOME = 0, ICON_SETTINGS = 1, ICON_CONTROLS = 2, ICON_CAPTURES = 3, ICON_ABOUT = 4,
            ICON_PLAY = 5, ICON_CAMERA = 6, ICON_RECORD = 7, ICON_EDIT = 8, ICON_QUIT = 9;

    interface Format { String text(int value); }
    static final Format PERCENT = v -> v + "%";

    final Context ctx;
    final float density;
    final Typeface serif = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    final Typeface serifBold = Typeface.create("sans-serif", Typeface.BOLD);
    final Typeface sans = Typeface.create("sans-serif", Typeface.NORMAL);
    final Typeface sansMed = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    DsGlassKit(Context ctx) {
        this.ctx = ctx;
        this.density = ctx.getResources().getDisplayMetrics().density;
    }

    int dp(float v) { return Math.round(v * density); }
    float px(float v) { return v * density; }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout rowLayout() {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }

    LinearLayout.LayoutParams gap(LinearLayout.LayoutParams lp, int topDp) {
        lp.topMargin = dp(topDp);
        return lp;
    }

    GradientDrawable glass(float radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {PANEL_TOP, PANEL_BOT});
        d.setCornerRadius(px(radiusDp));
        return d;
    }

    GradientDrawable fill(int color, int radiusDp, int unusedStroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(px(radiusDp));
        return d;
    }

    GradientDrawable fill(int color, int radiusDp) {
        return fill(color, radiusDp, 0);
    }

    GradientDrawable accentGrad(float radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {GOLD_BRIGHT, GOLD});
        d.setCornerRadius(px(radiusDp));
        return d;
    }

    RippleDrawable glassState(int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), glass(radiusDp), fill(0xFFFFFFFF, radiusDp));
    }

    RippleDrawable goldState(int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x38000000), accentGrad(radiusDp), fill(0xFFFFFFFF, radiusDp));
    }

    RippleDrawable clearState() {
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), fill(0x00000000, 12), fill(0xFFFFFFFF, 12));
    }

    TextView title(CharSequence s, float sp) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTypeface(serifBold);
        t.setTextColor(BONE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setLetterSpacing(0.02f);
        return t;
    }

    TextView section(CharSequence s) {
        TextView t = new TextView(ctx);
        t.setText(s.toString().toUpperCase(Locale.ROOT));
        t.setTypeface(serifBold);
        t.setTextColor(GOLD_BRIGHT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        t.setLetterSpacing(0.10f);
        t.setPadding(0, dp(10), 0, dp(4));
        return t;
    }

    TextView text(CharSequence s, float sp, int weightLevel, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(weightLevel >= 2 ? serifBold : (weightLevel == 1 ? sansMed : sans));
        return t;
    }

    TextView note(CharSequence s, int topDp) {
        TextView t = text(s, 11.5f, 0, DIM);
        t.setPadding(0, dp(topDp), 0, dp(2));
        return t;
    }

    TextView chip(CharSequence s, int accentColor) {
        TextView t = text(s, 11f, 1, accentColor);
        t.setSingleLine(true);
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        int bg = (accentColor & 0x00FFFFFF) | 0x24000000;
        t.setBackground(fill(bg, 999));
        return t;
    }

    TextView button(CharSequence label, boolean primary, Runnable click) {
        TextView b = text(label, 13f, primary ? 2 : 1, primary ? INK : BONE);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setMinHeight(dp(40));
        b.setBackground(primary ? goldState(14) : glassState(14));
        clickable(b, click);
        return b;
    }

    void clickable(View v, final Runnable run) {
        if (run == null) return;
        v.setClickable(true);
        v.setFocusable(true);
        v.setOnClickListener(view -> run.run());
    }

    static final class Panel {
        final LinearLayout card;
        final LinearLayout body;
        Panel(LinearLayout card, LinearLayout body) { this.card = card; this.body = body; }
    }

    /** Standard auto-height glass card (for stacked sections inside a scroll column). */
    Panel panel(CharSequence heading) {
        LinearLayout card = column();
        card.setBackground(glass(18));
        card.setPadding(dp(15), dp(13), dp(15), dp(13));
        if (heading != null && heading.length() > 0) {
            TextView h = text(heading.toString().toUpperCase(Locale.ROOT), 11f, 2, GOLD_BRIGHT);
            h.setLetterSpacing(0.10f);
            h.setPadding(0, 0, 0, dp(8));
            card.addView(h, match());
        }
        LinearLayout body = column();
        card.addView(body, match());
        return new Panel(card, body);
    }

    /**
     * Volvision Five style fixed-height scrollable glass card:
     * card frame stays anchored while options glide inside with soft top/bottom scroll shadows & fading edge.
     */
    Panel scrollPanel(CharSequence heading) {
        LinearLayout card = column();
        card.setBackground(glass(20));
        card.setPadding(dp(15), dp(13), dp(10), dp(10));
        if (heading != null && heading.length() > 0) {
            TextView h = text(heading.toString().toUpperCase(Locale.ROOT), 11f, 2, GOLD_BRIGHT);
            h.setLetterSpacing(0.10f);
            h.setPadding(0, 0, dp(5), dp(6));
            card.addView(h, match());
        }
        LinearLayout body = column();
        body.setPadding(0, dp(2), dp(6), dp(8));
        FrameLayout scroller = wrapScrollWithShadows(body);
        card.addView(scroller, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return new Panel(card, body);
    }

    /** Exact Volvision Five Recomp transparent alpha fading-edge ScrollView (zero dark shadow bars!). */
    /** Finds the first ScrollView inside a container and returns its current scrollY. */
    static int captureHostScrollY(ViewGroup host) {
        ScrollView sv = findFirstScrollView(host);
        return sv != null ? sv.getScrollY() : 0;
    }

    private static ScrollView findFirstScrollView(View v) {
        if (v instanceof ScrollView) return (ScrollView) v;
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                ScrollView r = findFirstScrollView(vg.getChildAt(i));
                if (r != null) return r;
            }
        }
        return null;
    }

    /** Restores exact scrollY synchronously before first pre-draw so rebuilding a panel NEVER jumps to top! */
    static void lockScrollY(final ScrollView sv, final int keepY) {
        if (sv == null || keepY <= 0) return;
        sv.setScrollY(keepY);
        sv.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                sv.getViewTreeObserver().removeOnPreDrawListener(this);
                View child = sv.getChildCount() > 0 ? sv.getChildAt(0) : null;
                int maxY = child != null ? Math.max(0, child.getHeight() - sv.getHeight()) : keepY;
                sv.setScrollY(Math.max(0, Math.min(keepY, maxY)));
                return true;
            }
        });
    }

    ScrollView wrapScrollWithShadows(View content) {
        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(true);
        sv.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setFadingEdgeLength(dp(18));
        sv.setVerticalFadingEdgeEnabled(true);
        sv.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /** Two full-height Volvision Five scroll panels side-by-side. */
    LinearLayout twoScrollCols(Panel left, Panel right) {
        LinearLayout row = rowLayout();
        row.setGravity(Gravity.TOP);
        row.addView(left.card, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        rlp.leftMargin = dp(10);
        row.addView(right.card, rlp);
        return row;
    }

    LinearLayout row(CharSequence label, CharSequence sub, View control) {
        LinearLayout r = rowLayout();
        r.setPadding(0, dp(6), 0, dp(6));
        r.setMinimumHeight(dp(40));
        LinearLayout txt = column();
        TextView lbl = text(label, 13.5f, 1, BONE);
        lbl.setSingleLine(true);
        lbl.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(lbl, match());
        if (sub != null && sub.length() > 0) {
            TextView sb = text(sub, 11f, 0, DIM);
            sb.setMaxLines(2);
            txt.addView(sb, match());
        }
        r.addView(txt, weight(1));
        if (control != null) {
            LinearLayout.LayoutParams lp = wrap();
            lp.leftMargin = dp(12);
            r.addView(control, lp);
        }
        return r;
    }

    LinearLayout stacked(CharSequence label, CharSequence sub, View control) {
        LinearLayout r = column();
        r.setPadding(0, dp(6), 0, dp(6));
        r.addView(text(label, 13.5f, 1, BONE), match());
        if (sub != null && sub.length() > 0) r.addView(text(sub, 11f, 0, DIM), match());
        r.addView(control, gap(match(), 6));
        return r;
    }

    TextView toggle(final boolean initial, final IntConsumer onChange) {
        final boolean[] state = {initial};
        final TextView t = text(initial ? Strings.tr("ON") : Strings.tr("OFF"), 11.5f, 2, initial ? INK : DIM);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(52));
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        Runnable paint = () -> {
            t.setText(state[0] ? Strings.tr("ON") : Strings.tr("OFF"));
            t.setTextColor(state[0] ? INK : DIM);
            t.setBackground(state[0] ? accentGrad(999) : fill(0x1EFFFFFF, 999));
        };
        paint.run();
        clickable(t, () -> {
            state[0] = !state[0];
            paint.run();
            if (onChange != null) onChange.accept(state[0] ? 1 : 0);
        });
        return t;
    }

    View chooserRow(final String label, String sub, String shortVal, final String[] options, final int selected,
                    final Runnable openOverlay) {
        LinearLayout pill = rowLayout();
        pill.setPadding(dp(11), dp(6), dp(9), dp(6));
        pill.setBackground(fill(0x20FFFFFF, 999));
        TextView v = text(shortVal, 12f, 1, GOLD_BRIGHT);
        v.setSingleLine(true);
        v.setMaxWidth(dp(118));
        v.setEllipsize(TextUtils.TruncateAt.END);
        pill.addView(v, wrap());
        TextView chev = text(" ▾", 11f, 1, DIM);
        pill.addView(chev, wrap());
        LinearLayout r = row(label, sub, pill);
        r.setBackground(clearState());
        clickable(r, openOverlay);
        return r;
    }

    LinearLayout slider(final int min, final int max, int value, final Format fmt, final IntConsumer onChange) {
        LinearLayout r = rowLayout();
        final SeekBar sb = new SeekBar(ctx);
        sb.setMax(Math.max(1, max - min));
        sb.setProgress(Math.max(0, Math.min(max - min, value - min)));
        sb.setThumbTintList(ColorStateList.valueOf(GOLD_BRIGHT));
        sb.setProgressTintList(ColorStateList.valueOf(GOLD));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(0x28FFFFFF));
        sb.setPadding(dp(10), dp(8), dp(10), dp(8));
        final TextView val = text(fmt != null ? fmt.text(value) : String.valueOf(value), 12f, 1, GOLD_BRIGHT);
        val.setMinWidth(dp(48));
        val.setGravity(Gravity.END);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                val.setText(fmt != null ? fmt.text(v) : String.valueOf(v));
                if (fromUser && onChange != null) onChange.accept(v);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {
                if (seekBar.getParent() != null) seekBar.getParent().requestDisallowInterceptTouchEvent(true);
            }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                if (seekBar.getParent() != null) seekBar.getParent().requestDisallowInterceptTouchEvent(false);
            }
        });
        r.addView(sb, weight(1));
        r.addView(val, wrap());
        return r;
    }

    /** Precision Volvision Studio slider with fine-scrubbing, double-tap reset & -/+ micro-step buttons. */
    Ds2SmoothSlider studioSlider(CharSequence label, int min, int max, int value, int defaultValue,
                                 Format fmt, IntConsumer onChange) {
        return new Ds2SmoothSlider(ctx, this, label, min, max, value, defaultValue, fmt, onChange);
    }

    /** Exact Volvision Five Recomp shared frosted capsule tab bar with LIVE moving active pill & auto-center scroll. */
    HorizontalScrollView tabs(String[] names, int selected, final IntConsumer pick) {
        final HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setHorizontalFadingEdgeEnabled(true);
        hsv.setFadingEdgeLength(dp(16));
        final LinearLayout row = rowLayout();
        row.setBackground(fill(0x1AFFFFFF, 999));
        row.setPadding(dp(3), dp(3), dp(3), dp(3));
        final TextView[] items = new TextView[names.length];
        final int[] active = {Math.max(0, Math.min(names.length - 1, selected))};

        final Runnable paintTabs = () -> {
            for (int j = 0; j < items.length; j++) {
                boolean on = j == active[0];
                items[j].setTextColor(on ? INK : 0xBFE4E9F2);
                items[j].setTypeface(on ? serifBold : sansMed);
                items[j].setBackground(on ? fill(0xF2FFFFFF, 999) : clearState());
            }
            if (items.length > 0 && active[0] >= 0 && active[0] < items.length) {
                final TextView selView = items[active[0]];
                hsv.post(() -> {
                    int scrollTo = selView.getLeft() - (hsv.getWidth() - selView.getWidth()) / 2;
                    hsv.smoothScrollTo(Math.max(0, scrollTo), 0);
                });
            }
        };

        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = text(names[i], 12.5f, i == active[0] ? 2 : 1, i == active[0] ? INK : 0xBFE4E9F2);
            t.setSingleLine(true);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(32));
            t.setPadding(dp(14), dp(6), dp(14), dp(6));
            items[i] = t;
            clickable(t, () -> {
                if (active[0] != idx) {
                    active[0] = idx;
                    paintTabs.run();
                }
                if (pick != null) pick.accept(idx);
            });
            row.addView(t, wrap());
        }
        hsv.addView(row);
        paintTabs.run();
        return hsv;
    }

    /** Compact gold-tinted nested sub-tab bar for Volvision Studio sub-sections & hub filters. */
    HorizontalScrollView subTabs(String[] names, int selected, final IntConsumer pick) {
        final HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setHorizontalFadingEdgeEnabled(true);
        hsv.setFadingEdgeLength(dp(14));
        final LinearLayout row = rowLayout();
        row.setPadding(dp(1), dp(1), dp(1), dp(1));
        final TextView[] items = new TextView[names.length];
        final int[] active = {Math.max(0, Math.min(names.length - 1, selected))};

        final Runnable paintTabs = () -> {
            for (int j = 0; j < items.length; j++) {
                boolean on = j == active[0];
                items[j].setTextColor(on ? GOLD_BRIGHT : DIM);
                items[j].setTypeface(on ? serifBold : sansMed);
                items[j].setBackground(on ? fill(0x34DFC07A, 999) : fill(0x12FFFFFF, 999));
            }
            if (items.length > 0 && active[0] >= 0 && active[0] < items.length) {
                final TextView selView = items[active[0]];
                hsv.post(() -> {
                    int scrollTo = selView.getLeft() - (hsv.getWidth() - selView.getWidth()) / 2;
                    hsv.smoothScrollTo(Math.max(0, scrollTo), 0);
                });
            }
        };

        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView t = text(names[i], 11.5f, i == active[0] ? 2 : 1, i == active[0] ? GOLD_BRIGHT : DIM);
            t.setSingleLine(true);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(27));
            t.setPadding(dp(11), dp(4), dp(11), dp(4));
            items[i] = t;
            clickable(t, () -> {
                if (active[0] != idx) {
                    active[0] = idx;
                    paintTabs.run();
                }
                if (pick != null) pick.accept(idx);
            });
            LinearLayout.LayoutParams lp = wrap();
            if (i > 0) lp.leftMargin = dp(5);
            row.addView(t, lp);
        }
        hsv.addView(row);
        paintTabs.run();
        return hsv;
    }

    /** Frosted glass context action sheet (used for long-press menus on Studio photos, videos & audio). */
    void showActionSheet(final FrameLayout overlayHost, String heading, String subText,
                         String[] labels, boolean[] dangerFlags, final IntConsumer pick) {
        final FrameLayout scrim = new FrameLayout(ctx);
        scrim.setBackgroundColor(0xB404070E);
        scrim.setClickable(true);
        Runnable close = () -> overlayHost.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        LinearLayout card = column();
        card.setBackground(fill(PANEL_SOLID, 20));
        card.setPadding(dp(16), dp(14), dp(16), dp(12));
        card.setClickable(true);

        TextView head = title(heading, 15f);
        head.setSingleLine(true);
        head.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        card.addView(head, match());
        if (subText != null && !subText.isEmpty()) {
            TextView sub = text(subText, 11.5f, 0, DIM);
            sub.setPadding(0, dp(2), 0, dp(8));
            card.addView(sub, match());
        }

        LinearLayout list = column();
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean isDanger = dangerFlags != null && i < dangerFlags.length && dangerFlags[i];
            LinearLayout item = rowLayout();
            item.setPadding(dp(12), dp(10), dp(12), dp(10));
            item.setBackground(isDanger ? fill(0x1EFF756B, 10) : clearState());
            TextView t = text(labels[i], 13f, isDanger ? 2 : 1, isDanger ? EMBER : BONE);
            item.addView(t, weight(1));
            clickable(item, () -> {
                close.run();
                if (pick != null) pick.accept(idx);
            });
            list.addView(item, gap(match(), 3));
        }

        ScrollView scroller = wrapScrollWithShadows(list);
        int maxH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.62f);
        card.addView(scroller, gap(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 4));
        scroller.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t > maxH) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                lp.height = maxH;
                v.setLayoutParams(lp);
            }
        });

        int w = Math.min(dp(360), Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.56f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void showPicker(final FrameLayout overlayHost, String titleText, String[] options, int selected, final IntConsumer pick) {
        final FrameLayout scrim = new FrameLayout(ctx);
        scrim.setBackgroundColor(0xA804070E);
        scrim.setClickable(true);
        Runnable close = () -> overlayHost.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        LinearLayout card = column();
        card.setBackground(fill(PANEL_SOLID, 20));
        card.setPadding(dp(18), dp(16), dp(18), dp(14));
        card.setClickable(true);
        card.addView(title(titleText, 16f), match());

        LinearLayout list = column();
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            boolean on = i == selected;
            LinearLayout item = rowLayout();
            item.setPadding(dp(12), dp(10), dp(12), dp(10));
            item.setBackground(on ? fill(0x28DFC07A, 12) : clearState());
            TextView t = text(options[i], 13f, on ? 2 : 1, on ? GOLD_BRIGHT : BONE);
            item.addView(t, weight(1));
            if (on) item.addView(text("✓", 13f, 2, GOLD_BRIGHT), wrap());
            clickable(item, () -> {
                close.run();
                if (pick != null) pick.accept(idx);
            });
            list.addView(item, gap(match(), 3));
        }
        FrameLayout scroller = wrapScrollWithShadows(list);
        int maxH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.65f);
        card.addView(scroller, gap(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 10));
        scroller.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t > maxH) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                lp.height = maxH;
                v.setLayoutParams(lp);
            }
        });

        int w = Math.min(dp(420), Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.64f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void showDialog(final FrameLayout overlayHost, String heading, String message,
                    String posLabel, final Runnable posRun, String negLabel, final Runnable negRun) {
        final FrameLayout scrim = new FrameLayout(ctx);
        scrim.setBackgroundColor(0xB404070E);
        scrim.setClickable(true);
        Runnable close = () -> overlayHost.removeView(scrim);

        LinearLayout card = column();
        card.setBackground(fill(PANEL_SOLID, 20));
        card.setPadding(dp(20), dp(18), dp(20), dp(16));
        card.setClickable(true);
        card.addView(title(heading, 17f), match());
        TextView msg = text(message, 13f, 0, BONE);
        msg.setPadding(0, dp(10), 0, dp(16));
        card.addView(msg, match());

        LinearLayout btns = rowLayout();
        btns.setGravity(Gravity.END);
        if (negLabel != null) {
            btns.addView(button(negLabel, false, () -> { close.run(); if (negRun != null) negRun.run(); }), wrap());
        }
        if (posLabel != null) {
            LinearLayout.LayoutParams plp = wrap();
            if (negLabel != null) plp.leftMargin = dp(8);
            btns.addView(button(posLabel, true, () -> { close.run(); if (posRun != null) posRun.run(); }), plp);
        }
        card.addView(btns, match());

        int w = Math.min(dp(440), Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.68f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    static final String EXIT_DIALOG_TAG = "vv_studio_exit_confirm";

    /** Frosted-glass Exit Confirmation Dialog for Video, Photo & Audio Studio (prevents accidental back exits). */
    void showStudioExitDialog(final FrameLayout overlayHost, String heading, String message,
                              String saveLabel, final Runnable onSaveAndExit,
                              String discardLabel, final Runnable onDiscard) {
        if (overlayHost == null) return;
        for (int i = overlayHost.getChildCount() - 1; i >= 0; i--) {
            if (EXIT_DIALOG_TAG.equals(overlayHost.getChildAt(i).getTag())) {
                overlayHost.removeViewAt(i);
                return;
            }
        }
        final FrameLayout scrim = new FrameLayout(ctx);
        scrim.setTag(EXIT_DIALOG_TAG);
        scrim.setBackgroundColor(0xC204070E);
        scrim.setClickable(true);
        final Runnable dismiss = () -> overlayHost.removeView(scrim);
        scrim.setOnClickListener(v -> dismiss.run());

        LinearLayout card = column();
        card.setBackground(fill(PANEL_SOLID, 20));
        card.setPadding(dp(20), dp(18), dp(20), dp(16));
        card.setClickable(true);
        card.addView(title(heading, 17f), match());
        TextView msg = text(message, 13f, 0, BONE);
        msg.setPadding(0, dp(8), 0, dp(14));
        card.addView(msg, match());

        if (saveLabel != null && onSaveAndExit != null) {
            TextView saveBtn = button(saveLabel, true, () -> { dismiss.run(); onSaveAndExit.run(); });
            Ds2StudioIcons.setLeftIcon(this, saveBtn, "check", INK, 14);
            card.addView(saveBtn, match());
        }

        LinearLayout btns = rowLayout();
        TextView keepBtn = button("Keep Editing", saveLabel == null || onSaveAndExit == null, dismiss);
        btns.addView(keepBtn, weight(1));
        TextView discBtn = button(discardLabel != null ? discardLabel : "Discard & Exit", false,
                () -> { dismiss.run(); if (onDiscard != null) onDiscard.run(); });
        discBtn.setTextColor(EMBER);
        LinearLayout.LayoutParams dlp = weight(1);
        dlp.leftMargin = dp(8);
        btns.addView(discBtn, dlp);
        card.addView(btns, gap(match(), saveLabel != null && onSaveAndExit != null ? 8 : 2));

        int w = Math.min(dp(430), Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.68f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scrim.bringToFront();
    }

    static void immersiveLandscape(Activity a) {
        if (a == null || a.getWindow() == null) return;
        try { a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE); } catch (Throwable ignored) { }
        a.getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams p = a.getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            a.getWindow().setAttributes(p);
        }
    }

    static final class Aurora extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final long start = SystemClock.uptimeMillis();
        private LinearGradient baseGrad;
        private final RadialGradient[] blobs = new RadialGradient[3];
        private final Matrix m = new Matrix();
        private boolean running = true;
        private long quietUntil = 0;
        private final Runnable wake = this::invalidate;

        Aurora(Context c) { super(c); }

        void setRunning(boolean on) { running = on; if (on) invalidate(); }

        void poke() {
            quietUntil = SystemClock.uptimeMillis() + 2000;
            removeCallbacks(wake);
            postDelayed(wake, 2100);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            baseGrad = new LinearGradient(0, 0, w * 0.55f, h, 0xFF060913, 0xFF101325, Shader.TileMode.CLAMP);
            blobs[0] = blobs[1] = blobs[2] = null;
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (baseGrad == null) onSizeChanged(w, h, 0, 0);
            paint.setShader(baseGrad);
            c.drawRect(0, 0, w, h, paint);

            float t = (SystemClock.uptimeMillis() - start) / 1000f;
            float big = Math.max(w, h);
            drawBlob(c, 0, w * (0.16f + 0.05f * (float) Math.sin(t * 0.14)), h * (0.22f + 0.06f * (float) Math.cos(t * 0.11)),
                    big * 0.55f, 0x2ADFC07A);
            drawBlob(c, 1, w * (0.82f + 0.06f * (float) Math.cos(t * 0.10)), h * (0.28f + 0.07f * (float) Math.sin(t * 0.13)),
                    big * 0.52f, 0x224ED4C6);
            drawBlob(c, 2, w * (0.50f + 0.07f * (float) Math.sin(t * 0.08)), h * (0.85f + 0.05f * (float) Math.cos(t * 0.09)),
                    big * 0.58f, 0x246C5CE7);
            paint.setShader(null);

            if (running && SystemClock.uptimeMillis() >= quietUntil) {
                postInvalidateDelayed(48);
            }
        }

        private void drawBlob(Canvas c, int idx, float cx, float cy, float r, int color) {
            if (blobs[idx] == null) {
                blobs[idx] = new RadialGradient(0, 0, r, new int[] {color, 0x00000000}, null, Shader.TileMode.CLAMP);
            }
            m.setTranslate(cx, cy);
            blobs[idx].setLocalMatrix(m);
            paint.setShader(blobs[idx]);
            c.drawCircle(cx, cy, r, paint);
        }
    }

    static final class Icon extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int kind, color;

        Icon(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            this.color = color;
        }

        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            c.save();
            c.translate((getWidth() - s) * 0.5f, (getHeight() - s) * 0.5f);
            c.scale(s / 24f, s / 24f);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.9f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            path.reset();
            switch (kind) {
                case ICON_HOME:
                    path.moveTo(4, 11); path.lineTo(12, 4); path.lineTo(20, 11);
                    path.moveTo(6.5f, 9.5f); path.lineTo(6.5f, 20); path.lineTo(17.5f, 20); path.lineTo(17.5f, 9.5f);
                    c.drawPath(path, p);
                    break;
                case ICON_SETTINGS:
                    c.drawLine(4, 7, 20, 7, p); c.drawLine(4, 12, 20, 12, p); c.drawLine(4, 17, 20, 17, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(9, 7, 2.3f, p); c.drawCircle(15, 12, 2.3f, p); c.drawCircle(8, 17, 2.3f, p);
                    break;
                case ICON_CONTROLS:
                    c.drawRoundRect(3, 7, 21, 17, 5, 5, p);
                    c.drawLine(7.5f, 10, 7.5f, 14, p); c.drawLine(5.5f, 12, 9.5f, 12, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(15.5f, 10.7f, 1.2f, p); c.drawCircle(17.5f, 13.1f, 1.2f, p);
                    break;
                case ICON_CAPTURES:
                    c.drawRoundRect(3.5f, 5, 20.5f, 19, 3, 3, p);
                    path.moveTo(4, 16); path.lineTo(9.5f, 11.5f); path.lineTo(13.5f, 15); path.lineTo(16.5f, 12.5f); path.lineTo(20, 16);
                    c.drawPath(path, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(16, 9, 1.4f, p);
                    break;
                case ICON_ABOUT:
                    c.drawCircle(12, 12, 8.5f, p);
                    c.drawLine(12, 11, 12, 16, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(12, 8, 1.2f, p);
                    break;
                case ICON_PLAY:
                    p.setStyle(Paint.Style.FILL);
                    path.moveTo(7, 5); path.lineTo(19, 12); path.lineTo(7, 19); path.close();
                    c.drawPath(path, p);
                    break;
                default:
                    c.drawCircle(12, 12, 7, p);
                    break;
            }
            c.restore();
        }
    }
}
