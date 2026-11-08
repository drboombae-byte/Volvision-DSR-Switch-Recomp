package com.dsr.volyre.vision;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Environment;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;

/**
 * Intro video, always played once when the app starts. The video is packed inside the APK (assets/intro.mp4,
 * stored uncompressed, see noCompress in build.gradle) and streamed from there: nothing is copied or loaded into
 * memory. A copy in Download/ is only a fallback when the APK was built without the asset. The picture is fitted
 * to the screen keeping the video's own aspect ratio (16:9). "TAP TO SKIP" appears after 5 seconds; a tap or a
 * controller button skips. A file that cannot be played just ends the intro.
 */
final class IntroView extends FrameLayout implements SurfaceHolder.Callback {
    static final String NAME = "intro.mp4";

    interface Done {
        void onIntroFinished();
    }

    private final Done done;
    private final SurfaceView surface;
    private final TextView hint;
    private MediaPlayer mp;
    private boolean prepared = false, finished = false, started = false, hintScheduled = false;
    private int vw = 16, vh = 9, resumeAt = 0;

    /** True when there is something to play: the bundled video or a Download/intro.mp4. */
    static boolean available(Context c) {
        try (AssetFileDescriptor afd = c.getAssets().openFd(NAME)) {
            if (afd.getLength() > 0) return true;
        } catch (IOException ignored) {
        }
        return downloadCopy() != null;
    }

    @SuppressWarnings("deprecation")
    private static File downloadCopy() {
        File f = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), NAME);
        return f.isFile() && f.length() > 0 && f.canRead() ? f : null;
    }

    IntroView(Context c, Done done) {
        super(c);
        this.done = done;
        setBackgroundColor(0xFF000000);
        setClickable(true);

        surface = new SurfaceView(c);
        surface.getHolder().addCallback(this);
        addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        hint = new TextView(c);
        hint.setText("TAP TO SKIP");
        hint.setTextColor(0xCCD9D0BC);
        hint.setTextSize(12);
        hint.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        hint.setLetterSpacing(0.12f);
        hint.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Math.round(22 * c.getResources().getDisplayMetrics().density);
        addView(hint, lp);
    }

    // ---- playback ---------------------------------------------------------------------------------------

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (finished) return;
        try {
            if (mp == null) {
                mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
                try (AssetFileDescriptor afd = getContext().getAssets().openFd(NAME)) {
                    mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                } catch (IOException noAsset) {
                    File f = downloadCopy();
                    if (f == null) throw noAsset;
                    mp.setDataSource(f.getPath());
                }
                mp.setOnVideoSizeChangedListener((m, w, h) -> {
                    if (w > 0 && h > 0) {
                        vw = w;
                        vh = h;
                        fit();
                    }
                });
                mp.setOnPreparedListener(m -> {
                    prepared = true;
                    if (!finished) startPlayback();
                });
                mp.setOnCompletionListener(m -> finish());
                mp.setOnErrorListener((m, what, extra) -> {
                    finish();  // unreadable or unsupported: straight to the launcher
                    return true;
                });
                mp.setDisplay(holder);
                mp.prepareAsync();
            } else {
                mp.setDisplay(holder);
                if (prepared) {
                    mp.seekTo(resumeAt);
                    startPlayback();
                }
            }
        } catch (IOException | RuntimeException e) {
            post(this::finish);
        }
    }

    private void startPlayback() {
        try {
            mp.start();
        } catch (RuntimeException e) {
            finish();
            return;
        }
        if (!hintScheduled) {  // 5 seconds into the playback
            hintScheduled = true;
            postDelayed(() -> {
                if (!finished) hint.setVisibility(View.VISIBLE);
            }, 5000);
        }
        started = true;
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (mp != null && !finished) {
            try {
                resumeAt = mp.getCurrentPosition();
                mp.pause();
                mp.setDisplay(null);
            } catch (RuntimeException ignored) {
            }
        }
    }

    /** Video size, fitted into this view keeping its aspect ratio. */
    private void fit() {
        final int pw = getWidth(), ph = getHeight();
        if (pw == 0 || ph == 0) return;
        int w = pw, h = (int) ((long) pw * vh / vw);
        if (h > ph) {
            h = ph;
            w = (int) ((long) ph * vw / vh);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
        surface.setLayoutParams(lp);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fit();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) finish();
        return true;
    }

    void pause() {
        if (finished || mp == null) return;
        try {
            resumeAt = mp.getCurrentPosition();
            if (mp.isPlaying()) mp.pause();
        } catch (RuntimeException ignored) {
        }
    }

    void resume() {
        if (finished || mp == null || !prepared || !started) return;
        try {
            if (!mp.isPlaying()) mp.start();
        } catch (RuntimeException ignored) {
        }
    }

    void finish() {
        if (finished) return;
        finished = true;
        if (mp != null) {
            try {
                mp.release();
            } catch (RuntimeException ignored) {
            }
            mp = null;
        }
        done.onIntroFinished();
    }
}
