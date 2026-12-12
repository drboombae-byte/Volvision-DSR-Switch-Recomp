package com.dsr.volyre.vision;

import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.util.LruCache;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Volvision Studio v4 Video Overlay (PIP) Frame Cache & Fast Lossless Audio Extractor:
 *  - Preview mode: returns cached or nearest decoded PIP video frame IMMEDIATELY on the UI thread
 *    (zero stutter!) while decoding quantized 80ms frames asynchronously on a single background worker.
 *  - Export mode: synchronous frame-accurate OPTION_CLOSEST decode for smooth 30fps PIP in exported MP4s.
 *  - Lossless Audio Extractor: copies a video segment's audio track directly into a standalone .m4a file
 *    so it becomes a full editable Audio Layer (timeline + Layers Drawer + Audio Studio!).
 */
final class Ds2PipFrameCache {
    private Ds2PipFrameCache() { }

    private static final Object LOCK = new Object();
    private static final LruCache<String, Bitmap> FRAME_CACHE = new LruCache<>(36);
    private static final Map<String, Bitmap> LAST_FRAME_BY_PATH = new HashMap<>();
    private static final Map<String, Long> PENDING_BUCKET = new HashMap<>();
    private static final Map<String, MediaMetadataRetriever> RETRIEVERS = new HashMap<>();
    private static ExecutorService worker;

    private static ExecutorService worker() {
        synchronized (LOCK) {
            if (worker == null || worker.isShutdown()) {
                worker = Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "ds2-pip-decoder");
                    t.setDaemon(true);
                    return t;
                });
            }
            return worker;
        }
    }

    /** Returns an immediate Bitmap for live preview (never blocks UI thread) and schedules async refresh. */
    static Bitmap getPreviewFrame(final String videoPath, long srcMs, final Runnable onReady) {
        if (videoPath == null || videoPath.isEmpty()) return null;
        final long bucketMs = (Math.max(0L, srcMs) / 80L) * 80L;
        final String key = "p|" + videoPath + "|" + bucketMs;

        Bitmap hit;
        Bitmap fallback;
        boolean needDecode = false;
        synchronized (LOCK) {
            hit = FRAME_CACHE.get(key);
            if (hit != null && !hit.isRecycled()) return hit;
            fallback = LAST_FRAME_BY_PATH.get(videoPath);
            Long pend = PENDING_BUCKET.get(videoPath);
            if (pend == null || pend != bucketMs) {
                PENDING_BUCKET.put(videoPath, bucketMs);
                needDecode = true;
            }
        }

        if (needDecode) {
            worker().execute(() -> {
                Bitmap bmp = decodeScaledFrame(videoPath, bucketMs, 420, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (bmp == null) {
                    bmp = decodeScaledFrame(videoPath, bucketMs, 420, MediaMetadataRetriever.OPTION_CLOSEST);
                }
                if (bmp != null) {
                    synchronized (LOCK) {
                        FRAME_CACHE.put(key, bmp);
                        LAST_FRAME_BY_PATH.put(videoPath, bmp);
                        Long curPend = PENDING_BUCKET.get(videoPath);
                        if (curPend != null && curPend == bucketMs) PENDING_BUCKET.remove(videoPath);
                    }
                    if (onReady != null) onReady.run();
                } else {
                    synchronized (LOCK) {
                        Long curPend = PENDING_BUCKET.get(videoPath);
                        if (curPend != null && curPend == bucketMs) PENDING_BUCKET.remove(videoPath);
                    }
                }
            });
        }
        return (fallback != null && !fallback.isRecycled()) ? fallback : null;
    }

    /** Synchronous frame-accurate PIP frame decode for high-res MP4 export. */
    static Bitmap getExportFrame(String videoPath, long srcMs) {
        if (videoPath == null || videoPath.isEmpty()) return null;
        long bucketMs = (Math.max(0L, srcMs) / 33L) * 33L;
        String key = "e|" + videoPath + "|" + bucketMs;
        synchronized (LOCK) {
            Bitmap hit = FRAME_CACHE.get(key);
            if (hit != null && !hit.isRecycled()) return hit;
        }
        Bitmap bmp = decodeScaledFrame(videoPath, bucketMs, 960, MediaMetadataRetriever.OPTION_CLOSEST);
        if (bmp == null) bmp = decodeScaledFrame(videoPath, bucketMs, 960, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        if (bmp != null) {
            synchronized (LOCK) {
                FRAME_CACHE.put(key, bmp);
                LAST_FRAME_BY_PATH.put(videoPath, bmp);
            }
        }
        return bmp;
    }

    private static Bitmap decodeScaledFrame(String videoPath, long timeMs, int maxDim, int option) {
        try {
            MediaMetadataRetriever mmr = getRetriever(videoPath);
            if (mmr == null) return null;
            Bitmap raw;
            synchronized (mmr) {
                raw = mmr.getFrameAtTime(Math.max(0L, timeMs) * 1000L, option);
            }
            if (raw == null) return null;
            int w = raw.getWidth(), h = raw.getHeight();
            if (w <= maxDim && h <= maxDim) return raw;
            float s = Math.min(maxDim / (float) Math.max(1, w), maxDim / (float) Math.max(1, h));
            Bitmap scaled = Bitmap.createScaledBitmap(raw, Math.max(2, Math.round(w * s)), Math.max(2, Math.round(h * s)), true);
            if (scaled != raw) raw.recycle();
            return scaled;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static MediaMetadataRetriever getRetriever(String videoPath) {
        synchronized (LOCK) {
            MediaMetadataRetriever existing = RETRIEVERS.get(videoPath);
            if (existing != null) return existing;
            File f = new File(videoPath);
            if (!f.isFile()) return null;
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(videoPath);
                RETRIEVERS.put(videoPath, mmr);
                return mmr;
            } catch (Throwable ignored) {
                try { mmr.release(); } catch (Throwable ignored2) { }
                return null;
            }
        }
    }

    static void releaseAll() {
        synchronized (LOCK) {
            FRAME_CACHE.evictAll();
            LAST_FRAME_BY_PATH.clear();
            PENDING_BUCKET.clear();
            for (MediaMetadataRetriever mmr : RETRIEVERS.values()) {
                try { mmr.release(); } catch (Throwable ignored) { }
            }
            RETRIEVERS.clear();
        }
    }

    /**
     * Fast lossless extraction of a video segment's audio track [startMs..endMs] into a standalone .m4a file.
     * Returns the extracted audio duration in milliseconds.
     */
    static long extractAudioSegmentM4a(File srcVideo, long startMs, long endMs, File dstM4a) throws IOException {
        if (srcVideo == null || !srcVideo.isFile()) throw new IOException("Source video file not found");
        File parent = dstM4a.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File part = new File(dstM4a.getAbsolutePath() + ".part");
        if (part.exists()) part.delete();

        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        long extractedDurMs = 0L;
        try {
            ex.setDataSource(srcVideo.getAbsolutePath());
            int aSrc = Ds2MediaProcessor.findTrack(ex, "audio/");
            if (aSrc < 0) throw new IOException("This video clip has no audio track to extract");
            MediaFormat fmt = ex.getTrackFormat(aSrc);
            long trackDurMs = fmt.containsKey(MediaFormat.KEY_DURATION) ? (fmt.getLong(MediaFormat.KEY_DURATION) / 1000L) : 0L;

            long sUs = Math.max(0L, startMs * 1000L);
            long eUs = (endMs > startMs) ? (endMs * 1000L) : Long.MAX_VALUE;
            long spanUs = Math.max(100_000L, eUs < Long.MAX_VALUE ? (eUs - sUs) : Math.max(1_000_000L, trackDurMs * 1000L));

            mux = new MediaMuxer(part.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int aDst = mux.addTrack(fmt);
            mux.start();
            ByteBuffer buf = ByteBuffer.allocateDirect(256 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            Ds2MediaProcessor.copyTrackRange(ex, aSrc, mux, aDst, sUs, eUs, spanUs, buf, info, null, 0, 100);
            extractedDurMs = (endMs > startMs) ? (endMs - startMs) : Math.max(500L, trackDurMs - startMs);
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (mux != null) {
                try { mux.stop(); } catch (Throwable ignored) { }
                try { mux.release(); } catch (Throwable ignored) { }
            }
        }
        if (!part.isFile() || part.length() < 128L) {
            part.delete();
            throw new IOException("No audio samples found in selected range");
        }
        if (dstM4a.exists()) dstM4a.delete();
        if (!part.renameTo(dstM4a)) throw new IOException("Could not save extracted audio");
        long probed = Ds2MediaStore.videoMeta(dstM4a).durationMs;
        return probed > 150L ? probed : Math.max(250L, extractedDurMs);
    }
}
