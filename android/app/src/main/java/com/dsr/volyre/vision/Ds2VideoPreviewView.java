package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;
import android.view.TextureView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Volvision Studio v4 Ultra-Smooth ExoPlayer + OpenGL ES 2.0 Video Preview Engine:
 *  - Uses Media3 ExoPlayer as the hardware-synced MASTER CLOCK during video playback (zero periodic
 *    re-seeking mid-segment -> completely eliminates the split-second MediaPlayer stutter!).
 *  - Seamless contiguous split playback (plays right across split points in the same source file with
 *    zero decoder flush), instant CLOSEST_SYNC scrubbing with automatic trailing EXACT frame settle,
 *    pitch-safe 0.25x–4.0x speed, and ExoPlayer-synced multi-track Music/SFX audio mixing.
 *  - Dedicated EGL14 OpenGL ES 2.0 render thread for live 16 GPU looks, timed FX clips, crop & transitions.
 */
final class Ds2VideoPreviewView extends TextureView implements TextureView.SurfaceTextureListener {
    interface Listener {
        void onPrepared(int videoW, int videoH, long sourceDurationMs);
        void onPlayheadChanged(long timelineMs, boolean playing);
    }

    private final Context appCtx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Ds2MediaProcessor.VideoParams params;
    private final File mainVideoFile;
    private Listener listener;

    private ExoPlayer exo;
    private Surface activeDecoderSurface;
    private String loadedVideoPath = null;
    private boolean mainPreparedNotified = false;
    private volatile boolean prepared = false;
    private volatile boolean playing = false;
    private volatile boolean released = false;
    private volatile boolean compareOriginal = false;
    private volatile boolean showFullCropFrame = false;

    private volatile int videoW = 1280, videoH = 720;
    private volatile long sourceDurMs = 1000L;
    private volatile long playheadMs = 0L;
    private long lastTickUptimeMs = 0L;
    private int activeSegIdx = -1;
    private float appliedSpeed = 1f;
    private float appliedVol = -1f;

    // Frame-driven coalesced scrubbing: 25ms SeekParameters decodes intermediate frames smoothly (no 1-2s keyframe skips!)
    private static final SeekParameters SCRUB_SEEK_PARAMS = new SeekParameters(25_000L, 25_000L);
    private long lastScrubSeekMs = 0L;
    private long pendingExactSrcMs = -1L;
    private boolean scrubInFlight = false;
    private long scrubInFlightStartMs = 0L;
    private long queuedScrubSrcMs = -1L;
    private long lastDispatchedScrubSrcMs = -1L;
    private final Runnable exactSettleRun = this::performExactSettle;
    private final Runnable scrubWatchdogRun = this::onScrubWatchdog;

    // Live synced Music / SFX clip ExoPlayers (keyed by AudioClip.id)
    private final Map<Integer, ExoPlayer> audioPlayers = new HashMap<>();
    private final Map<Integer, String> audioPaths = new HashMap<>();

    private final Ds2VideoProject.SourcePos tmpPos = new Ds2VideoProject.SourcePos();
    private RenderThread renderThread;

    private final Runnable clockTick = this::onClockTick;

    Ds2VideoPreviewView(Context ctx, File videoFile, Ds2MediaProcessor.VideoParams params) {
        super(ctx);
        this.appCtx = ctx.getApplicationContext();
        this.mainVideoFile = videoFile;
        this.params = params;
        setOpaque(true);
        setSurfaceTextureListener(this);
        ui.post(clockTick);
    }

    private void onClockTick() {
        if (released) return;
        if (playing) {
            long now = SystemClock.uptimeMillis();
            long dt = lastTickUptimeMs > 0 ? Math.min(64L, Math.max(1L, now - lastTickUptimeMs)) : 16L;
            lastTickUptimeMs = now;

            long total = Ds2VideoProject.totalTimelineMs(params);
            if (params.segments.isEmpty()) {
                Ds2VideoProject.ensureDefaultSegment(params, sourceDurMs);
            }

            // Determine current active segment safely
            if (activeSegIdx < 0 || activeSegIdx >= params.segments.size()) {
                Ds2VideoProject.mapTimelineToSource(params, playheadMs, tmpPos);
                activeSegIdx = tmpPos.segIdx;
            }

            Ds2VideoProject.Segment seg = (!params.segments.isEmpty() && activeSegIdx >= 0 && activeSegIdx < params.segments.size())
                    ? params.segments.get(activeSegIdx) : null;

            if (seg != null && seg.kind == Ds2VideoProject.SEG_VIDEO) {
                long segStartTl = Ds2VideoProject.segmentStartOnTimeline(params, activeSegIdx);
                long segDurTl = seg.timelineDurationMs();
                float sp = Math.max(0.25f, Math.min(4.0f, seg.speed));

                if (exo != null && prepared) {
                    int st = exo.getPlaybackState();
                    if (st == Player.STATE_READY || st == Player.STATE_ENDED) {
                        if (st == Player.STATE_READY && !exo.getPlayWhenReady()) {
                            exo.setPlayWhenReady(true);
                        }
                        long srcPos = Math.max(0L, exo.getCurrentPosition());
                        boolean reachedSegEnd = (st == Player.STATE_ENDED) || (srcPos >= seg.endMs - 14L);
                        if (reachedSegEnd) {
                            advanceAfterSegment(activeSegIdx, segStartTl + segDurTl, total);
                        } else {
                            // ExoPlayer IS the master clock — derive exact timeline ms without ever re-seeking!
                            long localSrc = Math.max(0L, srcPos - seg.startMs);
                            long localTl = Math.min(segDurTl, Math.round(localSrc / (double) sp));
                            playheadMs = Math.min(total, segStartTl + localTl);
                        }
                    }
                }
                syncMusicClips(playheadMs, true, false);
                if (listener != null) listener.onPlayheadChanged(playheadMs, true);
                // Hardware decoder wakes RenderThread on every new video frame; only force redraw during transitions/FX
                if (needsPerTickShaderRedraw(seg, playheadMs - segStartTl)) {
                    requestRender();
                }
            } else {
                // Inserted Photo / Freeze-Frame or Solid Color Gap -> smooth 60 FPS uptime clock
                playheadMs += dt;
                if (playheadMs >= total) {
                    playheadMs = 0L;
                    syncPlayerToPlayhead(true, true);
                } else {
                    Ds2VideoProject.mapTimelineToSource(params, playheadMs, tmpPos);
                    if (tmpPos.segIdx != activeSegIdx) {
                        syncPlayerToPlayhead(true, false);
                    }
                }
                syncMusicClips(playheadMs, true, false);
                if (listener != null) listener.onPlayheadChanged(playheadMs, true);
                requestRender();
            }
        }
        ui.postDelayed(clockTick, 16);
    }

    private void advanceAfterSegment(int finishedIdx, long segEndTl, long totalTl) {
        if (finishedIdx + 1 < params.segments.size()) {
            Ds2VideoProject.Segment prev = params.segments.get(finishedIdx);
            Ds2VideoProject.Segment next = params.segments.get(finishedIdx + 1);
            playheadMs = Math.min(totalTl, segEndTl + 1L);
            activeSegIdx = finishedIdx + 1;

            if (next.kind == Ds2VideoProject.SEG_VIDEO) {
                String prevPath = prev.mediaPath != null ? prev.mediaPath : mainVideoFile.getAbsolutePath();
                String nextPath = next.mediaPath != null ? next.mediaPath : mainVideoFile.getAbsolutePath();
                boolean contiguousSameFile = prevPath.equals(nextPath)
                        && Math.abs(next.startMs - prev.endMs) <= 45L
                        && exo != null && prepared && nextPath.equals(loadedVideoPath);
                if (contiguousSameFile) {
                    // Seamless zero-seek cut across split point in the same video file!
                    applyAudioAndSpeed();
                    if (playing && !exo.getPlayWhenReady()) exo.setPlayWhenReady(true);
                } else {
                    syncPlayerToPlayhead(true, true);
                }
            } else {
                syncPlayerToPlayhead(true, true);
            }
        } else {
            // Reached end of timeline -> loop cleanly to 0
            playheadMs = 0L;
            syncPlayerToPlayhead(true, true);
        }
    }

    private boolean needsPerTickShaderRedraw(Ds2VideoProject.Segment seg, long localTl) {
        if (seg.transitionIn > 0 && seg.transitionMs > 0 && localTl < seg.transitionMs + 60L) return true;
        if (params.grain > 0 || params.glitch > 0 || params.beatShake > 0 || params.zoomPulse > 0 || params.flashPulse > 0 || params.filmBurn > 0) return true;
        return false;
    }

    void setListener(Listener l) { this.listener = l; }
    long getPlayheadMs() { return playheadMs; }
    boolean isPlayingVideo() { return playing; }
    int getVideoWidth() { return videoW; }
    int getVideoHeight() { return videoH; }
    long getSourceDurationMs() { return sourceDurMs; }

    void setCompareOriginal(boolean raw) {
        compareOriginal = raw;
        requestRender();
    }

    void setShowFullCropFrame(boolean full) {
        showFullCropFrame = full;
        requestRender();
    }

    void notifyParamsChanged() {
        applyAudioAndSpeed();
        syncMusicClips(playheadMs, playing, false);
        requestRender();
    }

    void requestRender() {
        RenderThread rt = renderThread;
        if (rt != null) rt.wakeDraw();
    }

    void togglePlay() {
        if (playing) pauseVideo(); else playVideo();
    }

    void playVideo() {
        ui.removeCallbacks(exactSettleRun);
        ui.removeCallbacks(scrubWatchdogRun);
        pendingExactSrcMs = -1L;
        queuedScrubSrcMs = -1L;
        scrubInFlight = false;
        long total = Ds2VideoProject.totalTimelineMs(params);
        if (playheadMs >= Math.max(0L, total - 30L)) playheadMs = 0L;
        playing = true;
        lastTickUptimeMs = SystemClock.uptimeMillis();
        syncPlayerToPlayhead(true, true);
        syncMusicClips(playheadMs, true, true);
        if (listener != null) listener.onPlayheadChanged(playheadMs, true);
        requestRender();
    }

    void pauseVideo() {
        playing = false;
        if (exo != null) {
            try { exo.setPlayWhenReady(false); } catch (Throwable ignored) { }
        }
        pauseAllMusicPlayers();
        if (listener != null) listener.onPlayheadChanged(playheadMs, false);
        requestRender();
    }

    /** Frame-smooth timeline scrubbing: decodes intermediate frames via coalesced 25ms seeks pumped on each rendered frame. */
    void scrubTimelineMs(long tlMs) {
        long total = Ds2VideoProject.totalTimelineMs(params);
        playheadMs = Math.max(0L, Math.min(total, tlMs));
        lastTickUptimeMs = SystemClock.uptimeMillis();

        Ds2VideoProject.mapTimelineToSource(params, playheadMs, tmpPos);
        activeSegIdx = tmpPos.segIdx;

        if (tmpPos.segKind == Ds2VideoProject.SEG_VIDEO) {
            String wantPath = tmpPos.mediaPath != null ? tmpPos.mediaPath : mainVideoFile.getAbsolutePath();
            if (!wantPath.equals(loadedVideoPath) && activeDecoderSurface != null) {
                scrubInFlight = false;
                queuedScrubSrcMs = -1L;
                loadSourceIntoExo(activeDecoderSurface, wantPath, tmpPos.sourceMs);
            } else if (exo != null && prepared) {
                pendingExactSrcMs = tmpPos.sourceMs;
                queuedScrubSrcMs = tmpPos.sourceMs;
                pumpNextScrubSeek();
                ui.removeCallbacks(exactSettleRun);
                ui.postDelayed(exactSettleRun, 130L);
            }
        } else {
            scrubInFlight = false;
            queuedScrubSrcMs = -1L;
            if (exo != null) {
                try { exo.setPlayWhenReady(false); } catch (Throwable ignored) { }
            }
            requestRender();
        }
        if (playing) syncMusicClips(playheadMs, true, true);
        if (listener != null) listener.onPlayheadChanged(playheadMs, playing);
    }

    private void pumpNextScrubSeek() {
        if (released || playing || exo == null || !prepared || queuedScrubSrcMs < 0L) return;
        long now = SystemClock.uptimeMillis();
        if (scrubInFlight && (now - scrubInFlightStartMs) < 85L) return;
        long target = queuedScrubSrcMs;
        queuedScrubSrcMs = -1L;
        if (lastDispatchedScrubSrcMs >= 0L && Math.abs(target - lastDispatchedScrubSrcMs) < 12L) {
            scrubInFlight = false;
            return;
        }
        scrubInFlight = true;
        scrubInFlightStartMs = now;
        lastScrubSeekMs = now;
        lastDispatchedScrubSrcMs = target;
        seekExoWithParams(target, SCRUB_SEEK_PARAMS);
        ui.removeCallbacks(scrubWatchdogRun);
        ui.postDelayed(scrubWatchdogRun, 95L);
    }

    private void onScrubFrameReady() {
        if (released || playing) return;
        if (scrubInFlight) {
            scrubInFlight = false;
            ui.removeCallbacks(scrubWatchdogRun);
            if (queuedScrubSrcMs >= 0L) {
                pumpNextScrubSeek();
            }
        }
    }

    private void onScrubWatchdog() {
        if (released || playing) return;
        scrubInFlight = false;
        if (queuedScrubSrcMs >= 0L) pumpNextScrubSeek();
    }

    /** Finalizes a scrub gesture with a single frame-accurate EXACT seek. */
    void finishScrub() {
        ui.removeCallbacks(exactSettleRun);
        ui.removeCallbacks(scrubWatchdogRun);
        queuedScrubSrcMs = -1L;
        scrubInFlight = false;
        performExactSettle();
    }

    private void performExactSettle() {
        if (released || playing || exo == null || !prepared || pendingExactSrcMs < 0L) return;
        long target = pendingExactSrcMs;
        pendingExactSrcMs = -1L;
        lastDispatchedScrubSrcMs = target;
        seekExoWithParams(target, SeekParameters.EXACT);
    }

    /** General seek (auto-coalesces rapid calls during drag, exact seek for discrete taps/jumps). */
    void seekTimelineMs(long tlMs) {
        long now = SystemClock.uptimeMillis();
        if (!playing && now - lastScrubSeekMs < 95L) {
            scrubTimelineMs(tlMs);
            return;
        }
        lastScrubSeekMs = now;
        ui.removeCallbacks(exactSettleRun);
        pendingExactSrcMs = -1L;
        long total = Ds2VideoProject.totalTimelineMs(params);
        playheadMs = Math.max(0L, Math.min(total, tlMs));
        lastTickUptimeMs = now;
        syncPlayerToPlayhead(true, true);
        syncMusicClips(playheadMs, playing, true);
        if (listener != null) listener.onPlayheadChanged(playheadMs, playing);
        requestRender();
    }

    void stepFrames(int deltaFrames) {
        pauseVideo();
        ui.removeCallbacks(exactSettleRun);
        pendingExactSrcMs = -1L;
        long total = Ds2VideoProject.totalTimelineMs(params);
        playheadMs = Math.max(0L, Math.min(total, playheadMs + deltaFrames * 33L));
        syncPlayerToPlayhead(true, true);
        syncMusicClips(playheadMs, false, true);
        if (listener != null) listener.onPlayheadChanged(playheadMs, false);
        requestRender();
    }

    private void syncPlayerToPlayhead(boolean forceSeek, boolean exactSeek) {
        Ds2VideoProject.mapTimelineToSource(params, playheadMs, tmpPos);
        activeSegIdx = tmpPos.segIdx;

        if (tmpPos.segKind != Ds2VideoProject.SEG_VIDEO) {
            if (exo != null) {
                try { exo.setPlayWhenReady(false); } catch (Throwable ignored) { }
            }
            return;
        }

        String wantPath = tmpPos.mediaPath != null ? tmpPos.mediaPath : mainVideoFile.getAbsolutePath();
        if (!wantPath.equals(loadedVideoPath) && activeDecoderSurface != null) {
            loadSourceIntoExo(activeDecoderSurface, wantPath, tmpPos.sourceMs);
            return;
        }
        if (!prepared || exo == null) return;
        applyAudioAndSpeed();
        if (forceSeek) {
            long cur = Math.max(0L, exo.getCurrentPosition());
            if (Math.abs(cur - tmpPos.sourceMs) > 25L || exo.getPlaybackState() == Player.STATE_ENDED) {
                seekExo(tmpPos.sourceMs, exactSeek);
            }
        }
        try {
            exo.setPlayWhenReady(playing);
        } catch (Throwable ignored) { }
    }

    private void applyAudioAndSpeed() {
        if (!prepared || exo == null) return;
        Ds2VideoProject.mapTimelineToSource(params, playheadMs, tmpPos);
        if (tmpPos.segKind != Ds2VideoProject.SEG_VIDEO) return;
        Ds2VideoProject.Segment seg = (tmpPos.segIdx >= 0 && tmpPos.segIdx < params.segments.size())
                ? params.segments.get(tmpPos.segIdx) : null;
        float vol;
        if (params.audioMode == 2 || params.bgmReplaceOriginal || (seg != null && seg.muted)) {
            vol = 0f;
        } else {
            vol = Math.min(1f, (params.audioVolume / 100f) * (seg != null ? seg.volume / 100f : 1f));
        }
        if (Math.abs(vol - appliedVol) > 0.005f) {
            appliedVol = vol;
            try { exo.setVolume(vol); } catch (Throwable ignored) { }
        }

        float targetSp = Math.max(0.25f, Math.min(4.0f, tmpPos.speed));
        if (Math.abs(targetSp - appliedSpeed) > 0.01f) {
            appliedSpeed = targetSp;
            try {
                // ExoPlayer Sonic processor keeps audio pitch-natural and frame pacing silky smooth!
                exo.setPlaybackParameters(new PlaybackParameters(targetSp));
            } catch (Throwable ignored) { }
        }
    }

    private void seekExo(long srcMs, boolean exact) {
        seekExoWithParams(srcMs, exact ? SeekParameters.EXACT : SCRUB_SEEK_PARAMS);
    }

    private void seekExoWithParams(long srcMs, SeekParameters sp) {
        if (exo == null || !prepared) return;
        long dur = exo.getDuration();
        long maxD = dur > 0 ? dur : Math.max(sourceDurMs, srcMs + 100L);
        long clamped = Math.max(0L, Math.min(Math.max(0L, maxD - 10L), srcMs));
        try {
            exo.setSeekParameters(sp != null ? sp : SeekParameters.EXACT);
            exo.seekTo(clamped);
        } catch (Throwable ignored) { }
    }

    // ---- Live Multi-Clip Music / SFX Preview Sync (Powered by Media3 ExoPlayer) ----
    private void syncMusicClips(long tlMs, boolean isPlaying, boolean forceResync) {
        if (released) return;
        Iterator<Map.Entry<Integer, ExoPlayer>> it = audioPlayers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, ExoPlayer> e = it.next();
            int key = e.getKey();
            boolean exists = false;
            for (Ds2VideoProject.AudioClip ac : params.audioClips) if (ac.id == key) { exists = true; break; }
            if (!exists) {
                for (Ds2StudioLayers.OverlayLayer ov : params.overlayLayers) {
                    if (ov.isVideo && -(ov.id + 100000) == key) { exists = true; break; }
                }
            }
            if (!exists) {
                try { e.getValue().release(); } catch (Throwable ignored) { }
                it.remove();
                audioPaths.remove(key);
            }
        }

        for (Ds2VideoProject.AudioClip ac : params.audioClips) {
            if (ac.path == null || ac.muted || ac.volume <= 0) {
                ExoPlayer am = audioPlayers.get(ac.id);
                if (am != null) try { if (am.getPlayWhenReady()) am.setPlayWhenReady(false); } catch (Throwable ignored) { }
                continue;
            }
            boolean inWindow = tlMs >= ac.timelineStartMs && tlMs <= ac.timelineEndMs();
            ExoPlayer am = audioPlayers.get(ac.id);
            if (!inWindow || !isPlaying) {
                if (am != null) try { if (am.getPlayWhenReady()) am.setPlayWhenReady(false); } catch (Throwable ignored) { }
                continue;
            }
            if (am == null || !ac.path.equals(audioPaths.get(ac.id))) {
                if (am != null) { try { am.release(); } catch (Throwable ignored) { } }
                try {
                    ExoPlayer np = new ExoPlayer.Builder(appCtx).build();
                    np.setMediaItem(MediaItem.fromUri(Uri.fromFile(new File(ac.path))));
                    np.setRepeatMode(ac.loop ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
                    np.prepare();
                    audioPlayers.put(ac.id, np);
                    audioPaths.put(ac.id, ac.path);
                    am = np;
                    forceResync = true;
                } catch (Throwable ignored) {
                    continue;
                }
            }
            try {
                am.setRepeatMode(ac.loop ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
                long localMs = tlMs - ac.timelineStartMs;
                long dur = am.getDuration();
                long srcDur = dur > 250L ? dur : 600_000L;
                long avail = Math.max(250L, srcDur - ac.trimInMs);
                long targetPos = ac.trimInMs + (ac.loop ? (localMs % avail) : localMs);
                if (!ac.loop && dur > 250L && targetPos >= dur) {
                    if (am.getPlayWhenReady()) am.setPlayWhenReady(false);
                    continue;
                }
                float env = Math.min(1f, ac.volume / 100f);
                if (ac.fadeInMs > 0 && localMs < ac.fadeInMs) env *= Math.max(0f, localMs / (float) ac.fadeInMs);
                long remMs = ac.timelineEndMs() - tlMs;
                if (ac.fadeOutMs > 0 && remMs < ac.fadeOutMs) env *= Math.max(0f, remMs / (float) ac.fadeOutMs);
                am.setVolume(env);

                boolean wasPlaying = am.getPlayWhenReady();
                long curPos = Math.max(0L, am.getCurrentPosition());
                if (forceResync || !wasPlaying || Math.abs(curPos - targetPos) > 450L) {
                    am.seekTo(targetPos);
                }
                if (!wasPlaying) am.setPlayWhenReady(true);
            } catch (Throwable ignored) { }
        }

        // Also live-sync audio from visible, unmuted Video PIP overlay layers!
        for (Ds2StudioLayers.OverlayLayer ov : params.overlayLayers) {
            if (!ov.isVideo || ov.videoPath == null) continue;
            int pipKey = -(ov.id + 100000);
            ExoPlayer pm = audioPlayers.get(pipKey);
            boolean inWin = ov.visible && !ov.videoMuted && ov.videoVolume > 0 && tlMs >= ov.startMs && tlMs <= ov.endMs;
            if (!inWin || !isPlaying) {
                if (pm != null) try { if (pm.getPlayWhenReady()) pm.setPlayWhenReady(false); } catch (Throwable ignored) { }
                continue;
            }
            if (pm == null || !ov.videoPath.equals(audioPaths.get(pipKey))) {
                if (pm != null) { try { pm.release(); } catch (Throwable ignored) { } }
                try {
                    ExoPlayer np = new ExoPlayer.Builder(appCtx).build();
                    np.setMediaItem(MediaItem.fromUri(Uri.fromFile(new File(ov.videoPath))));
                    np.setRepeatMode(ov.videoLoop ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
                    np.prepare();
                    audioPlayers.put(pipKey, np);
                    audioPaths.put(pipKey, ov.videoPath);
                    pm = np;
                    forceResync = true;
                } catch (Throwable ignored) { continue; }
            }
            try {
                pm.setRepeatMode(ov.videoLoop ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
                long localMs = Math.max(0L, tlMs - ov.startMs);
                long dur = pm.getDuration();
                long srcDur = dur > 250L ? dur : Math.max(250L, ov.videoDurationMs);
                long avail = Math.max(250L, srcDur - ov.videoTrimInMs);
                long targetPos = ov.videoTrimInMs + (ov.videoLoop ? (localMs % avail) : localMs);
                if (!ov.videoLoop && dur > 250L && targetPos >= dur) {
                    if (pm.getPlayWhenReady()) pm.setPlayWhenReady(false);
                    continue;
                }
                pm.setVolume(Math.min(1f, ov.videoVolume / 100f));
                boolean wasPlaying = pm.getPlayWhenReady();
                long curPos = Math.max(0L, pm.getCurrentPosition());
                if (forceResync || !wasPlaying || Math.abs(curPos - targetPos) > 450L) pm.seekTo(targetPos);
                if (!wasPlaying) pm.setPlayWhenReady(true);
            } catch (Throwable ignored) { }
        }
    }

    private void pauseAllMusicPlayers() {
        for (ExoPlayer am : audioPlayers.values()) {
            try { am.setPlayWhenReady(false); } catch (Throwable ignored) { }
        }
    }

    private void releaseAllMusicPlayers() {
        for (ExoPlayer am : audioPlayers.values()) {
            try { am.release(); } catch (Throwable ignored) { }
        }
        audioPlayers.clear();
        audioPaths.clear();
    }

    void releasePlayer() {
        released = true;
        playing = false;
        ui.removeCallbacks(clockTick);
        ui.removeCallbacks(exactSettleRun);
        ui.removeCallbacks(scrubWatchdogRun);
        releaseAllMusicPlayers();
        final ExoPlayer p = exo;
        exo = null;
        if (p != null) {
            try { p.clearVideoSurface(); } catch (Throwable ignored) { }
            try { p.release(); } catch (Throwable ignored) { }
        }
        RenderThread rt = renderThread;
        renderThread = null;
        if (rt != null) rt.shutdown();
    }

    private void loadSourceIntoExo(Surface surface, String path, long initialSeekMs) {
        if (released) return;
        activeDecoderSurface = surface;
        loadedVideoPath = path;
        prepared = false;
        appliedSpeed = 1f;
        appliedVol = -1f;

        final boolean isMain = mainVideoFile.getAbsolutePath().equals(path);
        if (exo == null) {
            exo = new ExoPlayer.Builder(appCtx).build();
            exo.setSeekParameters(SeekParameters.EXACT);
            exo.addListener(new Player.Listener() {
                @Override public void onVideoSizeChanged(VideoSize sz) {
                    if (released || sz.width <= 0 || sz.height <= 0) return;
                    if (mainVideoFile.getAbsolutePath().equals(loadedVideoPath)) {
                        videoW = sz.width;
                        videoH = sz.height;
                    }
                    requestRender();
                }

                @Override public void onPlaybackStateChanged(int state) {
                    if (released || exo == null) return;
                    if (state == Player.STATE_READY) {
                        boolean firstReady = !prepared;
                        prepared = true;
                        long dur = exo.getDuration();
                        if (mainVideoFile.getAbsolutePath().equals(loadedVideoPath) && dur > 0L) {
                            sourceDurMs = Math.max(500L, dur);
                            Ds2VideoProject.ensureDefaultSegment(params, sourceDurMs);
                            if (!mainPreparedNotified) {
                                mainPreparedNotified = true;
                                if (listener != null) listener.onPrepared(videoW, videoH, sourceDurMs);
                            }
                        }
                        if (firstReady) {
                            applyAudioAndSpeed();
                            exo.setPlayWhenReady(playing);
                        }
                        requestRender();
                        onScrubFrameReady();
                    }
                }
            });
        }

        try {
            exo.setVideoSurface(surface);
            exo.setMediaItem(MediaItem.fromUri(Uri.fromFile(new File(path))), Math.max(0L, initialSeekMs));
            exo.prepare();
            exo.setPlayWhenReady(playing);
        } catch (Throwable ignored) { }
    }

    // ---- TextureView.SurfaceTextureListener ----
    @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        if (released) return;
        RenderThread old = renderThread;
        if (old != null) {
            old.shutdown();
            try { old.join(180); } catch (InterruptedException ignored) { }
        }
        renderThread = new RenderThread(surface, Math.max(1, width), Math.max(1, height));
        renderThread.start();
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        RenderThread rt = renderThread;
        if (rt != null) rt.resize(Math.max(1, width), Math.max(1, height));
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        if (exo != null) {
            try { exo.clearVideoSurface(); } catch (Throwable ignored) { }
        }
        RenderThread rt = renderThread;
        renderThread = null;
        if (rt != null) {
            rt.shutdown();
            try { rt.join(180); } catch (InterruptedException ignored) { }
        }
        return true;
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) { }

    // ---- Dedicated EGL14 OpenGL ES 2.0 Render Thread (Video OES + Inserted Image 2D + Gap Color) ----
    private final class RenderThread extends Thread implements SurfaceTexture.OnFrameAvailableListener {
        private final SurfaceTexture outTexture;
        private final Object lock = new Object();
        private volatile boolean running = true;
        private boolean dirty = true;
        private boolean frameAvail = false;
        private int viewW, viewH;

        private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        private EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        private EGLSurface eglSurf = EGL14.EGL_NO_SURFACE;
        private int oesTexId = 0, stillTexId = 0, lutTexId = 0, prog = 0, stillProg = 0;
        private int aPos, aUv, uMat, uLook, uTone, uTone2, uFx, uFx2, uRes, uTrans;
        private int uProFx, uProFx2, sTexLoc, sLutLoc, uLutInfo;
        private String uploadedLutPath = null;
        private int uploadedLutSize = 0;
        private int saPos, saUv, sTex2D, sAlpha;
        private SurfaceTexture decSt;
        private Surface decSurface;
        private final float[] stMat = new float[16];
        private final FloatBuffer quad;
        private String loadedStillPath = null;
        private int stillW = 16, stillH = 9;
        private final Ds2VideoProject.SourcePos rPos = new Ds2VideoProject.SourcePos();
        private final Ds2VideoProject.EvalGrade rGrade = new Ds2VideoProject.EvalGrade();

        RenderThread(SurfaceTexture outTexture, int w, int h) {
            super("ds2-vid-preview-gl");
            this.outTexture = outTexture;
            this.viewW = w;
            this.viewH = h;
            this.quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        }

        void resize(int w, int h) {
            synchronized (lock) { viewW = w; viewH = h; dirty = true; lock.notifyAll(); }
        }

        void wakeDraw() {
            synchronized (lock) { dirty = true; lock.notifyAll(); }
        }

        void shutdown() {
            synchronized (lock) { running = false; lock.notifyAll(); }
        }

        @Override public void onFrameAvailable(SurfaceTexture surfaceTexture) {
            synchronized (lock) { frameAvail = true; dirty = true; lock.notifyAll(); }
            onScrubFrameReady();
        }

        @Override public void run() {
            try {
                if (!initGl()) return;
                final Surface sf = decSurface;
                ui.post(() -> {
                    String initPath = loadedVideoPath != null ? loadedVideoPath : mainVideoFile.getAbsolutePath();
                    Ds2VideoProject.mapTimelineToSource(params, playheadMs, tmpPos);
                    long initMs = tmpPos.segKind == Ds2VideoProject.SEG_VIDEO ? tmpPos.sourceMs : 0L;
                    loadSourceIntoExo(sf, initPath, initMs);
                });

                while (running && !released) {
                    boolean doFrame, doDraw;
                    synchronized (lock) {
                        while (running && !released && !dirty && !frameAvail) {
                            try { lock.wait(120); } catch (InterruptedException ignored) { }
                        }
                        if (!running || released) break;
                        doFrame = frameAvail;
                        frameAvail = false;
                        doDraw = dirty;
                        dirty = false;
                    }
                    if (doFrame && decSt != null) {
                        try { decSt.updateTexImage(); } catch (Throwable ignored) { }
                    }
                    if (doDraw || doFrame) {
                        drawFrame();
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                releaseGl();
            }
        }

        private boolean initGl() {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (dpy == EGL14.EGL_NO_DISPLAY) return false;
            int[] ver = new int[2];
            if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) return false;

            int[] attr = {
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_NONE
            };
            EGLConfig[] cfgs = new EGLConfig[1];
            int[] num = new int[1];
            if (!EGL14.eglChooseConfig(dpy, attr, 0, cfgs, 0, 1, num, 0) || num[0] <= 0) return false;

            ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT,
                    new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) return false;

            eglSurf = EGL14.eglCreateWindowSurface(dpy, cfgs[0], outTexture, new int[] {EGL14.EGL_NONE}, 0);
            if (eglSurf == null || eglSurf == EGL14.EGL_NO_SURFACE) return false;
            if (!EGL14.eglMakeCurrent(dpy, eglSurf, eglSurf, ctx)) return false;

            int[] ids = new int[3];
            GLES20.glGenTextures(3, ids, 0);
            oesTexId = ids[0];
            stillTexId = ids[1];
            lutTexId = ids[2];

            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

            ByteBuffer dummyPx = ByteBuffer.allocateDirect(4);
            dummyPx.put(new byte[] {(byte) 0, (byte) 0, (byte) 0, (byte) 255}).position(0);
            for (int tid : new int[] {stillTexId, lutTexId}) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tid);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                dummyPx.position(0);
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, dummyPx);
            }

            String vs = "attribute vec2 aPos; attribute vec2 aUv; uniform mat4 uMat; varying vec2 vUv; varying vec2 vScr;"
                    + "void main(){ gl_Position = vec4(aPos, 0.0, 1.0); vScr = aPos * 0.5 + 0.5; vUv = (uMat * vec4(aUv, 0.0, 1.0)).xy; }";
            prog = linkProgram(vs, Ds2VideoProject.buildVideoFragmentShader());
            if (prog == 0) {
                String fallbackFs = "#extension GL_OES_EGL_image_external : require\n"
                        + "precision mediump float; varying vec2 vUv; uniform samplerExternalOES sTex;\n"
                        + "void main(){ gl_FragColor = vec4(texture2D(sTex, vUv).rgb, 1.0); }";
                prog = linkProgram(vs, fallbackFs);
            }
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
            uProFx = GLES20.glGetUniformLocation(prog, "uProFx");
            uProFx2 = GLES20.glGetUniformLocation(prog, "uProFx2");
            sTexLoc = GLES20.glGetUniformLocation(prog, "sTex");
            sLutLoc = GLES20.glGetUniformLocation(prog, "sLut");
            uLutInfo = GLES20.glGetUniformLocation(prog, "uLutInfo");

            String svs = "attribute vec2 aPos; attribute vec2 aUv; varying vec2 vUv;"
                    + "void main(){ gl_Position = vec4(aPos, 0.0, 1.0); vUv = aUv; }";
            String sfs = "precision mediump float; varying vec2 vUv; uniform sampler2D sTex; uniform float uFade;"
                    + "void main(){ vec3 c = texture2D(sTex, vUv).rgb * (1.0 - uFade); gl_FragColor = vec4(c, 1.0); }";
            stillProg = linkProgram(svs, sfs);
            saPos = GLES20.glGetAttribLocation(stillProg, "aPos");
            saUv = GLES20.glGetAttribLocation(stillProg, "aUv");
            sTex2D = GLES20.glGetUniformLocation(stillProg, "sTex");
            sAlpha = GLES20.glGetUniformLocation(stillProg, "uFade");

            decSt = new SurfaceTexture(oesTexId);
            decSt.setOnFrameAvailableListener(this, ui);
            decSurface = new Surface(decSt);
            return true;
        }

        private void drawFrame() {
            if (decSt == null || prog == 0 || eglSurf == EGL14.EGL_NO_SURFACE) return;
            GLES20.glViewport(0, 0, viewW, viewH);
            GLES20.glClearColor(0.02f, 0.025f, 0.045f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

            long tlNow = playheadMs;
            Ds2VideoProject.mapTimelineToSource(params, tlNow, rPos);
            Ds2VideoProject.evalEffectiveGrade(params, tlNow, rPos, rGrade);

            // Inserted Solid Gap segment
            if (rPos.segKind == Ds2VideoProject.SEG_GAP) {
                int gc = rPos.gapColor;
                GLES20.glClearColor(((gc >> 16) & 255) / 255f, ((gc >> 8) & 255) / 255f, (gc & 255) / 255f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                EGL14.eglSwapBuffers(dpy, eglSurf);
                return;
            }

            // Inserted Photo / Freeze-Frame segment
            if (rPos.segKind == Ds2VideoProject.SEG_IMAGE && rPos.mediaPath != null) {
                if (!rPos.mediaPath.equals(loadedStillPath)) {
                    Bitmap b = Ds2CapturesPage.decode(new File(rPos.mediaPath), 1080);
                    if (b != null) {
                        stillW = Math.max(16, b.getWidth());
                        stillH = Math.max(16, b.getHeight());
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTexId);
                        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
                        b.recycle();
                        loadedStillPath = rPos.mediaPath;
                    }
                }
                float sc = Math.min(viewW / (float) stillW, viewH / (float) stillH);
                int dw = Math.max(2, Math.round(stillW * sc)), dh = Math.max(2, Math.round(stillH * sc));
                GLES20.glViewport((viewW - dw) / 2, (viewH - dh) / 2, dw, dh);
                GLES20.glUseProgram(stillProg);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stillTexId);
                GLES20.glUniform1i(sTex2D, 0);
                GLES20.glUniform1f(sAlpha, rGrade.transFadeBlack);
                quad.clear();
                quad.put(new float[] {-1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f}).position(0);
                GLES20.glEnableVertexAttribArray(saPos);
                GLES20.glVertexAttribPointer(saPos, 2, GLES20.GL_FLOAT, false, 16, quad);
                quad.position(2);
                GLES20.glEnableVertexAttribArray(saUv);
                GLES20.glVertexAttribPointer(saUv, 2, GLES20.GL_FLOAT, false, 16, quad);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                EGL14.eglSwapBuffers(dpy, eglSurf);
                return;
            }

            // Video segment (Main or Inserted External Video)
            decSt.getTransformMatrix(stMat);

            boolean applyCrop = !showFullCropFrame && !compareOriginal;
            float cL = applyCrop ? params.cropL : 0f;
            float cT = applyCrop ? params.cropT : 0f;
            float cR = applyCrop ? params.cropR : 1f;
            float cB = applyCrop ? params.cropB : 1f;

            boolean rot90 = ((params.rotateDeg % 180) != 0);
            float effW = Math.max(16f, (rot90 ? videoH : videoW) * Math.max(0.05f, cR - cL));
            float effH = Math.max(16f, (rot90 ? videoW : videoH) * Math.max(0.05f, cB - cT));
            float canvasRatio = (!showFullCropFrame && params.canvasAspectIdx > 0
                    && params.canvasAspectIdx < Ds2VideoProject.CANVAS_ASPECT_RATIOS.length)
                    ? Ds2VideoProject.CANVAS_ASPECT_RATIOS[params.canvasAspectIdx] : 0f;
            int cvW, cvH, cvX, cvY;
            if (canvasRatio > 0.01f) {
                float cSc = Math.min(viewW / canvasRatio, (float) viewH);
                cvW = Math.max(2, Math.round(canvasRatio * cSc));
                cvH = Math.max(2, Math.round(cSc));
                cvX = (viewW - cvW) / 2;
                cvY = (viewH - cvH) / 2;
            } else {
                cvW = viewW; cvH = viewH; cvX = 0; cvY = 0;
            }
            float scale = Math.min(cvW / effW, cvH / effH);
            int dw = Math.max(2, Math.round(effW * scale));
            int dh = Math.max(2, Math.round(effH * scale));
            int vx = cvX + (cvW - dw) / 2;
            int vy = cvY + (cvH - dh) / 2;
            if (canvasRatio > 0.01f && params.canvasBgMode == 4) {
                // Fill / Crop mode: center-crop UVs to fill the entire target canvas aspect!
                float vidAsp = effW / Math.max(1f, effH);
                if (vidAsp > canvasRatio) {
                    float keep = canvasRatio / vidAsp;
                    float span = cR - cL; float pad = span * (1f - keep) * 0.5f;
                    cL += pad; cR -= pad;
                } else {
                    float keep = vidAsp / canvasRatio;
                    float span = cB - cT; float pad = span * (1f - keep) * 0.5f;
                    cT += pad; cB -= pad;
                }
                vx = cvX; vy = cvY; dw = cvW; dh = cvH;
            }

            float u0 = params.flipH ? cR : cL, u1 = params.flipH ? cL : cR;
            float vTop = 1f - cT, vBot = 1f - cB;
            float v0 = params.flipV ? vTop : vBot, v1 = params.flipV ? vBot : vTop;
            float[][] uvs = {{u0, v0}, {u1, v0}, {u0, v1}, {u1, v1}};
            int rotSteps = ((params.rotateDeg % 360) + 360) % 360 / 90;
            for (int r = 0; r < rotSteps; r++) {
                float[] bl = uvs[0], br = uvs[1], tl = uvs[2], tr = uvs[3];
                uvs = new float[][] {tl, bl, tr, br};
            }
            quad.clear();
            quad.put(new float[] {
                    -1f, -1f, uvs[0][0], uvs[0][1],
                     1f, -1f, uvs[1][0], uvs[1][1],
                    -1f,  1f, uvs[2][0], uvs[2][1],
                     1f,  1f, uvs[3][0], uvs[3][1]
            }).position(0);

            GLES20.glUseProgram(prog);
            if (canvasRatio > 0.01f && params.canvasBgMode != 4) {
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
                GLES20.glScissor(cvX, cvY, cvW, cvH);
                if (params.canvasBgMode == 2) GLES20.glClearColor(0.04f, 0.07f, 0.15f, 1f);
                else if (params.canvasBgMode == 3) GLES20.glClearColor(0.12f, 0.09f, 0.05f, 1f);
                else GLES20.glClearColor(0f, 0f, 0f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            }
            if (rGrade.customLutPath != null && !rGrade.customLutPath.isEmpty()) {
                if (!rGrade.customLutPath.equals(uploadedLutPath)) {
                    Ds2CustomLibrary.CubeLut cl = Ds2CustomLibrary.loadCubeLut(rGrade.customLutPath);
                    if (cl != null) {
                        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId);
                        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, cl.toGlStripBitmap(), 0);
                        uploadedLutPath = rGrade.customLutPath;
                        uploadedLutSize = cl.size;
                    } else {
                        uploadedLutPath = rGrade.customLutPath;
                        uploadedLutSize = 0;
                    }
                }
            } else {
                uploadedLutPath = null;
                uploadedLutSize = 0;
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId);
            if (sTexLoc >= 0) GLES20.glUniform1i(sTexLoc, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId);
            if (sLutLoc >= 0) GLES20.glUniform1i(sLutLoc, 1);
            if (uLutInfo >= 0) GLES20.glUniform2f(uLutInfo, uploadedLutSize, uploadedLutSize > 1 ? rGrade.customLutWeight : 0f);
            if (uProFx >= 0) GLES20.glUniform4f(uProFx, rGrade.beatShake, rGrade.zoomPulse, rGrade.flashPulse, rGrade.prism);
            if (uProFx2 >= 0) GLES20.glUniform4f(uProFx2, rGrade.filmBurn, rGrade.dreamyGlow, rGrade.radialBlur, rGrade.whipOffset);
            GLES20.glUniformMatrix4fv(uMat, 1, false, stMat, 0);
            GLES20.glUniform1i(uLook, rGrade.lookIdx);
            GLES20.glUniform4f(uTone, rGrade.brightness, rGrade.contrast, rGrade.saturation, rGrade.warmth);
            GLES20.glUniform4f(uTone2, rGrade.tint, rGrade.fade, rGrade.lookWeight, rGrade.invert);
            GLES20.glUniform4f(uFx, rGrade.vignette, rGrade.sharpen, rGrade.grain, rGrade.chromaAb);
            GLES20.glUniform4f(uFx2, rGrade.blur, rGrade.scanlines, rGrade.glitch, rGrade.pixelate);
            GLES20.glUniform4f(uRes, 1f / dw, 1f / dh, (tlNow % 10000L) / 1000f, rGrade.letterbox);
            GLES20.glUniform4f(uTrans, rGrade.transFadeBlack, rGrade.transFadeWhite, rGrade.transZoom, compareOriginal ? 1f : 0f);

            if (canvasRatio > 0.01f && params.canvasBgMode == 0 && (dw < cvW - 2 || dh < cvH - 2)) {
                // Blur-Fit Background Pass across full canvas aspect box!
                GLES20.glViewport(cvX, cvY, cvW, cvH);
                GLES20.glUniform4f(uTone, -0.14f, 1.0f, 0.92f, 0f);
                GLES20.glUniform4f(uFx2, 1.0f, 0f, 0f, 0f);
                GLES20.glUniform4f(uRes, 3.2f / cvW, 3.2f / cvH, (tlNow % 10000L) / 1000f, 0f);
                GLES20.glUniform4f(uTrans, rGrade.transFadeBlack, rGrade.transFadeWhite, 1.18f, 0f);
                quad.position(0);
                GLES20.glEnableVertexAttribArray(aPos);
                GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
                quad.position(2);
                GLES20.glEnableVertexAttribArray(aUv);
                GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                // Restore foreground uniforms
                GLES20.glUniform4f(uTone, rGrade.brightness, rGrade.contrast, rGrade.saturation, rGrade.warmth);
                GLES20.glUniform4f(uFx2, rGrade.blur, rGrade.scanlines, rGrade.glitch, rGrade.pixelate);
                GLES20.glUniform4f(uRes, 1f / dw, 1f / dh, (tlNow % 10000L) / 1000f, rGrade.letterbox);
                GLES20.glUniform4f(uTrans, rGrade.transFadeBlack, rGrade.transFadeWhite, rGrade.transZoom, compareOriginal ? 1f : 0f);
            }
            GLES20.glViewport(vx, vy, dw, dh);
            quad.position(0);
            GLES20.glEnableVertexAttribArray(aPos);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad);
            quad.position(2);
            GLES20.glEnableVertexAttribArray(aUv);
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            EGL14.eglSwapBuffers(dpy, eglSurf);
        }

        private void releaseGl() {
            if (decSurface != null) { try { decSurface.release(); } catch (Throwable ignored) { } decSurface = null; }
            if (decSt != null) { try { decSt.release(); } catch (Throwable ignored) { } decSt = null; }
            if (prog != 0) { try { GLES20.glDeleteProgram(prog); } catch (Throwable ignored) { } prog = 0; }
            if (stillProg != 0) { try { GLES20.glDeleteProgram(stillProg); } catch (Throwable ignored) { } stillProg = 0; }
            if (oesTexId != 0) { try { GLES20.glDeleteTextures(1, new int[] {oesTexId}, 0); } catch (Throwable ignored) { } oesTexId = 0; }
            if (stillTexId != 0) { try { GLES20.glDeleteTextures(1, new int[] {stillTexId}, 0); } catch (Throwable ignored) { } stillTexId = 0; }
            if (lutTexId != 0) { try { GLES20.glDeleteTextures(1, new int[] {lutTexId}, 0); } catch (Throwable ignored) { } lutTexId = 0; }
            if (dpy != EGL14.EGL_NO_DISPLAY) {
                try { EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); } catch (Throwable ignored) { }
                if (eglSurf != EGL14.EGL_NO_SURFACE) { try { EGL14.eglDestroySurface(dpy, eglSurf); } catch (Throwable ignored) { } eglSurf = EGL14.EGL_NO_SURFACE; }
                if (ctx != EGL14.EGL_NO_CONTEXT) { try { EGL14.eglDestroyContext(dpy, ctx); } catch (Throwable ignored) { } ctx = EGL14.EGL_NO_CONTEXT; }
                try { EGL14.eglTerminate(dpy); } catch (Throwable ignored) { }
                dpy = EGL14.EGL_NO_DISPLAY;
            }
        }

        private int linkProgram(String vs, String fs) {
            int v = compile(GLES20.GL_VERTEX_SHADER, vs);
            int f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
            int p = GLES20.glCreateProgram();
            GLES20.glAttachShader(p, v);
            GLES20.glAttachShader(p, f);
            GLES20.glLinkProgram(p);
            GLES20.glDeleteShader(v);
            GLES20.glDeleteShader(f);
            int[] st = new int[1];
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, st, 0);
            if (st[0] == 0) {
                GLES20.glDeleteProgram(p);
                return 0;
            }
            return p;
        }

        private int compile(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            return s;
        }
    }
}
