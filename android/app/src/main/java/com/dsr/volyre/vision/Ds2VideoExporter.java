package com.dsr.volyre.vision;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.SystemClock;
import android.view.Surface;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Volvision Studio v3 Multi-Source Hardware GPU Video Exporter & Standalone Audio DSP Engine:
 *  - Renders unlimited timeline segments: Main Video slices, Inserted External Video Clips, Inserted Photos /
 *    Freeze Frames & Solid Black/Color Gaps with per-segment speed (0.25x..4.0x) & 6 entrance transitions.
 *  - Composites timed TextLayer & OverlayLayer (including BG cutouts, crops, per-layer light/color & silhouette
 *    outlines) on GL_TEXTURE1 cleanly over video, photos AND gaps!
 *  - Mixes per-segment video audio + unlimited timed AudioClip Music/SFX tracks (timelineStartMs, durationMs,
 *    trimInMs, volume, fadeIn/Out, loop, mute) cleanly into 48 kHz stereo AAC.
 *  - Provides processStandaloneAudio(...) for the separate Volvision Audio Studio (ms trim, speed, 5-Band EQ,
 *    Compressor, Noise Gate, Stereo Width, Hall Reverb, Reverse Audio, Normalize & Soft Limiter).
 */
final class Ds2VideoExporter {
    private Ds2VideoExporter() { }

    static File processVideo(File input, File output, Ds2MediaProcessor.VideoParams p,
                             Ds2MediaProcessor.Progress cb) throws Exception {
        File parent = output.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File part = new File(output.getAbsolutePath() + ".part");
        if (part.exists()) part.delete();

        Ds2MediaStore.VideoMeta meta = Ds2MediaStore.videoMeta(input);
        long srcDurMs = Math.max(500L, meta.durationMs);
        Ds2VideoProject.ensureDefaultSegment(p, srcDurMs);
        Ds2VideoProject.syncBoundsFromSegments(p);

        if (p.audioOnlyExtract) {
            extractStudioAudioM4a(input, part, p, cb);
        } else if (canUseLosslessFastTrim(p)) {
            Ds2MediaProcessor.fastRemuxTrim(input, part, p, cb);
        } else {
            fullStudioExportMp4(input, part, p, cb);
        }

        if (cb != null && cb.cancelled()) {
            part.delete();
            throw new IOException("Cancelled");
        }
        if (output.exists()) output.delete();
        if (!part.renameTo(output)) throw new IOException("Could not finalize exported file");
        return output;
    }

    /** Dedicated standalone audio mastering export for Volvision Audio Studio (Ds2AudioStudioUI). */
    static File processStandaloneAudio(File input, File output, Ds2AudioStudioUI.AudioEditParams ap,
                                       Ds2MediaProcessor.Progress cb) throws Exception {
        File parent = output.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File part = new File(output.getAbsolutePath() + ".part");
        if (part.exists()) part.delete();

        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        try {
            ex.setDataSource(input.getAbsolutePath());
            int aSrc = Ds2MediaProcessor.findTrack(ex, "audio/");
            if (aSrc < 0) throw new IOException("No audio track found in file");

            if (cb != null) cb.onProgress(10, "Decoding audio stream…");
            long sUs = Math.max(0L, ap.startMs * 1000L);
            long eUs = ap.endMs > ap.startMs ? ap.endMs * 1000L : Long.MAX_VALUE;
            float[] fbuf = decodeAudioRangeTo48k(input, aSrc, sUs, eUs, ap.speed, cb);
            if (cb != null && cb.cancelled()) return output;
            int totalFrames = fbuf.length / 2;
            if (totalFrames <= 0) throw new IOException("Selected audio range is empty");

            if (ap.reverse) {
                for (int i = 0, j = totalFrames - 1; i < j; i++, j--) {
                    float tl = fbuf[i * 2], tr = fbuf[i * 2 + 1];
                    fbuf[i * 2] = fbuf[j * 2]; fbuf[i * 2 + 1] = fbuf[j * 2 + 1];
                    fbuf[j * 2] = tl; fbuf[j * 2 + 1] = tr;
                }
            }

            if (cb != null) cb.onProgress(40, "Applying 5-Band EQ & Mastering DSP…");
            short[] pcm = runMasteringChain(fbuf, totalFrames,
                    ap.eq60, ap.eq230, ap.eq910, ap.eq3600, ap.eq12000,
                    ap.noiseGate, ap.compressor, ap.stereoWidth, ap.reverb,
                    ap.volume / 100f, ap.normalize, ap.fadeInMs, ap.fadeOutMs);
            if (cb != null && cb.cancelled()) return output;

            int br = Ds2AudioStudioUI.AUDIO_BITRATE_VALUES[
                    Math.max(0, Math.min(Ds2AudioStudioUI.AUDIO_BITRATE_VALUES.length - 1, ap.bitrateIdx))];
            if (cb != null) cb.onProgress(68, "Encoding " + (br / 1000) + " kbps AAC…");
            mux = new MediaMuxer(part.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            Ds2MediaProcessor.encodeAacIntoMuxer(pcm, 48000, 2, br, mux, cb, 68, 98);
            if (cb != null && cb.cancelled()) { part.delete(); throw new IOException("Cancelled"); }
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (mux != null) { try { mux.stop(); } catch (Throwable ignored) { } try { mux.release(); } catch (Throwable ignored) { } }
        }
        if (output.exists()) output.delete();
        if (!part.renameTo(output)) throw new IOException("Could not save exported audio");
        if (cb != null) cb.onProgress(100, "Done");
        return output;
    }

    private static boolean canUseLosslessFastTrim(Ds2MediaProcessor.VideoParams p) {
        if (p.segments.size() != 1) return false;
        Ds2VideoProject.Segment seg = p.segments.get(0);
        if (seg.kind != Ds2VideoProject.SEG_VIDEO || seg.mediaPath != null) return false;
        if (Math.abs(seg.speed - 1.0f) > 0.01f || seg.transitionIn != 0 || seg.muted || seg.volume != 100) return false;
        if (!p.fxClips.isEmpty() || !p.textLayers.isEmpty() || !p.overlayLayers.isEmpty() || !p.audioClips.isEmpty()) return false;
        if (p.bgmPath != null && !p.bgmPath.isEmpty()) return false;
        boolean hasCrop = (p.cropL > 0.005f || p.cropT > 0.005f || p.cropR < 0.995f || p.cropB < 0.995f);
        boolean hasFx = (p.lookIdx != 0 || p.exposure != 0 || p.brightness != 0 || p.contrast != 100
                || p.saturation != 100 || p.warmth != 0 || p.tint != 0 || p.fade != 0
                || p.vignette > 0 || p.sharpen > 0 || p.blur > 0 || p.grain > 0 || p.chromaAb > 0
                || p.scanlines > 0 || p.glitch > 0 || p.pixelate > 0 || p.invert || p.letterbox
                || p.beatShake > 0 || p.zoomPulse > 0 || p.flashPulse > 0 || p.prism > 0
                || p.filmBurn > 0 || p.dreamyGlow > 0 || p.radialBlur > 0
                || (p.customLutPath != null && !p.customLutPath.isEmpty())
                || hasCrop || p.canvasAspectIdx != 0 || p.rotateDeg != 0 || p.flipH || p.flipV || p.useHevc || p.resIdx != 0 || p.fpsIdx != 0);
        if (hasFx) return false;
        return p.audioMode != 1;
    }

    private static void extractStudioAudioM4a(File input, File outPart, Ds2MediaProcessor.VideoParams p,
                                              Ds2MediaProcessor.Progress cb) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        try {
            ex.setDataSource(input.getAbsolutePath());
            int aSrc = Ds2MediaProcessor.findTrack(ex, "audio/");
            boolean hasMusic = !p.audioClips.isEmpty() || (p.bgmPath != null && new File(p.bgmPath).isFile());
            if (aSrc < 0 && !hasMusic) throw new IOException("No audio track available to extract");
            if (cb != null) cb.onProgress(8, "Mixing audio & tracks…");
            short[] pcm = buildStudioAudioPcm(input, aSrc, p, cb, 8, 65);
            if (cb != null && cb.cancelled()) return;
            if (cb != null) cb.onProgress(68, "Encoding studio AAC (.m4a)…");
            mux = new MediaMuxer(outPart.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            Ds2MediaProcessor.encodeAacIntoMuxer(pcm, 48000, 2, 256_000, mux, cb, 68, 98);
            if (cb != null) cb.onProgress(100, "Audio export complete");
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (mux != null) { try { mux.stop(); } catch (Throwable ignored) { } try { mux.release(); } catch (Throwable ignored) { } }
        }
    }

    private static void fullStudioExportMp4(File input, File outPart, Ds2MediaProcessor.VideoParams p,
                                            Ds2MediaProcessor.Progress cb) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        File tempAudio = null, tempVideo = null;
        try {
            ex.setDataSource(input.getAbsolutePath());
            int vSrc = Ds2MediaProcessor.findTrack(ex, "video/");
            int aSrc = Ds2MediaProcessor.findTrack(ex, "audio/");
            if (vSrc < 0) throw new IOException("No video track found");

            boolean hasMusic = !p.audioClips.isEmpty() || (p.bgmPath != null && new File(p.bgmPath).isFile());
            boolean wantAudio = (p.audioMode != 2 && !p.bgmReplaceOriginal) || hasMusic;

            if (wantAudio) {
                if (cb != null) cb.onProgress(4, hasMusic ? "Mixing segments & Music/SFX tracks…" : "Processing segment audio…");
                short[] pcm = buildStudioAudioPcm(input, aSrc, p, cb, 4, 24);
                if (cb != null && cb.cancelled()) return;
                if (pcm.length > 0) {
                    tempAudio = new File(outPart.getParentFile(), ".aud-" + System.nanoTime() + ".m4a");
                    MediaMuxer am = new MediaMuxer(tempAudio.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                    try { Ds2MediaProcessor.encodeAacIntoMuxer(pcm, 48000, 2, 256_000, am, cb, 24, 34); }
                    finally { try { am.stop(); } catch (Throwable ignored) { } try { am.release(); } catch (Throwable ignored) { } }
                }
            }
            if (cb != null && cb.cancelled()) return;

            if (cb != null) cb.onProgress(35, "Initializing GPU shader pipeline…");
            tempVideo = new File(outPart.getParentFile(), ".vid-" + System.nanoTime() + ".mp4");
            transcodeMultiSegmentGl(input, vSrc, tempVideo, p, cb, 35, 92);
            if (cb != null && cb.cancelled()) return;

            if (cb != null) cb.onProgress(93, "Muxing final Studio MP4…");
            mux = new MediaMuxer(outPart.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaExtractor vx = new MediaExtractor();
            MediaExtractor ax = null;
            try {
                vx.setDataSource(tempVideo.getAbsolutePath());
                int vt = Ds2MediaProcessor.findTrack(vx, "video/");
                if (vt < 0) throw new IOException("GPU encoder produced no video track");
                int dstV = mux.addTrack(vx.getTrackFormat(vt));
                int dstA = -1, at = -1;
                if (tempAudio != null && tempAudio.isFile()) {
                    ax = new MediaExtractor();
                    ax.setDataSource(tempAudio.getAbsolutePath());
                    at = Ds2MediaProcessor.findTrack(ax, "audio/");
                    if (at >= 0) dstA = mux.addTrack(ax.getTrackFormat(at));
                }
                mux.start();
                ByteBuffer buf = ByteBuffer.allocateDirect(512 * 1024);
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                Ds2MediaProcessor.copyTrackRange(vx, vt, mux, dstV, 0L, Long.MAX_VALUE, 10_000_000L, buf, info, null, 93, 97);
                if (dstA >= 0 && ax != null) {
                    Ds2MediaProcessor.copyTrackRange(ax, at, mux, dstA, 0L, Long.MAX_VALUE, 10_000_000L, buf, info, null, 97, 99);
                }
            } finally {
                try { vx.release(); } catch (Throwable ignored) { }
                if (ax != null) try { ax.release(); } catch (Throwable ignored) { }
            }
            if (cb != null) cb.onProgress(100, "Export complete!");
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (mux != null) { try { mux.stop(); } catch (Throwable ignored) { } try { mux.release(); } catch (Throwable ignored) { } }
            if (tempAudio != null && tempAudio.exists()) tempAudio.delete();
            if (tempVideo != null && tempVideo.exists()) tempVideo.delete();
        }
    }

    // =========================================================================
    // MULTI-SOURCE GPU TRANSCODER (Main Video + Inserted Videos + Photos + Gaps + Timed Layers)
    // =========================================================================
    private static void transcodeMultiSegmentGl(File input, int vSrc, File outMp4,
                                                Ds2MediaProcessor.VideoParams p,
                                                Ds2MediaProcessor.Progress cb, int p0, int p1) throws Exception {
        MediaExtractor probe = new MediaExtractor();
        MediaFormat inFmt;
        try {
            probe.setDataSource(input.getAbsolutePath());
            inFmt = probe.getTrackFormat(vSrc);
        } finally {
            try { probe.release(); } catch (Throwable ignored) { }
        }

        int srcW = inFmt.getInteger(MediaFormat.KEY_WIDTH);
        int srcH = inFmt.getInteger(MediaFormat.KEY_HEIGHT);
        float cw = Math.max(0.08f, p.cropR - p.cropL);
        float ch = Math.max(0.08f, p.cropB - p.cropT);
        int baseW = Math.round(srcW * cw), baseH = Math.round(srcH * ch);
        if (p.rotateDeg == 90 || p.rotateDeg == 270) { int tmp = baseW; baseW = baseH; baseH = tmp; }

        int maxShort = p.resIdx == 1 ? 1080 : (p.resIdx == 2 ? 720 : (p.resIdx == 3 ? 480 : 0));
        int outW = baseW, outH = baseH;
        if (p.canvasAspectIdx > 0 && p.canvasAspectIdx < Ds2VideoProject.CANVAS_ASPECT_RATIOS.length) {
            float cr = Ds2VideoProject.CANVAS_ASPECT_RATIOS[p.canvasAspectIdx];
            int shortEdge = maxShort > 0 ? Math.min(maxShort, Math.min(baseW, baseH)) : Math.min(baseW, baseH);
            if (cr >= 1f) { outH = shortEdge; outW = Math.round(shortEdge * cr); }
            else { outW = shortEdge; outH = Math.round(shortEdge / cr); }
        }
        if (maxShort > 0) {
            int minDim = Math.min(outW, outH);
            if (minDim > maxShort) {
                float sc = maxShort / (float) minDim;
                outW = Math.round(outW * sc);
                outH = Math.round(outH * sc);
            }
        }
        outW = Math.max(64, outW & ~15);
        outH = Math.max(64, outH & ~1);

        int srcFps = inFmt.containsKey(MediaFormat.KEY_FRAME_RATE) ? inFmt.getInteger(MediaFormat.KEY_FRAME_RATE) : 30;
        int reqFps = (p.fpsIdx >= 0 && p.fpsIdx < Ds2VideoProject.FPS_VALUES.length) ? Ds2VideoProject.FPS_VALUES[p.fpsIdx] : 0;
        int outFps = Math.max(15, Math.min(60, reqFps > 0 ? reqFps : srcFps));
        long frameStepUs = Math.max(1000L, Math.round(1_000_000.0 / outFps));
        long minFrameGapUs = reqFps > 0 ? Math.round(920_000.0 / outFps) : 1000L;

        int reqBr = Ds2MediaProcessor.BITRATE_VALUES[Math.max(0, Math.min(Ds2MediaProcessor.BITRATE_VALUES.length - 1, p.bitrateIdx))];
        int bitrate = reqBr > 0 ? reqBr : resolveOriginalBitrate(input, inFmt, outW, outH, outFps);

        long totalTlMs = Math.max(100L, Ds2VideoProject.totalTimelineMs(p));
        int estTotalFrames = Math.max(1, (int) Math.round((totalTlMs / 1000.0) * outFps));

        MediaCodec enc = null;
        MediaMuxer mux = null;
        StudioGlExporter gl = null;
        try {
            String mime = p.useHevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
            MediaFormat outFmt = MediaFormat.createVideoFormat(mime, outW, outH);
            outFmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            outFmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            outFmt.setInteger(MediaFormat.KEY_FRAME_RATE, outFps);
            outFmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

            try {
                enc = MediaCodec.createEncoderByType(mime);
                enc.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            } catch (Throwable hevcErr) {
                if (p.useHevc) {
                    outFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, outW, outH);
                    outFmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                    outFmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
                    outFmt.setInteger(MediaFormat.KEY_FRAME_RATE, outFps);
                    outFmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                    enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                    enc.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                } else throw hevcErr;
            }
            Surface encSurface = enc.createInputSurface();
            enc.start();

            gl = new StudioGlExporter(encSurface, outW, outH, baseW, baseH, p);
            mux = new MediaMuxer(outMp4.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            final int[] trackRef = {-1};
            final boolean[] muxStarted = {false};
            final MediaCodec.BufferInfo encInfo = new MediaCodec.BufferInfo();
            final Ds2VideoProject.SourcePos pos = new Ds2VideoProject.SourcePos();
            final Ds2VideoProject.EvalGrade grade = new Ds2VideoProject.EvalGrade();

            long timelineOffsetUs = 0L;
            long lastOutPtsUs = -1L;
            int totalFramesOut = 0;
            long exportStartMs = SystemClock.uptimeMillis();
            int segCount = p.segments.size();

            for (int si = 0; si < segCount && (cb == null || !cb.cancelled()); si++) {
                Ds2VideoProject.Segment seg = p.segments.get(si);
                long segDurTlUs = seg.timelineDurationMs() * 1000L;

                // ---- Inserted Photo / Freeze-Frame OR Solid Color Gap Segment ----
                if (seg.kind == Ds2VideoProject.SEG_IMAGE || seg.kind == Ds2VideoProject.SEG_GAP) {
                    Bitmap still = null;
                    if (seg.kind == Ds2VideoProject.SEG_IMAGE && seg.mediaPath != null) {
                        still = Ds2CapturesPage.decode(new File(seg.mediaPath), Math.max(outW, outH));
                    }
                    try {
                        gl.uploadStillBitmap(still, seg.gapColor);
                        long localUs = 0L;
                        while (localUs < segDurTlUs && (cb == null || !cb.cancelled())) {
                            long outPtsUs = Math.max(lastOutPtsUs + 1000L, timelineOffsetUs + localUs);
                            lastOutPtsUs = outPtsUs;
                            long tlMs = outPtsUs / 1000L;
                            long segLocalMs = localUs / 1000L;
                            pos.segIdx = si; pos.segKind = seg.kind; pos.segLocalMs = segLocalMs;
                            pos.segDurMs = seg.timelineDurationMs(); pos.transitionIn = seg.transitionIn;
                            pos.transProgress = (seg.transitionIn > 0 && seg.transitionMs > 0 && segLocalMs < seg.transitionMs)
                                    ? Math.max(0f, Math.min(1f, segLocalMs / (float) seg.transitionMs)) : 1f;
                            Ds2VideoProject.evalEffectiveGrade(p, tlMs, pos, grade);
                            gl.drawStillFrame(outPtsUs * 1000L, tlMs, grade);
                            totalFramesOut++;
                            drainEncoder(enc, mux, encInfo, trackRef, muxStarted, false);
                            localUs += frameStepUs;
                            if (cb != null && (totalFramesOut % 4 == 0 || totalFramesOut == 1)) {
                                int pct = p0 + (int) Math.min(p1 - p0, (tlMs * (p1 - p0)) / totalTlMs);
                                double wallS = Math.max(0.25, (SystemClock.uptimeMillis() - exportStartMs) / 1000.0);
                                String st = String.format(Locale.ROOT, "GPU Seg %d/%d · %d/%df (%.1fx)",
                                        si + 1, segCount, totalFramesOut, Math.max(totalFramesOut, estTotalFrames), (tlMs / 1000.0) / wallS);
                                cb.onProgress(pct, st);
                            }
                        }
                    } finally {
                        if (still != null && !still.isRecycled()) still.recycle();
                    }
                    timelineOffsetUs = Math.max(timelineOffsetUs + segDurTlUs, lastOutPtsUs + frameStepUs);
                    continue;
                }

                // ---- Video Segment (Main Video OR Inserted External Video File!) ----
                File segFile = seg.mediaPath != null ? new File(seg.mediaPath) : input;
                if (!segFile.isFile()) segFile = input;
                long segStartUs = Math.max(0L, seg.startMs * 1000L);
                long segEndUs = Math.max(segStartUs + 100_000L, seg.endMs * 1000L);
                float segSpeed = Math.max(0.25f, Math.min(4.0f, seg.speed));

                MediaExtractor ex = new MediaExtractor();
                MediaCodec dec = null;
                try {
                    ex.setDataSource(segFile.getAbsolutePath());
                    int segVTrack = Ds2MediaProcessor.findTrack(ex, "video/");
                    if (segVTrack < 0) continue;
                    ex.selectTrack(segVTrack);
                    MediaFormat segInFmt = ex.getTrackFormat(segVTrack);
                    ex.seekTo(segStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

                    dec = MediaCodec.createDecoderByType(segInFmt.getString(MediaFormat.KEY_MIME));
                    dec.configure(segInFmt, gl.decoderSurface(), null, 0);
                    dec.start();

                    MediaCodec.BufferInfo decInfo = new MediaCodec.BufferInfo();
                    boolean inDone = false, decDone = false;
                    long segBasePtsUs = -1L;

                    while (!decDone && (cb == null || !cb.cancelled())) {
                        if (!inDone) {
                            int inIdx = dec.dequeueInputBuffer(5_000);
                            if (inIdx >= 0) {
                                ByteBuffer ib = dec.getInputBuffer(inIdx);
                                int n = ex.readSampleData(ib, 0);
                                long pts = ex.getSampleTime();
                                if (n < 0 || pts > segEndUs) {
                                    dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                    inDone = true;
                                } else {
                                    dec.queueInputBuffer(inIdx, 0, n, pts, 0);
                                    ex.advance();
                                }
                            }
                        }

                        int dIdx = dec.dequeueOutputBuffer(decInfo, 5_000);
                        if (dIdx >= 0) {
                            boolean inRange = decInfo.size > 0
                                    && decInfo.presentationTimeUs >= segStartUs
                                    && decInfo.presentationTimeUs <= segEndUs;
                            long outPtsUs = -1L;
                            boolean shouldRender = false;
                            if (inRange) {
                                if (segBasePtsUs < 0L) segBasePtsUs = decInfo.presentationTimeUs;
                                long localOutUs = Math.round((decInfo.presentationTimeUs - segBasePtsUs) / (double) segSpeed);
                                outPtsUs = timelineOffsetUs + localOutUs;
                                if (lastOutPtsUs < 0L || (outPtsUs - lastOutPtsUs) >= minFrameGapUs) {
                                    if (outPtsUs <= lastOutPtsUs) outPtsUs = lastOutPtsUs + 1000L;
                                    shouldRender = true;
                                }
                            }
                            dec.releaseOutputBuffer(dIdx, shouldRender);

                            if (shouldRender) {
                                lastOutPtsUs = outPtsUs;
                                long tlMs = outPtsUs / 1000L;
                                long segLocalMs = Math.max(0L, (outPtsUs - timelineOffsetUs) / 1000L);
                                pos.segIdx = si; pos.segKind = Ds2VideoProject.SEG_VIDEO;
                                pos.sourceMs = decInfo.presentationTimeUs / 1000L;
                                pos.segLocalMs = segLocalMs;
                                pos.segDurMs = seg.timelineDurationMs();
                                pos.speed = segSpeed;
                                pos.transitionIn = seg.transitionIn;
                                pos.transProgress = (seg.transitionIn > 0 && seg.transitionMs > 0 && segLocalMs < seg.transitionMs)
                                        ? Math.max(0f, Math.min(1f, segLocalMs / (float) seg.transitionMs)) : 1f;
                                Ds2VideoProject.evalEffectiveGrade(p, tlMs, pos, grade);
                                gl.awaitAndDraw(outPtsUs * 1000L, tlMs, grade);
                                totalFramesOut++;

                                if (cb != null && (totalFramesOut % 4 == 0 || totalFramesOut == 1)) {
                                    int pct = p0 + (int) Math.min(p1 - p0, (tlMs * (p1 - p0)) / totalTlMs);
                                    double wallS = Math.max(0.25, (SystemClock.uptimeMillis() - exportStartMs) / 1000.0);
                                    double rtSpeed = (tlMs / 1000.0) / wallS;
                                    String st = String.format(Locale.ROOT, "GPU Seg %d/%d · %d/%df (%.1fx)",
                                            si + 1, segCount, totalFramesOut, Math.max(totalFramesOut, estTotalFrames), rtSpeed);
                                    cb.onProgress(pct, st);
                                }
                            }
                            if ((decInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) decDone = true;
                        }

                        drainEncoder(enc, mux, encInfo, trackRef, muxStarted, false);
                    }
                } finally {
                    try { ex.release(); } catch (Throwable ignored) { }
                    if (dec != null) { try { dec.stop(); } catch (Throwable ignored) { } try { dec.release(); } catch (Throwable ignored) { } }
                }

                timelineOffsetUs = Math.max(timelineOffsetUs + segDurTlUs, lastOutPtsUs + frameStepUs);
            }

            if (cb == null || !cb.cancelled()) {
                enc.signalEndOfInputStream();
                drainEncoder(enc, mux, encInfo, trackRef, muxStarted, true);
            }
        } finally {
            if (enc != null) { try { enc.stop(); } catch (Throwable ignored) { } try { enc.release(); } catch (Throwable ignored) { } }
            if (gl != null) gl.release();
            if (mux != null) { try { mux.stop(); } catch (Throwable ignored) { } try { mux.release(); } catch (Throwable ignored) { } }
        }
    }

    private static int resolveOriginalBitrate(File input, MediaFormat inFmt, int outW, int outH, int outFps) {
        try {
            if (inFmt != null && inFmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                int b = inFmt.getInteger(MediaFormat.KEY_BIT_RATE);
                if (b >= 2_000_000) return Math.min(28_000_000, b);
            }
            Ds2MediaStore.VideoMeta m = Ds2MediaStore.videoMeta(input);
            if (m != null && m.durationMs > 200L && input.length() > 1024L) {
                long est = (input.length() * 8_000L) / m.durationMs;
                if (est >= 2_000_000L) return (int) Math.min(28_000_000L, Math.max(6_000_000L, est));
            }
        } catch (Throwable ignored) { }
        long pixels = (long) outW * outH;
        return pixels >= 1920L * 1080L ? (outFps >= 50 ? 20_000_000 : 14_000_000) : 10_000_000;
    }

    private static void drainEncoder(MediaCodec enc, MediaMuxer mux, MediaCodec.BufferInfo info,
                                     int[] trackRef, boolean[] muxStarted, boolean waitForEos) {
        long deadline = SystemClock.uptimeMillis() + 8000L;
        while (true) {
            int eIdx = enc.dequeueOutputBuffer(info, waitForEos ? 10_000 : 0);
            if (eIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!waitForEos || SystemClock.uptimeMillis() > deadline) break;
            } else if (eIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxStarted[0]) {
                    trackRef[0] = mux.addTrack(enc.getOutputFormat());
                    mux.start();
                    muxStarted[0] = true;
                }
            } else if (eIdx >= 0) {
                ByteBuffer ob = enc.getOutputBuffer(eIdx);
                if (muxStarted[0] && ob != null && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    ob.position(info.offset);
                    ob.limit(info.offset + info.size);
                    mux.writeSampleData(trackRef[0], ob, info);
                }
                enc.releaseOutputBuffer(eIdx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
        }
    }

    // =========================================================================
    // MULTI-SEGMENT AUDIO DSP + UNLIMITED TIMED AudioClip MUSIC/SFX MIXER
    // =========================================================================
    private static short[] buildStudioAudioPcm(File input, int mainAudioTrack, Ds2MediaProcessor.VideoParams p,
                                               Ds2MediaProcessor.Progress cb, int p0, int p1) throws Exception {
        long totalTlMs = Ds2VideoProject.totalTimelineMs(p);
        int totalFrames = Math.max(1, (int) Math.round(totalTlMs * 48.0));
        float[] fbuf = new float[totalFrames * 2];

        // 1. Assemble per-segment audio from main video OR inserted external video clips!
        if (p.audioMode != 2 && !p.bgmReplaceOriginal) {
            int dstCursor = 0;
            int segCount = p.segments.size();
            for (int si = 0; si < segCount && (cb == null || !cb.cancelled()); si++) {
                Ds2VideoProject.Segment seg = p.segments.get(si);
                int segFrames = Math.max(1, (int) Math.round(seg.timelineDurationMs() * 48.0));
                if (seg.kind == Ds2VideoProject.SEG_VIDEO && !seg.muted && seg.volume > 0) {
                    File srcF = seg.mediaPath != null ? new File(seg.mediaPath) : input;
                    int trk = seg.mediaPath != null ? findAudioTrackInFile(srcF) : mainAudioTrack;
                    if (trk >= 0 && srcF.isFile()) {
                        float[] segPcm = decodeAudioRangeTo48k(srcF, trk, seg.startMs * 1000L, seg.endMs * 1000L, seg.speed, cb);
                        float segGain = (seg.volume / 100f) * (p.audioVolume / 100f);
                        int copyF = Math.min(segFrames, segPcm.length / 2);
                        int ramp = Math.min(480, copyF / 4);
                        for (int i = 0; i < copyF && (dstCursor + i) < totalFrames; i++) {
                            float env = segGain;
                            if (ramp > 0 && i < ramp) env *= (i / (float) ramp);
                            else if (ramp > 0 && i >= copyF - ramp) env *= ((copyF - i) / (float) ramp);
                            fbuf[(dstCursor + i) * 2] = segPcm[i * 2] * env;
                            fbuf[(dstCursor + i) * 2 + 1] = segPcm[i * 2 + 1] * env;
                        }
                    }
                }
                dstCursor += segFrames;
                if (cb != null) cb.onProgress(p0 + ((si + 1) * (p1 - p0) / Math.max(1, segCount * 2)), null);
            }
        }

        // 2. Decode & mix ALL multi-clip Music/SFX tracks (p.audioClips) at exact millisecond timestamps!
        if (!p.audioClips.isEmpty()) {
            for (Ds2VideoProject.AudioClip ac : p.audioClips) {
                if (cb != null && cb.cancelled()) break;
                if (ac.muted || ac.volume <= 0 || ac.path == null) continue;
                File af = new File(ac.path);
                if (!af.isFile()) continue;
                int trk = findAudioTrackInFile(af);
                if (trk < 0) continue;

                long endDecodeUs = ac.loop ? Long.MAX_VALUE : (ac.trimInMs + ac.durationMs + 200L) * 1000L;
                float[] clipPcm = decodeAudioRangeTo48k(af, trk, Math.max(0L, ac.trimInMs * 1000L), endDecodeUs, 1.0f, cb);
                int clipFrames = clipPcm.length / 2;
                if (clipFrames <= 0) continue;

                int startF = Math.max(0, (int) Math.round(ac.timelineStartMs * 48.0));
                int durF = Math.max(1, (int) Math.round(ac.durationMs * 48.0));
                int limitF = Math.min(totalFrames - startF, ac.loop ? durF : Math.min(durF, clipFrames));
                int fiF = Math.max(0, (int) Math.round(ac.fadeInMs * 48.0));
                int foF = Math.max(0, (int) Math.round(ac.fadeOutMs * 48.0));
                float gain = ac.volume / 100f;

                for (int i = 0; i < limitF; i++) {
                    float env = gain;
                    if (fiF > 0 && i < fiF) env *= (i / (float) fiF);
                    if (foF > 0 && i >= limitF - foF) env *= Math.max(0f, (limitF - i) / (float) foF);
                    int bi = i % clipFrames;
                    fbuf[(startF + i) * 2] += clipPcm[bi * 2] * env;
                    fbuf[(startF + i) * 2 + 1] += clipPcm[bi * 2 + 1] * env;
                }
            }
        } else if (p.bgmPath != null && !p.bgmPath.isEmpty() && (cb == null || !cb.cancelled())) {
            // Backwards-compatible legacy single BGM track
            File bgmFile = new File(p.bgmPath);
            int trk = findAudioTrackInFile(bgmFile);
            if (trk >= 0) {
                float[] bgmPcm = decodeAudioRangeTo48k(bgmFile, trk, 0L, Long.MAX_VALUE, 1.0f, cb);
                int bgmFrames = bgmPcm.length / 2;
                if (bgmFrames > 0) {
                    float bgmGain = p.bgmVolume / 100f;
                    int limit = p.bgmLoop ? totalFrames : Math.min(totalFrames, bgmFrames);
                    for (int i = 0; i < limit; i++) {
                        int bi = i % bgmFrames;
                        fbuf[i * 2] += bgmPcm[bi * 2] * bgmGain;
                        fbuf[i * 2 + 1] += bgmPcm[bi * 2 + 1] * bgmGain;
                    }
                }
            }
        }

        // 2b. Mix audio from visible, unmuted Video PIP Overlays!
        for (Ds2StudioLayers.OverlayLayer ov : p.overlayLayers) {
            if (cb != null && cb.cancelled()) break;
            if (!ov.visible || !ov.isVideo || ov.videoMuted || ov.videoVolume <= 0 || ov.videoPath == null) continue;
            File vf = new File(ov.videoPath);
            if (!vf.isFile()) continue;
            int trk = findAudioTrackInFile(vf);
            if (trk < 0) continue;
            long ovEnd = Math.min(totalTlMs, ov.endMs);
            long ovDur = Math.max(0L, ovEnd - ov.startMs);
            if (ovDur < 100L) continue;
            long endDecUs = ov.videoLoop ? Long.MAX_VALUE : (ov.videoTrimInMs + ovDur + 200L) * 1000L;
            float[] pipPcm = decodeAudioRangeTo48k(vf, trk, Math.max(0L, ov.videoTrimInMs * 1000L), endDecUs, 1.0f, cb);
            int pipFrames = pipPcm.length / 2;
            if (pipFrames <= 0) continue;
            int startF = Math.max(0, (int) Math.round(ov.startMs * 48.0));
            int durF = Math.max(1, (int) Math.round(ovDur * 48.0));
            int limitF = Math.min(totalFrames - startF, ov.videoLoop ? durF : Math.min(durF, pipFrames));
            float gain = ov.videoVolume / 100f;
            for (int i = 0; i < limitF; i++) {
                int bi = i % pipFrames;
                fbuf[(startF + i) * 2] += pipPcm[bi * 2] * gain;
                fbuf[(startF + i) * 2 + 1] += pipPcm[bi * 2 + 1] * gain;
            }
        }

        // 3. Final Master Chain (EQ / Dynamics / Reverb / Normalize / Fade / Soft Limiter)
        short[] out = runMasteringChain(fbuf, totalFrames,
                p.eq60, p.eq230, p.eq910, p.eq3600, p.eq12000,
                p.noiseGate, p.compressor, p.stereoWidth, p.reverb,
                1.0f, p.normalize, p.fadeInDs * 100, p.fadeOutDs * 100);
        if (cb != null) cb.onProgress(p1, null);
        return out;
    }

    private static short[] runMasteringChain(float[] fbuf, int totalFrames,
                                             int eq60, int eq230, int eq910, int eq3600, int eq12000,
                                             int noiseGate, int compressor, int stereoWidth, int reverb,
                                             float masterGain, boolean normalize, int fadeInMs, int fadeOutMs) {
        if (eq60 != 0) Ds2MediaProcessor.applyBiquad(fbuf, totalFrames, 60.0, eq60, 0);
        if (eq230 != 0) Ds2MediaProcessor.applyBiquad(fbuf, totalFrames, 230.0, eq230, 1);
        if (eq910 != 0) Ds2MediaProcessor.applyBiquad(fbuf, totalFrames, 910.0, eq910, 1);
        if (eq3600 != 0) Ds2MediaProcessor.applyBiquad(fbuf, totalFrames, 3600.0, eq3600, 1);
        if (eq12000 != 0) Ds2MediaProcessor.applyBiquad(fbuf, totalFrames, 12000.0, eq12000, 2);

        if (noiseGate > 0) {
            float thresh = (noiseGate / 100f) * 0.045f, env = 0f, gate = 0f;
            for (int i = 0; i < totalFrames; i++) {
                float lvl = Math.max(Math.abs(fbuf[i * 2]), Math.abs(fbuf[i * 2 + 1]));
                env = env * 0.992f + lvl * 0.008f;
                gate = gate * 0.985f + (env >= thresh ? 1f : 0f) * 0.015f;
                fbuf[i * 2] *= gate; fbuf[i * 2 + 1] *= gate;
            }
        }
        if (compressor > 0) {
            float amt = compressor / 100f, thresh = 0.45f - amt * 0.28f, ratio = 1f + amt * 4.5f, makeup = 1f + amt * 0.85f, env = 0f;
            for (int i = 0; i < totalFrames; i++) {
                float lvl = Math.max(Math.abs(fbuf[i * 2]), Math.abs(fbuf[i * 2 + 1]));
                env = lvl > env ? (env * 0.92f + lvl * 0.08f) : (env * 0.9985f + lvl * 0.0015f);
                float g = (env > thresh ? (thresh + (env - thresh) / ratio) / Math.max(1e-5f, env) : 1f) * makeup;
                fbuf[i * 2] *= g; fbuf[i * 2 + 1] *= g;
            }
        }
        if (stereoWidth != 100) {
            float w = stereoWidth / 100f;
            for (int i = 0; i < totalFrames; i++) {
                float l = fbuf[i * 2], r = fbuf[i * 2 + 1], mid = (l + r) * 0.5f, side = (l - r) * 0.5f * w;
                fbuf[i * 2] = mid + side; fbuf[i * 2 + 1] = mid - side;
            }
        }
        if (reverb > 0) {
            float wet = (reverb / 100f) * 0.42f, fb = 0.72f + (reverb / 100f) * 0.14f;
            int[] delays = {1557, 1617, 1491, 1422}, idx = new int[4];
            float[][] combs = new float[4][];
            for (int k = 0; k < 4; k++) combs[k] = new float[delays[k]];
            for (int i = 0; i < totalFrames; i++) {
                float mono = (fbuf[i * 2] + fbuf[i * 2 + 1]) * 0.5f, sumL = 0f, sumR = 0f;
                for (int k = 0; k < 4; k++) {
                    float d = combs[k][idx[k]];
                    combs[k][idx[k]] = mono + d * fb;
                    if (++idx[k] >= delays[k]) idx[k] = 0;
                    if ((k & 1) == 0) sumL += d; else sumR += d;
                }
                fbuf[i * 2] = fbuf[i * 2] * (1f - wet * 0.35f) + sumL * wet * 0.5f;
                fbuf[i * 2 + 1] = fbuf[i * 2 + 1] * (1f - wet * 0.35f) + sumR * wet * 0.5f;
            }
        }

        float gain = masterGain;
        if (normalize) {
            float peak = 0.001f;
            for (float v : fbuf) peak = Math.max(peak, Math.abs(v));
            gain *= Math.min(3.5f, 0.92f / peak);
        }
        int fadeInF = Math.max(0, (int) Math.round(fadeInMs * 48.0));
        int fadeOutF = Math.max(0, (int) Math.round(fadeOutMs * 48.0));
        short[] out = new short[totalFrames * 2];
        for (int i = 0; i < totalFrames; i++) {
            float env = gain;
            if (fadeInF > 0 && i < fadeInF) env *= (i / (float) fadeInF);
            if (fadeOutF > 0 && i >= totalFrames - fadeOutF) env *= Math.max(0f, (totalFrames - i) / (float) fadeOutF);
            for (int c = 0; c < 2; c++) {
                float x = fbuf[i * 2 + c] * env, ax = Math.abs(x);
                if (ax > 0.9f) x = Math.copySign(0.9f + 0.1f * (float) Math.tanh((ax - 0.9f) / 0.1f), x);
                if (x > 1f) x = 1f; else if (x < -1f) x = -1f;
                out[i * 2 + c] = (short) Math.round(x * 32767f);
            }
        }
        return out;
    }

    private static int findAudioTrackInFile(File f) {
        if (f == null || !f.isFile()) return -1;
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(f.getAbsolutePath());
            return Ds2MediaProcessor.findTrack(ex, "audio/");
        } catch (Throwable ignored) {
            return -1;
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
        }
    }

    private static float[] decodeAudioRangeTo48k(File file, int audioTrack, long startUs, long endUs,
                                                 float speed, Ds2MediaProcessor.Progress cb) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(file.getAbsolutePath());
            ex.selectTrack(audioTrack);
            MediaFormat fmt = ex.getTrackFormat(audioTrack);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            int srcRate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 48000;
            int srcCh = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            dec = MediaCodec.createDecoderByType(mime);
            dec.configure(fmt, null, null, 0);
            dec.start();

            List<short[]> chunks = new ArrayList<>();
            int totalSamples = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            while (!outDone && (cb == null || !cb.cancelled())) {
                if (!inDone) {
                    int inIdx = dec.dequeueInputBuffer(10_000);
                    if (inIdx >= 0) {
                        ByteBuffer ib = dec.getInputBuffer(inIdx);
                        int n = ex.readSampleData(ib, 0);
                        long pts = ex.getSampleTime();
                        if (n < 0 || pts > endUs) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(inIdx, 0, n, pts, 0);
                            ex.advance();
                        }
                    }
                }
                int outIdx = dec.dequeueOutputBuffer(info, 10_000);
                if (outIdx >= 0) {
                    ByteBuffer ob = dec.getOutputBuffer(outIdx);
                    if (ob != null && info.size > 0 && info.presentationTimeUs >= startUs - 40_000L) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ShortBuffer sb = ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                        int count = sb.remaining();
                        short[] raw = new short[count];
                        sb.get(raw);
                        if (srcCh == 1) {
                            short[] stereo = new short[count * 2];
                            for (int i = 0; i < count; i++) { stereo[i * 2] = raw[i]; stereo[i * 2 + 1] = raw[i]; }
                            chunks.add(stereo); totalSamples += stereo.length;
                        } else if (srcCh > 2) {
                            int fr = count / srcCh;
                            short[] stereo = new short[fr * 2];
                            for (int i = 0; i < fr; i++) { stereo[i * 2] = raw[i * srcCh]; stereo[i * 2 + 1] = raw[i * srcCh + 1]; }
                            chunks.add(stereo); totalSamples += stereo.length;
                        } else {
                            chunks.add(raw); totalSamples += raw.length;
                        }
                    }
                    dec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }

            int srcFrames = totalSamples / 2;
            if (srcFrames <= 0) return new float[0];
            float[] stereoIn = new float[srcFrames * 2];
            int pos = 0;
            for (short[] c : chunks) for (short s : c) if (pos < stereoIn.length) stereoIn[pos++] = s / 32768f;
            chunks.clear();

            double step = (srcRate / 48000.0) * Math.max(0.25f, Math.min(4.0f, speed));
            int outFrames = Math.max(1, (int) (srcFrames / step));
            float[] resampled = new float[outFrames * 2];
            for (int i = 0; i < outFrames; i++) {
                double sp = i * step;
                int i0 = Math.min(srcFrames - 1, (int) sp);
                int i1 = Math.min(srcFrames - 1, i0 + 1);
                float frac = (float) (sp - i0);
                resampled[i * 2] = stereoIn[i0 * 2] * (1f - frac) + stereoIn[i1 * 2] * frac;
                resampled[i * 2 + 1] = stereoIn[i0 * 2 + 1] * (1f - frac) + stereoIn[i1 * 2 + 1] * frac;
            }
            return resampled;
        } finally {
            try { ex.release(); } catch (Throwable ignored) { }
            if (dec != null) { try { dec.stop(); } catch (Throwable ignored) { } try { dec.release(); } catch (Throwable ignored) { } }
        }
    }

    // =========================================================================
    // EGL14 / OpenGL ES 2.0 HARDWARE COMPOSITOR (Video OES + Still/Gap 2D + Timed Text/Overlay 2D)
    // =========================================================================
    private static final class StudioGlExporter implements SurfaceTexture.OnFrameAvailableListener {
        private final EGLDisplay dpy;
        private final EGLContext ctx;
        private final EGLSurface surf;
        private final int oesTexId, ovTexId, stillTexId, lutTexId, prog, stillProg;
        private final int aPos, aUv, uMat, uLook, uTone, uTone2, uFx, uFx2, uRes, uTrans, sTexLoc, sOvLoc, uHasOv;
        private final int uProFx, uProFx2, sLutLoc, uLutInfo;
        private int uploadedLutSize = 0;
        private final int saPos, saUv, sStillLoc, sStillOvLoc, sStillHasOv, sStillTrans;
        private final FloatBuffer quad, stillQuad;
        private final float[] stMat = new float[16];
        private final SurfaceTexture st;
        private final Surface decSurf;
        private final Object frameLock = new Object();
        private boolean frameAvail;
        private final int width, height, fgX, fgY, fgW, fgH;
        private final Ds2MediaProcessor.VideoParams p;

        private final boolean hasAnyLayers;
        private Bitmap ovBmp;
        private Canvas ovCanvas;
        private long lastOvSignature = Long.MIN_VALUE;
        private boolean ovActiveNow = false;

        StudioGlExporter(Surface encSurface, int w, int h, int contentW, int contentH, Ds2MediaProcessor.VideoParams p) {
            this.width = w; this.height = h; this.p = p;
            if (p.canvasAspectIdx > 0 && p.canvasBgMode != 4) {
                float sc = Math.min(w / (float) Math.max(16, contentW), h / (float) Math.max(16, contentH));
                this.fgW = Math.max(2, Math.round(contentW * sc));
                this.fgH = Math.max(2, Math.round(contentH * sc));
                this.fgX = (w - this.fgW) / 2;
                this.fgY = (h - this.fgH) / 2;
            } else {
                this.fgX = 0; this.fgY = 0; this.fgW = w; this.fgH = h;
            }
            this.hasAnyLayers = !p.textLayers.isEmpty() || !p.overlayLayers.isEmpty();

            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] ver = new int[2];
            EGL14.eglInitialize(dpy, ver, 0, ver, 1);
            int[] attr = {
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE
            };
            EGLConfig[] cfgs = new EGLConfig[1];
            int[] n = new int[1];
            EGL14.eglChooseConfig(dpy, attr, 0, cfgs, 0, 1, n, 0);
            ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT,
                    new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            surf = EGL14.eglCreateWindowSurface(dpy, cfgs[0], encSurface, new int[] {EGL14.EGL_NONE}, 0);
            EGL14.eglMakeCurrent(dpy, surf, surf, ctx);

            int[] texIds = new int[4];
            GLES20.glGenTextures(4, texIds, 0);
            oesTexId = texIds[0];
            ovTexId = texIds[1];
            stillTexId = texIds[2];
            lutTexId = texIds[3];

            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

            ByteBuffer dummyPx = ByteBuffer.allocateDirect(4);
            dummyPx.put(new byte[] {(byte) 0, (byte) 0, (byte) 0, (byte) 0}).position(0);
            for (int tid : new int[] {ovTexId, stillTexId, lutTexId}) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tid);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                dummyPx.position(0);
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, dummyPx);
            }

            String vs = "attribute vec2 aPos; attribute vec2 aUv; uniform mat4 uMat; varying vec2 vUv; varying vec2 vScr;"
                    + "void main(){ gl_Position=vec4(aPos,0.0,1.0); vScr=aPos*0.5+0.5; vUv=(uMat*vec4(aUv,0.0,1.0)).xy; }";

            String baseFs = Ds2VideoProject.buildVideoFragmentShader();
            String fs = baseFs.replace(
                    "uniform samplerExternalOES sTex;",
                    "uniform samplerExternalOES sTex; uniform sampler2D sOv; uniform float uHasOv;")
                    .replace(
                    "  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);\n}",
                    "  c = clamp(c, 0.0, 1.0);\n"
                    + "  if(uHasOv > 0.5){\n"
                    + "    vec4 ov = texture2D(sOv, vec2(vScr.x, 1.0 - vScr.y));\n"
                    + "    c = clamp(c * (1.0 - ov.a) + ov.rgb, 0.0, 1.0);\n"
                    + "  }\n"
                    + "  gl_FragColor = vec4(c, 1.0);\n}");

            prog = linkProgram(vs, fs);
            aPos = GLES20.glGetAttribLocation(prog, "aPos");
            aUv = GLES20.glGetAttribLocation(prog, "aUv");
            uMat = GLES20.glGetUniformLocation(prog, "uMat");
            uLook = GLES20.glGetUniformLocation(prog, "uLook");
            uTone = GLES20.glGetUniformLocation(prog, "uTone");
            uTone2 = GLES20.glGetUniformLocation(prog, "uTone2");
            uFx = GLES20.glGetUniformLocation(prog, "uFx");
            uFx2 = GLES20.glGetUniformLocation(prog, "uFx2");
            uRes = GLES20.glGetUniformLocation(prog, "uRes");
            uTrans = GLES20.glGetUniformLocation(prog, "uTrans");
            sTexLoc = GLES20.glGetUniformLocation(prog, "sTex");
            sOvLoc = GLES20.glGetUniformLocation(prog, "sOv");
            uHasOv = GLES20.glGetUniformLocation(prog, "uHasOv");
            uProFx = GLES20.glGetUniformLocation(prog, "uProFx");
            uProFx2 = GLES20.glGetUniformLocation(prog, "uProFx2");
            sLutLoc = GLES20.glGetUniformLocation(prog, "sLut");
            uLutInfo = GLES20.glGetUniformLocation(prog, "uLutInfo");
            if (p.customLutPath != null && !p.customLutPath.isEmpty()) {
                Ds2CustomLibrary.CubeLut cl = Ds2CustomLibrary.loadCubeLut(p.customLutPath);
                if (cl != null) {
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE3);
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId);
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, cl.toGlStripBitmap(), 0);
                    uploadedLutSize = cl.size;
                }
            }

            // 2D Still/Gap + Timed Overlay Compositor Shader
            String svs = "attribute vec2 aPos; attribute vec2 aUv; varying vec2 vUv;"
                    + "void main(){ gl_Position=vec4(aPos,0.0,1.0); vUv=aUv; }";
            String sfs = "precision mediump float; varying vec2 vUv; uniform sampler2D sStill; uniform sampler2D sOv;"
                    + "uniform float uHasOv; uniform vec2 uTrans;"
                    + "void main(){"
                    + "  vec3 c = texture2D(sStill, vUv).rgb;"
                    + "  if(uTrans.x > 0.005) c *= (1.0 - clamp(uTrans.x, 0.0, 1.0));"
                    + "  if(uTrans.y > 0.005) c = mix(c, vec3(1.0), clamp(uTrans.y, 0.0, 1.0));"
                    + "  if(uHasOv > 0.5){ vec4 ov = texture2D(sOv, vUv); c = clamp(c * (1.0 - ov.a) + ov.rgb, 0.0, 1.0); }"
                    + "  gl_FragColor = vec4(c, 1.0);"
                    + "}";
            stillProg = linkProgram(svs, sfs);
            saPos = GLES20.glGetAttribLocation(stillProg, "aPos");
            saUv = GLES20.glGetAttribLocation(stillProg, "aUv");
            sStillLoc = GLES20.glGetUniformLocation(stillProg, "sStill");
            sStillOvLoc = GLES20.glGetUniformLocation(stillProg, "sOv");
            sStillHasOv = GLES20.glGetUniformLocation(stillProg, "uHasOv");
            sStillTrans = GLES20.glGetUniformLocation(stillProg, "uTrans");

            float ecL = p.cropL, ecT = p.cropT, ecR = p.cropR, ecB = p.cropB;
            if (p.canvasAspectIdx > 0 && p.canvasBgMode == 4) {
                float vidAsp = Math.max(16f, contentW) / Math.max(16f, contentH);
                float outAsp = w / (float) Math.max(1, h);
                if (vidAsp > outAsp) {
                    float keep = outAsp / vidAsp; float pad = (ecR - ecL) * (1f - keep) * 0.5f;
                    ecL += pad; ecR -= pad;
                } else {
                    float keep = vidAsp / outAsp; float pad = (ecB - ecT) * (1f - keep) * 0.5f;
                    ecT += pad; ecB -= pad;
                }
            }
            float u0 = p.flipH ? ecR : ecL, u1 = p.flipH ? ecL : ecR;
            float vTop = 1f - ecT, vBot = 1f - ecB;
            float v0 = p.flipV ? vTop : vBot, v1 = p.flipV ? vBot : vTop;
            float[][] uvs = {{u0, v0}, {u1, v0}, {u0, v1}, {u1, v1}};
            int rotSteps = ((p.rotateDeg % 360) + 360) % 360 / 90;
            for (int r = 0; r < rotSteps; r++) {
                float[] bl = uvs[0], br = uvs[1], tl = uvs[2], tr = uvs[3];
                uvs = new float[][] {tl, bl, tr, br};
            }
            float[] verts = {
                    -1f, -1f, uvs[0][0], uvs[0][1],
                     1f, -1f, uvs[1][0], uvs[1][1],
                    -1f,  1f, uvs[2][0], uvs[2][1],
                     1f,  1f, uvs[3][0], uvs[3][1]
            };
            quad = ByteBuffer.allocateDirect(verts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(verts).position(0);

            float[] sVerts = {-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f};
            stillQuad = ByteBuffer.allocateDirect(sVerts.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            stillQuad.put(sVerts).position(0);

            if (hasAnyLayers) {
                ovBmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                ovCanvas = new Canvas(ovBmp);
            }

            st = new SurfaceTexture(oesTexId);
            st.setOnFrameAvailableListener(this);
            decSurf = new Surface(st);
        }

        Surface decoderSurface() { return decSurf; }

        @Override public void onFrameAvailable(SurfaceTexture s) {
            synchronized (frameLock) { frameAvail = true; frameLock.notifyAll(); }
        }

        void uploadStillBitmap(Bitmap src, int bgColor) {
            Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(frame);
            c.drawColor(0xFF000000 | (bgColor & 0xFFFFFF));
            if (src != null && !src.isRecycled()) {
                float sc = Math.min(width / (float) src.getWidth(), height / (float) src.getHeight());
                float dw = src.getWidth() * sc, dh = src.getHeight() * sc;
                c.drawBitmap(src, null, new android.graphics.RectF((width - dw) * 0.5f, (height - dh) * 0.5f,
                        (width + dw) * 0.5f, (height + dh) * 0.5f), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTexId);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, frame, 0);
            frame.recycle();
        }

        void drawStillFrame(long ptsNs, long tlMs, Ds2VideoProject.EvalGrade g) {
            updateOverlayTextureIfNeeded(tlMs);
            GLES20.glViewport(0, 0, width, height);
            GLES20.glUseProgram(stillProg);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTexId);
            GLES20.glUniform1i(sStillLoc, 2);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTexId);
            if (sStillOvLoc >= 0) GLES20.glUniform1i(sStillOvLoc, 1);
            GLES20.glUniform1f(sStillHasOv, ovActiveNow ? 1f : 0f);
            GLES20.glUniform2f(sStillTrans, g.transFadeBlack, g.transFadeWhite);

            stillQuad.position(0);
            GLES20.glVertexAttribPointer(saPos, 2, GLES20.GL_FLOAT, false, 16, stillQuad);
            GLES20.glEnableVertexAttribArray(saPos);
            stillQuad.position(2);
            GLES20.glVertexAttribPointer(saUv, 2, GLES20.GL_FLOAT, false, 16, stillQuad);
            GLES20.glEnableVertexAttribArray(saUv);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            EGLExt.eglPresentationTimeANDROID(dpy, surf, ptsNs);
            EGL14.eglSwapBuffers(dpy, surf);
        }

        private void updateOverlayTextureIfNeeded(long tlMs) {
            if (!hasAnyLayers) { ovActiveNow = false; return; }
            long sig = 0L;
            boolean hasActiveVideoPip = false;
            int bit = 0;
            for (int i = 0; i < p.overlayLayers.size() && bit < 32; i++, bit++) {
                Ds2StudioLayers.OverlayLayer ov = p.overlayLayers.get(i);
                if (ov.visible && tlMs >= ov.startMs && tlMs <= ov.endMs) {
                    sig |= (1L << bit);
                    if (ov.isVideo || ov.animIn > 0 || ov.animOut > 0) hasActiveVideoPip = true;
                }
            }
            bit = 32;
            for (int i = 0; i < p.textLayers.size() && bit < 63; i++, bit++) {
                Ds2StudioLayers.TextLayer tl = p.textLayers.get(i);
                if (tl.visible && tl.text != null && !tl.text.trim().isEmpty() && tlMs >= tl.startMs && tlMs <= tl.endMs) {
                    sig |= (1L << bit);
                    boolean hasAnimLayer = (tl.animIn > 0 || tl.animOut > 0);
                    if (hasAnimLayer) hasActiveVideoPip = true;
                }
            }
            long effSig = hasActiveVideoPip ? (sig ^ ((tlMs / 33L) << 40)) : sig;
            if (effSig == lastOvSignature) return;
            lastOvSignature = effSig;
            ovActiveNow = (sig != 0L);
            if (ovActiveNow) {
                ovCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                Ds2StudioLayers.drawAllLayers(ovCanvas, width, height, p.textLayers, p.overlayLayers, tlMs, true, false);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTexId);
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, ovBmp, 0);
            }
        }

        void awaitAndDraw(long ptsNs, long tlMs, Ds2VideoProject.EvalGrade g) {
            synchronized (frameLock) {
                long end = System.currentTimeMillis() + 1800;
                while (!frameAvail && System.currentTimeMillis() < end) {
                    try { frameLock.wait(250); } catch (InterruptedException ignored) { break; }
                }
                frameAvail = false;
            }
            st.updateTexImage();
            st.getTransformMatrix(stMat);
            updateOverlayTextureIfNeeded(tlMs);

            GLES20.glViewport(0, 0, width, height);
            GLES20.glUseProgram(prog);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId);
            if (sTexLoc >= 0) GLES20.glUniform1i(sTexLoc, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ovTexId);
            if (sOvLoc >= 0) GLES20.glUniform1i(sOvLoc, 1);
            GLES20.glUniform1f(uHasOv, ovActiveNow ? 1f : 0f);

            GLES20.glUniformMatrix4fv(uMat, 1, false, stMat, 0);
            GLES20.glUniform1i(uLook, g.lookIdx);
            GLES20.glUniform4f(uTone, g.brightness, g.contrast, g.saturation, g.warmth);
            GLES20.glUniform4f(uTone2, g.tint, g.fade, g.lookWeight, g.invert);
            GLES20.glUniform4f(uFx, g.vignette, g.sharpen, g.grain, g.chromaAb);
            GLES20.glUniform4f(uFx2, g.blur, g.scanlines, g.glitch, g.pixelate);
            GLES20.glUniform4f(uRes, 1f / width, 1f / height, (tlMs % 10000L) / 1000f, g.letterbox);
            GLES20.glUniform4f(uTrans, g.transFadeBlack, g.transFadeWhite, g.transZoom, 0f);
            if (uProFx >= 0) GLES20.glUniform4f(uProFx, g.beatShake, g.zoomPulse, g.flashPulse, g.prism);
            if (uProFx2 >= 0) GLES20.glUniform4f(uProFx2, g.filmBurn, g.dreamyGlow, g.radialBlur, g.whipOffset);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE3);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId);
            if (sLutLoc >= 0) GLES20.glUniform1i(sLutLoc, 3);
            if (uLutInfo >= 0) GLES20.glUniform2f(uLutInfo, uploadedLutSize, uploadedLutSize > 1 ? g.customLutWeight : 0f);

            if (fgW < width - 2 || fgH < height - 2) {
                if (p.canvasBgMode == 2) GLES20.glClearColor(0.04f, 0.07f, 0.15f, 1f);
                else if (p.canvasBgMode == 3) GLES20.glClearColor(0.12f, 0.09f, 0.05f, 1f);
                else GLES20.glClearColor(0f, 0f, 0f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                if (p.canvasBgMode == 0) {
                    GLES20.glUniform1f(uHasOv, 0f);
                    GLES20.glUniform4f(uTone, -0.14f, 1.0f, 0.92f, 0f);
                    GLES20.glUniform4f(uFx2, 1.0f, 0f, 0f, 0f);
                    GLES20.glUniform4f(uRes, 3.2f / width, 3.2f / height, (tlMs % 10000L) / 1000f, 0f);
                    GLES20.glUniform4f(uTrans, g.transFadeBlack, g.transFadeWhite, 1.18f, 0f);
                    quad.position(0);
                    GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
                    GLES20.glEnableVertexAttribArray(aPos);
                    quad.position(2);
                    GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad);
                    GLES20.glEnableVertexAttribArray(aUv);
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                    GLES20.glUniform4f(uTone, g.brightness, g.contrast, g.saturation, g.warmth);
                    GLES20.glUniform4f(uFx2, g.blur, g.scanlines, g.glitch, g.pixelate);
                    GLES20.glUniform4f(uRes, 1f / fgW, 1f / fgH, (tlMs % 10000L) / 1000f, g.letterbox);
                    GLES20.glUniform4f(uTrans, g.transFadeBlack, g.transFadeWhite, g.transZoom, 0f);
                }
                GLES20.glViewport(fgX, fgY, fgW, fgH);
                GLES20.glUniform1f(uHasOv, ovActiveNow ? 1f : 0f);
            }
            quad.position(0);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(aPos);
            quad.position(2);
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(aUv);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            EGLExt.eglPresentationTimeANDROID(dpy, surf, ptsNs);
            EGL14.eglSwapBuffers(dpy, surf);
        }

        void release() {
            Ds2PipFrameCache.releaseAll();
            if (ovBmp != null && !ovBmp.isRecycled()) { ovBmp.recycle(); ovBmp = null; }
            try { decSurf.release(); } catch (Throwable ignored) { }
            try { st.release(); } catch (Throwable ignored) { }
            try { EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); } catch (Throwable ignored) { }
            try { EGL14.eglDestroySurface(dpy, surf); } catch (Throwable ignored) { }
            try { EGL14.eglDestroyContext(dpy, ctx); } catch (Throwable ignored) { }
            try { EGL14.eglTerminate(dpy); } catch (Throwable ignored) { }
        }

        private static int linkProgram(String vs, String fs) {
            int v = compile(GLES20.GL_VERTEX_SHADER, vs);
            int f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
            int p = GLES20.glCreateProgram();
            GLES20.glAttachShader(p, v);
            GLES20.glAttachShader(p, f);
            GLES20.glLinkProgram(p);
            GLES20.glDeleteShader(v);
            GLES20.glDeleteShader(f);
            return p;
        }

        private static int compile(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            return s;
        }
    }
}
