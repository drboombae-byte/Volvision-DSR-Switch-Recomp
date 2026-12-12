package com.dsr.volyre.vision;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Volvision Studio v3 CapCut-Style Video Timeline Model & Shared Shader Evaluator:
 *  - Multi-segment timeline supporting main video slices, inserted external Video clips, inserted Photos /
 *    Freeze Frames, and Black/Color Gaps with per-segment speed (0.25x..4.0x), volume, mute & transitions.
 *  - CapCut [In..Out] area operations: Ripple Cut Middle, Keep Only Selection, Split & Insert Between Cuts.
 *  - Multi-clip Music / SFX track (AudioClip) with exact millisecond timelineStartMs, durationMs, trimInMs,
 *    volume, fade in/out, loop & mute.
 *  - Timed Filter/FX Clips + Shared OpenGL ES 2.0 fragment shader used by both live preview and GPU export.
 */
final class Ds2VideoProject {
    private Ds2VideoProject() { }

    static final int SEG_VIDEO = 0;
    static final int SEG_IMAGE = 1;
    static final int SEG_GAP = 2;

    static final String[] VIDEO_LOOKS_V2 = {
            "Original", "Cinematic Teal", "Majula Sunset", "Vice Neon", "Vibrant HDR",
            "Noir High-Key", "Warm Sunset", "Cool Night", "High Contrast", "Bleach Bypass",
            "Bonfire Ember", "Cyberpunk", "Vintage 70s", "Emerald Matrix", "Vaporwave", "Mono Film"
    };

    static final String[] TRANSITION_NAMES = {
            "Hard Cut", "Crossfade", "Fade Black", "Fade White", "Zoom Punch", "Flash Cut",
            "Whip Left", "Whip Right", "Zoom Out", "Glitch Cut", "Dream Dissolve"
    };

    static final String[] CANVAS_ASPECT_LABELS = {
            "Original Aspect", "16:9 YouTube", "9:16 Shorts / Reels", "1:1 Square", "4:5 Portrait", "21:9 Cinema"
    };
    static final float[] CANVAS_ASPECT_RATIOS = {0f, 16f / 9f, 9f / 16f, 1f, 4f / 5f, 21f / 9f};
    static final String[] CANVAS_BG_LABELS = {"Blur-Fit", "Pure Black", "Dark Navy", "Obsidian Gold", "Fill / Crop"};

    static boolean toggleBeatMarker(Ds2MediaProcessor.VideoParams p, long tlMs) {
        for (int i = 0; i < p.beatMarkersMs.size(); i++) {
            if (Math.abs(p.beatMarkersMs.get(i) - tlMs) <= 180L) {
                p.beatMarkersMs.remove(i);
                return false;
            }
        }
        p.beatMarkersMs.add(Math.max(0L, tlMs));
        java.util.Collections.sort(p.beatMarkersMs);
        return true;
    }

    static final String[] FPS_LABELS = {"Original FPS", "24 fps (Cinema)", "30 fps (Smooth)", "60 fps (Ultra)"};
    static final int[] FPS_VALUES = {0, 24, 30, 60};

    private static int sNextId = 1;

    static final class Segment {
        int id = sNextId++;
        int kind = SEG_VIDEO;          // 0=Video, 1=Image/Freeze, 2=Solid Gap
        String mediaPath = null;       // null = main source video; non-null = inserted video or photo file
        String label = "";
        int gapColor = 0xFF000000;
        long startMs;
        long endMs;
        long mediaDurationMs = 0L;     // full duration of external video (0 = use main source duration)
        float speed = 1.0f;
        int transitionIn = 0;
        int transitionMs = 400;
        int volume = 100;
        boolean muted = false;

        Segment(long startMs, long endMs) {
            this.startMs = Math.max(0L, startMs);
            this.endMs = Math.max(this.startMs + 100L, endMs);
        }

        static Segment imageClip(String imagePath, String label, long durationMs) {
            Segment s = new Segment(0L, Math.max(250L, durationMs));
            s.kind = SEG_IMAGE;
            s.mediaPath = imagePath;
            s.label = label != null ? label : "Photo";
            s.muted = true;
            return s;
        }

        static Segment videoClip(String videoPath, String label, long durationMs) {
            long dur = Math.max(250L, durationMs);
            Segment s = new Segment(0L, dur);
            s.kind = SEG_VIDEO;
            s.mediaPath = videoPath;
            s.label = label != null ? label : "Clip";
            s.mediaDurationMs = dur;
            return s;
        }

        static Segment gapClip(long durationMs, int color) {
            Segment s = new Segment(0L, Math.max(200L, durationMs));
            s.kind = SEG_GAP;
            s.label = "Black Gap";
            s.gapColor = color;
            s.muted = true;
            return s;
        }

        long sourceDurationMs() { return Math.max(100L, endMs - startMs); }

        long timelineDurationMs() {
            if (kind != SEG_VIDEO) return sourceDurationMs();
            float sp = Math.max(0.25f, Math.min(4.0f, speed));
            return Math.max(80L, Math.round(sourceDurationMs() / (double) sp));
        }

        String displayTag(int index) {
            if (kind == SEG_IMAGE) return "IMG " + (index + 1) + (label != null && !label.isEmpty() ? " · " + label : "");
            if (kind == SEG_GAP) return "GAP " + (index + 1);
            if (mediaPath != null) return "CLIP " + (index + 1) + (label != null && !label.isEmpty() ? " · " + label : "");
            return "S" + (index + 1);
        }

        Segment copy() {
            Segment c = new Segment(startMs, endMs);
            c.id = id; c.kind = kind; c.mediaPath = mediaPath; c.label = label; c.gapColor = gapColor;
            c.mediaDurationMs = mediaDurationMs; c.speed = speed;
            c.transitionIn = transitionIn; c.transitionMs = transitionMs;
            c.volume = volume; c.muted = muted;
            return c;
        }
    }

    static final class AudioClip {
        int id = sNextId++;
        String path;
        String name;
        long timelineStartMs = 0L;
        long durationMs = 5000L;
        long sourceDurationMs = 5000L;
        long trimInMs = 0L;
        int volume = 85;
        int fadeInMs = 200;
        int fadeOutMs = 300;
        boolean loop = false;
        boolean muted = false;
        boolean extracted = false;

        AudioClip(String path, String name, long timelineStartMs, long sourceDurationMs, long clipDurationMs) {
            this.path = path;
            this.name = name != null ? name : "Music";
            this.timelineStartMs = Math.max(0L, timelineStartMs);
            this.sourceDurationMs = Math.max(250L, sourceDurationMs);
            this.durationMs = Math.max(200L, clipDurationMs);
        }

        long timelineEndMs() { return timelineStartMs + Math.max(200L, durationMs); }

        AudioClip copy() {
            AudioClip c = new AudioClip(path, name, timelineStartMs, sourceDurationMs, durationMs);
            c.id = id; c.trimInMs = trimInMs; c.volume = volume;
            c.fadeInMs = fadeInMs; c.fadeOutMs = fadeOutMs; c.loop = loop; c.muted = muted; c.extracted = extracted;
            return c;
        }
    }

    static final class EffectClip {
        int id = sNextId++;
        String name = "FX Clip";
        long startMs;
        long endMs;
        int fadeMs = 250;
        int intensity = 100;

        int lookIdx = 0;
        int exposure = 0, brightness = 0, contrast = 100, saturation = 100, warmth = 0, tint = 0, fade = 0;
        int vignette = 0, sharpen = 0, blur = 0, grain = 0, chromaAb = 0;
        int scanlines = 0, glitch = 0, pixelate = 0;
        int beatShake = 0, zoomPulse = 0, flashPulse = 0, prism = 0, filmBurn = 0, dreamyGlow = 0, radialBlur = 0;
        boolean invert = false;

        EffectClip(String name, long startMs, long endMs) {
            this.name = name;
            this.startMs = Math.max(0L, startMs);
            this.endMs = Math.max(this.startMs + 200L, endMs);
        }

        EffectClip copy() {
            EffectClip c = new EffectClip(name, startMs, endMs);
            c.id = id; c.fadeMs = fadeMs; c.intensity = intensity;
            c.lookIdx = lookIdx; c.exposure = exposure; c.brightness = brightness;
            c.contrast = contrast; c.saturation = saturation; c.warmth = warmth; c.tint = tint; c.fade = fade;
            c.vignette = vignette; c.sharpen = sharpen; c.blur = blur; c.grain = grain; c.chromaAb = chromaAb;
            c.scanlines = scanlines; c.glitch = glitch; c.pixelate = pixelate; c.invert = invert;
            c.beatShake = beatShake; c.zoomPulse = zoomPulse; c.flashPulse = flashPulse; c.prism = prism;
            c.filmBurn = filmBurn; c.dreamyGlow = dreamyGlow; c.radialBlur = radialBlur;
            return c;
        }
    }

    static final class SourcePos {
        int segIdx = 0;
        int segKind = SEG_VIDEO;
        String mediaPath = null;
        int gapColor = 0xFF000000;
        long sourceMs = 0L;
        long segLocalMs = 0L;
        long segDurMs = 1000L;
        float speed = 1.0f;
        int transitionIn = 0;
        float transProgress = 1.0f;
    }

    static final class EvalGrade {
        int lookIdx = 0;
        float lookWeight = 1f;
        float brightness = 0f;
        float contrast = 1f;
        float saturation = 1f;
        float warmth = 0f;
        float tint = 0f;
        float fade = 0f;
        float vignette = 0f;
        float sharpen = 0f;
        float blur = 0f;
        float grain = 0f;
        float chromaAb = 0f;
        float scanlines = 0f;
        float glitch = 0f;
        float pixelate = 0f;
        float invert = 0f;
        float letterbox = 0f;
        float beatShake = 0f, zoomPulse = 0f, flashPulse = 0f, prism = 0f;
        float filmBurn = 0f, dreamyGlow = 0f, radialBlur = 0f, whipOffset = 0f;
        String customLutPath = null;
        float customLutWeight = 0f;
        float transFadeBlack = 0f;
        float transFadeWhite = 0f;
        float transZoom = 1f;
    }

    static void ensureDefaultSegment(Ds2MediaProcessor.VideoParams p, long sourceDurMs) {
        long dur = Math.max(500L, sourceDurMs);
        if (p.segments.isEmpty()) {
            long s = Math.max(0L, Math.min(dur - 200L, p.startMs));
            long e = p.endMs > s + 200L ? Math.min(dur, p.endMs) : dur;
            Segment seg = new Segment(s, e);
            seg.speed = Ds2MediaProcessor.SPEED_VALUES[Math.max(0, Math.min(Ds2MediaProcessor.SPEED_VALUES.length - 1, p.speedIdx))];
            p.segments.add(seg);
        }
    }

    static long totalTimelineMs(Ds2MediaProcessor.VideoParams p) {
        if (p.segments.isEmpty()) return Math.max(500L, p.endMs - p.startMs);
        long tot = 0L;
        for (Segment seg : p.segments) tot += seg.timelineDurationMs();
        return Math.max(100L, tot);
    }

    static long segmentStartOnTimeline(Ds2MediaProcessor.VideoParams p, int segIdx) {
        long acc = 0L;
        for (int i = 0; i < segIdx && i < p.segments.size(); i++) acc += p.segments.get(i).timelineDurationMs();
        return acc;
    }

    static void mapTimelineToSource(Ds2MediaProcessor.VideoParams p, long tlMs, SourcePos out) {
        if (p.segments.isEmpty()) {
            out.segIdx = 0; out.segKind = SEG_VIDEO; out.mediaPath = null; out.gapColor = 0xFF000000;
            out.sourceMs = p.startMs + tlMs; out.segLocalMs = tlMs;
            out.segDurMs = Math.max(500L, p.endMs - p.startMs); out.speed = 1f;
            out.transitionIn = 0; out.transProgress = 1f;
            return;
        }
        long clamped = Math.max(0L, tlMs);
        long acc = 0L;
        for (int i = 0; i < p.segments.size(); i++) {
            Segment seg = p.segments.get(i);
            long sd = seg.timelineDurationMs();
            if (clamped < acc + sd || i == p.segments.size() - 1) {
                long local = Math.max(0L, Math.min(sd, clamped - acc));
                float sp = seg.kind == SEG_VIDEO ? Math.max(0.25f, Math.min(4.0f, seg.speed)) : 1f;
                out.segIdx = i;
                out.segKind = seg.kind;
                out.mediaPath = seg.mediaPath;
                out.gapColor = seg.gapColor;
                out.segLocalMs = local;
                out.segDurMs = sd;
                out.speed = sp;
                out.sourceMs = seg.kind == SEG_VIDEO
                        ? Math.min(seg.endMs, seg.startMs + Math.round(local * (double) sp))
                        : local;
                out.transitionIn = seg.transitionIn;
                if (seg.transitionIn > 0 && seg.transitionMs > 0 && local < seg.transitionMs) {
                    out.transProgress = Math.max(0f, Math.min(1f, local / (float) seg.transitionMs));
                } else {
                    out.transProgress = 1f;
                }
                return;
            }
            acc += sd;
        }
    }

    /** Splits the segment containing tlMs into two exact sub-second segments. Returns right segment index, or -1. */
    static int splitAtTimelineMs(Ds2MediaProcessor.VideoParams p, long tlMs) {
        SourcePos pos = new SourcePos();
        mapTimelineToSource(p, tlMs, pos);
        if (pos.segIdx < 0 || pos.segIdx >= p.segments.size()) return -1;
        Segment seg = p.segments.get(pos.segIdx);
        long splitSrc = pos.sourceMs;
        if (splitSrc <= seg.startMs + 100L || splitSrc >= seg.endMs - 100L) return -1;
        Segment right = seg.copy();
        right.id = sNextId++;
        right.startMs = splitSrc;
        right.endMs = seg.endMs;
        seg.endMs = splitSrc;
        p.segments.add(pos.segIdx + 1, right);
        syncBoundsFromSegments(p);
        return pos.segIdx + 1;
    }

    /**
     * CapCut-style Ripple Cut Area: splits cleanly at [inMs .. outMs], removes everything strictly inside
     * the range, and stitches the remaining segments together with zero blank gap!
     */
    static boolean rippleDeleteRange(Ds2MediaProcessor.VideoParams p, long rawInMs, long rawOutMs) {
        long tot = totalTimelineMs(p);
        long inMs = Math.max(0L, Math.min(tot, Math.min(rawInMs, rawOutMs)));
        long outMs = Math.max(0L, Math.min(tot, Math.max(rawInMs, rawOutMs)));
        if (outMs - inMs < 120L) return false;
        if (inMs <= 100L && outMs >= tot - 100L) return false; // cannot delete entire video

        // Split right boundary first so left timestamp doesn't shift!
        if (outMs < tot - 100L) splitAtTimelineMs(p, outMs);
        if (inMs > 100L) splitAtTimelineMs(p, inMs);

        List<Segment> kept = new ArrayList<>();
        long acc = 0L;
        for (Segment seg : p.segments) {
            long dur = seg.timelineDurationMs();
            long mid = acc + dur / 2L;
            if (mid < inMs || mid > outMs) kept.add(seg);
            acc += dur;
        }
        if (kept.isEmpty()) return false;
        p.segments.clear();
        p.segments.addAll(kept);
        syncBoundsFromSegments(p);
        return true;
    }

    /** CapCut-style Keep Only Area: trims out everything before inMs and after outMs across all segments. */
    static boolean keepOnlyRange(Ds2MediaProcessor.VideoParams p, long rawInMs, long rawOutMs) {
        long tot = totalTimelineMs(p);
        long inMs = Math.max(0L, Math.min(tot, Math.min(rawInMs, rawOutMs)));
        long outMs = Math.max(0L, Math.min(tot, Math.max(rawInMs, rawOutMs)));
        if (outMs - inMs < 150L) return false;

        if (outMs < tot - 100L) splitAtTimelineMs(p, outMs);
        if (inMs > 100L) splitAtTimelineMs(p, inMs);

        List<Segment> kept = new ArrayList<>();
        long acc = 0L;
        for (Segment seg : p.segments) {
            long dur = seg.timelineDurationMs();
            long mid = acc + dur / 2L;
            if (mid >= inMs && mid <= outMs) kept.add(seg);
            acc += dur;
        }
        if (kept.isEmpty()) return false;
        p.segments.clear();
        p.segments.addAll(kept);
        syncBoundsFromSegments(p);
        return true;
    }

    /** Inserts a new Video/Photo/Gap clip at playheadMs, automatically splitting the current segment if in the middle! */
    static int insertSegmentAtPlayhead(Ds2MediaProcessor.VideoParams p, long playheadMs, Segment inserted) {
        if (inserted == null) return -1;
        long tot = totalTimelineMs(p);
        if (playheadMs <= 120L) {
            p.segments.add(0, inserted);
            syncBoundsFromSegments(p);
            return 0;
        }
        if (playheadMs >= tot - 120L) {
            p.segments.add(inserted);
            syncBoundsFromSegments(p);
            return p.segments.size() - 1;
        }
        int rightIdx = splitAtTimelineMs(p, playheadMs);
        if (rightIdx > 0) {
            p.segments.add(rightIdx, inserted);
            syncBoundsFromSegments(p);
            return rightIdx;
        }
        // Playhead is right on a cut boundary -> insert cleanly at that boundary!
        long acc = 0L;
        for (int i = 0; i < p.segments.size(); i++) {
            acc += p.segments.get(i).timelineDurationMs();
            if (Math.abs(acc - playheadMs) <= 220L) {
                p.segments.add(i + 1, inserted);
                syncBoundsFromSegments(p);
                return i + 1;
            }
        }
        p.segments.add(inserted);
        syncBoundsFromSegments(p);
        return p.segments.size() - 1;
    }

    /** Splits an AudioClip at the playhead into left + right independent audio clips. */
    static int splitAudioClipAt(Ds2MediaProcessor.VideoParams p, int clipId, long tlMs) {
        for (int i = 0; i < p.audioClips.size(); i++) {
            AudioClip ac = p.audioClips.get(i);
            if (ac.id != clipId) continue;
            long end = ac.timelineEndMs();
            if (tlMs <= ac.timelineStartMs + 200L || tlMs >= end - 200L) return -1;
            long leftDur = tlMs - ac.timelineStartMs;
            long rightDur = end - tlMs;
            AudioClip right = ac.copy();
            right.id = sNextId++;
            right.timelineStartMs = tlMs;
            right.durationMs = rightDur;
            long avail = Math.max(250L, ac.sourceDurationMs - ac.trimInMs);
            right.trimInMs = ac.loop ? (ac.trimInMs + (leftDur % avail)) : Math.min(ac.sourceDurationMs - 200L, ac.trimInMs + leftDur);
            ac.durationMs = leftDur;
            p.audioClips.add(i + 1, right);
            return right.id;
        }
        return -1;
    }

    /** Splits an OverlayLayer (Image or Video PIP) at the playhead into left + right layers. */
    static int splitOverlayAt(Ds2MediaProcessor.VideoParams p, int ovId, long tlMs) {
        long tot = totalTimelineMs(p);
        for (int i = 0; i < p.overlayLayers.size(); i++) {
            Ds2StudioLayers.OverlayLayer ov = p.overlayLayers.get(i);
            if (ov.id != ovId) continue;
            long curEnd = Math.min(tot, ov.endMs);
            if (tlMs <= ov.startMs + 200L || tlMs >= curEnd - 200L) return -1;
            long leftDur = tlMs - ov.startMs;
            Ds2StudioLayers.OverlayLayer right = ov.copy();
            right.id = (int) (System.nanoTime() & 0x7FFFFFFF);
            right.startMs = tlMs;
            right.endMs = curEnd;
            if (ov.isVideo) {
                long avail = Math.max(250L, ov.videoDurationMs - ov.videoTrimInMs);
                right.videoTrimInMs = ov.videoLoop ? (ov.videoTrimInMs + (leftDur % avail)) : Math.min(ov.videoDurationMs - 100L, ov.videoTrimInMs + leftDur);
            }
            ov.endMs = tlMs;
            p.overlayLayers.add(i + 1, right);
            return right.id;
        }
        return -1;
    }

    /** Splits a TextLayer at the playhead into left + right timed text layers. */
    static int splitTextAt(Ds2MediaProcessor.VideoParams p, int textId, long tlMs) {
        long tot = totalTimelineMs(p);
        for (int i = 0; i < p.textLayers.size(); i++) {
            Ds2StudioLayers.TextLayer tl = p.textLayers.get(i);
            if (tl.id != textId) continue;
            long curEnd = Math.min(tot, tl.endMs);
            if (tlMs <= tl.startMs + 200L || tlMs >= curEnd - 200L) return -1;
            Ds2StudioLayers.TextLayer right = tl.copy();
            right.id = (int) (System.nanoTime() & 0x7FFFFFFF);
            right.startMs = tlMs;
            right.endMs = curEnd;
            tl.endMs = tlMs;
            p.textLayers.add(i + 1, right);
            return right.id;
        }
        return -1;
    }

    static int appendSegment(Ds2MediaProcessor.VideoParams p, Segment seg) {
        if (seg == null) return -1;
        p.segments.add(seg);
        syncBoundsFromSegments(p);
        return p.segments.size() - 1;
    }

    static boolean deleteSegment(Ds2MediaProcessor.VideoParams p, int idx) {
        if (p.segments.size() <= 1 || idx < 0 || idx >= p.segments.size()) return false;
        p.segments.remove(idx);
        syncBoundsFromSegments(p);
        return true;
    }

    static int duplicateSegment(Ds2MediaProcessor.VideoParams p, int idx) {
        if (idx < 0 || idx >= p.segments.size()) return -1;
        Segment dup = p.segments.get(idx).copy();
        dup.id = sNextId++;
        p.segments.add(idx + 1, dup);
        syncBoundsFromSegments(p);
        return idx + 1;
    }

    static void syncBoundsFromSegments(Ds2MediaProcessor.VideoParams p) {
        if (!p.segments.isEmpty()) {
            p.startMs = p.segments.get(0).startMs;
            p.endMs = p.segments.get(p.segments.size() - 1).endMs;
        }
        // Keep legacy bgm fields synced with first active AudioClip for backwards compatibility until Part 6 multi-mixer!
        AudioClip first = null;
        for (AudioClip ac : p.audioClips) if (!ac.muted && ac.path != null) { first = ac; break; }
        if (first != null) {
            p.bgmPath = first.path;
            p.bgmName = first.name;
            p.bgmVolume = first.volume;
            p.bgmLoop = first.loop;
        } else if (p.audioClips.isEmpty()) {
            p.bgmPath = null;
            p.bgmName = null;
        }
    }

    static void evalEffectiveGrade(Ds2MediaProcessor.VideoParams p, long tlMs, SourcePos pos, EvalGrade g) {
        g.lookIdx = p.lookIdx;
        g.lookWeight = p.lookIdx > 0 ? 1f : 0f;
        g.brightness = (p.brightness + p.exposure * 0.85f) / 100f;
        g.contrast = p.contrast / 100f;
        g.saturation = p.saturation / 100f;
        g.warmth = p.warmth / 50f;
        g.tint = p.tint / 50f;
        g.fade = p.fade / 100f;
        g.vignette = p.vignette / 100f;
        g.sharpen = p.sharpen / 100f;
        g.blur = p.blur / 100f;
        g.grain = p.grain / 100f;
        g.chromaAb = p.chromaAb / 100f;
        g.scanlines = p.scanlines / 100f;
        g.glitch = p.glitch / 100f;
        g.pixelate = p.pixelate / 100f;
        g.invert = p.invert ? 1f : 0f;
        g.letterbox = p.letterbox ? 1f : 0f;
        g.beatShake = p.beatShake / 100f;
        g.zoomPulse = p.zoomPulse / 100f;
        g.flashPulse = p.flashPulse / 100f;
        g.prism = p.prism / 100f;
        g.filmBurn = p.filmBurn / 100f;
        g.dreamyGlow = p.dreamyGlow / 100f;
        g.radialBlur = p.radialBlur / 100f;
        g.whipOffset = 0f;
        g.customLutPath = p.customLutPath;
        g.customLutWeight = (p.customLutPath != null && !p.customLutPath.isEmpty()) ? (p.customLutIntensity / 100f) : 0f;

        for (int i = 0; i < p.fxClips.size(); i++) {
            EffectClip fx = p.fxClips.get(i);
            if (tlMs < fx.startMs || tlMs > fx.endMs) continue;
            float env = fx.intensity / 100f;
            if (fx.fadeMs > 0) {
                long inDist = tlMs - fx.startMs;
                long outDist = fx.endMs - tlMs;
                if (inDist < fx.fadeMs) env *= Math.max(0f, inDist / (float) fx.fadeMs);
                if (outDist < fx.fadeMs) env *= Math.max(0f, outDist / (float) fx.fadeMs);
            }
            if (env <= 0.005f) continue;
            if (fx.lookIdx > 0) { g.lookIdx = fx.lookIdx; g.lookWeight = env; }
            g.brightness += ((fx.brightness + fx.exposure * 0.85f) / 100f) * env;
            g.contrast *= (1f + ((fx.contrast / 100f) - 1f) * env);
            g.saturation *= (1f + ((fx.saturation / 100f) - 1f) * env);
            g.warmth += (fx.warmth / 50f) * env;
            g.tint += (fx.tint / 50f) * env;
            g.fade = Math.min(1f, g.fade + (fx.fade / 100f) * env);
            g.vignette = Math.min(1f, g.vignette + (fx.vignette / 100f) * env);
            g.sharpen = Math.min(1f, g.sharpen + (fx.sharpen / 100f) * env);
            g.blur = Math.min(1f, g.blur + (fx.blur / 100f) * env);
            g.grain = Math.min(1f, g.grain + (fx.grain / 100f) * env);
            g.chromaAb = Math.min(1f, g.chromaAb + (fx.chromaAb / 100f) * env);
            g.scanlines = Math.min(1f, g.scanlines + (fx.scanlines / 100f) * env);
            g.glitch = Math.min(1f, g.glitch + (fx.glitch / 100f) * env);
            g.pixelate = Math.min(1f, g.pixelate + (fx.pixelate / 100f) * env);
            g.beatShake = Math.min(1f, g.beatShake + (fx.beatShake / 100f) * env);
            g.zoomPulse = Math.min(1f, g.zoomPulse + (fx.zoomPulse / 100f) * env);
            g.flashPulse = Math.min(1f, g.flashPulse + (fx.flashPulse / 100f) * env);
            g.prism = Math.min(1f, g.prism + (fx.prism / 100f) * env);
            g.filmBurn = Math.min(1f, g.filmBurn + (fx.filmBurn / 100f) * env);
            g.dreamyGlow = Math.min(1f, g.dreamyGlow + (fx.dreamyGlow / 100f) * env);
            g.radialBlur = Math.min(1f, g.radialBlur + (fx.radialBlur / 100f) * env);
            if (fx.invert) g.invert = Math.max(g.invert, env);
        }

        g.transFadeBlack = 0f;
        g.transFadeWhite = 0f;
        g.transZoom = 1f;
        if (pos != null && pos.transitionIn > 0 && pos.transProgress < 0.999f) {
            float inv = 1f - pos.transProgress;
            switch (pos.transitionIn) {
                case 1: g.transFadeBlack = inv * 0.65f; break;
                case 2: g.transFadeBlack = inv; break;
                case 3: g.transFadeWhite = inv; break;
                case 4: g.transZoom = 1f + inv * 0.30f; break;
                case 5: g.transFadeWhite = inv * inv; break;
                case 6: g.whipOffset = inv * 0.42f; g.blur = Math.min(1f, g.blur + inv * 0.65f); break;
                case 7: g.whipOffset = -inv * 0.42f; g.blur = Math.min(1f, g.blur + inv * 0.65f); break;
                case 8: g.transZoom = Math.max(0.74f, 1f - inv * 0.24f); g.transFadeBlack = inv * 0.35f; break;
                case 9: g.glitch = Math.min(1f, g.glitch + inv * 0.95f); g.chromaAb = Math.min(1f, g.chromaAb + inv * 0.85f); break;
                case 10: g.dreamyGlow = Math.min(1f, g.dreamyGlow + inv * 0.9f); g.radialBlur = Math.min(1f, g.radialBlur + inv * 0.55f); g.transFadeWhite = inv * 0.35f; break;
                default: break;
            }
        }
    }

    static String fmtTimecode(long ms) {
        if (ms < 0L) ms = 0L;
        long mins = ms / 60000L;
        long secs = (ms / 1000L) % 60L;
        long cs = (ms % 1000L) / 10L;
        return String.format(Locale.ROOT, "%02d:%02d.%02d", mins, secs, cs);
    }

    /** Shared OpenGL ES 2.0 Fragment Shader for live preview AND GPU export! */
    static String buildVideoFragmentShader() {
        return "#extension GL_OES_EGL_image_external : require\n"
                + "precision mediump float;\n"
                + "varying vec2 vUv;\n"
                + "varying vec2 vScr;\n"
                + "uniform samplerExternalOES sTex;\n"
                + "uniform int uLook;\n"
                + "uniform vec4 uTone;\n"
                + "uniform vec4 uTone2;\n"
                + "uniform vec4 uFx;\n"
                + "uniform vec4 uFx2;\n"
                + "uniform vec4 uRes;\n"
                + "uniform vec4 uTrans;\n"
                + "uniform vec4 uProFx;\n"
                + "uniform vec4 uProFx2;\n"
                + "uniform sampler2D sLut;\n"
                + "uniform vec2 uLutInfo;\n"
                + "float rnd(vec2 co){ return fract(sin(dot(co, vec2(12.9898,78.233)))*43758.5453); }\n"
                + "vec3 sampleLut3D(vec3 rgb, float sz){\n"
                + "  vec3 cl = clamp(rgb, 0.0, 1.0);\n"
                + "  float blue = cl.b * (sz - 1.0);\n"
                + "  float b0 = floor(blue);\n"
                + "  float b1 = min(sz - 1.0, b0 + 1.0);\n"
                + "  float bf = blue - b0;\n"
                + "  float invW = 1.0 / (sz * sz);\n"
                + "  float uOff = 0.5 * invW + cl.r * ((sz - 1.0) * invW);\n"
                + "  float v = (0.5 + cl.g * (sz - 1.0)) / sz;\n"
                + "  vec3 c0 = texture2D(sLut, vec2(b0 / sz + uOff, v)).rgb;\n"
                + "  vec3 c1 = texture2D(sLut, vec2(b1 / sz + uOff, v)).rgb;\n"
                + "  return mix(c0, c1, bf);\n"
                + "}\n"
                + "void main(){\n"
                + "  vec2 uv = vUv;\n"
                + "  if(uTrans.w > 0.5){ gl_FragColor = vec4(texture2D(sTex, uv).rgb, 1.0); return; }\n"
                + "  if(uRes.w > 0.5 && (vScr.y < 0.12 || vScr.y > 0.88)){ gl_FragColor = vec4(0.0,0.0,0.0,1.0); return; }\n"
                + "  float tSec = uRes.z;\n"
                + "  float totZoom = uTrans.z;\n"
                + "  if(uProFx.y > 0.005){ float zp = abs(sin(tSec * 6.28318 * 2.0)); totZoom *= (1.0 + uProFx.y * 0.22 * zp * zp); }\n"
                + "  if(abs(totZoom - 1.0) > 0.001){ uv = (uv - 0.5) / totZoom + 0.5; }\n"
                + "  if(uProFx.x > 0.005){ float sx = sin(tSec * 42.0) * cos(tSec * 19.0); float sy = cos(tSec * 37.0) * sin(tSec * 23.0); uv += vec2(sx, sy) * (0.028 * uProFx.x); }\n"
                + "  if(abs(uProFx2.w) > 0.002){ uv.x = fract(uv.x + uProFx2.w); }\n"
                + "  if(uFx2.w > 0.01){ float blocks = mix(180.0, 22.0, uFx2.w); uv = floor(uv * blocks) / blocks; }\n"
                + "  if(uFx2.z > 0.01){\n"
                + "    float band = floor(vScr.y * 26.0);\n"
                + "    float n = rnd(vec2(band, floor(uRes.z * 16.0)));\n"
                + "    if(n > 0.72) uv.x += (n - 0.72) * 0.18 * uFx2.z;\n"
                + "  }\n"
                + "  vec2 px = vec2(uRes.x, uRes.y);\n"
                + "  vec3 c;\n"
                + "  float ca = uFx.w + uFx2.z * 0.45 + uProFx.w * 0.95;\n"
                + "  if(ca > 0.005){\n"
                + "    float s = ca * 6.0 * px.x;\n"
                + "    c.r = texture2D(sTex, uv + vec2(s, 0.0)).r;\n"
                + "    c.g = texture2D(sTex, uv).g;\n"
                + "    c.b = texture2D(sTex, uv - vec2(s, 0.0)).b;\n"
                + "  } else {\n"
                + "    c = texture2D(sTex, uv).rgb;\n"
                + "  }\n"
                + "  if(uFx2.x > 0.01){\n"
                + "    float br = uFx2.x * 5.0;\n"
                + "    vec3 b = (texture2D(sTex, uv + vec2(br*px.x, 0.0)).rgb + texture2D(sTex, uv - vec2(br*px.x, 0.0)).rgb"
                + "            + texture2D(sTex, uv + vec2(0.0, br*px.y)).rgb + texture2D(sTex, uv - vec2(0.0, br*px.y)).rgb"
                + "            + texture2D(sTex, uv + vec2(br*px.x, br*px.y)).rgb + texture2D(sTex, uv - vec2(br*px.x, br*px.y)).rgb) / 6.0;\n"
                + "    c = mix(c, b, clamp(uFx2.x * 1.1, 0.0, 1.0));\n"
                + "  }\n"
                + "  if(uFx.y > 0.005){\n"
                + "    vec3 n = (texture2D(sTex, uv + vec2(px.x, 0.0)).rgb + texture2D(sTex, uv - vec2(px.x, 0.0)).rgb"
                + "            + texture2D(sTex, uv + vec2(0.0, px.y)).rgb + texture2D(sTex, uv - vec2(0.0, px.y)).rgb) * 0.25;\n"
                + "    c = c + (c - n) * (uFx.y * 1.5);\n"
                + "  }\n"
                + "  if(uLook > 0 && uTone2.z > 0.005){\n"
                + "    vec3 g = c; float l = dot(g, vec3(0.299,0.587,0.114));\n"
                + "    if(uLook==1){ g=mix(vec3(l),g,1.16); g=(g-0.5)*1.12+0.5; g*=vec3(1.06,1.02,0.94); }\n"
                + "    else if(uLook==2){ g*=vec3(1.14,1.04,0.86); g+=vec3(0.02,0.01,-0.02); }\n"
                + "    else if(uLook==3){ g*=vec3(1.18,0.94,1.24); g=mix(vec3(l),g,1.28); }\n"
                + "    else if(uLook==4){ g=mix(vec3(l),g,1.45); g=(g-0.5)*1.10+0.5; }\n"
                + "    else if(uLook==5){ g=vec3(clamp((l-0.5)*1.38+0.5,0.0,1.0)); }\n"
                + "    else if(uLook==6){ g*=vec3(1.20,1.04,0.82); }\n"
                + "    else if(uLook==7){ g*=vec3(0.86,0.96,1.22); }\n"
                + "    else if(uLook==8){ g=(g-0.5)*1.34+0.5; }\n"
                + "    else if(uLook==9){ g=mix(vec3(l),g,0.34); g=(g-0.5)*1.28+0.5; }\n"
                + "    else if(uLook==10){ g*=vec3(1.28,0.95,0.72); g+=vec3(0.03,-0.01,-0.04); }\n"
                + "    else if(uLook==11){ g*=vec3(1.24,1.04,1.32); g=(g-0.5)*1.15+0.5; }\n"
                + "    else if(uLook==12){ g=vec3(g.r*0.96+g.g*0.14+0.04, g.g*0.92+0.03, g.b*0.74+0.01); }\n"
                + "    else if(uLook==13){ g*=vec3(0.74,1.26,0.82); }\n"
                + "    else if(uLook==14){ g=mix(vec3(l),g,1.20)*vec3(1.12,0.94,1.24)+vec3(0.06,0.04,0.08); }\n"
                + "    else if(uLook==15){ g=vec3(clamp(l*1.12,0.0,1.0))*vec3(1.02,1.00,0.96); }\n"
                + "    c = mix(c, g, uTone2.z);\n"
                + "  }\n"
                + "  float l2 = dot(c, vec3(0.299,0.587,0.114));\n"
                + "  c = mix(vec3(l2), c, uTone.z);\n"
                + "  c = (c - 0.5) * uTone.y + 0.5 + uTone.x;\n"
                + "  c *= vec3(1.0 + uTone.w*0.24 + uTone2.x*0.12, 1.0 - uTone2.x*0.16, 1.0 - uTone.w*0.24 + uTone2.x*0.12);\n"
                + "  if(uTone2.y > 0.005){ float f = uTone2.y * 0.22; c = f + c * (1.0 - f * 0.65); }\n"
                + "  if(uTone2.w > 0.005){ c = mix(c, 1.0 - clamp(c, 0.0, 1.0), uTone2.w); }\n"
                + "  if(uFx2.y > 0.005){ float s = sin(vScr.y * 420.0) * 0.5 + 0.5; c *= mix(1.0, 0.55 + 0.45 * s, uFx2.y); }\n"
                + "  if(uFx.x > 0.005){ float d = distance(vScr, vec2(0.5)); c *= clamp(1.0 - smoothstep(0.32, 0.82, d) * uFx.x, 0.0, 1.0); }\n"
                + "  if(uFx.z > 0.005){ c += (rnd(vScr * 480.0 + uRes.z) - 0.5) * uFx.z * 0.22; }\n"
                + "  if(uProFx2.z > 0.01){\n"
                + "    vec2 dir = (uv - 0.5) * (0.045 * uProFx2.z);\n"
                + "    vec3 rb = (texture2D(sTex, clamp(uv - dir, 0.0, 1.0)).rgb + texture2D(sTex, clamp(uv - dir*2.0, 0.0, 1.0)).rgb + texture2D(sTex, clamp(uv - dir*3.0, 0.0, 1.0)).rgb) / 3.0;\n"
                + "    c = mix(c, rb, clamp(uProFx2.z * 0.85, 0.0, 0.85));\n"
                + "  }\n"
                + "  if(uProFx.w > 0.01){\n"
                + "    vec2 pOff = vec2(0.018 * uProFx.w, -0.012 * uProFx.w);\n"
                + "    vec3 pr = vec3(texture2D(sTex, clamp(uv + pOff, 0.0, 1.0)).r, c.g, texture2D(sTex, clamp(uv - pOff, 0.0, 1.0)).b);\n"
                + "    c = mix(c, max(c, pr * 1.12), uProFx.w * 0.65);\n"
                + "  }\n"
                + "  if(uProFx2.y > 0.01){\n"
                + "    float gr = 3.5 * uProFx2.y;\n"
                + "    vec3 glw = (texture2D(sTex, uv + vec2(gr*px.x, 0.0)).rgb + texture2D(sTex, uv - vec2(gr*px.x, 0.0)).rgb + texture2D(sTex, uv + vec2(0.0, gr*px.y)).rgb + texture2D(sTex, uv - vec2(0.0, gr*px.y)).rgb) * 0.25;\n"
                + "    vec3 hi = max(glw - vec3(0.42), vec3(0.0));\n"
                + "    c = c + hi * (uProFx2.y * 1.25);\n"
                + "  }\n"
                + "  if(uProFx2.x > 0.01){\n"
                + "    float wave = 0.5 + 0.5 * sin(vScr.x * 3.8 + tSec * 2.6) * cos(vScr.y * 2.4 - tSec * 1.7);\n"
                + "    float edge = smoothstep(0.25, 0.95, distance(vScr, vec2(0.35, 0.55)));\n"
                + "    c += vec3(1.0, 0.36, 0.08) * (wave * edge * uProFx2.x * 0.85);\n"
                + "  }\n"
                + "  if(uProFx.z > 0.01){\n"
                + "    float fl = pow(0.5 + 0.5 * sin(tSec * 15.7), 6.0) * uProFx.z * 0.72;\n"
                + "    c = mix(c, vec3(1.0), fl);\n"
                + "  }\n"
                + "  if(uLutInfo.x > 1.5 && uLutInfo.y > 0.005){\n"
                + "    c = mix(c, sampleLut3D(c, uLutInfo.x), clamp(uLutInfo.y, 0.0, 1.0));\n"
                + "  }\n"
                + "  if(uTrans.x > 0.005){ c *= (1.0 - clamp(uTrans.x, 0.0, 1.0)); }\n"
                + "  if(uTrans.y > 0.005){ c = mix(c, vec3(1.0), clamp(uTrans.y, 0.0, 1.0)); }\n"
                + "  gl_FragColor = vec4(clamp(c, 0.0, 1.0), 1.0);\n"
                + "}";
    }
}
