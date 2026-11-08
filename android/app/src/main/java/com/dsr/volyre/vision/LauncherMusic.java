package com.dsr.volyre.vision;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Environment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Launcher background music (dsrbgm.opus), looped. The launcher starts it when it is in front and pauses it when
 * the app is minimised or the game starts; the game never plays it. Any failure (file missing, no file access,
 * codec trouble) just leaves the launcher silent.
 */
final class LauncherMusic {
    static final String NAME = "dsrbgm.opus";
    private final Context ctx;
    private MediaPlayer mp;
    private boolean prepared = false, wantPlaying = false, failed = false;

    LauncherMusic(Context c) {
        ctx = c.getApplicationContext();
    }

    /** Download/dsrbgm.opus first (so it can be replaced), then Download/DSRNative, then the copy bundled in the APK. */
    @SuppressWarnings("deprecation")
    static File locate(Context c) {
        File[] cands = {
            new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), NAME),
            new File(Config.baseDir(c), NAME),
        };
        for (File f : cands) if (f.isFile() && f.length() > 0 && f.canRead()) return f;
        return null;
    }

    private boolean open() {
        if (mp != null) return true;
        if (failed) return false;
        MediaPlayer p = new MediaPlayer();
        try {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            File f = locate(ctx);
            if (f != null) {
                p.setDataSource(f.getPath());
            } else {
                AssetFileDescriptor afd = ctx.getAssets().openFd(NAME);  // throws when it was not bundled
                p.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                afd.close();
            }
            p.setLooping(true);
            p.setVolume(0.8f, 0.8f);
            p.setOnPreparedListener(m -> {
                prepared = true;
                if (wantPlaying) m.start();
            });
            p.setOnErrorListener((m, what, extra) -> {
                failed = true;
                release();
                return true;
            });
            p.prepareAsync();
            mp = p;
            return true;
        } catch (IOException | RuntimeException e) {
            failed = true;
            try {
                p.release();
            } catch (RuntimeException ignored) {
            }
            return false;
        }
    }

    /** Plays while enabled, stops (position kept) otherwise. */
    void setPlaying(boolean play) {
        wantPlaying = play;
        try {
            if (play) {
                if (!open()) return;
                if (prepared && !mp.isPlaying()) mp.start();
            } else if (mp != null && prepared && mp.isPlaying()) {
                mp.pause();
            }
        } catch (IllegalStateException e) {
            release();
        }
    }

    void pause() {
        setPlaying(false);
    }

    void release() {
        wantPlaying = false;
        prepared = false;
        if (mp != null) {
            try {
                mp.release();
            } catch (RuntimeException ignored) {
            }
            mp = null;
        }
    }

    /** Copies a bundled asset to the cache folder (used for the intro video). Returns null when not bundled. */
    static File assetToCache(Context c, String name) {
        File out = new File(c.getCacheDir(), name);
        if (out.isFile() && out.length() > 0) return out;
        try (InputStream in = c.getAssets().open(name); FileOutputStream o = new FileOutputStream(out)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return out;
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            return null;
        }
    }
}
