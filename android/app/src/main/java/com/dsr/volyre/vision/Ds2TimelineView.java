package com.dsr.volyre.vision;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.OverScroller;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Volvision Studio v5 Pro CapCut Center-Playhead Vertically-Scrollable 5-Track Timeline:
 *  - Pinned top ruler with Beat Markers + fixed CENTER playhead needle.
 *  - Smart directional gesture lock: horizontal swipe scrubs with fling inertia; vertical swipe scrolls
 *    smoothly through all 5 tracks (Video, FX, Text, Overlay/PIP & Audio/Music) with gold scrollbar thumb.
 *  - Drag-to-Move repositioning: drag the body of a selected FX/Text/Overlay/Audio pill left/right to move it.
 *  - Magnetic Cut Snapping (120ms): trims & drags snap cleanly to segment boundaries, beat markers & playhead.
 *  - 36-frame progressive HW-downscaled filmstrip (12 immediate keyframes + 36 refined frames).
 */
final class Ds2TimelineView extends View {
    static final int SEL_NONE = 0, SEL_SEG = 1, SEL_FX = 2, SEL_TEXT = 3, SEL_OVERLAY = 4, SEL_AUDIO = 5;

    interface Listener {
        void onScrub(long timelineMs);
        void onScrubEnd();
        void onBeginEdit();
        void onSelectTrackItem(int selType, int indexOrId);
        void onTimingEdited();
        void onZoomChanged(float pxPerSec);
        void onAddClipClicked();
    }

    private final float density;
    private final Ds2MediaProcessor.VideoParams params;
    private final File videoFile;
    private long sourceDurationMs = 1000L;
    private Listener listener;

    private float pxPerSec;
    private final float minPxPerSec, maxPxPerSec;
    private long playheadMs = 0L;
    private float trackScrollY = 0f;

    private float trimVisualOffsetPx = 0f;
    private String liveTrimBadge = null;
    private long activeSnapLineMs = -1L;

    private long rangeInMs = -1L;
    private long rangeOutMs = -1L;

    private int selType = SEL_SEG;
    private int selIndexOrId = 0;

    private final List<Bitmap> filmstrip = new ArrayList<>();
    private volatile boolean destroyed = false;

    private final Paint bgP = new Paint();
    private final Paint rulerBgP = new Paint();
    private final Paint tickP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickTxtP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segFillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint segBorderP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillFillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillTxtP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handleP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gripP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needleP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rangeBandP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rangeLineP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackLblP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackBgP = new Paint();
    private final Paint bmpP = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint badgeBgP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTxtP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vScrollP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beatP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint snapP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path beatPath = new Path();

    private static final int MODE_NONE = 0, MODE_PENDING = 1, MODE_PAN_SCRUB = 2, MODE_SCROLL_Y = 3,
            MODE_TRIM_L = 4, MODE_TRIM_R = 5, MODE_MOVE_ITEM = 6;
    private int dragMode = MODE_NONE;
    private float downX = 0f, downY = 0f, lastTouchX = 0f, lastTouchY = 0f;
    private boolean movedSignificantly = false;

    private long trimOrigStartMs = 0L, trimOrigEndMs = 0L;
    private long trimOrigSegDurTl = 0L, trimOrigPlayheadMs = 0L;
    private long trimOrigAudioTlStart = 0L, trimOrigAudioDur = 0L, trimOrigAudioTrimIn = 0L;
    private boolean trimEditNotified = false;

    private final RectF addBtnRect = new RectF();
    private final OverScroller scroller;
    private final int minFlingVel, maxFlingVel;
    private VelocityTracker velocityTracker;
    private boolean flinging = false;
    private final ScaleGestureDetector scaleDet;

    Ds2TimelineView(Context ctx, File videoFile, Ds2MediaProcessor.VideoParams params, long sourceDurationMs) {
        super(ctx);
        this.density = ctx.getResources().getDisplayMetrics().density;
        this.videoFile = videoFile;
        this.params = params;
        this.sourceDurationMs = Math.max(500L, sourceDurationMs);
        this.minPxPerSec = dp(18);
        this.maxPxPerSec = dp(640);
        this.pxPerSec = dp(72);

        this.scroller = new OverScroller(ctx);
        ViewConfiguration vc = ViewConfiguration.get(ctx);
        this.minFlingVel = vc.getScaledMinimumFlingVelocity();
        this.maxFlingVel = vc.getScaledMaximumFlingVelocity();

        bgP.setColor(0xFF090C14);
        rulerBgP.setColor(0xFF101524);
        tickP.setColor(0x66D8DFEE);
        tickP.setStrokeWidth(dp(1));
        tickTxtP.setColor(0xB8D8DFEE);
        tickTxtP.setTextSize(dp(8.5f));

        segFillP.setColor(0xFF1A2236);
        segBorderP.setStyle(Paint.Style.STROKE);
        segBorderP.setStrokeWidth(dp(2));

        pillTxtP.setColor(0xFFFFFFFF);
        pillTxtP.setTextSize(dp(9f));
        pillTxtP.setFakeBoldText(true);

        handleP.setColor(DsGlassKit.GOLD_BRIGHT);
        gripP.setColor(DsGlassKit.INK);
        gripP.setStrokeWidth(dp(1.4f));
        gripP.setStrokeCap(Paint.Cap.ROUND);

        needleP.setColor(0xFFFFFFFF);
        needleP.setStrokeWidth(dp(2));

        rangeBandP.setColor(0x30F3D99B);
        rangeLineP.setColor(0xE0F3D99B);
        rangeLineP.setStrokeWidth(dp(2));

        trackLblP.setColor(0x7AD8DFEE);
        trackLblP.setTextSize(dp(8f));
        trackLblP.setFakeBoldText(true);
        trackBgP.setColor(0x0DFFFFFF);

        badgeBgP.setColor(0xE60A0D16);
        badgeTxtP.setColor(DsGlassKit.GOLD_BRIGHT);
        badgeTxtP.setTextSize(dp(9.5f));
        badgeTxtP.setFakeBoldText(true);
        badgeTxtP.setTextAlign(Paint.Align.CENTER);

        vScrollP.setColor(0x88DFC07A);
        beatP.setColor(0xFFFFD166);
        snapP.setColor(0xD84ED4C6);
        snapP.setStrokeWidth(dp(1.6f));

        scaleDet = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                stopFling();
                pxPerSec = Math.max(minPxPerSec, Math.min(maxPxPerSec, pxPerSec * d.getScaleFactor()));
                if (listener != null) listener.onZoomChanged(pxPerSec / density);
                invalidate();
                return true;
            }
        });

        extractFilmstripAsync();
    }

    void setListener(Listener l) { this.listener = l; }
    void setSourceDurationMs(long dur) { this.sourceDurationMs = Math.max(500L, dur); invalidate(); }

    void setSelectionRange(long inMs, long outMs) {
        this.rangeInMs = inMs;
        this.rangeOutMs = outMs;
        invalidate();
    }

    void setPlayheadMs(long ms, boolean autoFollow) {
        if (dragMode == MODE_PAN_SCRUB || dragMode == MODE_TRIM_L || dragMode == MODE_TRIM_R
                || dragMode == MODE_MOVE_ITEM || flinging) return;
        long total = Ds2VideoProject.totalTimelineMs(params);
        this.playheadMs = Math.max(0L, Math.min(total, ms));
        invalidate();
    }

    void setSelected(int type, int indexOrId) {
        this.selType = type;
        this.selIndexOrId = indexOrId;
        ensureSelectedTrackVisible();
        invalidate();
    }

    int getSelectedType() { return selType; }
    int getSelectedIndexOrId() { return selIndexOrId; }

    void zoomBy(float factor) {
        stopFling();
        pxPerSec = Math.max(minPxPerSec, Math.min(maxPxPerSec, pxPerSec * factor));
        if (listener != null) listener.onZoomChanged(pxPerSec / density);
        invalidate();
    }

    String zoomTickLabel() {
        float dpPerSec = pxPerSec / density;
        if (dpPerSec >= 320f) return "0.05s";
        if (dpPerSec >= 160f) return "0.1s";
        if (dpPerSec >= 65f) return "0.5s";
        if (dpPerSec >= 28f) return "1s";
        return "2s";
    }

    void release() {
        destroyed = true;
        stopFling();
        recycleVelocityTracker();
        synchronized (filmstrip) {
            for (Bitmap b : filmstrip) if (b != null && !b.isRecycled()) b.recycle();
            filmstrip.clear();
        }
    }

    private void extractFilmstripAsync() {
        new Thread(() -> {
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            try {
                mmr.setDataSource(videoFile.getAbsolutePath());
                String dStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                long dur = dStr != null ? Math.max(500L, Long.parseLong(dStr)) : sourceDurationMs;
                final int count = 36;
                synchronized (filmstrip) {
                    filmstrip.clear();
                    for (int i = 0; i < count; i++) filmstrip.add(null);
                }
                for (int i = 0; i < count && !destroyed; i += 3) {
                    long tUs = (dur * 1000L * i) / count;
                    Bitmap thumb = decodeFilmstripThumb(mmr, tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (thumb != null) {
                        synchronized (filmstrip) { if (i < filmstrip.size()) filmstrip.set(i, thumb); }
                        postInvalidate();
                    }
                }
                int opt = dur <= 180_000L ? MediaMetadataRetriever.OPTION_CLOSEST : MediaMetadataRetriever.OPTION_CLOSEST_SYNC;
                for (int i = 0; i < count && !destroyed; i++) {
                    if (i % 3 == 0 && opt == MediaMetadataRetriever.OPTION_CLOSEST_SYNC) continue;
                    long tUs = (dur * 1000L * i) / count;
                    Bitmap thumb = decodeFilmstripThumb(mmr, tUs, opt);
                    if (thumb != null) {
                        synchronized (filmstrip) {
                            if (i < filmstrip.size()) {
                                Bitmap prev = filmstrip.set(i, thumb);
                                if (prev != null && prev != thumb && !prev.isRecycled()) prev.recycle();
                            }
                        }
                        if (i % 2 == 0) postInvalidate();
                    }
                }
                postInvalidate();
            } catch (Throwable ignored) {
            } finally {
                try { mmr.release(); } catch (Throwable ignored) { }
            }
        }, "ds2-filmstrip").start();
    }

    private static Bitmap decodeFilmstripThumb(MediaMetadataRetriever mmr, long tUs, int option) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 27) {
                Bitmap b = mmr.getScaledFrameAtTime(tUs, option, 144, 81);
                if (b != null) return b;
            }
            Bitmap raw = mmr.getFrameAtTime(tUs, option);
            if (raw == null) return null;
            Bitmap thumb = Bitmap.createScaledBitmap(raw, 128, 72, true);
            if (thumb != raw) raw.recycle();
            return thumb;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private float centerX() { return getWidth() * 0.5f; }
    private float rulerH() { return dp(18); }
    private float vidH() { return dp(34); }
    private float subH() { return dp(22); }
    private float rowGap() { return dp(4); }

    private float rawVidTop() { return rulerH() + dp(4); }
    private float rawFxTop() { return rawVidTop() + vidH() + rowGap(); }
    private float rawTxtTop() { return rawFxTop() + subH() + rowGap(); }
    private float rawOvTop() { return rawTxtTop() + subH() + rowGap(); }
    private float rawAudTop() { return rawOvTop() + subH() + rowGap(); }
    private float totalContentBottom() { return rawAudTop() + subH() + dp(8); }

    private float vidTop() { return rawVidTop() - trackScrollY; }
    private float fxTop() { return rawFxTop() - trackScrollY; }
    private float txtTop() { return rawTxtTop() - trackScrollY; }
    private float ovTop() { return rawOvTop() - trackScrollY; }
    private float audTop() { return rawAudTop() - trackScrollY; }

    private float maxTrackScrollY() {
        int h = getHeight();
        if (h <= 0) return 0f;
        return Math.max(0f, totalContentBottom() - h);
    }

    private void clampTrackScrollY() {
        trackScrollY = Math.max(0f, Math.min(maxTrackScrollY(), trackScrollY));
    }

    private void ensureSelectedTrackVisible() {
        if (getHeight() <= 0) return;
        float top, bot;
        if (selType == SEL_SEG) { top = rawVidTop(); bot = top + vidH(); }
        else if (selType == SEL_FX) { top = rawFxTop(); bot = top + subH(); }
        else if (selType == SEL_TEXT) { top = rawTxtTop(); bot = top + subH(); }
        else if (selType == SEL_OVERLAY) { top = rawOvTop(); bot = top + subH(); }
        else if (selType == SEL_AUDIO) { top = rawAudTop(); bot = top + subH(); }
        else return;
        if (top - trackScrollY < rulerH() + dp(2)) {
            trackScrollY = top - (rulerH() + dp(4));
        } else if (bot - trackScrollY > getHeight() - dp(4)) {
            trackScrollY = bot - (getHeight() - dp(6));
        }
        clampTrackScrollY();
    }

    private float msToX(long ms) {
        return centerX() + ((ms - playheadMs) / 1000f) * pxPerSec + trimVisualOffsetPx;
    }

    private long xToMsUnclamped(float x) {
        return playheadMs + Math.round(((x - centerX() - trimVisualOffsetPx) / pxPerSec) * 1000.0);
    }

    /** Magnetic snap to segment boundaries, beat markers & playhead (threshold scales with zoom, max 140ms). */
    private long snapTimeMs(long rawMs) {
        long thresh = Math.max(45L, Math.min(140L, Math.round((dp(10) / pxPerSec) * 1000.0)));
        long best = rawMs;
        long bestDiff = thresh + 1L;
        if (Math.abs(rawMs - playheadMs) < bestDiff) { bestDiff = Math.abs(rawMs - playheadMs); best = playheadMs; }
        long acc = 0L;
        for (Ds2VideoProject.Segment sg : params.segments) {
            if (Math.abs(rawMs - acc) < bestDiff) { bestDiff = Math.abs(rawMs - acc); best = acc; }
            acc += sg.timelineDurationMs();
            if (Math.abs(rawMs - acc) < bestDiff) { bestDiff = Math.abs(rawMs - acc); best = acc; }
        }
        for (Long bm : params.beatMarkersMs) {
            if (bm == null) continue;
            long d = Math.abs(rawMs - bm);
            if (d < bestDiff) { bestDiff = d; best = bm; }
        }
        activeSnapLineMs = (bestDiff <= thresh) ? best : -1L;
        return best;
    }

    private void stopFling() {
        if (!scroller.isFinished()) scroller.abortAnimation();
        flinging = false;
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    @Override public void computeScroll() {
        if (flinging && scroller.computeScrollOffset()) {
            long total = Ds2VideoProject.totalTimelineMs(params);
            long newPh = Math.max(0L, Math.min(total, scroller.getCurrX()));
            if (newPh != playheadMs) {
                playheadMs = newPh;
                if (listener != null) listener.onScrub(playheadMs);
            }
            if (scroller.isFinished()) {
                flinging = false;
                if (listener != null) listener.onScrubEnd();
            } else {
                postInvalidateOnAnimation();
            }
        } else if (flinging) {
            flinging = false;
            if (listener != null) listener.onScrubEnd();
        }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        clampTrackScrollY();
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        clampTrackScrollY();

        c.drawRect(0, 0, w, h, bgP);
        long totalMs = Ds2VideoProject.totalTimelineMs(params);

        // ---- SCROLLABLE TRACKS LAYER (Clipped strictly below pinned ruler) ----
        c.save();
        c.clipRect(0, rulerH(), w, h);

        drawLaneBg(c, w, fxTop(), subH(), "FX");
        drawLaneBg(c, w, txtTop(), subH(), "TEXT");
        drawLaneBg(c, w, ovTop(), subH(), "OVERLAY / PIP");
        drawLaneBg(c, w, audTop(), subH(), "AUDIO / MUSIC");

        // Track 1: Video / Photo / Freeze / Gap Segments
        long acc = 0L;
        for (int i = 0; i < params.segments.size(); i++) {
            Ds2VideoProject.Segment seg = params.segments.get(i);
            long dur = seg.timelineDurationMs();
            float x0 = msToX(acc), x1 = msToX(acc + dur);
            RectF r = new RectF(x0 + dp(1), vidTop(), Math.max(x0 + dp(12), x1 - dp(1)), vidTop() + vidH());
            boolean sel = (selType == SEL_SEG && selIndexOrId == i);

            if (r.right >= -dp(20) && r.left <= w + dp(20) && r.bottom >= rulerH() && r.top <= h) {
                c.save();
                c.clipRect(r);
                int baseColor = seg.kind == Ds2VideoProject.SEG_IMAGE ? 0xFF3A2C16
                        : (seg.kind == Ds2VideoProject.SEG_GAP ? 0xFF141822
                        : (seg.mediaPath != null ? 0xFF163242 : 0xFF1A2236));
                segFillP.setColor(baseColor);
                c.drawRoundRect(r, dp(5), dp(5), segFillP);

                if (seg.kind == Ds2VideoProject.SEG_VIDEO && seg.mediaPath == null) {
                    synchronized (filmstrip) {
                        if (!filmstrip.isEmpty()) {
                            float thumbW = vidH() * 16f / 9f;
                            float drawStart = Math.max(r.left, -thumbW);
                            float offset = (drawStart - r.left) % thumbW;
                            for (float tx = drawStart - offset; tx < Math.min(r.right, w + thumbW); tx += thumbW) {
                                float frac = (tx - r.left) / Math.max(1f, r.width());
                                long srcAt = seg.startMs + Math.round(frac * seg.sourceDurationMs());
                                int fi = Math.max(0, Math.min(filmstrip.size() - 1,
                                        (int) ((srcAt / (double) Math.max(1L, sourceDurationMs)) * filmstrip.size())));
                                Bitmap tb = filmstrip.get(fi);
                                if (tb == null || tb.isRecycled()) {
                                    for (int d = 1; d <= 3; d++) {
                                        if (fi - d >= 0 && filmstrip.get(fi - d) != null && !filmstrip.get(fi - d).isRecycled()) { tb = filmstrip.get(fi - d); break; }
                                        if (fi + d < filmstrip.size() && filmstrip.get(fi + d) != null && !filmstrip.get(fi + d).isRecycled()) { tb = filmstrip.get(fi + d); break; }
                                    }
                                }
                                if (tb != null && !tb.isRecycled()) {
                                    c.drawBitmap(tb, null, new RectF(tx, r.top, tx + thumbW + 1f, r.bottom), bmpP);
                                }
                            }
                        }
                    }
                }
                pillFillP.setColor(sel ? 0x34DFC07A : 0x5206080F);
                c.drawRect(r, pillFillP);
                String badge = seg.displayTag(i)
                        + (seg.kind == Ds2VideoProject.SEG_VIDEO && Math.abs(seg.speed - 1f) > 0.02f ? (" · " + seg.speed + "x") : "");
                float textX = Math.max(r.left + dp(12), dp(6));
                if (seg.muted && seg.kind == Ds2VideoProject.SEG_VIDEO) {
                    Ds2StudioIcons.draw(c, "mute", textX + dp(5), r.top + dp(9.5f), dp(10), DsGlassKit.GOLD_BRIGHT);
                    textX += dp(13);
                }
                c.drawText(badge, textX, r.top + dp(13f), pillTxtP);
                c.restore();

                segBorderP.setColor(sel ? DsGlassKit.GOLD_BRIGHT : 0x55FFFFFF);
                c.drawRoundRect(r, dp(5), dp(5), segBorderP);
                if (sel) drawTrimHandles(c, r);

                if (i > 0) {
                    float cx = x0, cy = r.centerY();
                    pillFillP.setColor(seg.transitionIn > 0 ? DsGlassKit.ACCENT2 : 0xCC1B2236);
                    c.drawCircle(cx, cy, dp(6.5f), pillFillP);
                    if (seg.transitionIn > 0) Ds2StudioIcons.draw(c, "sparkles", cx, cy, dp(8.5f), DsGlassKit.INK);
                    else c.drawLine(cx, cy - dp(3), cx, cy + dp(3), tickP);
                }
            }
            acc += dur;
        }

        // Inline `+` Add Clip Button right after final segment
        float addL = msToX(totalMs) + dp(8);
        float addSz = dp(26);
        float addT = vidTop() + (vidH() - addSz) * 0.5f;
        addBtnRect.set(addL, addT, addL + addSz, addT + addSz);
        if (addBtnRect.right >= 0 && addBtnRect.left <= w && addBtnRect.bottom >= rulerH() && addBtnRect.top <= h) {
            pillFillP.setColor(0x2EDFC07A);
            c.drawRoundRect(addBtnRect, dp(7), dp(7), pillFillP);
            segBorderP.setColor(DsGlassKit.GOLD_BRIGHT);
            segBorderP.setStrokeWidth(dp(1.4f));
            c.drawRoundRect(addBtnRect, dp(7), dp(7), segBorderP);
            segBorderP.setStrokeWidth(dp(2));
            Ds2StudioIcons.draw(c, "plus", addBtnRect.centerX(), addBtnRect.centerY(), dp(13), DsGlassKit.GOLD_BRIGHT);
        }

        // Track 2: Timed FX Clips
        for (Ds2VideoProject.EffectClip fx : params.fxClips) {
            boolean sel = (selType == SEL_FX && selIndexOrId == fx.id);
            drawRangePill(c, fx.startMs, fx.endMs, fxTop(), subH(), "sparkles", fx.name,
                    sel ? 0xCC9E6BFF : 0x886A42C2, sel);
        }

        // Track 3: Timed Text Layers
        for (Ds2StudioLayers.TextLayer tl : params.textLayers) {
            long eMs = tl.endMs >= totalMs ? totalMs : tl.endMs;
            boolean sel = (selType == SEL_TEXT && selIndexOrId == tl.id);
            drawRangePill(c, tl.startMs, eMs, txtTop(), subH(), "text", tl.text.replace('\n', ' '),
                    sel ? 0xCCDFC07A : 0x889C7C38, sel);
        }

        // Track 4: Timed Overlays & Video PIPs
        for (Ds2StudioLayers.OverlayLayer ov : params.overlayLayers) {
            long eMs = ov.endMs >= totalMs ? totalMs : ov.endMs;
            boolean sel = (selType == SEL_OVERLAY && selIndexOrId == ov.id);
            String ovIcon = ov.isVideo ? "video" : (ov.isSticker ? "star" : "image");
            int ovCol = ov.isVideo ? (sel ? 0xCC38BDF8 : 0x881A6B9C) : (sel ? 0xCC4ED4C6 : 0x88248078);
            drawRangePill(c, ov.startMs, eMs, ovTop(), subH(), ovIcon, ov.name, ovCol, sel);
        }

        // Track 5: Extracted Audio & Music / SFX Track
        for (Ds2VideoProject.AudioClip ac : params.audioClips) {
            boolean sel = (selType == SEL_AUDIO && selIndexOrId == ac.id);
            String aIcon = ac.muted ? "mute" : (ac.extracted ? "volume" : "music");
            drawRangePill(c, ac.timelineStartMs, ac.timelineEndMs(), audTop(), subH(),
                    aIcon, ac.name, sel ? 0xCC5EE3A4 : 0x88298A5F, sel);
        }

        // Subtle vertical guide lines for Beat Markers inside tracks
        if (!params.beatMarkersMs.isEmpty()) {
            beatP.setAlpha(48);
            beatP.setStrokeWidth(dp(1));
            for (Long bm : params.beatMarkersMs) {
                if (bm == null) continue;
                float bx = msToX(bm);
                if (bx >= -dp(4) && bx <= w + dp(4)) c.drawLine(bx, rulerH(), bx, h, beatP);
            }
            beatP.setAlpha(255);
        }

        // CapCut [In .. Out] Range Band
        if (rangeInMs >= 0L || rangeOutMs >= 0L) {
            if (rangeInMs >= 0L && rangeOutMs >= 0L) {
                long aMs = Math.min(rangeInMs, rangeOutMs), bMs = Math.max(rangeInMs, rangeOutMs);
                float xA = msToX(aMs), xB = msToX(bMs);
                c.drawRect(xA, rulerH(), xB, h, rangeBandP);
                c.drawLine(xA, rulerH(), xA, h, rangeLineP);
                c.drawLine(xB, rulerH(), xB, h, rangeLineP);
            } else {
                long m = rangeInMs >= 0L ? rangeInMs : rangeOutMs;
                float xm = msToX(m);
                c.drawLine(xm, rulerH(), xm, h, rangeLineP);
            }
        }

        // Magnetic Snap Guide Line (visible during active snap!)
        if (activeSnapLineMs >= 0L && (dragMode == MODE_TRIM_L || dragMode == MODE_TRIM_R || dragMode == MODE_MOVE_ITEM)) {
            float sx = msToX(activeSnapLineMs);
            c.drawLine(sx, rulerH(), sx, h, snapP);
        }
        c.restore();

        // ---- PINNED TOP SUB-SECOND RULER ----
        c.drawRect(0, 0, w, rulerH(), rulerBgP);
        long minorMs, majorMs;
        float dpPerSec = pxPerSec / density;
        if (dpPerSec >= 320f) { minorMs = 50L; majorMs = 250L; }
        else if (dpPerSec >= 160f) { minorMs = 100L; majorMs = 500L; }
        else if (dpPerSec >= 65f) { minorMs = 250L; majorMs = 1000L; }
        else if (dpPerSec >= 28f) { minorMs = 500L; majorMs = 2000L; }
        else { minorMs = 1000L; majorMs = 5000L; }

        long visLeftMs = Math.max(0L, xToMsUnclamped(-dp(24)));
        long visRightMs = Math.min(totalMs + majorMs, Math.max(0L, xToMsUnclamped(w + dp(24))));
        long startTick = (visLeftMs / minorMs) * minorMs;
        for (long t = startTick; t <= visRightMs; t += minorMs) {
            float x = msToX(t);
            if (x < -dp(24) || x > w + dp(24)) continue;
            boolean maj = (t % majorMs == 0);
            c.drawLine(x, maj ? rulerH() - dp(8) : rulerH() - dp(4), x, rulerH(), tickP);
            if (maj) {
                String lbl = majorMs < 1000L
                        ? String.format(Locale.ROOT, "%.2fs", t / 1000f)
                        : Ds2MediaStore.formatDuration(t);
                c.drawText(lbl, x + dp(3), rulerH() - dp(7), tickTxtP);
            }
        }

        // Gold Beat Marker Diamonds along bottom edge of pinned ruler!
        if (!params.beatMarkersMs.isEmpty()) {
            float dSz = dp(4.2f);
            float by = rulerH() - dSz - dp(1f);
            for (Long bm : params.beatMarkersMs) {
                if (bm == null) continue;
                float bx = msToX(bm);
                if (bx < -dp(8) || bx > w + dp(8)) continue;
                beatPath.reset();
                beatPath.moveTo(bx, by - dSz);
                beatPath.lineTo(bx + dSz, by);
                beatPath.lineTo(bx, by + dSz);
                beatPath.lineTo(bx - dSz, by);
                beatPath.close();
                c.drawPath(beatPath, beatP);
            }
        }

        // Vertical scroll indicator thumb on right edge
        float maxSy = maxTrackScrollY();
        if (maxSy > 2f) {
            float trackAreaH = Math.max(dp(20), h - rulerH() - dp(6));
            float contentH = Math.max(trackAreaH + 1f, totalContentBottom() - rulerH());
            float thumbH = Math.max(dp(18), trackAreaH * (trackAreaH / contentH));
            float thumbY = rulerH() + dp(3) + (trackScrollY / maxSy) * (trackAreaH - thumbH);
            c.drawRoundRect(new RectF(w - dp(4.5f), thumbY, w - dp(1.5f), thumbY + thumbH), dp(2), dp(2), vScrollP);
        }

        // Fixed CapCut CENTER Playhead Needle
        float cx = centerX();
        c.drawLine(cx, 0, cx, h, needleP);
        handleP.setColor(0xFFFFFFFF);
        c.drawRoundRect(new RectF(cx - dp(4.5f), 0, cx + dp(4.5f), dp(8)), dp(2.5f), dp(2.5f), handleP);

        // Live Trim / Move Duration Badge
        if (liveTrimBadge != null && (dragMode == MODE_TRIM_L || dragMode == MODE_TRIM_R || dragMode == MODE_MOVE_ITEM)) {
            float tw = badgeTxtP.measureText(liveTrimBadge) + dp(14);
            float bh = dp(16);
            RectF br = new RectF(cx - tw * 0.5f, dp(1), cx + tw * 0.5f, dp(1) + bh);
            c.drawRoundRect(br, dp(8), dp(8), badgeBgP);
            c.drawText(liveTrimBadge, cx, br.top + dp(11.5f), badgeTxtP);
        }
    }

    private void drawLaneBg(Canvas c, int w, float top, float height, String label) {
        if (top + height < rulerH() || top > getHeight()) return;
        c.drawRect(0, top, w, top + height, trackBgP);
        c.drawText(label, dp(6), top + height * 0.68f, trackLblP);
    }

    private void drawRangePill(Canvas c, long startMs, long endMs, float top, float height,
                               String iconKey, String label, int fillColor, boolean sel) {
        if (top + height < rulerH() || top > getHeight()) return;
        float x0 = msToX(startMs), x1 = msToX(Math.max(startMs + 100L, endMs));
        if (x1 < -dp(20) || x0 > getWidth() + dp(20)) return;
        RectF r = new RectF(x0, top, Math.max(x0 + dp(18), x1), top + height);
        pillFillP.setColor(fillColor);
        c.drawRoundRect(r, dp(4), dp(4), pillFillP);
        c.save();
        c.clipRect(r);
        float tx = Math.max(r.left + dp(8), dp(6));
        if (iconKey != null && r.width() > dp(24)) {
            Ds2StudioIcons.draw(c, iconKey, tx + dp(4.5f), r.centerY(), dp(10f), 0xFFFFFFFF);
            tx += dp(13f);
        }
        c.drawText(label, tx, r.top + height * 0.68f, pillTxtP);
        c.restore();
        if (sel) {
            segBorderP.setColor(DsGlassKit.GOLD_BRIGHT);
            c.drawRoundRect(r, dp(4), dp(4), segBorderP);
            drawTrimHandles(c, r);
        }
    }

    private void drawTrimHandles(Canvas c, RectF r) {
        float hw = dp(9);
        handleP.setColor(DsGlassKit.GOLD_BRIGHT);
        RectF lh = new RectF(r.left, r.top, r.left + hw, r.bottom);
        RectF rh = new RectF(r.right - hw, r.top, r.right, r.bottom);
        c.drawRoundRect(lh, dp(3.5f), dp(3.5f), handleP);
        c.drawRoundRect(rh, dp(3.5f), dp(3.5f), handleP);
        float gy0 = r.centerY() - Math.min(dp(5), r.height() * 0.25f);
        float gy1 = r.centerY() + Math.min(dp(5), r.height() * 0.25f);
        c.drawLine(lh.centerX(), gy0, lh.centerX(), gy1, gripP);
        c.drawLine(rh.centerX(), gy0, rh.centerX(), gy1, gripP);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        scaleDet.onTouchEvent(e);
        if (scaleDet.isInProgress()) {
            stopFling();
            dragMode = MODE_NONE;
            trimVisualOffsetPx = 0f;
            liveTrimBadge = null;
            activeSnapLineMs = -1L;
            return true;
        }
        int act = e.getActionMasked();
        float x = e.getX(), y = e.getY();

        if (act == MotionEvent.ACTION_DOWN) {
            stopFling();
            ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(true);
            downX = x; downY = y; lastTouchX = x; lastTouchY = y;
            movedSignificantly = false;
            trimVisualOffsetPx = 0f;
            liveTrimBadge = null;
            activeSnapLineMs = -1L;
            trimEditNotified = false;

            recycleVelocityTracker();
            velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(e);

            if (y > rulerH()) {
                RectF selRect = selectedRect();
                if (selRect != null && y >= selRect.top - dp(5) && y <= selRect.bottom + dp(5)) {
                    float hitW = dp(20);
                    boolean hitL = Math.abs(x - selRect.left) <= hitW;
                    boolean hitR = Math.abs(x - selRect.right) <= hitW;
                    if (hitL || hitR) {
                        if (hitL && hitR) {
                            dragMode = (Math.abs(x - selRect.left) <= Math.abs(x - selRect.right)) ? MODE_TRIM_L : MODE_TRIM_R;
                        } else {
                            dragMode = hitL ? MODE_TRIM_L : MODE_TRIM_R;
                        }
                        captureTrimStartState();
                        return true;
                    }
                    // Drag-to-Move body of selected non-video layer pill (FX, Text, Overlay/PIP or Audio!)
                    if (selType != SEL_SEG && x > selRect.left + hitW && x < selRect.right - hitW) {
                        dragMode = MODE_MOVE_ITEM;
                        captureTrimStartState();
                        return true;
                    }
                }
            }

            dragMode = (y <= rulerH()) ? MODE_PAN_SCRUB : MODE_PENDING;
            return true;
        }

        if (act == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1) {
            if (velocityTracker != null) velocityTracker.addMovement(e);
            float dx = x - lastTouchX;
            float dy = y - lastTouchY;
            lastTouchX = x;
            lastTouchY = y;
            float totDx = Math.abs(x - downX);
            float totDy = Math.abs(y - downY);

            if (dragMode == MODE_PENDING && (totDx > dp(5) || totDy > dp(5))) {
                movedSignificantly = true;
                if (totDy > totDx * 1.15f && maxTrackScrollY() > 2f) {
                    dragMode = MODE_SCROLL_Y;
                } else {
                    dragMode = MODE_PAN_SCRUB;
                }
            } else if (totDx > dp(5) || totDy > dp(6)) {
                movedSignificantly = true;
            }

            if (dragMode == MODE_SCROLL_Y) {
                trackScrollY -= dy;
                clampTrackScrollY();
                invalidate();
                return true;
            } else if (dragMode == MODE_PAN_SCRUB) {
                if (movedSignificantly) {
                    long total = Ds2VideoProject.totalTimelineMs(params);
                    long deltaMs = Math.round((-dx / pxPerSec) * 1000.0);
                    long nextPh = Math.max(0L, Math.min(total, playheadMs + deltaMs));
                    if (nextPh != playheadMs) {
                        playheadMs = nextPh;
                        if (listener != null) listener.onScrub(playheadMs);
                    }
                    invalidate();
                }
                return true;
            } else if (dragMode == MODE_TRIM_L || dragMode == MODE_TRIM_R) {
                if (!trimEditNotified) {
                    trimEditNotified = true;
                    if (listener != null) listener.onBeginEdit();
                }
                applyTrimFromDelta(dragMode == MODE_TRIM_L, x - downX);
                invalidate();
                return true;
            } else if (dragMode == MODE_MOVE_ITEM) {
                if (movedSignificantly) {
                    if (!trimEditNotified) {
                        trimEditNotified = true;
                        if (listener != null) listener.onBeginEdit();
                    }
                    applyMoveFromDelta(x - downX);
                    invalidate();
                }
                return true;
            }
        }

        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            ViewParent p = getParent();
            if (p != null) p.requestDisallowInterceptTouchEvent(false);

            if (dragMode == MODE_PENDING || dragMode == MODE_PAN_SCRUB) {
                if (!movedSignificantly && act == MotionEvent.ACTION_UP) {
                    handleTap(x, y);
                } else if (dragMode == MODE_PAN_SCRUB && act == MotionEvent.ACTION_UP && velocityTracker != null) {
                    velocityTracker.computeCurrentVelocity(1000, maxFlingVel);
                    float vxPxPerSec = velocityTracker.getXVelocity();
                    if (Math.abs(vxPxPerSec) >= minFlingVel) {
                        long total = Ds2VideoProject.totalTimelineMs(params);
                        int velMsPerSec = Math.round((-vxPxPerSec / pxPerSec) * 1000f);
                        scroller.fling((int) playheadMs, 0, velMsPerSec, 0, 0, (int) total, 0, 0);
                        flinging = true;
                        postInvalidateOnAnimation();
                    } else if (listener != null) {
                        listener.onScrubEnd();
                    }
                } else if (dragMode == MODE_PAN_SCRUB && listener != null) {
                    listener.onScrubEnd();
                }
            } else if (dragMode == MODE_TRIM_L || dragMode == MODE_TRIM_R) {
                finalizeTrim();
                if (listener != null) listener.onTimingEdited();
            } else if (dragMode == MODE_MOVE_ITEM) {
                if (!movedSignificantly && act == MotionEvent.ACTION_UP) {
                    handleTap(x, y);
                } else if (listener != null) {
                    listener.onTimingEdited();
                }
            }

            recycleVelocityTracker();
            dragMode = MODE_NONE;
            trimVisualOffsetPx = 0f;
            liveTrimBadge = null;
            activeSnapLineMs = -1L;
            invalidate();
            return true;
        }
        return true;
    }

    private void captureTrimStartState() {
        trimOrigPlayheadMs = playheadMs;
        long totalMs = Ds2VideoProject.totalTimelineMs(params);
        if (selType == SEL_SEG && selIndexOrId >= 0 && selIndexOrId < params.segments.size()) {
            Ds2VideoProject.Segment seg = params.segments.get(selIndexOrId);
            trimOrigStartMs = seg.startMs;
            trimOrigEndMs = seg.endMs;
            trimOrigSegDurTl = seg.timelineDurationMs();
        } else if (selType == SEL_FX) {
            for (Ds2VideoProject.EffectClip fx : params.fxClips) if (fx.id == selIndexOrId) {
                trimOrigStartMs = fx.startMs; trimOrigEndMs = fx.endMs; break;
            }
        } else if (selType == SEL_TEXT) {
            for (Ds2StudioLayers.TextLayer tl : params.textLayers) if (tl.id == selIndexOrId) {
                trimOrigStartMs = tl.startMs; trimOrigEndMs = Math.min(totalMs, tl.endMs); break;
            }
        } else if (selType == SEL_OVERLAY) {
            for (Ds2StudioLayers.OverlayLayer ov : params.overlayLayers) if (ov.id == selIndexOrId) {
                trimOrigStartMs = ov.startMs; trimOrigEndMs = Math.min(totalMs, ov.endMs); break;
            }
        } else if (selType == SEL_AUDIO) {
            for (Ds2VideoProject.AudioClip ac : params.audioClips) if (ac.id == selIndexOrId) {
                trimOrigAudioTlStart = ac.timelineStartMs;
                trimOrigAudioDur = ac.durationMs;
                trimOrigAudioTrimIn = ac.trimInMs;
                trimOrigStartMs = ac.timelineStartMs;
                trimOrigEndMs = ac.timelineEndMs();
                break;
            }
        }
    }

    private void applyMoveFromDelta(float totalDxPx) {
        long deltaMs = Math.round((totalDxPx / pxPerSec) * 1000.0);
        long totalMs = Ds2VideoProject.totalTimelineMs(params);
        long span = Math.max(150L, trimOrigEndMs - trimOrigStartMs);
        long maxStart = Math.max(0L, totalMs - span);
        long candStart = Math.max(0L, Math.min(maxStart, trimOrigStartMs + deltaMs));
        long snappedStart = snapTimeMs(candStart);
        if (snappedStart != candStart) {
            candStart = Math.max(0L, Math.min(maxStart, snappedStart));
        } else {
            long snappedEnd = snapTimeMs(candStart + span);
            if (snappedEnd != candStart + span) {
                candStart = Math.max(0L, Math.min(maxStart, snappedEnd - span));
            }
        }

        if (selType == SEL_FX) {
            for (Ds2VideoProject.EffectClip fx : params.fxClips) if (fx.id == selIndexOrId) {
                fx.startMs = candStart; fx.endMs = candStart + span;
                liveTrimBadge = Ds2VideoProject.fmtTimecode(fx.startMs) + " – " + Ds2VideoProject.fmtTimecode(fx.endMs);
                return;
            }
        } else if (selType == SEL_TEXT) {
            for (Ds2StudioLayers.TextLayer tl : params.textLayers) if (tl.id == selIndexOrId) {
                tl.startMs = candStart; tl.endMs = candStart + span;
                liveTrimBadge = Ds2VideoProject.fmtTimecode(tl.startMs) + " – " + Ds2VideoProject.fmtTimecode(tl.endMs);
                return;
            }
        } else if (selType == SEL_OVERLAY) {
            for (Ds2StudioLayers.OverlayLayer ov : params.overlayLayers) if (ov.id == selIndexOrId) {
                ov.startMs = candStart; ov.endMs = candStart + span;
                liveTrimBadge = Ds2VideoProject.fmtTimecode(ov.startMs) + " – " + Ds2VideoProject.fmtTimecode(ov.endMs);
                return;
            }
        } else if (selType == SEL_AUDIO) {
            for (Ds2VideoProject.AudioClip ac : params.audioClips) if (ac.id == selIndexOrId) {
                ac.timelineStartMs = candStart;
                liveTrimBadge = Ds2VideoProject.fmtTimecode(ac.timelineStartMs) + " – " + Ds2VideoProject.fmtTimecode(ac.timelineEndMs());
                return;
            }
        }
    }

    private void applyTrimFromDelta(boolean isLeft, float totalDxPx) {
        long deltaTlMs = Math.round((totalDxPx / pxPerSec) * 1000.0);
        long totalMs = Ds2VideoProject.totalTimelineMs(params);

        if (selType == SEL_SEG && selIndexOrId >= 0 && selIndexOrId < params.segments.size()) {
            Ds2VideoProject.Segment seg = params.segments.get(selIndexOrId);
            long maxSrc = seg.kind == Ds2VideoProject.SEG_VIDEO
                    ? (seg.mediaDurationMs > 0 ? seg.mediaDurationMs : sourceDurationMs) : 60_000L;
            double sp = seg.kind == Ds2VideoProject.SEG_VIDEO ? Math.max(0.25f, Math.min(4.0f, seg.speed)) : 1.0;
            long deltaSrc = Math.round(deltaTlMs * sp);

            if (isLeft) {
                long newStart = Math.max(0L, Math.min(trimOrigEndMs - 150L, trimOrigStartMs + deltaSrc));
                seg.startMs = newStart;
                long actualShrinkTl = trimOrigSegDurTl - seg.timelineDurationMs();
                trimVisualOffsetPx = (actualShrinkTl / 1000f) * pxPerSec;
            } else {
                long newEnd = Math.max(trimOrigStartMs + 150L, Math.min(maxSrc, trimOrigEndMs + deltaSrc));
                seg.endMs = newEnd;
                trimVisualOffsetPx = 0f;
            }
            liveTrimBadge = Ds2VideoProject.fmtTimecode(seg.timelineDurationMs());
            Ds2VideoProject.syncBoundsFromSegments(params);
            return;
        }

        if (selType == SEL_FX) {
            for (Ds2VideoProject.EffectClip fx : params.fxClips) if (fx.id == selIndexOrId) {
                if (isLeft) fx.startMs = Math.max(0L, Math.min(trimOrigEndMs - 150L, snapTimeMs(trimOrigStartMs + deltaTlMs)));
                else fx.endMs = Math.max(trimOrigStartMs + 150L, Math.min(totalMs, snapTimeMs(trimOrigEndMs + deltaTlMs)));
                liveTrimBadge = Ds2VideoProject.fmtTimecode(fx.endMs - fx.startMs);
                return;
            }
        }
        if (selType == SEL_TEXT) {
            for (Ds2StudioLayers.TextLayer tl : params.textLayers) if (tl.id == selIndexOrId) {
                if (isLeft) tl.startMs = Math.max(0L, Math.min(trimOrigEndMs - 150L, snapTimeMs(trimOrigStartMs + deltaTlMs)));
                else tl.endMs = Math.max(trimOrigStartMs + 150L, Math.min(totalMs, snapTimeMs(trimOrigEndMs + deltaTlMs)));
                liveTrimBadge = Ds2VideoProject.fmtTimecode(tl.endMs - tl.startMs);
                return;
            }
        }
        if (selType == SEL_OVERLAY) {
            for (Ds2StudioLayers.OverlayLayer ov : params.overlayLayers) if (ov.id == selIndexOrId) {
                if (isLeft) ov.startMs = Math.max(0L, Math.min(trimOrigEndMs - 150L, snapTimeMs(trimOrigStartMs + deltaTlMs)));
                else ov.endMs = Math.max(trimOrigStartMs + 150L, Math.min(totalMs, snapTimeMs(trimOrigEndMs + deltaTlMs)));
                liveTrimBadge = Ds2VideoProject.fmtTimecode(ov.endMs - ov.startMs);
                return;
            }
        }
        if (selType == SEL_AUDIO) {
            for (Ds2VideoProject.AudioClip ac : params.audioClips) if (ac.id == selIndexOrId) {
                if (isLeft) {
                    long minStart = Math.max(0L, trimOrigAudioTlStart - trimOrigAudioTrimIn);
                    long newStart = Math.max(minStart, Math.min(trimOrigEndMs - 200L, snapTimeMs(trimOrigAudioTlStart + deltaTlMs)));
                    long shift = newStart - trimOrigAudioTlStart;
                    ac.timelineStartMs = newStart;
                    ac.trimInMs = Math.max(0L, trimOrigAudioTrimIn + shift);
                    ac.durationMs = Math.max(200L, trimOrigAudioDur - shift);
                } else {
                    long maxDur = ac.loop ? Math.max(200L, totalMs - ac.timelineStartMs)
                            : Math.max(200L, Math.min(totalMs - ac.timelineStartMs, ac.sourceDurationMs - ac.trimInMs));
                    long candEnd = snapTimeMs(trimOrigAudioTlStart + trimOrigAudioDur + deltaTlMs);
                    ac.durationMs = Math.max(200L, Math.min(maxDur, candEnd - trimOrigAudioTlStart));
                }
                liveTrimBadge = Ds2VideoProject.fmtTimecode(ac.durationMs);
                return;
            }
        }
    }

    private void finalizeTrim() {
        long newTotal = Ds2VideoProject.totalTimelineMs(params);
        if (selType == SEL_SEG && dragMode == MODE_TRIM_L
                && selIndexOrId >= 0 && selIndexOrId < params.segments.size()) {
            long actualShrinkTl = trimOrigSegDurTl - params.segments.get(selIndexOrId).timelineDurationMs();
            playheadMs = Math.max(0L, Math.min(newTotal, trimOrigPlayheadMs - actualShrinkTl));
        } else {
            playheadMs = Math.max(0L, Math.min(newTotal, playheadMs));
        }
        trimVisualOffsetPx = 0f;
        liveTrimBadge = null;
        activeSnapLineMs = -1L;
        if (listener != null) {
            listener.onScrub(playheadMs);
            listener.onScrubEnd();
        }
    }

    private RectF selectedRect() {
        long totalMs = Ds2VideoProject.totalTimelineMs(params);
        if (selType == SEL_SEG && selIndexOrId >= 0 && selIndexOrId < params.segments.size()) {
            long s = Ds2VideoProject.segmentStartOnTimeline(params, selIndexOrId);
            long e = s + params.segments.get(selIndexOrId).timelineDurationMs();
            return new RectF(msToX(s), vidTop(), msToX(e), vidTop() + vidH());
        }
        if (selType == SEL_FX) {
            for (Ds2VideoProject.EffectClip fx : params.fxClips) if (fx.id == selIndexOrId)
                return new RectF(msToX(fx.startMs), fxTop(), msToX(fx.endMs), fxTop() + subH());
        }
        if (selType == SEL_TEXT) {
            for (Ds2StudioLayers.TextLayer tl : params.textLayers) if (tl.id == selIndexOrId)
                return new RectF(msToX(tl.startMs), txtTop(), msToX(Math.min(totalMs, tl.endMs)), txtTop() + subH());
        }
        if (selType == SEL_OVERLAY) {
            for (Ds2StudioLayers.OverlayLayer ov : params.overlayLayers) if (ov.id == selIndexOrId)
                return new RectF(msToX(ov.startMs), ovTop(), msToX(Math.min(totalMs, ov.endMs)), ovTop() + subH());
        }
        if (selType == SEL_AUDIO) {
            for (Ds2VideoProject.AudioClip ac : params.audioClips) if (ac.id == selIndexOrId)
                return new RectF(msToX(ac.timelineStartMs), audTop(), msToX(ac.timelineEndMs()), audTop() + subH());
        }
        return null;
    }

    private void handleTap(float x, float y) {
        long ms = xToMsUnclamped(x);
        long totalMs = Ds2VideoProject.totalTimelineMs(params);

        if (y <= rulerH() + dp(2)) {
            playheadMs = Math.max(0L, Math.min(totalMs, ms));
            if (listener != null) {
                listener.onScrub(playheadMs);
                listener.onScrubEnd();
            }
            invalidate();
            return;
        }

        float pad = dp(8);
        if (x >= addBtnRect.left - pad && x <= addBtnRect.right + pad
                && y >= addBtnRect.top - pad && y <= addBtnRect.bottom + pad) {
            if (listener != null) listener.onAddClipClicked();
            return;
        }

        if (y >= vidTop() - dp(2) && y <= vidTop() + vidH() + dp(2)) {
            long acc = 0L;
            for (int i = 0; i < params.segments.size(); i++) {
                long d = params.segments.get(i).timelineDurationMs();
                if (ms >= acc && ms <= acc + d) {
                    selType = SEL_SEG; selIndexOrId = i;
                    if (listener != null) listener.onSelectTrackItem(selType, selIndexOrId);
                    invalidate();
                    return;
                }
                acc += d;
            }
        }
        if (y >= fxTop() && y <= fxTop() + subH()) {
            for (int i = params.fxClips.size() - 1; i >= 0; i--) {
                Ds2VideoProject.EffectClip fx = params.fxClips.get(i);
                if (ms >= fx.startMs && ms <= fx.endMs) {
                    selType = SEL_FX; selIndexOrId = fx.id;
                    if (listener != null) listener.onSelectTrackItem(selType, selIndexOrId);
                    invalidate();
                    return;
                }
            }
        }
        if (y >= txtTop() && y <= txtTop() + subH()) {
            for (int i = params.textLayers.size() - 1; i >= 0; i--) {
                Ds2StudioLayers.TextLayer tl = params.textLayers.get(i);
                if (ms >= tl.startMs && ms <= Math.min(totalMs, tl.endMs)) {
                    selType = SEL_TEXT; selIndexOrId = tl.id;
                    if (listener != null) listener.onSelectTrackItem(selType, selIndexOrId);
                    invalidate();
                    return;
                }
            }
        }
        if (y >= ovTop() && y <= ovTop() + subH()) {
            for (int i = params.overlayLayers.size() - 1; i >= 0; i--) {
                Ds2StudioLayers.OverlayLayer ov = params.overlayLayers.get(i);
                if (ms >= ov.startMs && ms <= Math.min(totalMs, ov.endMs)) {
                    selType = SEL_OVERLAY; selIndexOrId = ov.id;
                    if (listener != null) listener.onSelectTrackItem(selType, selIndexOrId);
                    invalidate();
                    return;
                }
            }
        }
        if (y >= audTop() && y <= audTop() + subH() + dp(6)) {
            for (int i = params.audioClips.size() - 1; i >= 0; i--) {
                Ds2VideoProject.AudioClip ac = params.audioClips.get(i);
                if (ms >= ac.timelineStartMs && ms <= ac.timelineEndMs()) {
                    selType = SEL_AUDIO; selIndexOrId = ac.id;
                    if (listener != null) listener.onSelectTrackItem(selType, selIndexOrId);
                    invalidate();
                    return;
                }
            }
        }
    }

    private float dp(float v) { return v * density; }
}
