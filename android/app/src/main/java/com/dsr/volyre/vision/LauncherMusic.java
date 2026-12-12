package com.dsr.volyre.vision;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import java.io.File;

/**
 * Looped launcher background music (dsrbgm.opus) with low default volume (25%) and Studio BGM ducking.
 */
final class LauncherMusic {
    static final String NAME = "dsrbgm.opus";
    private static volatile LauncherMusic sActive;
    private static int sDuckCount = 0;

    private final Context ctx;
    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaPlayer mp;
    private boolean wantPlaying = false, failed = false;
    private float targetVol = 0.25f, currentVol = 0f;

    private final Runnable delayedStart = this::beginFresh;
    private final Runnable fadeTick = new Runnable() {
        @Override public void run() {
            if (!wantPlaying || mp == null || sDuckCount > 0) return;
            currentVol = Math.min(targetVol, currentVol + Math.max(0.025f, targetVol / 10f));
            try { mp.setVolume(currentVol, currentVol); } catch (Throwable ignored) { }
            if (currentVol < targetVol) h.postDelayed(this, 40);
        }
    };

    LauncherMusic(Context c) {
        this.ctx = c.getApplicationContext();
        sActive = this;
    }

    static synchronized void pushDuck() {
        sDuckCount++;
        LauncherMusic m = sActive;
        if (m != null) m.stopForDuck();
    }

    static synchronized void popDuck() {
        if (sDuckCount > 0) sDuckCount--;
        LauncherMusic m = sActive;
        if (sDuckCount == 0 && m != null && m.wantPlaying) {
            m.scheduleFresh();
        }
    }

    static synchronized void resetDuck() {
        sDuckCount = 0;
    }

    @SuppressWarnings("deprecation")
    static File locate(Context c) {
        File[] cands = {
            new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), NAME),
            new File(Config.baseDir(c), NAME),
        };
        for (File f : cands) if (f.isFile() && f.length() > 0 && f.canRead()) return f;
        return null;
    }

    void setVolume(int percent) {
        targetVol = Math.max(0f, Math.min(1f, percent / 100f));
        if (mp != null && sDuckCount == 0) {
            currentVol = targetVol;
            try { mp.setVolume(targetVol, targetVol); } catch (Throwable ignored) { }
        }
    }

    void setPlaying(boolean play) {
        wantPlaying = play;
        if (!play) {
            stopForDuck();
            return;
        }
        if (failed || sDuckCount > 0 || mp != null) return;
        scheduleFresh();
    }

    void start() { setPlaying(true); }
    void pause() { setPlaying(false); }
    void stop() { setPlaying(false); }

    private void scheduleFresh() {
        h.removeCallbacks(delayedStart);
        h.postDelayed(delayedStart, 260);
    }

    private void beginFresh() {
        if (!wantPlaying || failed || mp != null || sDuckCount > 0) return;
        try {
            MediaPlayer p = new MediaPlayer();
            p.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            p.setLooping(true);
            File ext = locate(ctx);
            if (ext != null) {
                p.setDataSource(ext.getAbsolutePath());
            } else {
                AssetFileDescriptor afd = ctx.getAssets().openFd(NAME);
                p.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                afd.close();
            }
            p.setOnPreparedListener(player -> {
                if (!wantPlaying || player != mp || sDuckCount > 0) {
                    try { player.release(); } catch (Throwable ignored) { }
                    return;
                }
                currentVol = 0f;
                try {
                    player.setVolume(0f, 0f);
                    player.start();
                    h.removeCallbacks(fadeTick);
                    h.postDelayed(fadeTick, 40);
                } catch (Throwable ignored) { }
            });
            p.setOnErrorListener((player, what, extra) -> {
                release();
                failed = true;
                return true;
            });
            mp = p;
            p.prepareAsync();
        } catch (Throwable ignored) {
            release();
            failed = true;
        }
    }

    private void stopForDuck() {
        h.removeCallbacks(delayedStart);
        h.removeCallbacks(fadeTick);
        MediaPlayer p = mp;
        mp = null;
        if (p != null) {
            try { if (p.isPlaying()) p.stop(); } catch (Throwable ignored) { }
            try { p.release(); } catch (Throwable ignored) { }
        }
    }

    void release() {
        wantPlaying = false;
        stopForDuck();
        if (sActive == this) sActive = null;
    }
}
