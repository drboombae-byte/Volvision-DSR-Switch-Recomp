package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * Unskippable 3-second cinematic www.volvisionmods.com intro in Dark Souls II obsidian & antique-gold theme:
 *  - Uses clamped per-frame delta accumulation (<= 50ms/frame) starting on the FIRST visible rendered frame,
 *    so cold-start or :game library loading stalls can NEVER skip or shorten the 3-second intro.
 *  - Completely unskippable: consumes all touch input until the full 3.0s fade-in, hold, and fade-out finish.
 *  - Plays a matching synthesized Dark Souls D-minor bonfire bell chime (non-blocking, respects audio_mute).
 */
final class Ds2BrandIntroView extends View {
    private static final long FADE_IN_MS = 700L;
    private static final long HOLD_MS = 1600L;
    private static final long FADE_OUT_MS = 700L;
    private static final long TOTAL_MS = FADE_IN_MS + HOLD_MS + FADE_OUT_MS; // 3000 ms

    private static final String URL_TEXT = "WWW.VOLVISIONMODS.COM";
    private static final String SUB_TEXT = "DARK SOULS REMASTERED  ·  VOLVISION EDITION";

    private final float dp;
    private final Paint glowP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lineP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint urlP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable onDone;
    private final boolean playSound;

    private long lastTickMs = 0L;
    private long elapsedMs = 0L;
    private boolean started = false;
    private boolean finished = false;
    private boolean soundStarted = false;
    private volatile boolean stopSound = false;

    private RadialGradient auraShader;
    private LinearGradient lineShader;

    private final Runnable pump = () -> {
        if (!finished) invalidate();
    };

    Ds2BrandIntroView(Context c, boolean enableSound) {
        this(c, enableSound, null);
    }

    Ds2BrandIntroView(Context c, boolean enableSound, Runnable onDone) {
        super(c);
        this.dp = c.getResources().getDisplayMetrics().density;
        this.playSound = enableSound;
        this.onDone = onDone;
        setClickable(true);
        setFocusable(true);
        setElevation(999f * dp);

        urlP.setTypeface(Typeface.create("serif", Typeface.BOLD));
        urlP.setTextAlign(Paint.Align.CENTER);
        urlP.setLetterSpacing(0.18f);

        subP.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        subP.setTextAlign(Paint.Align.CENTER);
        subP.setLetterSpacing(0.22f);
    }

    boolean isShowing() {
        return !finished;
    }

    /** Only used on Activity.onDestroy() to release audio cleanly (never triggered by user taps). */
    void releaseOnDestroy() {
        stopSound = true;
        finished = true;
        removeCallbacks(pump);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        bringToFront();
        post(pump);
    }

    @Override protected void onDetachedFromWindow() {
        releaseOnDestroy();
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f, cy = h * 0.5f;
        float r = Math.max(w, h) * 0.44f;
        auraShader = new RadialGradient(cx, cy, r,
                new int[] {0x4CC89B4B, 0x1E8C6226, 0x0005060B},
                new float[] {0f, 0.46f, 1f}, Shader.TileMode.CLAMP);
        float halfLine = Math.min(w * 0.36f, 260f * dp);
        lineShader = new LinearGradient(cx - halfLine, 0, cx + halfLine, 0,
                new int[] {0x00DFC07A, 0xCCDFC07A, 0xFFF7E2A8, 0xCCDFC07A, 0x00DFC07A},
                new float[] {0f, 0.25f, 0.5f, 0.75f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        // Strictly unskippable: swallow all touches while intro is playing
        return !finished;
    }

    @Override protected void onDraw(Canvas c) {
        if (finished) return;
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            postDelayed(pump, 16);
            return;
        }

        long now = SystemClock.uptimeMillis();
        if (!started) {
            started = true;
            lastTickMs = now;
            elapsedMs = 0L;
            if (playSound && !soundStarted) {
                soundStarted = true;
                playSoulsChimeAsync();
            }
        } else {
            // Clamp per-frame delta to <= 50ms so native load stalls never eat the 3-second intro!
            long dt = Math.max(0L, Math.min(50L, now - lastTickMs));
            elapsedMs += dt;
            lastTickMs = now;
        }

        if (elapsedMs >= TOTAL_MS) {
            finishAndRemove();
            return;
        }

        float bgAlpha;
        float contentAlpha;
        float scale;

        if (elapsedMs < FADE_IN_MS) {
            float t = elapsedMs / (float) FADE_IN_MS;
            float ease = 1f - (1f - t) * (1f - t) * (1f - t);
            bgAlpha = 1f;
            contentAlpha = ease;
            scale = 0.96f + 0.04f * ease;
        } else if (elapsedMs < FADE_IN_MS + HOLD_MS) {
            bgAlpha = 1f;
            contentAlpha = 1f;
            scale = 1f + 0.014f * ((elapsedMs - FADE_IN_MS) / (float) HOLD_MS);
        } else {
            float t = (elapsedMs - FADE_IN_MS - HOLD_MS) / (float) FADE_OUT_MS;
            float ease = t * t * (3f - 2f * t);
            bgAlpha = 1f - ease;
            contentAlpha = 1f - ease;
            scale = 1.014f + 0.012f * ease;
        }

        // Solid DS2 obsidian backdrop
        c.drawColor((Math.round(bgAlpha * 255f) << 24) | 0x05060B);

        float cx = w * 0.5f, cy = h * 0.5f;
        if (auraShader != null) {
            glowP.setShader(auraShader);
            glowP.setAlpha(Math.round(contentAlpha * 255f));
            c.drawRect(0, 0, w, h, glowP);
            glowP.setShader(null);
        }

        c.save();
        c.scale(scale, scale, cx, cy);

        float urlSize = Math.min(31f * dp, w * 0.043f);
        urlP.setTextSize(urlSize);
        urlP.setColor((Math.round(contentAlpha * 255f) << 24) | 0xF3D99B);
        urlP.setShadowLayer(12f * dp, 0f, 0f, (Math.round(contentAlpha * 170f) << 24) | 0xDFB459);

        Paint.FontMetrics fm = urlP.getFontMetrics();
        float urlBaseY = cy - (fm.ascent + fm.descent) * 0.5f - 6f * dp;
        c.drawText(URL_TEXT, cx, urlBaseY, urlP);

        if (lineShader != null) {
            float halfLine = Math.min(w * 0.34f, 240f * dp) * (0.75f + 0.25f * contentAlpha);
            lineP.setShader(lineShader);
            lineP.setStrokeWidth(Math.max(1.2f * dp, 1.5f * dp));
            lineP.setAlpha(Math.round(contentAlpha * 230f));
            float topY = urlBaseY + fm.ascent - 10f * dp;
            float botY = urlBaseY + fm.descent + 10f * dp;
            c.drawLine(cx - halfLine, topY, cx + halfLine, topY, lineP);
            c.drawLine(cx - halfLine, botY, cx + halfLine, botY, lineP);
            lineP.setShader(null);
        }

        subP.setTextSize(Math.min(12.5f * dp, w * 0.018f));
        subP.setColor((Math.round(contentAlpha * 210f) << 24) | 0xD8CEB8);
        c.drawText(SUB_TEXT, cx, urlBaseY + fm.descent + 30f * dp, subP);
        c.restore();

        postInvalidateOnAnimation();
        removeCallbacks(pump);
        postDelayed(pump, 16);
    }

    private void finishAndRemove() {
        if (finished) return;
        finished = true;
        stopSound = true;
        removeCallbacks(pump);
        post(() -> {
            if (getParent() instanceof ViewGroup) {
                ((ViewGroup) getParent()).removeView(this);
            }
            if (onDone != null) onDone.run();
        });
    }

    /** Synthesizes an atmospheric Dark Souls D-minor resonant bonfire bell swell (2.5s, zero external files). */
    private void playSoulsChimeAsync() {
        new Thread(() -> {
            AudioTrack track = null;
            try {
                final int sr = 44100;
                final int totalSamples = (int) (sr * 2.5f);
                short[] pcm = new short[totalSamples];
                final double[] freqs = {73.42, 110.0, 146.83, 174.61, 220.0, 293.66};
                final double[] amps  = {0.30,  0.22,  0.20,   0.12,   0.10,  0.06};
                final double[] decay = {0.92,  1.12,  1.32,   1.60,   1.85,  2.35};
                for (int i = 0; i < totalSamples; i++) {
                    if (stopSound) return;
                    double t = i / (double) sr;
                    double attack = t < 0.14 ? (t / 0.14) : 1.0;
                    double tail = t > 1.90 ? Math.max(0.0, (2.5 - t) / 0.60) : 1.0;
                    double s = 0.0;
                    for (int k = 0; k < freqs.length; k++) {
                        s += Math.sin(2.0 * Math.PI * freqs[k] * t) * amps[k] * Math.exp(-decay[k] * t);
                    }
                    double val = s * attack * tail * 0.45;
                    pcm[i] = (short) Math.max(-32767, Math.min(32767, Math.round(val * 32767.0)));
                }
                if (stopSound) return;
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sr)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build())
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build();
                track.write(pcm, 0, pcm.length);
                track.play();
                long end = SystemClock.uptimeMillis() + 2600L;
                while (!stopSound && SystemClock.uptimeMillis() < end) {
                    SystemClock.sleep(50);
                }
            } catch (Throwable ignored) {
            } finally {
                if (track != null) {
                    try { track.stop(); } catch (Throwable ignored) { }
                    try { track.release(); } catch (Throwable ignored) { }
                }
            }
        }, "dsr-brand-chime").start();
    }
}
