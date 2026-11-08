package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Environment;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;

/**
 * Intro video (intro.mp4, 16:9) shown when the app starts. VideoView fits the video inside the screen keeping its
 * aspect ratio. "TAP TO SKIP" appears after 5 seconds; a tap (or a controller button) skips at any time. When the
 * file cannot be found or played, the intro is skipped silently.
 */
final class IntroView extends FrameLayout {
    static final String NAME = "intro.mp4";

    interface Done {
        void onIntroFinished();
    }

    private final VideoView video;
    private final TextView hint;
    private final Done done;
    private boolean finished = false;
    private int resumeAt = 0;

    /** Download/intro.mp4, Download/DSRNative/intro.mp4, or a copy bundled in the APK; null if there is none. */
    @SuppressWarnings("deprecation")
    static File locate(Context c) {
        File[] cands = {
            new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), NAME),
            new File(Config.baseDir(c), NAME),
        };
        for (File f : cands) if (f.isFile() && f.length() > 0 && f.canRead()) return f;
        return LauncherMusic.assetToCache(c, NAME);
    }

    IntroView(Context c, File file, Done done) {
        super(c);
        this.done = done;
        setBackgroundColor(0xFF000000);
        setClickable(true);

        video = new VideoView(c);
        addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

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

        video.setOnPreparedListener(mp -> {
            mp.setLooping(false);
            video.start();
            postDelayed(() -> {
                if (!finished) hint.setVisibility(View.VISIBLE);
            }, 5000);
        });
        video.setOnCompletionListener(mp -> finish());
        video.setOnErrorListener((mp, what, extra) -> {
            finish();  // unreadable or unsupported file: go straight to the launcher
            return true;
        });
        try {
            video.setVideoPath(file.getPath());
        } catch (RuntimeException e) {
            post(this::finish);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) finish();
        return true;
    }

    void pause() {
        if (finished) return;
        try {
            resumeAt = video.getCurrentPosition();
            video.pause();
        } catch (RuntimeException ignored) {
        }
    }

    void resume() {
        if (finished) return;
        try {
            video.seekTo(resumeAt);
            video.start();
        } catch (RuntimeException ignored) {
        }
    }

    void finish() {
        if (finished) return;
        finished = true;
        try {
            video.stopPlayback();
        } catch (RuntimeException ignored) {
        }
        done.onIntroFinished();
    }
}
