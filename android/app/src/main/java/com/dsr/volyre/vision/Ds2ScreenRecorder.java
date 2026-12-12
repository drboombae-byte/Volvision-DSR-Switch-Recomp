package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.PixelCopy;
import android.view.Surface;
import android.app.Activity;
import android.view.View;
import android.view.Window;
import java.io.File;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Instant Volvision Five-style in-game hardware recorder (zero MediaProjection dialog, zero mic permission):
 *  - Captures clean gameplay directly from SDL's SurfaceView at the user's real resolution & aspect ratio
 *    (zero touch controls, zero pause menu, zero REC badge).
 *  - Captures PURE internal game audio natively via GameActivity wait-free stereo ring buffer.
 */
final class Ds2ScreenRecorder {
    private static final String TAG = "DsrRecorder";

    interface Listener { void onStateChanged(boolean recording, String message); }

    private static final Object LOCK = new Object();
    private static volatile boolean active = false, stopping = false;
    private static volatile long startedMs = 0, encodedFrames = 0;
    private static volatile int videoTrack = -1, audioTrack = -1;
    private static volatile boolean muxerStarted = false, audioWanted = false;
    private static volatile long firstVideoPtsUs = -1, lastVideoPtsUs = -1, lastAudioPtsUs = -1;

    private static MediaCodec videoCodec, audioCodec;
    private static Surface inputSurface;
    private static MediaMuxer muxer;
    private static File partFile, finalFile;
    private static Thread captureThread, videoDrainThread, audioThread;
    private static HandlerThread copyThread;
    private static Listener listener;

    private Ds2ScreenRecorder() { }

    static boolean isRecording() { return active && !stopping; }

    static String elapsedText() {
        if (!active) return "00:00";
        long sec = Math.max(0L, (SystemClock.uptimeMillis() - startedMs) / 1000L);
        return String.format(Locale.ROOT, "%02d:%02d", sec / 60L, sec % 60L);
    }

    static boolean start(final Activity act, final Config cfg, final Listener cb) {
        synchronized (LOCK) {
            if (active || stopping) return false;
            listener = cb;
            final Context ctx = act;
            final Window win = act != null ? act.getWindow() : null;
            final View decor = win != null ? win.getDecorView() : null;
            if (act == null || win == null || decor == null || decor.getWidth() <= 0 || decor.getHeight() <= 0) {
                notifyCb(false, "Game surface is not active yet");
                return false;
            }
            int[] dims = Config.computeRealCaptureSize(decor.getWidth(), decor.getHeight(), cfg, true);
            final int w = dims[0];
            final int h = dims[1];
            int fIdx = Config.clamp(cfg.getInt("rec_fps", 1), Config.REC_FPS_VAL.length);
            int cIdx = Config.clamp(cfg.getInt("rec_codec", 0), Config.REC_CODEC_SHORT.length);
            int bIdx = Config.clamp(cfg.getInt("rec_bitrate", 0), Config.REC_BITRATE_VAL.length);
            int aIdx = Config.clamp(cfg.getInt("rec_audio_kbps", 1), Config.REC_AUD_VAL.length);

            final int fps = Config.REC_FPS_VAL[fIdx];
            final long pixels = (long) w * h;
            final int autoRate = pixels <= 500_000L ? 4_000_000 : (pixels <= 1_200_000L ? 7_500_000 : 13_500_000);
            final int vBitrate = bIdx > 0 ? Config.REC_BITRATE_VAL[bIdx] : autoRate * (fps >= 60 ? 3 : 2) / 2;
            final boolean wantHevc = cIdx == 1;
            final int aBitrate = Config.REC_AUD_VAL[aIdx];
            final int aGain = Math.max(50, Math.min(150, cfg.getInt("rec_audio_gain", 100)));
            audioWanted = cfg.getBool("rec_audio", true);

            File dir = Ds2MediaStore.videosDir(ctx);
            if (!dir.isDirectory() && !dir.mkdirs()) {
                notifyCb(false, "Cannot create videos folder");
                return false;
            }
            cleanupParts(dir);

            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            finalFile = new File(dir, "dsr-" + stamp + ".mp4");
            partFile = new File(dir, "dsr-" + stamp + ".mp4.part");

            videoTrack = -1; audioTrack = -1; muxerStarted = false;
            firstVideoPtsUs = -1; lastVideoPtsUs = -1; lastAudioPtsUs = -1; encodedFrames = 0;

            try {
                String mime = wantHevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
                try {
                    videoCodec = createVideoEnc(mime, w, h, fps, vBitrate);
                } catch (Throwable hevcErr) {
                    if (wantHevc) videoCodec = createVideoEnc(MediaFormat.MIMETYPE_VIDEO_AVC, w, h, fps, vBitrate);
                    else throw hevcErr;
                }
                inputSurface = videoCodec.createInputSurface();
                videoCodec.start();

                if (audioWanted) {
                    boolean tapArmed = GameActivity.startAudioTap(aGain);
                    if (tapArmed) {
                        try {
                            MediaFormat af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 48000, 2);
                            af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
                            af.setInteger(MediaFormat.KEY_BIT_RATE, aBitrate);
                            af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
                            audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
                            audioCodec.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                            audioCodec.start();
                        } catch (Throwable audioErr) {
                            Log.w(TAG, "AAC encoder unavailable, recording video only: " + audioErr.getMessage());
                            GameActivity.stopAudioTap();
                            releaseAudioQuiet();
                            audioWanted = false;
                        }
                    } else {
                        Log.w(TAG, "Native internal audio tap unavailable, recording video only");
                        audioWanted = false;
                    }
                }

                muxer = new MediaMuxer(partFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                copyThread = new HandlerThread("dsr-rec-copy");
                copyThread.start();
                final Handler copyHandler = new Handler(copyThread.getLooper());

                active = true; stopping = false; startedMs = SystemClock.uptimeMillis();

                videoDrainThread = new Thread(Ds2ScreenRecorder::drainVideoLoop, "dsr-rec-vdrain");
                videoDrainThread.start();

                captureThread = new Thread(() -> captureSurfaceLoop(win, w, h, fps, copyHandler), "dsr-rec-cap");
                captureThread.start();

                if (audioWanted && audioCodec != null) {
                    audioThread = new Thread(Ds2ScreenRecorder::pumpAudioLoop, "dsr-rec-audio");
                    audioThread.start();
                }

                notifyCb(true, "Recording " + w + "×" + h + " · " + fps + "fps" + (audioWanted ? " · Internal audio" : " · Video only"));
                return true;
            } catch (Throwable t) {
                Log.e(TAG, "Recorder failed to start", t);
                GameActivity.stopAudioTap();
                tearDownLocked(false);
                notifyCb(false, "Recorder failed: " + t.getMessage());
                return false;
            }
        }
    }

    static void stop(final Context ctx) {
        final Thread ct, vt, at;
        synchronized (LOCK) {
            if (!active || stopping) return;
            stopping = true;
            ct = captureThread; vt = videoDrainThread; at = audioThread;
        }
        GameActivity.stopAudioTap();
        joinQuiet(ct, 2000);
        try { if (videoCodec != null) videoCodec.signalEndOfInputStream(); } catch (Throwable ignored) { }
        joinQuiet(vt, 2500);
        joinQuiet(at, 2000);

        String msg;
        synchronized (LOCK) {
            boolean ok = muxerStarted && encodedFrames > 0 && partFile != null && partFile.isFile() && partFile.length() > 1024;
            tearDownLocked(ok);
            msg = (ok && finalFile != null && finalFile.isFile())
                    ? ("Saved " + finalFile.getName() + " (" + Ds2MediaStore.formatSize(finalFile.length()) + " · " + encodedFrames + " frames)")
                    : "Recording stopped (no frames captured)";
        }
        notifyCb(false, msg);
    }

    private static MediaCodec createVideoEnc(String mime, int w, int h, int fps, int bitrate) throws Exception {
        MediaFormat vf = MediaFormat.createVideoFormat(mime, w, h);
        vf.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        vf.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        vf.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        vf.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaCodec c = MediaCodec.createEncoderByType(mime);
        c.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        return c;
    }

    private static void captureSurfaceLoop(Window win, int w, int h, int fps, Handler copyHandler) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        final long intervalNs = 1_000_000_000L / Math.max(15, fps);
        final Bitmap frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        final Rect dstRect = new Rect(0, 0, w, h);
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        long nextTick = System.nanoTime();
        try {
            while (active && !stopping) {
                long now = System.nanoTime();
                if (now < nextTick) {
                    long sleepMs = (nextTick - now) / 1_000_000L;
                    if (sleepMs > 0) SystemClock.sleep(Math.min(sleepMs, 25));
                    continue;
                }
                nextTick += intervalNs;
                if (nextTick < now) nextTick = now + intervalNs;
                if (win == null) break;

                final int[] res = {-1};
                final CountDownLatch latch = new CountDownLatch(1);
                try {
                    PixelCopy.request(win, frame, code -> { res[0] = code; latch.countDown(); }, copyHandler);
                    if (!latch.await(150, TimeUnit.MILLISECONDS) || res[0] != PixelCopy.SUCCESS) continue;
                } catch (Throwable ignored) {
                    continue;
                }
                Surface s = inputSurface;
                if (s == null || !s.isValid()) break;
                try {
                    Canvas c = Build.VERSION.SDK_INT >= 23 ? s.lockHardwareCanvas() : s.lockCanvas(null);
                    if (c != null) {
                        c.drawBitmap(frame, null, dstRect, paint);
                        s.unlockCanvasAndPost(c);
                    }
                } catch (Throwable ignored) { }
            }
        } finally {
            frame.recycle();
        }
    }

    private static void drainVideoLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long waitAudioStart = SystemClock.uptimeMillis();
        while (active) {
            MediaCodec vc = videoCodec;
            if (vc == null) break;
            try {
                int outIdx = vc.dequeueOutputBuffer(info, 25_000);
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (stopping) break;
                    maybeStartMuxerVideoOnly(waitAudioStart);
                    continue;
                }
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    synchronized (LOCK) {
                        if (muxer != null && videoTrack < 0) {
                            videoTrack = muxer.addTrack(vc.getOutputFormat());
                            tryStartMuxerLocked();
                        }
                    }
                    continue;
                }
                if (outIdx >= 0) {
                    ByteBuffer buf = vc.getOutputBuffer(outIdx);
                    if (buf != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        maybeStartMuxerVideoOnly(waitAudioStart);
                        synchronized (LOCK) {
                            if (muxer != null && muxerStarted && videoTrack >= 0) {
                                if (firstVideoPtsUs < 0) firstVideoPtsUs = info.presentationTimeUs;
                                long pts = Math.max(0L, info.presentationTimeUs - firstVideoPtsUs);
                                if (pts <= lastVideoPtsUs) pts = lastVideoPtsUs + 1000L;
                                lastVideoPtsUs = pts;
                                info.presentationTimeUs = pts;
                                buf.position(info.offset);
                                buf.limit(info.offset + info.size);
                                muxer.writeSampleData(videoTrack, buf, info);
                                encodedFrames++;
                            }
                        }
                    }
                    vc.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            } catch (Throwable t) {
                break;
            }
        }
    }

    /** Exact Volvision Five-style native audio pump: drains pure internal game PCM from libvv_ds2.so into AAC. */
    private static void pumpAudioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        short[] pcm = new short[2048];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long totalFrames = 0;
        boolean eosQueued = false;
        while (active) {
            MediaCodec ac = audioCodec;
            if (ac == null) break;
            try {
                if (!eosQueued) {
                    int got = GameActivity.drainAudioTap(pcm, pcm.length);
                    if (got > 0) {
                        int inIdx = ac.dequeueInputBuffer(10_000);
                        if (inIdx >= 0) {
                            ByteBuffer inBuf = ac.getInputBuffer(inIdx);
                            if (inBuf != null) {
                                inBuf.clear();
                                int bytes = Math.min(inBuf.remaining(), got * 2);
                                int shorts = bytes / 2;
                                for (int i = 0; i < shorts; i++) {
                                    short s = pcm[i];
                                    inBuf.put((byte) (s & 0xFF));
                                    inBuf.put((byte) ((s >>> 8) & 0xFF));
                                }
                                long ptsUs = totalFrames * 1_000_000L / 48000L;
                                totalFrames += shorts / 2;
                                ac.queueInputBuffer(inIdx, 0, shorts * 2, ptsUs, 0);
                            }
                        }
                    } else if (stopping) {
                        int inIdx = ac.dequeueInputBuffer(10_000);
                        if (inIdx >= 0) {
                            long ptsUs = totalFrames * 1_000_000L / 48000L;
                            ac.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            eosQueued = true;
                        }
                    } else {
                        SystemClock.sleep(5);
                    }
                }
                for (int k = 0; k < 4; k++) {
                    int outIdx = ac.dequeueOutputBuffer(info, stopping ? 10_000 : 0);
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        synchronized (LOCK) {
                            if (muxer != null && !muxerStarted && audioTrack < 0) {
                                audioTrack = muxer.addTrack(ac.getOutputFormat());
                                tryStartMuxerLocked();
                            }
                        }
                        continue;
                    }
                    if (outIdx >= 0) {
                        ByteBuffer ob = ac.getOutputBuffer(outIdx);
                        if (ob != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            synchronized (LOCK) {
                                if (muxer != null && muxerStarted && audioTrack >= 0) {
                                    long pts = Math.max(0L, info.presentationTimeUs);
                                    if (pts <= lastAudioPtsUs) pts = lastAudioPtsUs + 500L;
                                    lastAudioPtsUs = pts;
                                    info.presentationTimeUs = pts;
                                    ob.position(info.offset);
                                    ob.limit(info.offset + info.size);
                                    muxer.writeSampleData(audioTrack, ob, info);
                                }
                            }
                        }
                        ac.releaseOutputBuffer(outIdx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
                    }
                }
            } catch (Throwable t) {
                break;
            }
        }
    }

    private static void maybeStartMuxerVideoOnly(long waitStart) {
        if (muxerStarted || videoTrack < 0) return;
        if (!audioWanted || SystemClock.uptimeMillis() - waitStart > 1200) {
            synchronized (LOCK) {
                if (muxer != null && !muxerStarted && videoTrack >= 0) {
                    muxer.start();
                    muxerStarted = true;
                }
            }
        }
    }

    private static void tryStartMuxerLocked() {
        if (muxer == null || muxerStarted || videoTrack < 0) return;
        if (!audioWanted || audioTrack >= 0) {
            muxer.start();
            muxerStarted = true;
        }
    }

    private static void tearDownLocked(boolean keep) {
        releaseAudioQuiet();
        try {
            if (muxer != null) {
                if (muxerStarted) { try { muxer.stop(); } catch (Throwable ignored) { } }
                try { muxer.release(); } catch (Throwable ignored) { }
            }
        } finally { muxer = null; }
        if (videoCodec != null) {
            try { videoCodec.stop(); } catch (Throwable ignored) { }
            try { videoCodec.release(); } catch (Throwable ignored) { }
            videoCodec = null;
        }
        if (inputSurface != null) { try { inputSurface.release(); } catch (Throwable ignored) { } inputSurface = null; }
        if (copyThread != null) { try { copyThread.quitSafely(); } catch (Throwable ignored) { } copyThread = null; }
        if (keep && partFile != null && finalFile != null && partFile.isFile()) {
            if (!partFile.renameTo(finalFile)) partFile.delete();
        } else if (partFile != null) {
            partFile.delete();
        }
        videoTrack = -1; audioTrack = -1; muxerStarted = false; active = false; stopping = false;
        captureThread = null; videoDrainThread = null; audioThread = null;
    }

    private static void cleanupParts(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) if (f.isFile() && f.getName().endsWith(".part")) f.delete();
    }

    private static void releaseAudioQuiet() {
        if (audioCodec != null) {
            try { audioCodec.stop(); } catch (Throwable ignored) { }
            try { audioCodec.release(); } catch (Throwable ignored) { }
            audioCodec = null;
        }
    }

    private static void joinQuiet(Thread t, long ms) {
        if (t != null) try { t.join(ms); } catch (InterruptedException ignored) { }
    }

    private static void notifyCb(boolean rec, String msg) {
        Listener l = listener;
        if (l != null) try { l.onStateChanged(rec, msg); } catch (Throwable ignored) { }
    }
}
