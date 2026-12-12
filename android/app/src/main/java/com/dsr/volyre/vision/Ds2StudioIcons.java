package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Volvision Studio v3 Real Vector Icon Engine:
 *  - Replaces every emoji / text glyph across Photo Studio, Video Studio, Layers Drawer, Media Picker,
 *    Timeline Tracks, Canvas Handles & Studio Hub with crisp, resolution-independent Canvas vector icons.
 */
final class Ds2StudioIcons {
    private Ds2StudioIcons() { }

    /** Creates a crisp vector Drawable sized in dp, ready for TextView.setCompoundDrawables. */
    static Drawable drawable(Context ctx, String key, int color, int sizeDp) {
        int px = Math.max(8, Math.round(sizeDp * ctx.getResources().getDisplayMetrics().density));
        VectorIconDrawable d = new VectorIconDrawable(key, color, px);
        d.setBounds(0, 0, px, px);
        return d;
    }

    /** Creates a standalone View rendering a crisp vector icon centered inside sizeDp x sizeDp. */
    static View view(Context ctx, String key, int color, int sizeDp) {
        int px = Math.max(10, Math.round(sizeDp * ctx.getResources().getDisplayMetrics().density));
        IconView v = new IconView(ctx, key, color, px);
        return v;
    }

    /** Creates a compact square/pill icon-only button with glass styling. */
    static View iconBtn(DsGlassKit k, String key, int color, int iconDp, int boxWdp, int boxHdp,
                        int bgColor, int cornerDp, Runnable onClick) {
        FrameLayout box = new FrameLayout(k.ctx);
        box.setBackground(k.fill(bgColor, cornerDp));
        View iv = view(k.ctx, key, color, iconDp);
        int ipx = k.dp(iconDp);
        box.addView(iv, new FrameLayout.LayoutParams(ipx, ipx, Gravity.CENTER));
        box.setMinimumWidth(k.dp(boxWdp));
        box.setMinimumHeight(k.dp(boxHdp));
        if (onClick != null) k.clickable(box, onClick);
        return box;
    }

    /** Attaches a crisp vector icon to the left of a TextView/button with clean padding. */
    static void setLeftIcon(DsGlassKit k, TextView tv, String key, int color, int sizeDp) {
        Drawable d = drawable(k.ctx, key, color, sizeDp);
        Drawable[] cur = tv.getCompoundDrawables();
        tv.setCompoundDrawables(d, cur[1], cur[2], cur[3]);
        tv.setCompoundDrawablePadding(k.dp(5));
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
    }

    /** Attaches a crisp vector icon to the right of a TextView/button. */
    static void setRightIcon(DsGlassKit k, TextView tv, String key, int color, int sizeDp) {
        Drawable d = drawable(k.ctx, key, color, sizeDp);
        Drawable[] cur = tv.getCompoundDrawables();
        tv.setCompoundDrawables(cur[0], cur[1], d, cur[3]);
        tv.setCompoundDrawablePadding(k.dp(4));
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
    }

    /** Draws any Studio vector icon directly on a Canvas centered at (cx, cy) within sizePx x sizePx. */
    static void draw(Canvas c, String rawKey, float cx, float cy, float sizePx, int color) {
        if (c == null || sizePx <= 1f) return;
        String key = normalizeKey(rawKey);

        Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeCap(Paint.Cap.ROUND);
        st.setStrokeJoin(Paint.Join.ROUND);
        st.setStrokeWidth(1.9f);
        st.setColor(color);

        Paint fl = new Paint(Paint.ANTI_ALIAS_FLAG);
        fl.setStyle(Paint.Style.FILL);
        fl.setColor(color);

        c.save();
        float scale = sizePx / 24f;
        c.translate(cx - sizePx * 0.5f, cy - sizePx * 0.5f);
        c.scale(scale, scale);

        switch (key) {
            case "sun": {
                c.drawCircle(12f, 12f, 4.2f, st);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4.0;
                    float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
                    c.drawLine(12f + cos * 7.2f, 12f + sin * 7.2f, 12f + cos * 9.8f, 12f + sin * 9.8f, st);
                }
                break;
            }
            case "palette": {
                Path p = new Path();
                p.addArc(new RectF(3f, 3f, 21f, 21f), 10f, 315f);
                p.cubicTo(20f, 14f, 15.5f, 13.5f, 15.5f, 16.5f);
                p.cubicTo(15.5f, 19.2f, 19.5f, 19.5f, 20.8f, 13.6f);
                c.drawPath(p, st);
                c.drawCircle(8.5f, 10.5f, 1.25f, fl);
                c.drawCircle(12f, 7.8f, 1.25f, fl);
                c.drawCircle(16f, 9.5f, 1.25f, fl);
                c.drawCircle(9.2f, 15.2f, 1.25f, fl);
                break;
            }
            case "sparkles": {
                drawStar4(c, 10.5f, 12.5f, 7.2f, 2.1f, st, fl, false);
                drawStar4(c, 18.2f, 6.2f, 3.2f, 1.0f, st, fl, true);
                break;
            }
            case "bolt": {
                Path p = new Path();
                p.moveTo(13.5f, 2.5f);
                p.lineTo(5.5f, 13.2f);
                p.lineTo(11.6f, 13.2f);
                p.lineTo(10.4f, 21.5f);
                p.lineTo(18.5f, 10.8f);
                p.lineTo(12.4f, 10.8f);
                p.close();
                c.drawPath(p, st);
                break;
            }
            case "text": {
                c.drawLine(5f, 5.5f, 19f, 5.5f, st);
                c.drawLine(5f, 5.5f, 5f, 8f, st);
                c.drawLine(19f, 5.5f, 19f, 8f, st);
                c.drawLine(12f, 5.5f, 12f, 19f, st);
                c.drawLine(8.8f, 19f, 15.2f, 19f, st);
                break;
            }
            case "font": {
                c.drawLine(3.5f, 18.5f, 8.2f, 5.5f, st);
                c.drawLine(8.2f, 5.5f, 12.9f, 18.5f, st);
                c.drawLine(5.2f, 14.2f, 11.2f, 14.2f, st);
                c.drawCircle(17.5f, 15.2f, 3.1f, st);
                c.drawLine(20.6f, 12.1f, 20.6f, 18.5f, st);
                break;
            }
            case "image": {
                c.drawRoundRect(new RectF(3f, 4f, 21f, 20f), 2.8f, 2.8f, st);
                c.drawCircle(8.5f, 9.2f, 1.5f, fl);
                Path m = new Path();
                m.moveTo(4f, 18.2f);
                m.lineTo(9.8f, 12.5f);
                m.lineTo(13.6f, 16.2f);
                m.lineTo(16.4f, 13.5f);
                m.lineTo(20.2f, 18.2f);
                c.drawPath(m, st);
                break;
            }
            case "crop": {
                c.drawLine(6.5f, 2.8f, 6.5f, 17.5f, st);
                c.drawLine(6.5f, 17.5f, 21.2f, 17.5f, st);
                c.drawLine(2.8f, 6.5f, 17.5f, 6.5f, st);
                c.drawLine(17.5f, 6.5f, 17.5f, 21.2f, st);
                break;
            }
            case "wand": {
                c.drawLine(4f, 20f, 16.5f, 7.5f, st);
                c.drawLine(13.5f, 6.5f, 17.5f, 10.5f, st);
                drawStar4(c, 18.5f, 5.2f, 3.0f, 0.9f, st, fl, true);
                c.drawCircle(9.5f, 6.2f, 1.0f, fl);
                c.drawCircle(18.8f, 14.2f, 1.0f, fl);
                break;
            }
            case "reset": {
                c.drawArc(new RectF(4.2f, 4.2f, 19.8f, 19.8f), -50f, 285f, false, st);
                Path a = new Path();
                a.moveTo(4.2f, 4.5f);
                a.lineTo(4.2f, 9.6f);
                a.lineTo(9.3f, 9.6f);
                c.drawPath(a, st);
                break;
            }
            case "levels": {
                c.drawLine(6f, 4f, 6f, 20f, st);
                c.drawLine(12f, 4f, 12f, 20f, st);
                c.drawLine(18f, 4f, 18f, 20f, st);
                c.drawCircle(6f, 14.5f, 2.2f, fl);
                c.drawCircle(12f, 8.5f, 2.2f, fl);
                c.drawCircle(18f, 13f, 2.2f, fl);
                break;
            }
            case "clarity": {
                Path p = new Path();
                p.moveTo(12f, 3f);
                p.lineTo(20.5f, 12f);
                p.lineTo(12f, 21f);
                p.lineTo(3.5f, 12f);
                p.close();
                c.drawPath(p, st);
                c.drawCircle(12f, 12f, 2.6f, fl);
                break;
            }
            case "balance":
            case "bw": {
                c.drawCircle(12f, 12f, 8.2f, st);
                c.drawArc(new RectF(3.8f, 3.8f, 20.2f, 20.2f), -90f, 180f, true, fl);
                break;
            }
            case "hsl": {
                c.drawCircle(12f, 8.6f, 4.8f, st);
                c.drawCircle(8.6f, 14.6f, 4.8f, st);
                c.drawCircle(15.4f, 14.6f, 4.8f, st);
                break;
            }
            case "rgb": {
                c.drawRoundRect(new RectF(4f, 9f, 7.6f, 19.5f), 1.4f, 1.4f, st);
                c.drawRoundRect(new RectF(10.2f, 4.5f, 13.8f, 19.5f), 1.4f, 1.4f, st);
                c.drawRoundRect(new RectF(16.4f, 7f, 20f, 19.5f), 1.4f, 1.4f, st);
                break;
            }
            case "duotone": {
                c.drawRoundRect(new RectF(3.5f, 4.5f, 14.5f, 15.5f), 2.5f, 2.5f, st);
                c.drawRoundRect(new RectF(9.5f, 8.5f, 20.5f, 19.5f), 2.5f, 2.5f, fl);
                break;
            }
            case "flame": {
                Path p = new Path();
                p.moveTo(12f, 2.8f);
                p.cubicTo(17.5f, 8.2f, 19.2f, 14.5f, 16.5f, 18.2f);
                p.cubicTo(14.8f, 20.6f, 9.2f, 20.6f, 7.5f, 18.2f);
                p.cubicTo(4.8f, 14.5f, 6.8f, 9.5f, 9.6f, 7.2f);
                p.cubicTo(9.8f, 9.8f, 11.4f, 10.6f, 12f, 2.8f);
                p.close();
                c.drawPath(p, st);
                break;
            }
            case "film": {
                c.drawRoundRect(new RectF(3f, 4.5f, 21f, 19.5f), 2.2f, 2.2f, st);
                c.drawLine(7.2f, 4.5f, 7.2f, 19.5f, st);
                c.drawLine(16.8f, 4.5f, 16.8f, 19.5f, st);
                c.drawLine(3f, 9.5f, 7.2f, 9.5f, st);
                c.drawLine(3f, 14.5f, 7.2f, 14.5f, st);
                c.drawLine(16.8f, 9.5f, 21f, 9.5f, st);
                c.drawLine(16.8f, 14.5f, 21f, 14.5f, st);
                c.drawLine(7.2f, 12f, 16.8f, 12f, st);
                break;
            }
            case "blur": {
                c.drawCircle(12f, 12f, 8.5f, st);
                c.drawCircle(12f, 12f, 5.0f, st);
                c.drawCircle(12f, 12f, 1.8f, fl);
                break;
            }
            case "frames": {
                c.drawRoundRect(new RectF(3f, 3.5f, 21f, 20.5f), 2.4f, 2.4f, st);
                c.drawRoundRect(new RectF(6.5f, 7f, 17.5f, 17f), 1.4f, 1.4f, st);
                break;
            }
            case "layers": {
                Path top = new Path();
                top.moveTo(12f, 3.5f); top.lineTo(20.5f, 8f); top.lineTo(12f, 12.5f); top.lineTo(3.5f, 8f); top.close();
                c.drawPath(top, st);
                Path mid = new Path();
                mid.moveTo(3.5f, 12f); mid.lineTo(12f, 16.5f); mid.lineTo(20.5f, 12f);
                c.drawPath(mid, st);
                Path bot = new Path();
                bot.moveTo(3.5f, 16f); bot.lineTo(12f, 20.5f); bot.lineTo(20.5f, 16f);
                c.drawPath(bot, st);
                break;
            }
            case "scissors": {
                c.drawCircle(6.5f, 7f, 2.7f, st);
                c.drawCircle(6.5f, 17f, 2.7f, st);
                c.drawLine(8.8f, 8.6f, 20f, 17.5f, st);
                c.drawLine(8.8f, 15.4f, 20f, 6.5f, st);
                break;
            }
            case "brush": {
                c.drawLine(19.5f, 4.5f, 10.2f, 13.8f, st);
                Path tip = new Path();
                tip.moveTo(10.2f, 13.8f);
                tip.cubicTo(7.2f, 13.2f, 5.4f, 15.5f, 4.5f, 19.5f);
                tip.cubicTo(8.5f, 19.2f, 11.2f, 17.4f, 10.2f, 13.8f);
                tip.close();
                c.drawPath(tip, fl);
                break;
            }
            case "star":
            case "star_filled": {
                Path p = new Path();
                for (int i = 0; i < 10; i++) {
                    double a = Math.toRadians(i * 36.0 - 90.0);
                    float r = (i % 2 == 0) ? 9.0f : 4.1f;
                    float x = 12f + (float) Math.cos(a) * r;
                    float y = 12f + (float) Math.sin(a) * r;
                    if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                p.close();
                c.drawPath(p, "star_filled".equals(key) ? fl : st);
                break;
            }
            case "rotate": {
                c.drawArc(new RectF(4.2f, 4.2f, 19.8f, 19.8f), -130f, 285f, false, st);
                Path a = new Path();
                a.moveTo(19.8f, 4.5f);
                a.lineTo(19.8f, 9.6f);
                a.lineTo(14.7f, 9.6f);
                c.drawPath(a, st);
                break;
            }
            case "mirror": {
                c.drawLine(12f, 3.2f, 12f, 20.8f, st);
                Path l = new Path();
                l.moveTo(9f, 6f); l.lineTo(3.8f, 17.5f); l.lineTo(9f, 17.5f); l.close();
                c.drawPath(l, st);
                Path r = new Path();
                r.moveTo(15f, 6f); r.lineTo(20.2f, 17.5f); r.lineTo(15f, 17.5f); r.close();
                c.drawPath(r, fl);
                break;
            }
            case "music": {
                c.drawLine(9.5f, 16.5f, 9.5f, 6f, st);
                c.drawLine(18.5f, 14.5f, 18.5f, 4.5f, st);
                c.drawLine(9.5f, 6f, 18.5f, 4.5f, st);
                c.drawCircle(7.2f, 17.2f, 2.5f, fl);
                c.drawCircle(16.2f, 15.2f, 2.5f, fl);
                break;
            }
            case "volume": {
                Path spk = new Path();
                spk.moveTo(3.5f, 9.5f); spk.lineTo(7.5f, 9.5f); spk.lineTo(12.2f, 5.5f);
                spk.lineTo(12.2f, 18.5f); spk.lineTo(7.5f, 14.5f); spk.lineTo(3.5f, 14.5f); spk.close();
                c.drawPath(spk, st);
                c.drawArc(new RectF(12.5f, 8.2f, 17.2f, 15.8f), -50f, 100f, false, st);
                c.drawArc(new RectF(14.2f, 5.8f, 20.6f, 18.2f), -50f, 100f, false, st);
                break;
            }
            case "mute": {
                Path spk = new Path();
                spk.moveTo(3.5f, 9.5f); spk.lineTo(7.5f, 9.5f); spk.lineTo(12.2f, 5.5f);
                spk.lineTo(12.2f, 18.5f); spk.lineTo(7.5f, 14.5f); spk.lineTo(3.5f, 14.5f); spk.close();
                c.drawPath(spk, st);
                c.drawLine(15.5f, 9.2f, 20.5f, 14.8f, st);
                c.drawLine(20.5f, 9.2f, 15.5f, 14.8f, st);
                break;
            }
            case "video": {
                c.drawRoundRect(new RectF(2.8f, 6.2f, 15.5f, 17.8f), 2.4f, 2.4f, st);
                Path lens = new Path();
                lens.moveTo(15.5f, 10.2f); lens.lineTo(21.2f, 7.2f); lens.lineTo(21.2f, 16.8f); lens.lineTo(15.5f, 13.8f);
                lens.close();
                c.drawPath(lens, st);
                break;
            }
            case "camera": {
                Path body = new Path();
                body.moveTo(3f, 8f); body.lineTo(7.2f, 8f); body.lineTo(9f, 5.2f); body.lineTo(15f, 5.2f);
                body.lineTo(16.8f, 8f); body.lineTo(21f, 8f); body.lineTo(21f, 19f); body.lineTo(3f, 19f); body.close();
                c.drawPath(body, st);
                c.drawCircle(12f, 13.4f, 3.3f, st);
                break;
            }
            case "freeze": {
                for (int i = 0; i < 3; i++) {
                    double a = Math.toRadians(i * 60.0);
                    float dx = (float) Math.cos(a) * 8.2f, dy = (float) Math.sin(a) * 8.2f;
                    c.drawLine(12f - dx, 12f - dy, 12f + dx, 12f + dy, st);
                }
                c.drawCircle(12f, 12f, 2.1f, fl);
                break;
            }
            case "gap": {
                c.drawRoundRect(new RectF(3.5f, 5f, 20.5f, 19f), 2.4f, 2.4f, st);
                c.drawLine(9.5f, 8.8f, 9.5f, 15.2f, st);
                c.drawLine(14.5f, 8.8f, 14.5f, 15.2f, st);
                break;
            }
            case "range": {
                // [---|---] selection bracket icon
                Path l = new Path();
                l.moveTo(8.5f, 5f); l.lineTo(4.5f, 5f); l.lineTo(4.5f, 19f); l.lineTo(8.5f, 19f);
                c.drawPath(l, st);
                Path r = new Path();
                r.moveTo(15.5f, 5f); r.lineTo(19.5f, 5f); r.lineTo(19.5f, 19f); r.lineTo(15.5f, 19f);
                c.drawPath(r, st);
                c.drawLine(8.2f, 12f, 15.8f, 12f, st);
                break;
            }
            case "insert": {
                c.drawCircle(12f, 12f, 8.4f, st);
                c.drawLine(12f, 7.6f, 12f, 16.4f, st);
                c.drawLine(7.6f, 12f, 16.4f, 12f, st);
                break;
            }
            case "eye": {
                Path p = new Path();
                p.moveTo(2.5f, 12f);
                p.quadTo(12f, 4.2f, 21.5f, 12f);
                p.quadTo(12f, 19.8f, 2.5f, 12f);
                p.close();
                c.drawPath(p, st);
                c.drawCircle(12f, 12f, 2.7f, fl);
                break;
            }
            case "eye_off": {
                Path p = new Path();
                p.moveTo(2.5f, 12f);
                p.quadTo(12f, 4.5f, 21.5f, 12f);
                p.quadTo(12f, 19.5f, 2.5f, 12f);
                c.drawPath(p, st);
                c.drawLine(4f, 4f, 20f, 20f, st);
                break;
            }
            case "lock": {
                c.drawRoundRect(new RectF(5f, 10.5f, 19f, 20f), 2.2f, 2.2f, st);
                c.drawArc(new RectF(7.8f, 4f, 16.2f, 12.5f), 180f, 180f, false, st);
                c.drawLine(7.8f, 8.2f, 7.8f, 10.5f, st);
                c.drawLine(16.2f, 8.2f, 16.2f, 10.5f, st);
                c.drawCircle(12f, 15.2f, 1.3f, fl);
                break;
            }
            case "unlock": {
                c.drawRoundRect(new RectF(5f, 10.5f, 19f, 20f), 2.2f, 2.2f, st);
                c.drawArc(new RectF(7.8f, 4f, 16.2f, 12.5f), 180f, 150f, false, st);
                c.drawLine(7.8f, 8.2f, 7.8f, 10.5f, st);
                c.drawCircle(12f, 15.2f, 1.3f, fl);
                break;
            }
            case "undo": {
                Path p = new Path();
                p.moveTo(8.5f, 6f); p.lineTo(4.2f, 10.2f); p.lineTo(8.5f, 14.4f);
                c.drawPath(p, st);
                Path a = new Path();
                a.moveTo(5f, 10.2f); a.lineTo(14.5f, 10.2f);
                a.arcTo(new RectF(10.5f, 10.2f, 19.5f, 19.2f), -90f, 180f, false);
                a.lineTo(12f, 19.2f);
                c.drawPath(a, st);
                break;
            }
            case "redo": {
                Path p = new Path();
                p.moveTo(15.5f, 6f); p.lineTo(19.8f, 10.2f); p.lineTo(15.5f, 14.4f);
                c.drawPath(p, st);
                Path a = new Path();
                a.moveTo(19f, 10.2f); a.lineTo(9.5f, 10.2f);
                a.arcTo(new RectF(4.5f, 10.2f, 13.5f, 19.2f), -90f, -180f, false);
                a.lineTo(12f, 19.2f);
                c.drawPath(a, st);
                break;
            }
            case "close": {
                c.drawLine(6f, 6f, 18f, 18f, st);
                c.drawLine(18f, 6f, 6f, 18f, st);
                break;
            }
            case "plus": {
                c.drawLine(12f, 5f, 12f, 19f, st);
                c.drawLine(5f, 12f, 19f, 12f, st);
                break;
            }
            case "expand": {
                Path p1 = new Path();
                p1.moveTo(14.5f, 4.5f); p1.lineTo(19.5f, 4.5f); p1.lineTo(19.5f, 9.5f);
                c.drawPath(p1, st);
                c.drawLine(19.2f, 4.8f, 13.8f, 10.2f, st);
                Path p2 = new Path();
                p2.moveTo(9.5f, 19.5f); p2.lineTo(4.5f, 19.5f); p2.lineTo(4.5f, 14.5f);
                c.drawPath(p2, st);
                c.drawLine(4.8f, 19.2f, 10.2f, 13.8f, st);
                break;
            }
            case "collapse": {
                Path p1 = new Path();
                p1.moveTo(18.5f, 10.5f); p1.lineTo(13.5f, 10.5f); p1.lineTo(13.5f, 5.5f);
                c.drawPath(p1, st);
                c.drawLine(19.5f, 4.5f, 13.8f, 10.2f, st);
                Path p2 = new Path();
                p2.moveTo(5.5f, 13.5f); p2.lineTo(10.5f, 13.5f); p2.lineTo(10.5f, 18.5f);
                c.drawPath(p2, st);
                c.drawLine(4.5f, 19.5f, 10.2f, 13.8f, st);
                break;
            }
            case "back": {
                Path p = new Path();
                p.moveTo(15f, 5.5f); p.lineTo(8.5f, 12f); p.lineTo(15f, 18.5f);
                c.drawPath(p, st);
                break;
            }
            case "chevron_down": {
                Path p = new Path();
                p.moveTo(6f, 9f); p.lineTo(12f, 15.2f); p.lineTo(18f, 9f);
                c.drawPath(p, st);
                break;
            }
            case "chevron_up": {
                Path p = new Path();
                p.moveTo(6f, 15f); p.lineTo(12f, 8.8f); p.lineTo(18f, 15f);
                c.drawPath(p, st);
                break;
            }
            case "arrow_up": {
                c.drawLine(12f, 18.5f, 12f, 5.5f, st);
                Path p = new Path();
                p.moveTo(7f, 10.5f); p.lineTo(12f, 5.5f); p.lineTo(17f, 10.5f);
                c.drawPath(p, st);
                break;
            }
            case "arrow_down": {
                c.drawLine(12f, 5.5f, 12f, 18.5f, st);
                Path p = new Path();
                p.moveTo(7f, 13.5f); p.lineTo(12f, 18.5f); p.lineTo(17f, 13.5f);
                c.drawPath(p, st);
                break;
            }
            case "arrow_left": {
                c.drawLine(18.5f, 12f, 5.5f, 12f, st);
                Path p = new Path();
                p.moveTo(10.5f, 7f); p.lineTo(5.5f, 12f); p.lineTo(10.5f, 17f);
                c.drawPath(p, st);
                break;
            }
            case "arrow_right": {
                c.drawLine(5.5f, 12f, 18.5f, 12f, st);
                Path p = new Path();
                p.moveTo(13.5f, 7f); p.lineTo(18.5f, 12f); p.lineTo(13.5f, 17f);
                c.drawPath(p, st);
                break;
            }
            case "play": {
                Path p = new Path();
                p.moveTo(7.5f, 5f); p.lineTo(19.2f, 12f); p.lineTo(7.5f, 19f); p.close();
                c.drawPath(p, fl);
                break;
            }
            case "pause": {
                c.drawRoundRect(new RectF(6.5f, 5f, 10.3f, 19f), 1.4f, 1.4f, fl);
                c.drawRoundRect(new RectF(13.7f, 5f, 17.5f, 19f), 1.4f, 1.4f, fl);
                break;
            }
            case "stop": {
                c.drawRoundRect(new RectF(6f, 6f, 18f, 18f), 2f, 2f, fl);
                break;
            }
            case "prev_frame": {
                c.drawLine(6.2f, 6f, 6.2f, 18f, st);
                Path p = new Path();
                p.moveTo(18f, 6.5f); p.lineTo(9.5f, 12f); p.lineTo(18f, 17.5f); p.close();
                c.drawPath(p, fl);
                break;
            }
            case "next_frame": {
                c.drawLine(17.8f, 6f, 17.8f, 18f, st);
                Path p = new Path();
                p.moveTo(6f, 6.5f); p.lineTo(14.5f, 12f); p.lineTo(6f, 17.5f); p.close();
                c.drawPath(p, fl);
                break;
            }
            case "copy": {
                c.drawRoundRect(new RectF(9f, 9f, 19.5f, 19.5f), 2f, 2f, st);
                Path p = new Path();
                p.moveTo(6.5f, 15f); p.lineTo(5f, 15f); p.lineTo(5f, 5f); p.lineTo(15f, 5f); p.lineTo(15f, 6.5f);
                c.drawPath(p, st);
                break;
            }
            case "trash": {
                c.drawLine(4.5f, 7f, 19.5f, 7f, st);
                c.drawLine(9f, 4.5f, 15f, 4.5f, st);
                Path bin = new Path();
                bin.moveTo(6.5f, 7f); bin.lineTo(7.6f, 19.5f); bin.lineTo(16.4f, 19.5f); bin.lineTo(17.5f, 7f);
                c.drawPath(bin, st);
                c.drawLine(10.2f, 10.5f, 10.2f, 16.5f, st);
                c.drawLine(13.8f, 10.5f, 13.8f, 16.5f, st);
                break;
            }
            case "folder": {
                Path f = new Path();
                f.moveTo(3.5f, 6.5f); f.lineTo(9.5f, 6.5f); f.lineTo(11.5f, 8.8f);
                f.lineTo(20.5f, 8.8f); f.lineTo(20.5f, 18.8f); f.lineTo(3.5f, 18.8f); f.close();
                c.drawPath(f, st);
                break;
            }
            case "coffee": {
                // Minimal vector coffee cup + handle + saucer + steam wisps
                Path cup = new Path();
                cup.moveTo(4.5f, 9f); cup.lineTo(16.2f, 9f); cup.lineTo(15.2f, 16.5f);
                cup.quadTo(15f, 18.8f, 12.6f, 18.8f); cup.lineTo(8.1f, 18.8f);
                cup.quadTo(5.7f, 18.8f, 5.5f, 16.5f); cup.close();
                c.drawPath(cup, st);
                c.drawArc(new RectF(15.2f, 10.2f, 19.6f, 15.2f), -90f, 180f, false, st);
                c.drawLine(4.5f, 21f, 16.5f, 21f, st);
                c.drawLine(8.2f, 6.2f, 8.2f, 4.2f, st);
                c.drawLine(12.2f, 6.2f, 12.2f, 3.6f, st);
                break;
            }
            case "check": {
                Path p = new Path();
                p.moveTo(5f, 12.5f); p.lineTo(10f, 17.5f); p.lineTo(19.5f, 6.8f);
                c.drawPath(p, st);
                break;
            }
            default: {
                c.drawCircle(12f, 12f, 6.5f, st);
                c.drawCircle(12f, 12f, 2f, fl);
                break;
            }
        }
        c.restore();
    }

    private static void drawStar4(Canvas c, float cx, float cy, float rOut, float rIn, Paint st, Paint fl, boolean fill) {
        Path p = new Path();
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45.0 - 90.0);
            float r = (i % 2 == 0) ? rOut : rIn;
            float x = cx + (float) Math.cos(a) * r;
            float y = cy + (float) Math.sin(a) * r;
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.close();
        c.drawPath(p, fill ? fl : st);
    }

    /** Maps both semantic names and any fallback unicode symbols cleanly to vector icon keys. */
    static String normalizeKey(String k) {
        if (k == null || k.isEmpty()) return "sparkles";
        switch (k) {
            case "T": return "text";
            case "Aa": return "font";
            default: return k;
        }
    }

    private static final class VectorIconDrawable extends Drawable {
        private final String key;
        private final int color;
        private final int sizePx;

        VectorIconDrawable(String key, int color, int sizePx) {
            this.key = key;
            this.color = color;
            this.sizePx = sizePx;
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height());
            if (s <= 0f) s = sizePx;
            Ds2StudioIcons.draw(canvas, key, b.exactCenterX(), b.exactCenterY(), s, color);
        }

        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class IconView extends View {
        private final String key;
        private final int color;
        private final int sizePx;

        IconView(Context ctx, String key, int color, int sizePx) {
            super(ctx);
            this.key = key;
            this.color = color;
            this.sizePx = sizePx;
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(resolveSize(sizePx, wSpec), resolveSize(sizePx, hSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight());
            Ds2StudioIcons.draw(canvas, key, getWidth() * 0.5f, getHeight() * 0.5f, s, color);
        }
    }
}
