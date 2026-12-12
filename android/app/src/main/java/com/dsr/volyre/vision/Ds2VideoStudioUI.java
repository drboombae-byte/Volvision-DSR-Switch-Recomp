package com.dsr.volyre.vision;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.SystemClock;
import android.text.TextUtils;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Volvision Video Studio v3 (CapCut-Style Compact Drill-Down UI):
 *  - Zero stacked pill bars! Right workspace uses Ds2StudioNav compact 2x Tool Maps + clickable Breadcrumbs
 *    ([ ‹ ] Tools › Cut › Insert Between [ ⤢ ]).
 *  - Left column: Live 1x–8x Zoomable TextureView OpenGL Preview (with long-press Original + live Text/Overlay
 *    Canvas) + CapCut Transport Bar (Play, ◀1f, 1f▶, ✂ Split, [In, Out], Zoom −/+) + Contextual Area Action Bar
 *    (Ripple Cut, Keep Only, + FX Here) + 5-Track Sub-Second Timeline (Video, FX, Text, Overlays, Music/SFX).
 *  - Clean separation from standalone Audio Studio (Video Studio handles Video Audio Mix & Multi-Clip Music/SFX
 *    placement; dedicated Audio mastering lives in Audio Studio in Part 6).
 */
final class Ds2VideoStudioUI {
    private Ds2VideoStudioUI() { }

    static void open(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                     final Ds2MediaStore.Item item, final Runnable onSaved) {
        openDraft(a, k, overlayHost, item, null, null, 0L, onSaved);
    }

    static void openDraft(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                          final Ds2MediaStore.Item item, final String existingDraftId,
                          final Ds2MediaProcessor.VideoParams initialParams, final long initialPlayheadMs,
                          final Runnable onSaved) {
        final String[] activeDraftId = {existingDraftId};
        final Ds2MediaStore.VideoMeta meta = Ds2MediaStore.videoMeta(item.file);
        final long[] srcDurMs = {Math.max(1000L, meta.durationMs)};
        final Ds2MediaProcessor.VideoParams p = initialParams != null ? initialParams.copy() : new Ds2MediaProcessor.VideoParams();
        if (initialParams == null) {
            p.startMs = 0L;
            p.endMs = srcDurMs[0];
        }
        Ds2VideoProject.ensureDefaultSegment(p, srcDurMs[0]);

        final int[] paletteIdx = {0};
        final int[] brushMode = {0};
        final float[] brushRad = {0.06f};
        final int[] selSegIdx = {0};
        final int[] selFxId = {-1};
        final int[] selAudioId = {-1};
        final long[] rangeInMs = {-1L};
        final long[] rangeOutMs = {-1L};
        final ArrayDeque<Ds2MediaProcessor.VideoParams> undoStack = new ArrayDeque<>();
        final ArrayDeque<Ds2MediaProcessor.VideoParams> redoStack = new ArrayDeque<>();

        LauncherMusic.pushDuck();
        final boolean[] unducked = {false};

        final FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0xFF06070B);
        root.setClickable(true);

        final Ds2StudioNav[] navRef = new Ds2StudioNav[1];

        LinearLayout shell = k.column();
        shell.setPadding(k.dp(10), k.dp(7), k.dp(10), k.dp(7));

        // Minimal, Clutter-Free Top Bar
        LinearLayout top = k.rowLayout();
        top.addView(k.title("Volvision Studio · Video", 15.5f), k.weight(1));
        final TextView layersBtn = smallBtn(k, "Layers (1)", false);
        Ds2StudioIcons.setLeftIcon(k, layersBtn, "layers", DsGlassKit.GOLD_BRIGHT, 13);
        Ds2StudioIcons.setRightIcon(k, layersBtn, "chevron_down", DsGlassKit.DIM, 11);
        final TextView undoBtn = smallBtn(k, "", false);
        Ds2StudioIcons.setLeftIcon(k, undoBtn, "undo", DsGlassKit.BONE, 14);
        undoBtn.setCompoundDrawablePadding(0);
        undoBtn.setAlpha(0.42f);
        final TextView redoBtn = smallBtn(k, "", false);
        Ds2StudioIcons.setLeftIcon(k, redoBtn, "redo", DsGlassKit.BONE, 14);
        redoBtn.setCompoundDrawablePadding(0);
        redoBtn.setAlpha(0.42f);
        TextView expBtn = smallBtn(k, "Export", true);
        TextView closeBtn = smallBtn(k, "", false);
        Ds2StudioIcons.setLeftIcon(k, closeBtn, "close", DsGlassKit.BONE, 13);
        closeBtn.setCompoundDrawablePadding(0);
        top.addView(layersBtn, k.wrap());
        addGap(top, k, undoBtn, 5);
        addGap(top, k, redoBtn, 4);
        addGap(top, k, expBtn, 6);
        addGap(top, k, closeBtn, 4);
        shell.addView(top, k.match());

        LinearLayout split = k.rowLayout();

        // LEFT COLUMN: Zoomable Live OpenGL Preview + Transport + Contextual Range Bar + 5-Track Timeline
        LinearLayout left = k.column();

        final Ds2ZoomPreviewLayout viewport = new Ds2ZoomPreviewLayout(a, k);

        final Ds2VideoPreviewView glPreview = new Ds2VideoPreviewView(a, item.file, p);
        viewport.addContentView(glPreview, new FrameLayout.LayoutParams(-1, -1));

        final Ds2StudioCanvasView layerCanvas = new Ds2StudioCanvasView(a);
        layerCanvas.setLayers(p.textLayers, p.overlayLayers);
        layerCanvas.setTimelineClock(0L, true);
        viewport.addContentView(layerCanvas, new FrameLayout.LayoutParams(-1, -1));

        final Ds2CropOverlayView vCrop = new Ds2CropOverlayView(a);
        vCrop.setVisibility(View.GONE);
        viewport.setMediaAspect(Math.max(16, meta.width), Math.max(16, meta.height));
        vCrop.setMediaSize(Math.max(16, meta.width), Math.max(16, meta.height));
        vCrop.setListener((l, t, r, b) -> { p.cropL = l; p.cropT = t; p.cropR = r; p.cropB = b; glPreview.notifyParamsChanged(); });
        viewport.addContentView(vCrop, new FrameLayout.LayoutParams(-1, -1));

        // HUGE clean unobstructed video viewport (bottom bar moved to Left & Right scrollable rails!)
        left.addView(viewport, new LinearLayout.LayoutParams(-1, 0, 1.85f));

        // Clean CapCut Transport Bar: Play | <1f | 1f> | Live Timecode | [In | Out] ... Zoom -/+ | Fullscreen
        LinearLayout transport = k.rowLayout();
        transport.setPadding(k.dp(2), k.dp(4), k.dp(2), k.dp(2));
        final TextView playBtn = tinyBtn(k, "Play", true, null);
        Ds2StudioIcons.setLeftIcon(k, playBtn, "play", DsGlassKit.INK, 12);
        TextView back1f = tinyBtn(k, "1f", false, null);
        Ds2StudioIcons.setLeftIcon(k, back1f, "prev_frame", DsGlassKit.BONE, 11);
        TextView fwd1f = tinyBtn(k, "1f", false, null);
        Ds2StudioIcons.setRightIcon(k, fwd1f, "next_frame", DsGlassKit.BONE, 11);
        final TextView hudChip = k.text("00:00.00 / " + Ds2VideoProject.fmtTimecode(srcDurMs[0]), 10.5f, 2, DsGlassKit.GOLD_BRIGHT);
        hudChip.setSingleLine(true);
        hudChip.setPadding(k.dp(6), 0, k.dp(4), 0);
        TextView splitBtn = tinyBtn(k, "", false, null);
        Ds2StudioIcons.setLeftIcon(k, splitBtn, "scissors", DsGlassKit.BONE, 12);
        splitBtn.setCompoundDrawablePadding(0);
        final TextView delBtn = tinyBtn(k, "", false, null);
        Ds2StudioIcons.setLeftIcon(k, delBtn, "trash", DsGlassKit.EMBER, 12);
        delBtn.setCompoundDrawablePadding(0);
        TextView addClipBtn = tinyBtn(k, "", false, null);
        Ds2StudioIcons.setLeftIcon(k, addClipBtn, "plus", DsGlassKit.GOLD_BRIGHT, 12);
        addClipBtn.setCompoundDrawablePadding(0);
        final TextView markInBtn = tinyBtn(k, "[In", false, null);
        final TextView markOutBtn = tinyBtn(k, "Out]", false, null);
        TextView zoomOutBtn = tinyBtn(k, "−", false, null);
        final TextView zoomLbl = k.text("0.5s", 10f, 1, DsGlassKit.DIM);
        zoomLbl.setPadding(k.dp(3), 0, k.dp(3), 0);
        TextView zoomInBtn = tinyBtn(k, "+", false, null);
        final TextView tlTallBtn = tinyBtn(k, "", false, null);
        Ds2StudioIcons.setLeftIcon(k, tlTallBtn, "chevron_up", DsGlassKit.BONE, 12);
        tlTallBtn.setCompoundDrawablePadding(0);
        final TextView fsPreviewBtn = tinyBtn(k, "", false, null);
        Ds2StudioIcons.setLeftIcon(k, fsPreviewBtn, "expand", DsGlassKit.GOLD_BRIGHT, 12);
        fsPreviewBtn.setCompoundDrawablePadding(0);

        transport.addView(playBtn, k.wrap());
        addGap(transport, k, back1f, 3);
        addGap(transport, k, fwd1f, 3);
        transport.addView(hudChip, k.wrap());
        transport.addView(new View(a), new LinearLayout.LayoutParams(0, k.dp(1), 1f));
        transport.addView(markInBtn, k.wrap());
        addGap(transport, k, markOutBtn, 3);
        addGap(transport, k, zoomOutBtn, 4);
        transport.addView(zoomLbl, k.wrap());
        transport.addView(zoomInBtn, k.wrap());
        addGap(transport, k, tlTallBtn, 4);
        addGap(transport, k, fsPreviewBtn, 3);
        left.addView(transport, k.match());

        // Contextual CapCut Range Action Bar (visible whenever [In .. Out] area is selected!)
        final LinearLayout rangeBar = k.rowLayout();
        rangeBar.setBackground(k.fill(0x28DFC07A, 8));
        rangeBar.setPadding(k.dp(7), k.dp(3), k.dp(7), k.dp(3));
        rangeBar.setVisibility(View.GONE);
        final TextView rangeLbl = k.text("Area", 10.5f, 2, DsGlassKit.GOLD_BRIGHT);
        rangeBar.addView(rangeLbl, k.weight(1));
        TextView rCutBtn = tinyBtn(k, "Cut Area", true, null);
        Ds2StudioIcons.setLeftIcon(k, rCutBtn, "scissors", DsGlassKit.INK, 12);
        TextView rKeepBtn = tinyBtn(k, "Keep Area", false, null);
        TextView rFxBtn = tinyBtn(k, "+ FX", false, null);
        TextView rClrBtn = tinyBtn(k, "", false, null);
        Ds2StudioIcons.setLeftIcon(k, rClrBtn, "close", DsGlassKit.BONE, 12);
        rClrBtn.setCompoundDrawablePadding(0);
        addGap(rangeBar, k, rCutBtn, 4);
        addGap(rangeBar, k, rKeepBtn, 4);
        addGap(rangeBar, k, rFxBtn, 4);
        addGap(rangeBar, k, rClrBtn, 4);
        left.addView(rangeBar, k.gap(k.match(), 2));

        // Vertically-Scrollable 5-Track CapCut Timeline (compact 104dp default for BIG preview, 1-tap expand to 168dp!)
        final Ds2TimelineView timeline = new Ds2TimelineView(a, item.file, p, srcDurMs[0]);
        final boolean[] tlExpanded = {false};
        final LinearLayout.LayoutParams tlLp = k.gap(new LinearLayout.LayoutParams(-1, k.dp(104)), 2);
        left.addView(timeline, tlLp);
        k.clickable(tlTallBtn, () -> {
            tlExpanded[0] = !tlExpanded[0];
            tlLp.height = k.dp(tlExpanded[0] ? 168 : 104);
            timeline.setLayoutParams(tlLp);
            Ds2StudioIcons.setLeftIcon(k, tlTallBtn, tlExpanded[0] ? "chevron_down" : "chevron_up", DsGlassKit.GOLD_BRIGHT, 12);
        });

        // LEFT Vertical Scrollable Action Rail (54dp wide -> zero vertical height stolen from video preview!)
        final LinearLayout leftRailCol = k.column();
        leftRailCol.setGravity(Gravity.CENTER_HORIZONTAL);
        leftRailCol.setPadding(k.dp(2), k.dp(3), k.dp(2), k.dp(6));
        final ScrollView leftRailScroll = k.wrapScrollWithShadows(leftRailCol);
        leftRailScroll.setBackground(k.fill(DsGlassKit.PANEL, 12));
        LinearLayout.LayoutParams lrlp = new LinearLayout.LayoutParams(k.dp(54), -1);
        lrlp.rightMargin = k.dp(5);
        split.addView(leftRailScroll, lrlp);

        // CENTER Column: Huge Video Preview + Transport + Vertically-Scrollable Timeline
        split.addView(left, new LinearLayout.LayoutParams(0, -1, 1.72f));

        final Runnable refreshLayersCount = () ->
                layersBtn.setText("Layers (" + (1 + p.textLayers.size() + p.overlayLayers.size()
                        + p.fxClips.size() + p.audioClips.size()) + ")");

        final Runnable updateUndoButtons = () -> {
            undoBtn.setAlpha(undoStack.isEmpty() ? 0.42f : 1.0f);
            redoBtn.setAlpha(redoStack.isEmpty() ? 0.42f : 1.0f);
        };
        final Runnable snapUndo = () -> {
            if (undoStack.size() >= 35) undoStack.removeFirst();
            undoStack.addLast(p.copy());
            redoStack.clear();
            updateUndoButtons.run();
        };
        final Runnable[] extractAudioFromSelectedSegRef = new Runnable[1];
        final Runnable[] addVideoPipOverlayRef = new Runnable[1];
        final java.util.function.IntConsumer[] editAudioClipInStudioRef = new java.util.function.IntConsumer[1];
        final Runnable[] openCustomLibraryRef = new Runnable[1];
        final Runnable[] refreshBottomBarRef = new Runnable[1];

        final Runnable updateRangeBar = () -> {
            timeline.setSelectionRange(rangeInMs[0], rangeOutMs[0]);
            if (rangeInMs[0] >= 0L && rangeOutMs[0] >= 0L) {
                long aMs = Math.min(rangeInMs[0], rangeOutMs[0]), bMs = Math.max(rangeInMs[0], rangeOutMs[0]);
                rangeLbl.setText("Area: " + Ds2VideoProject.fmtTimecode(aMs) + " – " + Ds2VideoProject.fmtTimecode(bMs));
                rangeBar.setVisibility(View.VISIBLE);
            } else if (rangeInMs[0] >= 0L) {
                rangeLbl.setText("In: " + Ds2VideoProject.fmtTimecode(rangeInMs[0]) + " · Tap Out]");
                rangeBar.setVisibility(View.VISIBLE);
            } else if (rangeOutMs[0] >= 0L) {
                rangeLbl.setText("Out: " + Ds2VideoProject.fmtTimecode(rangeOutMs[0]) + " · Tap [In");
                rangeBar.setVisibility(View.VISIBLE);
            } else {
                rangeBar.setVisibility(View.GONE);
            }
        };

        final Runnable[] fsHudSyncRef = new Runnable[1];
        final Runnable updateHud = () -> {
            long curMs = glPreview.getPlayheadMs();
            long totMs = Ds2VideoProject.totalTimelineMs(p);
            hudChip.setText(Ds2VideoProject.fmtTimecode(curMs) + " / " + Ds2VideoProject.fmtTimecode(totMs));
            if (fsHudSyncRef[0] != null) fsHudSyncRef[0].run();
            layerCanvas.setTimelineClock(curMs, true);
            String curNode = navRef[0] != null ? navRef[0].currentId() : "root";
            boolean inCrop = "crop_aspect".equals(curNode);
            glPreview.setShowFullCropFrame(inCrop);
            vCrop.setVisibility(inCrop ? View.VISIBLE : View.GONE);
            layerCanvas.setVisibility(inCrop ? View.GONE : View.VISIBLE);
            boolean inLayerNode = navRef[0] != null && (navRef[0].isIn("text") || navRef[0].isIn("ov"));
            layerCanvas.setInteractive(!inCrop, inLayerNode || layerCanvas.getSelectedKind() != 0);
        };

        final Ds2StudioLayerPanels.Callbacks layerCb = new Ds2StudioLayerPanels.Callbacks() {
            @Override public void snapUndo() { snapUndo.run(); }
            @Override public void onCanvasDirty() {
                long tot = Ds2VideoProject.totalTimelineMs(p);
                for (Ds2StudioLayers.TextLayer tl : p.textLayers) {
                    if (tl.endMs == Long.MAX_VALUE) {
                        tl.startMs = glPreview.getPlayheadMs();
                        tl.endMs = Math.min(tot, tl.startMs + Math.max(1500L, Math.min(4000L, tot)));
                        if (tl.endMs <= tl.startMs + 200L) { tl.startMs = 0L; tl.endMs = tot; }
                    }
                }
                for (Ds2StudioLayers.OverlayLayer ov : p.overlayLayers) {
                    if (ov.endMs == Long.MAX_VALUE) {
                        ov.startMs = glPreview.getPlayheadMs();
                        ov.endMs = Math.min(tot, ov.startMs + Math.max(1500L, Math.min(4000L, tot)));
                        if (ov.endMs <= ov.startMs + 200L) { ov.startMs = 0L; ov.endMs = tot; }
                    }
                }
                layerCanvas.setLayers(p.textLayers, p.overlayLayers);
                layerCanvas.setTimelineClock(glPreview.getPlayheadMs(), true);
                timeline.invalidate();
                refreshLayersCount.run();
            }
            @Override public void onRebuildPanel() { if (navRef[0] != null) navRef[0].refreshCurrent(); }
            @Override public void selectLayer(int kind, int id) {
                layerCanvas.setSelected(kind, id);
                if (kind == Ds2StudioLayers.LAYER_TEXT) timeline.setSelected(Ds2TimelineView.SEL_TEXT, id);
                else if (kind == Ds2StudioLayers.LAYER_OVERLAY) timeline.setSelected(Ds2TimelineView.SEL_OVERLAY, id);
            }
            @Override public int selectedKind() { return layerCanvas.getSelectedKind(); }
            @Override public int selectedId() { return layerCanvas.getSelectedId(); }
            @Override public void setBrush(int mode, float r) {
                brushMode[0] = mode; brushRad[0] = r;
                layerCanvas.setBrushMode(mode, r);
            }
            @Override public int brushMode() { return brushMode[0]; }
            @Override public float brushRadiusNorm() { return brushRad[0]; }
        };

        layerCanvas.setHost(new Ds2StudioCanvasView.Host() {
            @Override public void onSelectionChanged(int kind, int layerId) {
                if (kind == Ds2StudioLayers.LAYER_TEXT) timeline.setSelected(Ds2TimelineView.SEL_TEXT, layerId);
                else if (kind == Ds2StudioLayers.LAYER_OVERLAY) timeline.setSelected(Ds2TimelineView.SEL_OVERLAY, layerId);
                if (navRef[0] != null && (navRef[0].isIn("text") || navRef[0].isIn("ov"))) navRef[0].refreshCurrent();
            }
            @Override public void onLayerChanged() {
                if (navRef[0] != null && (navRef[0].isIn("text") || navRef[0].isIn("ov"))) navRef[0].refreshCurrent();
            }
            @Override public void onDoubleTapText(Ds2StudioLayers.TextLayer tl) {
                Ds2StudioLayerPanels.promptEditText(a, tl, layerCb);
            }
            @Override public void onDeleteSelected(int kind, int layerId) {
                snapUndo.run();
                if (kind == Ds2StudioLayers.LAYER_TEXT) {
                    for (int i = 0; i < p.textLayers.size(); i++) if (p.textLayers.get(i).id == layerId) { p.textLayers.remove(i); break; }
                } else if (kind == Ds2StudioLayers.LAYER_OVERLAY) {
                    for (int i = 0; i < p.overlayLayers.size(); i++) if (p.overlayLayers.get(i).id == layerId) { p.overlayLayers.remove(i); break; }
                }
                layerCanvas.setSelected(0, -1);
                layerCb.onCanvasDirty();
                if (navRef[0] != null) navRef[0].refreshCurrent();
            }
            @Override public void onDuplicateSelected(int kind, int layerId) {
                snapUndo.run();
                if (kind == Ds2StudioLayers.LAYER_TEXT) {
                    for (Ds2StudioLayers.TextLayer t : p.textLayers) if (t.id == layerId) {
                        Ds2StudioLayers.TextLayer d = t.copy();
                        d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                        d.x = Math.min(0.92f, t.x + 0.05f); d.y = Math.min(0.92f, t.y + 0.05f);
                        p.textLayers.add(d); layerCb.selectLayer(Ds2StudioLayers.LAYER_TEXT, d.id); break;
                    }
                } else if (kind == Ds2StudioLayers.LAYER_OVERLAY) {
                    for (Ds2StudioLayers.OverlayLayer o : p.overlayLayers) if (o.id == layerId) {
                        Ds2StudioLayers.OverlayLayer d = o.copy();
                        d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                        d.x = Math.min(0.92f, o.x + 0.05f); d.y = Math.min(0.92f, o.y + 0.05f);
                        p.overlayLayers.add(d); layerCb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, d.id); break;
                    }
                }
                layerCb.onCanvasDirty();
                if (navRef[0] != null) navRef[0].refreshCurrent();
            }
            @Override public void onBrushFinished() { if (navRef[0] != null) navRef[0].refreshCurrent(); }
        });

        // RIGHT COLUMN: Compact Drill-Down Tool Map + Clickable Breadcrumb Navigator (ZERO Stacked Pills!)
        final Ds2StudioNav nav = new Ds2StudioNav(a, k, overlayHost, "Tools", (node, l) -> {
            final Runnable refresh = () -> navRef[0].refreshCurrent();
            String id = node.id;

            if ("root".equals(id)) {
                buildRootMap(a, k, l, item, p, navRef[0], glPreview);
            } else if ("cut".equals(id)) {
                buildCutMap(k, l, p, navRef[0], rangeInMs, rangeOutMs);
            } else if ("cut_segs".equals(id)) {
                buildCutSegments(a, k, l, p, selSegIdx, srcDurMs[0], glPreview, timeline, updateHud, refresh);
            } else if ("cut_range".equals(id)) {
                buildCutRangePanel(a, k, l, p, rangeInMs, rangeOutMs, selSegIdx, glPreview, timeline, updateRangeBar, updateHud, refresh);
            } else if ("cut_insert".equals(id)) {
                buildInsertBetweenPanel(a, k, overlayHost, l, item, p, selSegIdx, glPreview, timeline, updateHud, refresh);
            } else if ("cut_trans".equals(id)) {
                buildTransitionsPanel(k, l, p, selSegIdx, glPreview, timeline, refresh);
            } else if ("grade".equals(id)) {
                buildGradeMap(k, l, p, navRef[0]);
            } else if ("grade_looks".equals(id)) {
                buildGradeLooks(a, k, overlayHost, l, p, glPreview, snapUndo, refresh,
                        () -> { if (openCustomLibraryRef[0] != null) openCustomLibraryRef[0].run(); });
            } else if ("grade_tone".equals(id)) {
                buildGradeTone(k, l, p, glPreview);
            } else if ("grade_fx".equals(id)) {
                buildGradeFx(k, l, p, glPreview);
            } else if ("fx".equals(id)) {
                buildFxMap(k, l, p, selFxId, rangeInMs, rangeOutMs, glPreview, timeline, navRef[0], refreshLayersCount);
            } else if ("fx_list".equals(id)) {
                buildFxListPanel(a, k, l, p, selFxId, glPreview, timeline, refreshLayersCount, refresh);
            } else if ("fx_tone".equals(id)) {
                buildFxTonePanel(k, l, p, selFxId, glPreview, timeline, refresh);
            } else if ("fx_style".equals(id)) {
                buildFxStylePanel(k, l, p, selFxId, glPreview);
            } else if ("text".equals(id)) {
                buildTextMap(a, k, l, p, navRef[0], layerCb);
            } else if ("text_layers".equals(id)) {
                buildTimedTextSection(a, k, l, p, 0, paletteIdx, glPreview, layerCb);
            } else if ("text_font".equals(id)) {
                Ds2StudioLayerPanels.buildTextSubTabList(a, k, l, p.textLayers, 1, paletteIdx, layerCb);
            } else if ("text_color".equals(id)) {
                Ds2StudioLayerPanels.buildTextSubTabList(a, k, l, p.textLayers, 2, paletteIdx, layerCb);
            } else if ("text_style".equals(id)) {
                Ds2StudioLayerPanels.buildTextSubTabList(a, k, l, p.textLayers, 3, paletteIdx, layerCb);
            } else if ("ov".equals(id)) {
                buildOverlayMap(a, k, overlayHost, l, p, navRef[0], layerCb, () -> { if (addVideoPipOverlayRef[0] != null) addVideoPipOverlayRef[0].run(); });
            } else if ("ov_layers".equals(id)) {
                buildTimedOverlaySection(a, k, overlayHost, l, p, 0, paletteIdx, glPreview, timeline, layerCb);
            } else if ("ov_bg".equals(id)) {
                Ds2StudioLayerPanels.buildOverlaySubTabList(a, k, overlayHost, l, p.overlayLayers, 1, paletteIdx, layerCb);
            } else if ("ov_blend".equals(id)) {
                Ds2StudioLayerPanels.buildOverlaySubTabList(a, k, overlayHost, l, p.overlayLayers, 2, paletteIdx, layerCb);
            } else if ("ov_stickers".equals(id)) {
                Ds2StudioLayerPanels.buildOverlaySubTabList(a, k, overlayHost, l, p.overlayLayers, 3, paletteIdx, layerCb);
            } else if ("music".equals(id)) {
                buildMusicMap(a, k, overlayHost, l, p, selAudioId, glPreview, timeline, navRef[0], refreshLayersCount,
                        () -> { if (extractAudioFromSelectedSegRef[0] != null) extractAudioFromSelectedSegRef[0].run(); });
            } else if ("music_tracks".equals(id)) {
                buildMusicTracksPanel(a, k, overlayHost, l, p, selAudioId, glPreview, timeline, refreshLayersCount, refresh,
                        snapUndo, () -> { if (extractAudioFromSelectedSegRef[0] != null) extractAudioFromSelectedSegRef[0].run(); },
                        cid -> { if (editAudioClipInStudioRef[0] != null) editAudioClipInStudioRef[0].accept(cid); });
            } else if ("music_video_aud".equals(id)) {
                buildVideoAudioPanel(k, l, p, glPreview, refresh);
            } else if ("crop".equals(id)) {
                buildCropMap(k, l, p, navRef[0]);
            } else if ("crop_canvas".equals(id)) {
                buildCanvasBlurFitPanel(k, l, p, glPreview, snapUndo, refresh);
            } else if ("crop_aspect".equals(id)) {
                buildCropAspect(k, l, p, vCrop, glPreview, refresh);
            } else if ("crop_rotate".equals(id)) {
                buildCropRotate(k, l, p, glPreview, refresh);
            }
        });
        navRef[0] = nav;
        nav.setSubTabsProvider(nodeId -> {
            List<Ds2StudioNav.SubTab> tabs = new ArrayList<>();
            if (nodeId.startsWith("cut")) {
                tabs.add(new Ds2StudioNav.SubTab("cut_segs", "Segments", "film", true, () -> nav.replacePath(new Ds2StudioNav.Node("cut", "Cut", "scissors", false), new Ds2StudioNav.Node("cut_segs", "Segments & Speed", "film", true))));
                tabs.add(new Ds2StudioNav.SubTab("cut_range", "Range", "range", false, () -> nav.replacePath(new Ds2StudioNav.Node("cut", "Cut", "scissors", false), new Ds2StudioNav.Node("cut_range", "Select Area", "range", false))));
                tabs.add(new Ds2StudioNav.SubTab("cut_insert", "Insert", "insert", false, () -> nav.replacePath(new Ds2StudioNav.Node("cut", "Cut", "scissors", false), new Ds2StudioNav.Node("cut_insert", "Insert Between", "insert", false))));
                tabs.add(new Ds2StudioNav.SubTab("cut_trans", "Trans", "sparkles", false, () -> nav.replacePath(new Ds2StudioNav.Node("cut", "Cut", "scissors", false), new Ds2StudioNav.Node("cut_trans", "Transitions", "sparkles", false))));
            } else if (nodeId.startsWith("grade")) {
                tabs.add(new Ds2StudioNav.SubTab("grade_looks", "Looks & LUT", "palette", true, () -> nav.replacePath(new Ds2StudioNav.Node("grade", "Grade", "palette", false), new Ds2StudioNav.Node("grade_looks", "Looks & 3D LUTs", "sparkles", true))));
                tabs.add(new Ds2StudioNav.SubTab("grade_tone", "Light & Color", "sun", true, () -> nav.replacePath(new Ds2StudioNav.Node("grade", "Grade", "palette", false), new Ds2StudioNav.Node("grade_tone", "Light & Color", "sun", true))));
                tabs.add(new Ds2StudioNav.SubTab("grade_fx", "Pro FX", "bolt", true, () -> nav.replacePath(new Ds2StudioNav.Node("grade", "Grade", "palette", false), new Ds2StudioNav.Node("grade_fx", "Pro Motion FX", "bolt", true))));
            } else if (nodeId.startsWith("fx")) {
                tabs.add(new Ds2StudioNav.SubTab("fx_list", "FX Clips", "sparkles", true, () -> nav.replacePath(new Ds2StudioNav.Node("fx", "Effects", "sparkles", false), new Ds2StudioNav.Node("fx_list", "FX Clips", "sparkles", true))));
                tabs.add(new Ds2StudioNav.SubTab("fx_tone", "FX Tone", "sun", true, () -> nav.replacePath(new Ds2StudioNav.Node("fx", "Effects", "sparkles", false), new Ds2StudioNav.Node("fx_tone", "FX Tone", "sun", true))));
                tabs.add(new Ds2StudioNav.SubTab("fx_style", "FX Glitch", "bolt", true, () -> nav.replacePath(new Ds2StudioNav.Node("fx", "Effects", "sparkles", false), new Ds2StudioNav.Node("fx_style", "FX Glitch", "bolt", true))));
            } else if (nodeId.startsWith("text")) {
                tabs.add(new Ds2StudioNav.SubTab("text_layers", "Layers & Anim", "layers", true, () -> nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false), new Ds2StudioNav.Node("text_layers", "Text Layers", "layers", true))));
                tabs.add(new Ds2StudioNav.SubTab("text_font", "Font", "font", true, () -> nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false), new Ds2StudioNav.Node("text_font", "Font & Layout", "font", true))));
                tabs.add(new Ds2StudioNav.SubTab("text_color", "Color", "palette", true, () -> nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false), new Ds2StudioNav.Node("text_color", "Color & Palettes", "palette", true))));
                tabs.add(new Ds2StudioNav.SubTab("text_style", "Style", "sparkles", true, () -> nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false), new Ds2StudioNav.Node("text_style", "Stroke & Box", "sparkles", true))));
            } else if (nodeId.startsWith("ov")) {
                tabs.add(new Ds2StudioNav.SubTab("ov_layers", "Layers & PIP", "layers", true, () -> nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false), new Ds2StudioNav.Node("ov_layers", "Overlays & PIP", "layers", true))));
                tabs.add(new Ds2StudioNav.SubTab("ov_bg", "Cutout BG", "scissors", true, () -> nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false), new Ds2StudioNav.Node("ov_bg", "Auto Remove BG", "scissors", true))));
                tabs.add(new Ds2StudioNav.SubTab("ov_blend", "Blend & Mask", "clarity", true, () -> nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false), new Ds2StudioNav.Node("ov_blend", "Blend & Mask", "clarity", true))));
                tabs.add(new Ds2StudioNav.SubTab("ov_stickers", "Stickers", "star", true, () -> nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false), new Ds2StudioNav.Node("ov_stickers", "Stickers", "star", true))));
            } else if (nodeId.startsWith("music")) {
                tabs.add(new Ds2StudioNav.SubTab("music_tracks", "Audio & Music", "music", true, () -> nav.replacePath(new Ds2StudioNav.Node("music", "Audio", "music", false), new Ds2StudioNav.Node("music_tracks", "Audio & Music", "music", true))));
                tabs.add(new Ds2StudioNav.SubTab("music_video_aud", "Video Audio", "volume", false, () -> nav.replacePath(new Ds2StudioNav.Node("music", "Audio", "music", false), new Ds2StudioNav.Node("music_video_aud", "Video Audio", "volume", false))));
            } else if (nodeId.startsWith("crop")) {
                tabs.add(new Ds2StudioNav.SubTab("crop_canvas", "Canvas Fit", "frames", false, () -> nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false), new Ds2StudioNav.Node("crop_canvas", "Canvas & Blur-Fit", "frames", false))));
                tabs.add(new Ds2StudioNav.SubTab("crop_aspect", "Crop Box", "crop", false, () -> nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false), new Ds2StudioNav.Node("crop_aspect", "Crop & Aspect", "crop", false))));
                tabs.add(new Ds2StudioNav.SubTab("crop_rotate", "Rotate/Flip", "rotate", false, () -> nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false), new Ds2StudioNav.Node("crop_rotate", "Rotate & Flip", "rotate", false))));
            }
            return tabs;
        });
        nav.setOnPathChanged(() -> {
            if (!"ov_bg".equals(nav.currentId()) && brushMode[0] != 0) {
                brushMode[0] = 0;
                layerCanvas.setBrushMode(0, brushRad[0]);
            }
            updateHud.run();
            if (refreshBottomBarRef[0] != null) refreshBottomBarRef[0].run();
        });
        nav.render();

        // Slim Collapsible Sub-Tool / Sub-of-Sub-Tool Inspector Drawer (opens neatly beside Right Rail!)
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 0.92f);
        rlp.leftMargin = k.dp(5);
        nav.view().setVisibility(View.GONE);
        split.addView(nav.view(), rlp);

        // RIGHT Vertical Scrollable Creative Rail (54dp wide -> zero vertical height stolen from video preview!)
        final LinearLayout rightRailCol = k.column();
        rightRailCol.setGravity(Gravity.CENTER_HORIZONTAL);
        rightRailCol.setPadding(k.dp(2), k.dp(3), k.dp(2), k.dp(6));
        final ScrollView rightRailScroll = k.wrapScrollWithShadows(rightRailCol);
        rightRailScroll.setBackground(k.fill(DsGlassKit.PANEL, 12));
        LinearLayout.LayoutParams rrlp = new LinearLayout.LayoutParams(k.dp(54), -1);
        rrlp.leftMargin = k.dp(5);
        split.addView(rightRailScroll, rrlp);

        shell.addView(split, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 4));

        final Runnable hideInspector = () -> {
            nav.exitFullscreen();
            nav.view().setVisibility(View.GONE);
            if (brushMode[0] != 0) { brushMode[0] = 0; layerCanvas.setBrushMode(0, brushRad[0]); }
            updateHud.run();
            if (refreshBottomBarRef[0] != null) refreshBottomBarRef[0].run();
        };
        final Runnable showInspector = () -> {
            if (nav.view().getVisibility() != View.VISIBLE) {
                nav.view().setVisibility(View.VISIBLE);
            }
            if (refreshBottomBarRef[0] != null) refreshBottomBarRef[0].run();
        };
        nav.setOnDismiss(hideInspector);

        // Preview & Timeline Listeners
        glPreview.setListener(new Ds2VideoPreviewView.Listener() {
            @Override public void onPrepared(int vw, int vh, long durMs) {
                srcDurMs[0] = Math.max(500L, durMs);
                timeline.setSourceDurationMs(srcDurMs[0]);
                viewport.setMediaAspect(vw, vh);
                vCrop.setMediaSize(vw, vh);
                layerCanvas.setMediaSize(vw, vh);
                if (initialPlayheadMs > 0L) {
                    glPreview.seekTimelineMs(Math.min(initialPlayheadMs, Ds2VideoProject.totalTimelineMs(p)));
                }
                updateHud.run();
                nav.refreshCurrent();
            }
            @Override public void onPlayheadChanged(long tlMs, boolean playing) {
                playBtn.setText(playing ? "Pause" : "Play");
                Ds2StudioIcons.setLeftIcon(k, playBtn, playing ? "pause" : "play", DsGlassKit.INK, 12);
                timeline.setPlayheadMs(tlMs, playing);
                updateHud.run();
            }
        });

        final Runnable applyAfterRestore = () -> {
            Ds2VideoProject.ensureDefaultSegment(p, srcDurMs[0]);
            Ds2VideoProject.syncBoundsFromSegments(p);
            selSegIdx[0] = Math.max(0, Math.min(p.segments.size() - 1, selSegIdx[0]));
            timeline.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]);
            layerCanvas.setLayers(p.textLayers, p.overlayLayers);
            long clampedPh = Math.min(glPreview.getPlayheadMs(), Ds2VideoProject.totalTimelineMs(p));
            glPreview.seekTimelineMs(clampedPh);
            glPreview.notifyParamsChanged();
            timeline.invalidate();
            refreshLayersCount.run();
            updateUndoButtons.run();
            updateHud.run();
            nav.refreshCurrent();
        };

        final Runnable openAddClipPicker = () -> {
            glPreview.pauseVideo();
            String[] addOpts = {"Add Video Clip (Gallery / Studio)", "Add Photo (2.5s)", "Add Freeze Frame (2.0s)", "Add Black Gap (1.5s)"};
            k.showPicker(overlayHost, "Add to Timeline", addOpts, -1, pick -> {
                if (pick == 0) {
                    Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_VIDEO, "Add Video Clip", (file, name) -> {
                        snapUndo.run();
                        Ds2MediaStore.VideoMeta vm = Ds2MediaStore.videoMeta(file);
                        long dur = Math.max(500L, vm.durationMs);
                        Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.videoClip(file.getAbsolutePath(), name, dur);
                        int idx = Ds2VideoProject.appendSegment(p, seg);
                        if (idx >= 0) {
                            selSegIdx[0] = idx; timeline.setSelected(Ds2TimelineView.SEL_SEG, idx);
                            glPreview.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                            timeline.invalidate(); updateHud.run(); nav.refreshCurrent();
                            Toast.makeText(a, "Added video clip (Segment " + (idx + 1) + ")", Toast.LENGTH_SHORT).show();
                        }
                    });
                } else if (pick == 1) {
                    Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_IMAGE, "Add Photo (2.5s)", (file, name) -> {
                        snapUndo.run();
                        Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.imageClip(file.getAbsolutePath(), name, 2500L);
                        int idx = Ds2VideoProject.appendSegment(p, seg);
                        if (idx >= 0) {
                            selSegIdx[0] = idx; timeline.setSelected(Ds2TimelineView.SEL_SEG, idx);
                            glPreview.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                            timeline.invalidate(); updateHud.run(); nav.refreshCurrent();
                            Toast.makeText(a, "Added photo (Segment " + (idx + 1) + ")", Toast.LENGTH_SHORT).show();
                        }
                    });
                } else if (pick == 2) {
                    Ds2VideoProject.SourcePos sp = new Ds2VideoProject.SourcePos();
                    Ds2VideoProject.mapTimelineToSource(p, glPreview.getPlayheadMs(), sp);
                    File srcF = sp.mediaPath != null ? new File(sp.mediaPath) : item.file;
                    File dir = new File(a.getCacheDir(), "studio_freeze");
                    if (!dir.isDirectory()) dir.mkdirs();
                    File dst = new File(dir, "freeze_" + System.currentTimeMillis() + ".png");
                    Toast.makeText(a, "Creating freeze frame…", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        try {
                            Ds2MediaProcessor.snapshotVideoFrame(srcF, sp.sourceMs, dst);
                            a.runOnUiThread(() -> {
                                snapUndo.run();
                                Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.imageClip(dst.getAbsolutePath(), "Freeze", 2000L);
                                int idx = Ds2VideoProject.insertSegmentAtPlayhead(p, glPreview.getPlayheadMs(), seg);
                                if (idx >= 0) {
                                    selSegIdx[0] = idx; timeline.setSelected(Ds2TimelineView.SEL_SEG, idx);
                                    glPreview.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                                    timeline.invalidate(); updateHud.run(); nav.refreshCurrent();
                                }
                            });
                        } catch (Throwable ex) {
                            a.runOnUiThread(() -> Toast.makeText(a, "Freeze failed: " + ex.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                } else if (pick == 3) {
                    snapUndo.run();
                    Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.gapClip(1500L, 0xFF000000);
                    int idx = Ds2VideoProject.appendSegment(p, seg);
                    if (idx >= 0) {
                        selSegIdx[0] = idx; timeline.setSelected(Ds2TimelineView.SEL_SEG, idx);
                        glPreview.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                        timeline.invalidate(); updateHud.run(); nav.refreshCurrent();
                    }
                }
            });
        };

        final Runnable deleteSelectedTimelineItem = () -> {
            glPreview.pauseVideo();
            int st = timeline.getSelectedType();
            int id = timeline.getSelectedIndexOrId();
            if (st == Ds2TimelineView.SEL_SEG) {
                if (p.segments.size() <= 1) {
                    Toast.makeText(a, "Split clip first — cannot delete the only segment", Toast.LENGTH_SHORT).show();
                    return;
                }
                snapUndo.run();
                int delIdx = Math.max(0, Math.min(p.segments.size() - 1, id));
                Ds2VideoProject.deleteSegment(p, delIdx);
                selSegIdx[0] = Math.max(0, Math.min(p.segments.size() - 1, delIdx));
                timeline.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]);
                glPreview.seekTimelineMs(Math.min(glPreview.getPlayheadMs(), Ds2VideoProject.totalTimelineMs(p)));
                glPreview.notifyParamsChanged(); timeline.invalidate(); updateHud.run(); nav.refreshCurrent();
                Toast.makeText(a, "Deleted segment", Toast.LENGTH_SHORT).show();
            } else if (st == Ds2TimelineView.SEL_FX) {
                for (int i = 0; i < p.fxClips.size(); i++) if (p.fxClips.get(i).id == id) {
                    snapUndo.run(); p.fxClips.remove(i); selFxId[0] = -1;
                    timeline.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]);
                    glPreview.notifyParamsChanged(); timeline.invalidate(); refreshLayersCount.run(); nav.refreshCurrent();
                    Toast.makeText(a, "Deleted FX clip", Toast.LENGTH_SHORT).show();
                    return;
                }
            } else if (st == Ds2TimelineView.SEL_TEXT) {
                for (int i = 0; i < p.textLayers.size(); i++) if (p.textLayers.get(i).id == id) {
                    snapUndo.run(); p.textLayers.remove(i); layerCanvas.setSelected(0, -1);
                    timeline.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]);
                    layerCb.onCanvasDirty(); nav.refreshCurrent();
                    Toast.makeText(a, "Deleted text layer", Toast.LENGTH_SHORT).show();
                    return;
                }
            } else if (st == Ds2TimelineView.SEL_OVERLAY) {
                for (int i = 0; i < p.overlayLayers.size(); i++) if (p.overlayLayers.get(i).id == id) {
                    snapUndo.run(); p.overlayLayers.remove(i); layerCanvas.setSelected(0, -1);
                    timeline.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]);
                    layerCb.onCanvasDirty(); nav.refreshCurrent();
                    Toast.makeText(a, "Deleted overlay", Toast.LENGTH_SHORT).show();
                    return;
                }
            } else if (st == Ds2TimelineView.SEL_AUDIO) {
                for (int i = 0; i < p.audioClips.size(); i++) if (p.audioClips.get(i).id == id) {
                    snapUndo.run(); p.audioClips.remove(i); selAudioId[0] = -1;
                    Ds2VideoProject.syncBoundsFromSegments(p);
                    timeline.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]);
                    glPreview.notifyParamsChanged(); timeline.invalidate(); refreshLayersCount.run(); nav.refreshCurrent();
                    Toast.makeText(a, "Deleted audio track", Toast.LENGTH_SHORT).show();
                    return;
                }
            } else {
                Toast.makeText(a, "Tap any clip or layer on the timeline to delete it", Toast.LENGTH_SHORT).show();
            }
        };

        k.clickable(undoBtn, () -> {
            if (undoStack.isEmpty()) return;
            glPreview.pauseVideo();
            redoStack.addLast(p.copy());
            p.copyFrom(undoStack.removeLast());
            applyAfterRestore.run();
            Toast.makeText(a, "Undone", Toast.LENGTH_SHORT).show();
        });
        k.clickable(redoBtn, () -> {
            if (redoStack.isEmpty()) return;
            glPreview.pauseVideo();
            undoStack.addLast(p.copy());
            p.copyFrom(redoStack.removeLast());
            applyAfterRestore.run();
            Toast.makeText(a, "Redone", Toast.LENGTH_SHORT).show();
        });
        k.clickable(delBtn, deleteSelectedTimelineItem);
        k.clickable(addClipBtn, openAddClipPicker);

        timeline.setListener(new Ds2TimelineView.Listener() {
            @Override public void onScrub(long tlMs) {
                glPreview.pauseVideo();
                glPreview.scrubTimelineMs(tlMs);
                updateHud.run();
            }
            @Override public void onScrubEnd() {
                glPreview.finishScrub();
            }
            @Override public void onBeginEdit() {
                snapUndo.run();
            }
            @Override public void onSelectTrackItem(int selType, int indexOrId) {
                if (selType == Ds2TimelineView.SEL_SEG) {
                    selSegIdx[0] = Math.max(0, Math.min(p.segments.size() - 1, indexOrId));
                } else if (selType == Ds2TimelineView.SEL_FX) {
                    selFxId[0] = indexOrId;
                } else if (selType == Ds2TimelineView.SEL_TEXT) {
                    layerCanvas.setSelected(Ds2StudioLayers.LAYER_TEXT, indexOrId);
                } else if (selType == Ds2TimelineView.SEL_OVERLAY) {
                    layerCanvas.setSelected(Ds2StudioLayers.LAYER_OVERLAY, indexOrId);
                } else if (selType == Ds2TimelineView.SEL_AUDIO) {
                    selAudioId[0] = indexOrId;
                }
                nav.refreshCurrent();
            }
            @Override public void onTimingEdited() {
                Ds2VideoProject.syncBoundsFromSegments(p);
                glPreview.notifyParamsChanged();
                layerCb.onCanvasDirty();
                updateHud.run();
                nav.refreshCurrent();
            }
            @Override public void onZoomChanged(float dpPerSec) {
                zoomLbl.setText(timeline.zoomTickLabel());
            }
            @Override public void onAddClipClicked() {
                openAddClipPicker.run();
            }
        });

        // Unified Expand / Collapse Layers Drawer
        final Ds2LayersDrawer.Host drawerHost = new Ds2LayersDrawer.Host() {
            @Override public boolean isVideoMode() { return true; }
            @Override public String baseMediaLabel() { return item.file.getName(); }
            @Override public List<Ds2StudioLayers.TextLayer> textLayers() { return p.textLayers; }
            @Override public List<Ds2StudioLayers.OverlayLayer> overlayLayers() { return p.overlayLayers; }
            @Override public List<Ds2VideoProject.EffectClip> fxClips() { return p.fxClips; }
            @Override public String bgmLabel() {
                if (p.audioClips.isEmpty()) return null;
                if (p.audioClips.size() == 1) return p.audioClips.get(0).name;
                return p.audioClips.size() + " Music/SFX Tracks";
            }
            @Override public int selectedKind() { return layerCanvas.getSelectedKind(); }
            @Override public int selectedId() { return layerCanvas.getSelectedId(); }
            @Override public void snapUndo() { snapUndo.run(); }
            @Override public void onJumpToText(int id) {
                layerCb.selectLayer(Ds2StudioLayers.LAYER_TEXT, id);
                nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false),
                        new Ds2StudioNav.Node("text_layers", "Timing & Layers", "layers", false));
                showInspector.run();
            }
            @Override public void onJumpToOverlay(int id) {
                layerCb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, id);
                nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                        new Ds2StudioNav.Node("ov_layers", "Timing & Layers", "layers", false));
                showInspector.run();
            }
            @Override public void onJumpToFx(int id) {
                selFxId[0] = id; timeline.setSelected(Ds2TimelineView.SEL_FX, id);
                nav.replacePath(new Ds2StudioNav.Node("fx", "FX Clips", "sparkles", false),
                        new Ds2StudioNav.Node("fx_list", "Manage FX", "layers", false));
                showInspector.run();
            }
            @Override public void onJumpToMusic() {
                nav.replacePath(new Ds2StudioNav.Node("music", "Music", "music", false),
                        new Ds2StudioNav.Node("music_tracks", "Music Tracks", "music", true));
                showInspector.run();
            }
            @Override public void onRemoveBgm() {
                p.audioClips.clear();
                Ds2VideoProject.syncBoundsFromSegments(p);
                glPreview.notifyParamsChanged();
            }
            @Override public void onAddNewText() {
                Ds2StudioLayers.TextLayer nt = new Ds2StudioLayers.TextLayer();
                p.textLayers.add(nt);
                layerCb.selectLayer(Ds2StudioLayers.LAYER_TEXT, nt.id);
                layerCb.onCanvasDirty();
                nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false),
                        new Ds2StudioNav.Node("text_font", "Font & Layout", "Aa", true));
                showInspector.run();
                Ds2StudioLayerPanels.promptEditText(a, nt, layerCb);
            }
            @Override public void onAddNewOverlay() {
                Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_IMAGE, "Pick Image Overlay", (file, name) -> {
                    Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                    nl.name = name; nl.imagePath = file.getAbsolutePath();
                    p.overlayLayers.add(nl);
                    layerCb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                    layerCb.onCanvasDirty();
                    nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                            new Ds2StudioNav.Node("ov_bg", "Auto Remove BG", "scissors", true));
                });
            }
            @Override public void onAddNewSticker() {
                nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                        new Ds2StudioNav.Node("ov_stickers", "16 Stickers", "star", true));
                showInspector.run();
            }
            @Override public void onLayersChanged() {
                glPreview.notifyParamsChanged();
                layerCb.onCanvasDirty();
                refreshLayersCount.run();
                nav.refreshCurrent();
            }
            @Override public List<Ds2VideoProject.AudioClip> audioClips() { return p.audioClips; }
            @Override public void onJumpToAudio(int clipId) {
                selAudioId[0] = clipId;
                timeline.setSelected(Ds2TimelineView.SEL_AUDIO, clipId);
                nav.replacePath(new Ds2StudioNav.Node("music", "Audio", "music", false),
                        new Ds2StudioNav.Node("music_tracks", "Audio & Music", "music", true));
                showInspector.run();
            }
            @Override public void onEditAudioInStudio(int clipId) {
                if (editAudioClipInStudioRef[0] != null) editAudioClipInStudioRef[0].accept(clipId);
            }
            @Override public void onAddNewVideoOverlay() {
                if (addVideoPipOverlayRef[0] != null) addVideoPipOverlayRef[0].run();
            }
            @Override public void onExtractAudioLayer() {
                if (extractAudioFromSelectedSegRef[0] != null) extractAudioFromSelectedSegRef[0].run();
            }
        };

        // ---- Part 4 Core Workflows: Extract Audio Layer, Video Overlay (PIP) & Round-Trip Audio Studio ----
        extractAudioFromSelectedSegRef[0] = () -> {
            glPreview.pauseVideo();
            int segI = selSegIdx[0];
            if (segI < 0 || segI >= p.segments.size()) {
                Ds2VideoProject.SourcePos sp = new Ds2VideoProject.SourcePos();
                Ds2VideoProject.mapTimelineToSource(p, glPreview.getPlayheadMs(), sp);
                segI = sp.segIdx;
            }
            if (segI < 0 || segI >= p.segments.size()) return;
            final int targetIdx = segI;
            final Ds2VideoProject.Segment seg = p.segments.get(targetIdx);
            if (seg.kind != Ds2VideoProject.SEG_VIDEO) {
                Toast.makeText(a, "Select a video clip segment to extract audio from", Toast.LENGTH_SHORT).show();
                return;
            }
            final File srcVid = seg.mediaPath != null ? new File(seg.mediaPath) : item.file;
            final long segTlStart = Ds2VideoProject.segmentStartOnTimeline(p, targetIdx);
            final long segTlDur = seg.timelineDurationMs();
            String st = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            final File dstAudio = new File(Ds2MediaStore.audioDir(a), "extracted-s" + (targetIdx + 1) + "-" + st + ".m4a");
            Toast.makeText(a, "Extracting audio layer…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                try {
                    long durMs = Ds2PipFrameCache.extractAudioSegmentM4a(srcVid, seg.startMs, seg.endMs, dstAudio);
                    a.runOnUiThread(() -> {
                        snapUndo.run();
                        seg.muted = true;
                        Ds2VideoProject.AudioClip ac = new Ds2VideoProject.AudioClip(
                                dstAudio.getAbsolutePath(), "Extracted · S" + (targetIdx + 1),
                                segTlStart, durMs, Math.min(Math.max(250L, durMs), segTlDur));
                        ac.extracted = true;
                        ac.volume = 100;
                        ac.fadeInMs = 0;
                        ac.fadeOutMs = 0;
                        p.audioClips.add(ac);
                        p.audioMode = 1;
                        selAudioId[0] = ac.id;
                        Ds2VideoProject.syncBoundsFromSegments(p);
                        timeline.setSelected(Ds2TimelineView.SEL_AUDIO, ac.id);
                        timeline.invalidate();
                        glPreview.notifyParamsChanged();
                        refreshLayersCount.run();
                        nav.replacePath(new Ds2StudioNav.Node("music", "Audio", "music", false),
                                new Ds2StudioNav.Node("music_tracks", "Audio & Music", "music", true));
                        showInspector.run();
                        Toast.makeText(a, "Extracted audio to layer (segment muted)", Toast.LENGTH_SHORT).show();
                    });
                } catch (Throwable ex) {
                    a.runOnUiThread(() -> Toast.makeText(a, "Extract audio failed: " + ex.getMessage(), Toast.LENGTH_LONG).show());
                }
            }, "ds2-extract-aud").start();
        };

        addVideoPipOverlayRef[0] = () -> {
            glPreview.pauseVideo();
            Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_VIDEO, "Pick Video Overlay (PIP)", (file, name) -> {
                snapUndo.run();
                long tot = Ds2VideoProject.totalTimelineMs(p);
                long start = glPreview.getPlayheadMs();
                long vDur = Math.max(500L, Ds2MediaStore.videoMeta(file).durationMs);
                long end = Math.min(tot, start + vDur);
                if (end <= start + 300L) { start = 0L; end = Math.min(tot, vDur); }
                Ds2StudioLayers.OverlayLayer ov = new Ds2StudioLayers.OverlayLayer();
                ov.isVideo = true;
                ov.videoPath = file.getAbsolutePath();
                ov.videoDurationMs = vDur;
                ov.videoTrimInMs = 0L;
                ov.videoLoop = true;
                ov.videoMuted = false;
                ov.videoVolume = 100;
                ov.name = name;
                ov.scale = 0.72f;
                ov.x = 0.74f;
                ov.y = 0.28f;
                ov.cornerRadius = 10;
                ov.borderWidth = 2;
                ov.borderColor = DsGlassKit.GOLD_BRIGHT;
                ov.startMs = start;
                ov.endMs = end;
                p.overlayLayers.add(ov);
                layerCb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, ov.id);
                layerCb.onCanvasDirty();
                glPreview.notifyParamsChanged();
                nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                        new Ds2StudioNav.Node("ov_layers", "Timing & PIP", "layers", false));
                showInspector.run();
                Toast.makeText(a, "Added Video Overlay (PIP) — drag to position!", Toast.LENGTH_SHORT).show();
            });
        };

        openCustomLibraryRef[0] = () -> {
            glPreview.pauseVideo();
            Ds2CustomLibrary.openModal(a, k, overlayHost, Ds2CustomLibrary.TAB_LUTS, "video", new Ds2CustomLibrary.LibraryCallbacks() {
                @Override public void onSelectLut(File lutFile) {
                    snapUndo.run();
                    p.customLutPath = lutFile.getAbsolutePath();
                    p.customLutIntensity = 100;
                    glPreview.notifyParamsChanged();
                    nav.refreshCurrent();
                    Toast.makeText(a, "Applied 3D LUT: " + Ds2CustomLibrary.niceName(lutFile), Toast.LENGTH_SHORT).show();
                }
                @Override public void onSelectFont(File fontFile) {
                    Ds2StudioLayers.TextLayer activeT = Ds2StudioLayerPanels.activeText(p.textLayers, layerCanvas.getSelectedKind(), layerCanvas.getSelectedId());
                    if (activeT == null) {
                        snapUndo.run();
                        activeT = new Ds2StudioLayers.TextLayer();
                        activeT.text = "VOLVISION";
                        p.textLayers.add(activeT);
                        layerCb.selectLayer(Ds2StudioLayers.LAYER_TEXT, activeT.id);
                    } else snapUndo.run();
                    activeT.customFontPath = fontFile.getAbsolutePath();
                    layerCb.onCanvasDirty();
                    nav.refreshCurrent();
                    Toast.makeText(a, "Applied Custom Font: " + Ds2CustomLibrary.niceName(fontFile), Toast.LENGTH_SHORT).show();
                }
                @Override public void onSelectSticker(File imgFile, String name) {
                    snapUndo.run();
                    Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                    nl.name = name; nl.imagePath = imgFile.getAbsolutePath();
                    p.overlayLayers.add(nl);
                    layerCb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                    layerCb.onCanvasDirty();
                    nav.refreshCurrent();
                    Toast.makeText(a, "Added Custom Sticker: " + name, Toast.LENGTH_SHORT).show();
                }
                @Override public void onSelectSfx(File audioFile, String name) {
                    snapUndo.run();
                    long tot = Ds2VideoProject.totalTimelineMs(p);
                    long start = glPreview.getPlayheadMs();
                    long srcDur = Ds2MediaStore.videoMeta(audioFile).durationMs;
                    if (srcDur <= 0L) srcDur = Math.max(2000L, tot);
                    long clipDur = Math.min(srcDur, Math.max(400L, tot - start));
                    if (clipDur < 350L) { start = 0L; clipDur = Math.min(srcDur, tot); }
                    Ds2VideoProject.AudioClip ac = new Ds2VideoProject.AudioClip(audioFile.getAbsolutePath(), name, start, srcDur, clipDur);
                    p.audioClips.add(ac); p.audioMode = 1; selAudioId[0] = ac.id;
                    Ds2VideoProject.syncBoundsFromSegments(p);
                    timeline.setSelected(Ds2TimelineView.SEL_AUDIO, ac.id);
                    timeline.invalidate(); glPreview.notifyParamsChanged(); refreshLayersCount.run(); nav.refreshCurrent();
                    Toast.makeText(a, "Added Custom SFX: " + name, Toast.LENGTH_SHORT).show();
                }
                @Override public void onApplyVideoPreset(org.json.JSONObject po) {
                    snapUndo.run();
                    Ds2CustomLibrary.applyVideoPreset(po, p);
                    glPreview.notifyParamsChanged();
                    nav.refreshCurrent();
                    Toast.makeText(a, "Applied Preset: " + po.optString("name", "Preset"), Toast.LENGTH_SHORT).show();
                }
            });
        };

        editAudioClipInStudioRef[0] = (clipId) -> {
            Ds2VideoProject.AudioClip ac = findAudio(p.audioClips, clipId);
            if (ac == null || ac.path == null) { Toast.makeText(a, "Audio clip not found", Toast.LENGTH_SHORT).show(); return; }
            File af = new File(ac.path);
            if (!af.isFile()) { Toast.makeText(a, "Audio file missing", Toast.LENGTH_SHORT).show(); return; }
            glPreview.pauseVideo();
            Ds2AudioStudioUI.open(a, k, overlayHost, af, null, editedFile -> {
                if (editedFile != null && editedFile.isFile()) {
                    snapUndo.run();
                    ac.path = editedFile.getAbsolutePath();
                    ac.name = editedFile.getName().replaceFirst("\\.[^.]+$", "");
                    long newDur = Ds2MediaStore.videoMeta(editedFile).durationMs;
                    if (newDur > 200L) {
                        ac.sourceDurationMs = newDur;
                        ac.trimInMs = 0L;
                        ac.durationMs = Math.min(ac.durationMs, newDur);
                    }
                    timeline.invalidate();
                    glPreview.notifyParamsChanged();
                    nav.refreshCurrent();
                    Toast.makeText(a, "Updated audio layer with Audio Studio export!", Toast.LENGTH_SHORT).show();
                }
            });
        };
        k.clickable(layersBtn, () -> Ds2LayersDrawer.toggle(a, k, overlayHost, drawerHost, layersBtn));

        // Transport & CapCut Range Buttons
        k.clickable(playBtn, glPreview::togglePlay);
        k.clickable(back1f, () -> glPreview.stepFrames(-1));
        k.clickable(fwd1f, () -> glPreview.stepFrames(1));
        k.clickable(splitBtn, () -> {
            glPreview.pauseVideo();
            long ph = glPreview.getPlayheadMs();
            int st = timeline.getSelectedType();
            int selId = timeline.getSelectedIndexOrId();
            Ds2MediaProcessor.VideoParams preSplit = p.copy();
            if (st == Ds2TimelineView.SEL_AUDIO) {
                int rid = Ds2VideoProject.splitAudioClipAt(p, selId, ph);
                if (rid >= 0) {
                    if (undoStack.size() >= 35) undoStack.removeFirst(); undoStack.addLast(preSplit); redoStack.clear(); updateUndoButtons.run();
                    selAudioId[0] = rid; timeline.setSelected(Ds2TimelineView.SEL_AUDIO, rid);
                    timeline.invalidate(); glPreview.notifyParamsChanged(); refreshLayersCount.run(); nav.refreshCurrent();
                    Toast.makeText(a, "Split audio track", Toast.LENGTH_SHORT).show();
                } else Toast.makeText(a, "Move playhead inside the selected audio track to split", Toast.LENGTH_SHORT).show();
                return;
            } else if (st == Ds2TimelineView.SEL_OVERLAY) {
                int rid = Ds2VideoProject.splitOverlayAt(p, selId, ph);
                if (rid >= 0) {
                    if (undoStack.size() >= 35) undoStack.removeFirst(); undoStack.addLast(preSplit); redoStack.clear(); updateUndoButtons.run();
                    layerCb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, rid);
                    layerCb.onCanvasDirty(); glPreview.notifyParamsChanged(); nav.refreshCurrent();
                    Toast.makeText(a, "Split overlay layer", Toast.LENGTH_SHORT).show();
                } else Toast.makeText(a, "Move playhead inside the selected overlay to split", Toast.LENGTH_SHORT).show();
                return;
            } else if (st == Ds2TimelineView.SEL_TEXT) {
                int rid = Ds2VideoProject.splitTextAt(p, selId, ph);
                if (rid >= 0) {
                    if (undoStack.size() >= 35) undoStack.removeFirst(); undoStack.addLast(preSplit); redoStack.clear(); updateUndoButtons.run();
                    layerCb.selectLayer(Ds2StudioLayers.LAYER_TEXT, rid);
                    layerCb.onCanvasDirty(); nav.refreshCurrent();
                    Toast.makeText(a, "Split text layer", Toast.LENGTH_SHORT).show();
                } else Toast.makeText(a, "Move playhead inside the selected text layer to split", Toast.LENGTH_SHORT).show();
                return;
            }
            int rightIdx = Ds2VideoProject.splitAtTimelineMs(p, ph);
            if (rightIdx >= 0) { if (undoStack.size() >= 35) undoStack.removeFirst(); undoStack.addLast(preSplit); redoStack.clear(); updateUndoButtons.run(); }
            if (rightIdx < 0) {
                Toast.makeText(a, "Move playhead inside a segment to split", Toast.LENGTH_SHORT).show();
            } else {
                selSegIdx[0] = rightIdx;
                timeline.setSelected(Ds2TimelineView.SEL_SEG, rightIdx);
                timeline.invalidate();
                updateHud.run();
                nav.refreshCurrent();
                Toast.makeText(a, "Split into Segment " + (rightIdx + 1), Toast.LENGTH_SHORT).show();
            }
        });
        k.clickable(markInBtn, () -> {
            rangeInMs[0] = glPreview.getPlayheadMs();
            updateRangeBar.run();
            nav.refreshCurrent();
        });
        k.clickable(markOutBtn, () -> {
            rangeOutMs[0] = glPreview.getPlayheadMs();
            updateRangeBar.run();
            nav.refreshCurrent();
        });
        k.clickable(zoomOutBtn, () -> timeline.zoomBy(0.62f));
        k.clickable(zoomInBtn, () -> timeline.zoomBy(1.60f));

        k.clickable(rCutBtn, () -> {
            if (rangeInMs[0] < 0 || rangeOutMs[0] < 0) return;
            glPreview.pauseVideo();
            Ds2MediaProcessor.VideoParams preCut = p.copy();
            if (Ds2VideoProject.rippleDeleteRange(p, rangeInMs[0], rangeOutMs[0])) {
                if (undoStack.size() >= 35) undoStack.removeFirst(); undoStack.addLast(preCut); redoStack.clear(); updateUndoButtons.run();
                rangeInMs[0] = -1L; rangeOutMs[0] = -1L;
                selSegIdx[0] = Math.min(selSegIdx[0], p.segments.size() - 1);
                glPreview.seekTimelineMs(Math.min(glPreview.getPlayheadMs(), Ds2VideoProject.totalTimelineMs(p)));
                updateRangeBar.run(); updateHud.run(); timeline.invalidate(); nav.refreshCurrent();
                Toast.makeText(a, "Cut selected area cleanly", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(a, "Select a smaller area inside the video to cut out", Toast.LENGTH_SHORT).show();
            }
        });
        k.clickable(rKeepBtn, () -> {
            if (rangeInMs[0] < 0 || rangeOutMs[0] < 0) return;
            glPreview.pauseVideo();
            Ds2MediaProcessor.VideoParams preKeep = p.copy();
            if (Ds2VideoProject.keepOnlyRange(p, rangeInMs[0], rangeOutMs[0])) {
                if (undoStack.size() >= 35) undoStack.removeFirst(); undoStack.addLast(preKeep); redoStack.clear(); updateUndoButtons.run();
                rangeInMs[0] = -1L; rangeOutMs[0] = -1L;
                selSegIdx[0] = 0;
                glPreview.seekTimelineMs(0L);
                updateRangeBar.run(); updateHud.run(); timeline.invalidate(); nav.refreshCurrent();
                Toast.makeText(a, "Kept selected area", Toast.LENGTH_SHORT).show();
            }
        });
        k.clickable(rFxBtn, () -> {
            if (rangeInMs[0] < 0 || rangeOutMs[0] < 0) return;
            long aMs = Math.min(rangeInMs[0], rangeOutMs[0]), bMs = Math.max(rangeInMs[0], rangeOutMs[0]);
            if (bMs - aMs < 150L) return;
            snapUndo.run();
            Ds2VideoProject.EffectClip fx = new Ds2VideoProject.EffectClip("FX #" + (p.fxClips.size() + 1), aMs, bMs);
            fx.lookIdx = 2;
            p.fxClips.add(fx);
            selFxId[0] = fx.id;
            timeline.setSelected(Ds2TimelineView.SEL_FX, fx.id);
            rangeInMs[0] = -1L; rangeOutMs[0] = -1L;
            updateRangeBar.run(); refreshLayersCount.run(); glPreview.notifyParamsChanged(); timeline.invalidate();
            nav.replacePath(new Ds2StudioNav.Node("fx", "FX Clips", "sparkles", false),
                    new Ds2StudioNav.Node("fx_tone", "Clip Look & Tone", "palette", true));
                showInspector.run();
        });
        k.clickable(rClrBtn, () -> {
            rangeInMs[0] = -1L; rangeOutMs[0] = -1L;
            updateRangeBar.run(); nav.refreshCurrent();
        });

        viewport.setCompareListener(orig -> {
            if (orig) { glPreview.setCompareOriginal(true); layerCanvas.setVisibility(View.GONE); }
            else { glPreview.setCompareOriginal(false); updateHud.run(); }
        });

        // ---- Full-Screen Video Preview Mode (Zero ExoPlayer Restart + Auto-Hiding Scrub HUD!) ----
        final Handler fsHandler = new Handler(Looper.getMainLooper());
        final FrameLayout[] fsPreviewOverlay = new FrameLayout[1];
        final ViewGroup.LayoutParams[] origVpLp = new ViewGroup.LayoutParams[1];
        final int[] origVpIdx = {-1};
        final Runnable[] exitFsPreviewRef = new Runnable[1];

        exitFsPreviewRef[0] = () -> {
            if (fsPreviewOverlay[0] == null) return;
            fsHudSyncRef[0] = null;
            FrameLayout ov = fsPreviewOverlay[0];
            fsPreviewOverlay[0] = null;
            ViewGroup curP = (ViewGroup) viewport.getParent();
            if (curP != null) curP.removeView(viewport);
            root.removeView(ov);
            int idx = Math.max(0, Math.min(left.getChildCount(), origVpIdx[0]));
            left.addView(viewport, idx, origVpLp[0] != null ? origVpLp[0] : new LinearLayout.LayoutParams(-1, 0, 1.48f));
            updateHud.run();
        };

        final Runnable enterFsPreview = () -> {
            if (fsPreviewOverlay[0] != null) { exitFsPreviewRef[0].run(); return; }
            origVpIdx[0] = left.indexOfChild(viewport);
            origVpLp[0] = viewport.getLayoutParams();
            left.removeView(viewport);

            final FrameLayout fsOv = new FrameLayout(a);
            fsOv.setBackgroundColor(0xFF000000);
            fsOv.setClickable(true);
            fsOv.addView(viewport, new FrameLayout.LayoutParams(-1, -1));

            // Sleek auto-hiding bottom playback & scrub bar
            final LinearLayout ctrlBar = k.rowLayout();
            ctrlBar.setBackground(k.fill(0xD80A0D16, 14));
            ctrlBar.setPadding(k.dp(10), k.dp(6), k.dp(10), k.dp(6));
            final TextView fsPlay = tinyBtn(k, glPreview.isPlayingVideo() ? "Pause" : "Play", true, glPreview::togglePlay);
            Ds2StudioIcons.setLeftIcon(k, fsPlay, glPreview.isPlayingVideo() ? "pause" : "play", DsGlassKit.INK, 12);
            final TextView fsTime = k.text("00:00.00 / " + Ds2VideoProject.fmtTimecode(Ds2VideoProject.totalTimelineMs(p)), 11f, 2, DsGlassKit.GOLD_BRIGHT);
            fsTime.setSingleLine(true);
            final SeekBar fsSeek = new SeekBar(a);
            fsSeek.setMax(1000);
            fsSeek.setProgressTintList(ColorStateList.valueOf(DsGlassKit.GOLD_BRIGHT));
            fsSeek.setThumbTintList(ColorStateList.valueOf(DsGlassKit.GOLD_BRIGHT));
            final boolean[] seekingFs = {false};
            fsSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onStartTrackingTouch(SeekBar sb) { seekingFs[0] = true; glPreview.pauseVideo(); }
                @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                    if (fromUser) {
                        long tot = Ds2VideoProject.totalTimelineMs(p);
                        glPreview.scrubTimelineMs(Math.round((prog / 1000.0) * tot));
                    }
                }
                @Override public void onStopTrackingTouch(SeekBar sb) { seekingFs[0] = false; glPreview.finishScrub(); }
            });
            TextView fsExit = tinyBtn(k, "Exit", false, () -> exitFsPreviewRef[0].run());
            Ds2StudioIcons.setLeftIcon(k, fsExit, "collapse", DsGlassKit.GOLD_BRIGHT, 12);

            ctrlBar.addView(fsPlay, k.wrap());
            addGap(ctrlBar, k, fsTime, 8);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -2, 1f);
            slp.leftMargin = k.dp(8); slp.rightMargin = k.dp(8);
            ctrlBar.addView(fsSeek, slp);
            ctrlBar.addView(fsExit, k.wrap());

            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            clp.setMargins(k.dp(14), 0, k.dp(14), k.dp(10));
            fsOv.addView(ctrlBar, clp);

            // Top-right tap-to-toggle HUD pill so user can always reveal/hide controls even while zooming
            final TextView fsToggleHud = tinyBtn(k, "", false, null);
            Ds2StudioIcons.setLeftIcon(k, fsToggleHud, "collapse", DsGlassKit.BONE, 13);
            fsToggleHud.setCompoundDrawablePadding(0);
            fsToggleHud.setBackground(k.fill(0xAA0A0D16, 999));
            k.clickable(fsToggleHud, () -> exitFsPreviewRef[0].run());
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            tlp.setMargins(0, k.dp(10), k.dp(12), 0);
            fsOv.addView(fsToggleHud, tlp);

            final Runnable hideFsBar = () -> {
                if (glPreview.isPlayingVideo() && !seekingFs[0]) {
                    ctrlBar.animate().alpha(0f).setDuration(200L).withEndAction(() -> {
                        if (ctrlBar.getAlpha() <= 0.05f) ctrlBar.setVisibility(View.GONE);
                    }).start();
                }
            };
            final Runnable revealFsBar = () -> {
                fsHandler.removeCallbacks(hideFsBar);
                ctrlBar.animate().cancel();
                ctrlBar.setVisibility(View.VISIBLE);
                ctrlBar.setAlpha(1f);
                if (glPreview.isPlayingVideo()) fsHandler.postDelayed(hideFsBar, 2800L);
            };
            // Tap bottom strip to reveal controls if hidden
            View tapReveal = new View(a);
            tapReveal.setOnClickListener(v -> {
                if (ctrlBar.getVisibility() == View.VISIBLE) {
                    fsHandler.removeCallbacks(hideFsBar);
                    ctrlBar.setVisibility(View.GONE);
                } else {
                    revealFsBar.run();
                }
            });
            fsOv.addView(tapReveal, new FrameLayout.LayoutParams(-1, k.dp(46), Gravity.BOTTOM));
            ctrlBar.bringToFront();
            fsToggleHud.bringToFront();

            fsHudSyncRef[0] = () -> {
                long curMs = glPreview.getPlayheadMs();
                long totMs = Math.max(1L, Ds2VideoProject.totalTimelineMs(p));
                boolean pl = glPreview.isPlayingVideo();
                fsPlay.setText(pl ? "Pause" : "Play");
                Ds2StudioIcons.setLeftIcon(k, fsPlay, pl ? "pause" : "play", DsGlassKit.INK, 12);
                fsTime.setText(Ds2VideoProject.fmtTimecode(curMs) + " / " + Ds2VideoProject.fmtTimecode(totMs));
                if (!seekingFs[0]) fsSeek.setProgress((int) Math.min(1000L, Math.round((curMs * 1000.0) / totMs)));
            };
            fsHudSyncRef[0].run();

            fsPreviewOverlay[0] = fsOv;
            root.addView(fsOv, new FrameLayout.LayoutParams(-1, -1));
            fsOv.bringToFront();
            revealFsBar.run();
        };
        k.clickable(fsPreviewBtn, enterFsPreview);

        // ---- CapCut Bottom Sliding Toolbar Action Helper ----
        final Runnable[] doSnapFrame = {() -> {
            Ds2VideoProject.SourcePos sp = new Ds2VideoProject.SourcePos();
            Ds2VideoProject.mapTimelineToSource(p, glPreview.getPlayheadMs(), sp);
            File srcF = sp.mediaPath != null ? new File(sp.mediaPath) : item.file;
            String st = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            File dst = new File(Ds2MediaStore.photosDir(a), "snap-" + st + ".png");
            new Thread(() -> {
                String err = null;
                try { Ds2MediaProcessor.snapshotVideoFrame(srcF, sp.sourceMs, dst); } catch (Throwable ex) { err = ex.getMessage(); }
                final String fe = err;
                a.runOnUiThread(() -> Toast.makeText(a, fe != null ? "Snapshot failed: " + fe : "Saved frame to Volvision Studio Photos", Toast.LENGTH_SHORT).show());
            }).start();
        }};

        // 1-Tap Freeze Frame (2.5s) at Playhead -> splits clip seamlessly & inserts PNG freeze frame!
        final Runnable quickFreezeFrameAtPlayhead = () -> {
            glPreview.pauseVideo();
            final long ph = glPreview.getPlayheadMs();
            Ds2VideoProject.SourcePos sp = new Ds2VideoProject.SourcePos();
            Ds2VideoProject.mapTimelineToSource(p, ph, sp);
            if (sp.segKind != Ds2VideoProject.SEG_VIDEO) {
                Toast.makeText(a, "Move playhead onto a video segment to freeze", Toast.LENGTH_SHORT).show();
                return;
            }
            final File srcF = sp.mediaPath != null ? new File(sp.mediaPath) : item.file;
            Toast.makeText(a, "Capturing freeze frame…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                try {
                    File dst = new File(Config.capturesDir(a), "freeze-" + System.currentTimeMillis() + ".png");
                    Ds2MediaProcessor.snapshotVideoFrame(srcF, sp.sourceMs, dst);
                    a.runOnUiThread(() -> {
                        snapUndo.run();
                        Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.imageClip(dst.getAbsolutePath(), "Freeze", 2500L);
                        int idx = Ds2VideoProject.insertSegmentAtPlayhead(p, ph, seg);
                        selSegIdx[0] = idx;
                        timeline.setSelected(Ds2TimelineView.SEL_SEG, idx);
                        timeline.invalidate();
                        glPreview.notifyParamsChanged();
                        updateHud.run();
                        nav.refreshCurrent();
                        Toast.makeText(a, "Inserted 2.5s Freeze Frame", Toast.LENGTH_SHORT).show();
                    });
                } catch (Throwable ex) {
                    a.runOnUiThread(() -> Toast.makeText(a, "Freeze failed: " + ex.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }, "ds2-quick-freeze").start();
        };

        // 1-Tap Duplicate Selected Timeline Item (Segment, FX, Text, Overlay/PIP or Audio!)
        final Runnable duplicateSelectedTimelineItem = () -> {
            glPreview.pauseVideo();
            int st = timeline.getSelectedType();
            int selId = timeline.getSelectedIndexOrId();
            if (st == Ds2TimelineView.SEL_SEG) {
                snapUndo.run();
                int ni = Ds2VideoProject.duplicateSegment(p, Math.max(0, Math.min(p.segments.size() - 1, selId)));
                if (ni >= 0) {
                    selSegIdx[0] = ni; timeline.setSelected(Ds2TimelineView.SEL_SEG, ni);
                    timeline.invalidate(); glPreview.notifyParamsChanged(); updateHud.run(); nav.refreshCurrent();
                    Toast.makeText(a, "Duplicated segment", Toast.LENGTH_SHORT).show();
                }
            } else if (st == Ds2TimelineView.SEL_FX) {
                for (Ds2VideoProject.EffectClip fx : p.fxClips) if (fx.id == selId) {
                    snapUndo.run();
                    Ds2VideoProject.EffectClip d = fx.copy();
                    d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                    p.fxClips.add(d); selFxId[0] = d.id; timeline.setSelected(Ds2TimelineView.SEL_FX, d.id);
                    timeline.invalidate(); glPreview.notifyParamsChanged(); refreshLayersCount.run(); nav.refreshCurrent();
                    Toast.makeText(a, "Duplicated FX clip", Toast.LENGTH_SHORT).show();
                    return;
                }
            } else if (st == Ds2TimelineView.SEL_TEXT) {
                for (Ds2StudioLayers.TextLayer t : p.textLayers) if (t.id == selId) {
                    snapUndo.run();
                    Ds2StudioLayers.TextLayer d = t.copy();
                    d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                    d.x = Math.min(0.92f, t.x + 0.04f); d.y = Math.min(0.92f, t.y + 0.04f);
                    p.textLayers.add(d); layerCb.selectLayer(Ds2StudioLayers.LAYER_TEXT, d.id);
                    layerCb.onCanvasDirty(); nav.refreshCurrent();
                    Toast.makeText(a, "Duplicated text layer", Toast.LENGTH_SHORT).show();
                    return;
                }
            } else if (st == Ds2TimelineView.SEL_OVERLAY) {
                for (Ds2StudioLayers.OverlayLayer o : p.overlayLayers) if (o.id == selId) {
                    snapUndo.run();
                    Ds2StudioLayers.OverlayLayer d = o.copy();
                    d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                    d.x = Math.min(0.92f, o.x + 0.04f); d.y = Math.min(0.92f, o.y + 0.04f);
                    p.overlayLayers.add(d); layerCb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, d.id);
                    layerCb.onCanvasDirty(); glPreview.notifyParamsChanged(); nav.refreshCurrent();
                    Toast.makeText(a, "Duplicated overlay", Toast.LENGTH_SHORT).show();
                    return;
                }
            } else if (st == Ds2TimelineView.SEL_AUDIO) {
                for (Ds2VideoProject.AudioClip ac : p.audioClips) if (ac.id == selId) {
                    snapUndo.run();
                    Ds2VideoProject.AudioClip d = ac.copy();
                    d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                    d.timelineStartMs = Math.min(Math.max(0L, Ds2VideoProject.totalTimelineMs(p) - 250L), ac.timelineEndMs());
                    p.audioClips.add(d); selAudioId[0] = d.id; timeline.setSelected(Ds2TimelineView.SEL_AUDIO, d.id);
                    timeline.invalidate(); glPreview.notifyParamsChanged(); refreshLayersCount.run(); nav.refreshCurrent();
                    Toast.makeText(a, "Duplicated audio track", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
        };

        refreshBottomBarRef[0] = () -> {
            final int keepLeftY = leftRailScroll.getScrollY();
            final int keepRightY = rightRailScroll.getScrollY();
            leftRailCol.removeAllViews();
            rightRailCol.removeAllViews();
            boolean open = nav.view().getVisibility() == View.VISIBLE;
            String curId = open ? nav.currentId() : "";

            // ---- LEFT SCROLLABLE RAIL: Cut, Timing & Pro Timeline Actions ----
            addSideRailBtn(k, leftRailCol, "scissors", "Split", false, false, () -> splitBtn.performClick());
            addSideRailBtn(k, leftRailCol, "trash", "Delete", false, true, deleteSelectedTimelineItem);
            addSideRailBtn(k, leftRailCol, "copy", "Copy", false, false, duplicateSelectedTimelineItem);
            addSideRailBtn(k, leftRailCol, "plus", "Add", false, false, openAddClipPicker);
            addSideRailBtn(k, leftRailCol, "volume", "Extract", false, false, () -> {
                if (extractAudioFromSelectedSegRef[0] != null) extractAudioFromSelectedSegRef[0].run();
            });
            addSideRailBtn(k, leftRailCol, "film", "Speed", "cut_segs".equals(curId), false, () -> {
                if (open && "cut_segs".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("cut", "Cut", "scissors", false),
                        new Ds2StudioNav.Node("cut_segs", "Segments & Speed", "film", true));
                showInspector.run();
            });
            addSideRailBtn(k, leftRailCol, "freeze", "Freeze", false, false, quickFreezeFrameAtPlayhead);
            addSideRailBtn(k, leftRailCol, "star", "Beat", !p.beatMarkersMs.isEmpty(), false, () -> {
                snapUndo.run();
                boolean added = Ds2VideoProject.toggleBeatMarker(p, glPreview.getPlayheadMs());
                timeline.invalidate();
                refreshBottomBarRef[0].run();
                Toast.makeText(a, added ? "Added Beat Marker at " + Ds2VideoProject.fmtTimecode(glPreview.getPlayheadMs()) : "Removed Beat Marker", Toast.LENGTH_SHORT).show();
            });
            addSideRailBtn(k, leftRailCol, "insert", "Trans", "cut_trans".equals(curId), false, () -> {
                if (open && "cut_trans".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("cut", "Cut", "scissors", false),
                        new Ds2StudioNav.Node("cut_trans", "Transitions", "sparkles", false));
                showInspector.run();
            });
            addSideRailBtn(k, leftRailCol, "range", "Range", "cut_range".equals(curId), false, () -> {
                if (open && "cut_range".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("cut", "Cut", "scissors", false),
                        new Ds2StudioNav.Node("cut_range", "Select Area", "range", false));
                showInspector.run();
            });
            addSideRailBtn(k, leftRailCol, "camera", "Snap", false, false, doSnapFrame[0]);
            addSideRailBtn(k, leftRailCol, "layers", "Tools", open && "root".equals(curId), false, () -> {
                if (open && "root".equals(curId)) { hideInspector.run(); return; }
                nav.resetToRoot();
                showInspector.run();
            });

            // ---- RIGHT SCROLLABLE RAIL: Creative, Overlays, Audio, FX, Canvas & Library ----
            addSideRailBtn(k, rightRailCol, "music", "Audio", "music_tracks".equals(curId) || "music".equals(curId), false, () -> {
                if (open && ("music_tracks".equals(curId) || "music".equals(curId))) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("music", "Audio", "music", false),
                        new Ds2StudioNav.Node("music_tracks", "Audio & Music", "music", true));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "volume", "Volume", "music_video_aud".equals(curId), false, () -> {
                if (open && "music_video_aud".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("music", "Audio", "music", false),
                        new Ds2StudioNav.Node("music_video_aud", "Video Audio", "volume", false));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "text", "Text", open && curId.startsWith("text"), false, () -> {
                if (open && curId.startsWith("text")) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false),
                        new Ds2StudioNav.Node("text_layers", "Text Layers", "layers", true));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "image", "Overlay", open && curId.startsWith("ov"), false, () -> {
                if (open && curId.startsWith("ov")) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                        new Ds2StudioNav.Node("ov_layers", "Overlays & PIP", "layers", true));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "video", "PIP", false, false, () -> {
                if (addVideoPipOverlayRef[0] != null) addVideoPipOverlayRef[0].run();
            });
            addSideRailBtn(k, rightRailCol, "sparkles", "Effects", open && curId.startsWith("fx"), false, () -> {
                if (open && curId.startsWith("fx")) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("fx", "Effects", "sparkles", false),
                        new Ds2StudioNav.Node("fx_list", "FX Clips", "sparkles", true));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "palette", "Filters", "grade_looks".equals(curId), false, () -> {
                if (open && "grade_looks".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("grade", "Grade", "palette", false),
                        new Ds2StudioNav.Node("grade_looks", "Looks & 3D LUTs", "sparkles", true));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "sun", "Adjust", "grade_tone".equals(curId), false, () -> {
                if (open && "grade_tone".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("grade", "Grade", "palette", false),
                        new Ds2StudioNav.Node("grade_tone", "Light & Color", "sun", true));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "bolt", "Pro FX", "grade_fx".equals(curId), false, () -> {
                if (open && "grade_fx".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("grade", "Grade", "palette", false),
                        new Ds2StudioNav.Node("grade_fx", "Pro Motion FX", "bolt", true));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "frames", "Canvas", "crop_canvas".equals(curId) || p.canvasAspectIdx > 0, false, () -> {
                if (open && "crop_canvas".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false),
                        new Ds2StudioNav.Node("crop_canvas", "Canvas & Blur-Fit", "frames", false));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "crop", "Crop", "crop_aspect".equals(curId), false, () -> {
                if (open && "crop_aspect".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false),
                        new Ds2StudioNav.Node("crop_aspect", "Crop & Aspect", "crop", false));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "rotate", "Rotate", "crop_rotate".equals(curId), false, () -> {
                if (open && "crop_rotate".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false),
                        new Ds2StudioNav.Node("crop_rotate", "Rotate & Flip", "rotate", false));
                showInspector.run();
            });
            addSideRailBtn(k, rightRailCol, "folder", "Library", false, false, () -> {
                if (openCustomLibraryRef[0] != null) openCustomLibraryRef[0].run();
            });

            DsGlassKit.lockScrollY(leftRailScroll, keepLeftY);
            DsGlassKit.lockScrollY(rightRailScroll, keepRightY);
        };
        refreshBottomBarRef[0].run();

        final LauncherActivity.StudioBackHandler[] backHandlerRef = new LauncherActivity.StudioBackHandler[1];
        final Runnable[] saveVideoDraftAndExitRef = new Runnable[1];

        final Runnable cleanup = () -> {
            LauncherActivity.popBackHandler(backHandlerRef[0]);
            fsHandler.removeCallbacksAndMessages(null);
            exitFsPreviewRef[0].run();
            nav.exitFullscreen();
            glPreview.releasePlayer();
            Ds2PipFrameCache.releaseAll();
            timeline.release();
            if (!unducked[0]) { unducked[0] = true; LauncherMusic.popDuck(); }
            overlayHost.removeView(root);
        };

        final Runnable requestExit = () -> {
            glPreview.pauseVideo();
            boolean hasEdits = !undoStack.isEmpty() || p.segments.size() > 1 || !p.fxClips.isEmpty()
                    || !p.textLayers.isEmpty() || !p.overlayLayers.isEmpty() || !p.audioClips.isEmpty()
                    || p.lookIdx > 0 || (p.customLutPath != null && !p.customLutPath.isEmpty())
                    || p.exposure != 0 || p.brightness != 0 || p.contrast != 100 || p.saturation != 100;
            String msg = hasEdits
                    ? "You have active edits in Video Studio. Leaving now will discard unsaved changes unless saved."
                    : "Exit Video Studio and return to Volvision Studio?";
            String saveLbl = saveVideoDraftAndExitRef[0] != null ? "Save Draft & Exit" : null;
            k.showStudioExitDialog(overlayHost, "Leave Video Studio?", msg,
                    saveLbl, saveVideoDraftAndExitRef[0],
                    hasEdits ? "Discard & Exit" : "Exit Editor", cleanup);
        };

        backHandlerRef[0] = () -> {
            int topIdx = overlayHost.getChildCount() - 1;
            if (topIdx >= 0 && overlayHost.getChildAt(topIdx) != root) {
                View topV = overlayHost.getChildAt(topIdx);
                if (!"vv_export_running".equals(topV.getTag())) overlayHost.removeViewAt(topIdx);
                return true;
            }
            if (fsPreviewOverlay[0] != null) { exitFsPreviewRef[0].run(); return true; }
            if (nav.view().getVisibility() == View.VISIBLE) {
                if (nav.popBack()) return true;
                hideInspector.run();
                return true;
            }
            requestExit.run();
            return true;
        };
        LauncherActivity.pushBackHandler(backHandlerRef[0]);

        saveVideoDraftAndExitRef[0] = () -> {
            Ds2VideoProject.syncBoundsFromSegments(p);
            activeDraftId[0] = Ds2StudioDrafts.saveVideoDraft(a, activeDraftId[0], item.file, null, p, glPreview.getPlayheadMs(), false, null);
            cleanup.run();
            Toast.makeText(a, "Saved video project to Drafts", Toast.LENGTH_SHORT).show();
            if (onSaved != null) onSaved.run();
        };

        k.clickable(closeBtn, requestExit);
        k.clickable(expBtn, () -> {
            glPreview.pauseVideo();
            Ds2VideoProject.syncBoundsFromSegments(p);
            final long curPh = glPreview.getPlayheadMs();
            Ds2StudioExportModal.showVideoExport(a, k, overlayHost, item, p, new Ds2StudioExportModal.VideoExportAction() {
                @Override public void onExportMp4(File dst) {
                    p.audioOnlyExtract = false;
                    activeDraftId[0] = Ds2StudioDrafts.saveVideoDraft(a, activeDraftId[0], item.file, null, p, curPh, true, dst.getAbsolutePath());
                    cleanup.run();
                    runVideoExportModal(a, k, overlayHost, item.file, dst, p, activeDraftId[0], onSaved);
                }
                @Override public void onExtractAudio(File dst) {
                    p.audioOnlyExtract = true;
                    if (p.audioMode == 2) p.audioMode = 1;
                    activeDraftId[0] = Ds2StudioDrafts.saveVideoDraft(a, activeDraftId[0], item.file, null, p, curPh, true, dst.getAbsolutePath());
                    cleanup.run();
                    runVideoExportModal(a, k, overlayHost, item.file, dst, p, activeDraftId[0], onSaved);
                }
            });
        });

        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        overlayHost.addView(root, new FrameLayout.LayoutParams(-1, -1));
    }

    // =========================================================================
    // ROOT TOOL MAP (Zero Stacked Pills!)
    // =========================================================================
    private static void buildRootMap(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaStore.Item item,
                                     Ds2MediaProcessor.VideoParams p, Ds2StudioNav nav, Ds2VideoPreviewView gl) {
        boolean gradeOn = p.lookIdx > 0 || p.exposure != 0 || p.brightness != 0 || p.contrast != 100
                || p.saturation != 100 || p.warmth != 0 || p.blur > 0 || p.glitch > 0 || p.vignette > 0 || p.letterbox;
        boolean cropOn = p.cropL > 0.004f || p.cropT > 0.004f || p.cropR < 0.996f || p.cropB < 0.996f
                || p.rotateDeg != 0 || p.flipH || p.flipV;

        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("cut", "scissors", "Cut & Insert", p.segments.size() + " seg · Split, Insert", p.segments.size() > 1, false,
                () -> nav.push("cut", "Cut & Insert", "scissors", false)));
        t.add(new Ds2StudioNav.ToolTile("grade", "palette", "Grade & FX", p.lookIdx > 0 ? Ds2VideoProject.VIDEO_LOOKS_V2[p.lookIdx] : "16 Looks, Tone, Glitch", gradeOn, false,
                () -> nav.push("grade", "Grade & FX", "palette", false)));
        t.add(new Ds2StudioNav.ToolTile("fx", "sparkles", "Timed FX", p.fxClips.isEmpty() ? "Apply on Range" : p.fxClips.size() + " FX clip(s)", !p.fxClips.isEmpty(), false,
                () -> nav.push("fx", "FX Clips", "sparkles", false)));
        t.add(new Ds2StudioNav.ToolTile("text", "T", "Text", p.textLayers.isEmpty() ? "Fonts, Palettes, Arc" : p.textLayers.size() + " layer(s)", !p.textLayers.isEmpty(), false,
                () -> nav.push("text", "Text", "T", false)));
        t.add(new Ds2StudioNav.ToolTile("ov", "image", "Overlays", p.overlayLayers.isEmpty() ? "Cutout BG, Stickers" : p.overlayLayers.size() + " layer(s)", !p.overlayLayers.isEmpty(), false,
                () -> nav.push("ov", "Overlays", "image", false)));
        t.add(new Ds2StudioNav.ToolTile("music", "music", "Music & SFX", p.audioClips.isEmpty() ? "Add Tracks & Mix" : p.audioClips.size() + " track(s)", !p.audioClips.isEmpty(), false,
                () -> nav.push("music", "Music", "music", false)));
        t.add(new Ds2StudioNav.ToolTile("crop", "crop", "Crop & Flip", "Aspect, Rotate, Flip", cropOn, false,
                () -> nav.push("crop", "Crop", "crop", false)));
        t.add(new Ds2StudioNav.ToolTile("snap", "camera", "Snap Frame", "Save PNG to Studio", false, false, () -> {
            Ds2VideoProject.SourcePos sp = new Ds2VideoProject.SourcePos();
            Ds2VideoProject.mapTimelineToSource(p, gl.getPlayheadMs(), sp);
            File srcF = sp.mediaPath != null ? new File(sp.mediaPath) : item.file;
            String st = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            File dst = new File(Ds2MediaStore.photosDir(a), "snap-" + st + ".png");
            new Thread(() -> {
                String err = null;
                try { Ds2MediaProcessor.snapshotVideoFrame(srcF, sp.sourceMs, dst); } catch (Throwable ex) { err = ex.getMessage(); }
                final String fe = err;
                a.runOnUiThread(() -> Toast.makeText(a, fe != null ? "Snapshot failed: " + fe : "Saved frame to Studio Photos", Toast.LENGTH_SHORT).show());
            }).start();
        }));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    // ---- CUT & INSERT SUB-MAP ----
    private static void buildCutMap(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                    Ds2StudioNav nav, long[] rangeInMs, long[] rangeOutMs) {
        boolean hasRange = rangeInMs[0] >= 0 || rangeOutMs[0] >= 0;
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("cut_segs", "film", "Segments & Speed", p.segments.size() + " seg · ms Trim", p.segments.size() > 1, true,
                () -> nav.push("cut_segs", "Segments", "film", true)));
        t.add(new Ds2StudioNav.ToolTile("cut_range", "range", "Select Area [In..Out]", hasRange ? "Area Marked" : "Cut Middle / Keep", hasRange, false,
                () -> nav.push("cut_range", "Area [In..Out]", "range", false)));
        t.add(new Ds2StudioNav.ToolTile("cut_insert", "insert", "Insert Between", "Video, Photo, Freeze, Gap", false, false,
                () -> nav.push("cut_insert", "Insert Clip", "insert", false)));
        t.add(new Ds2StudioNav.ToolTile("cut_trans", "sparkles", "Transitions", "6 Cut Transitions", false, false,
                () -> nav.push("cut_trans", "Transitions", "sparkles", false)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildCutSegments(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                         int[] selSegIdx, long srcDurMs, Ds2VideoPreviewView gl, Ds2TimelineView tl,
                                         Runnable updateHud, Runnable refresh) {
        if (selSegIdx[0] >= p.segments.size()) selSegIdx[0] = Math.max(0, p.segments.size() - 1);
        final Ds2VideoProject.Segment seg = p.segments.get(selSegIdx[0]);

        for (int i = 0; i < p.segments.size(); i++) {
            final int idx = i;
            Ds2VideoProject.Segment s = p.segments.get(i);
            String lbl = s.displayTag(i) + " · " + Ds2VideoProject.fmtTimecode(s.timelineDurationMs())
                    + (s.kind == Ds2VideoProject.SEG_VIDEO ? " (" + s.speed + "x)" : "");
            l.addView(pickRow(k, lbl, selSegIdx[0] == i, () -> {
                selSegIdx[0] = idx;
                tl.setSelected(Ds2TimelineView.SEL_SEG, idx);
                gl.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                refresh.run();
            }), k.gap(k.match(), 3));
        }

        LinearLayout acts = k.rowLayout();
        TextView spB = miniBtn(k, "Split", true, () -> {
            gl.pauseVideo();
            int ni = Ds2VideoProject.splitAtTimelineMs(p, gl.getPlayheadMs());
            if (ni < 0) Toast.makeText(a, "Move playhead inside a segment first", Toast.LENGTH_SHORT).show();
            else { selSegIdx[0] = ni; tl.setSelected(Ds2TimelineView.SEL_SEG, ni); tl.invalidate(); updateHud.run(); refresh.run(); }
        });
        Ds2StudioIcons.setLeftIcon(k, spB, "scissors", DsGlassKit.INK, 12);
        acts.addView(spB, k.weight(1));
        addGapW(acts, k, miniBtn(k, "Dup", false, () -> {
            int ni = Ds2VideoProject.duplicateSegment(p, selSegIdx[0]);
            if (ni >= 0) { selSegIdx[0] = ni; tl.setSelected(Ds2TimelineView.SEL_SEG, ni); tl.invalidate(); updateHud.run(); refresh.run(); }
        }), 4);
        addGapW(acts, k, miniBtn(k, "Delete", false, () -> {
            if (Ds2VideoProject.deleteSegment(p, selSegIdx[0])) {
                selSegIdx[0] = Math.max(0, selSegIdx[0] - 1);
                tl.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]);
                tl.invalidate(); updateHud.run(); refresh.run();
            } else Toast.makeText(a, "Cannot delete the last segment", Toast.LENGTH_SHORT).show();
        }), 4);
        l.addView(acts, k.gap(k.match(), 6));

        if (p.segments.size() > 1) {
            LinearLayout ord = k.rowLayout();
            TextView mvL = miniBtn(k, "Move Left", false, () -> {
                if (selSegIdx[0] > 0) {
                    Ds2VideoProject.Segment tmp = p.segments.remove(selSegIdx[0]);
                    selSegIdx[0]--; p.segments.add(selSegIdx[0], tmp);
                    tl.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]); tl.invalidate(); refresh.run();
                }
            });
            Ds2StudioIcons.setLeftIcon(k, mvL, "arrow_left", DsGlassKit.BONE, 12);
            ord.addView(mvL, k.weight(1));
            TextView mvR = miniBtn(k, "Move Right", false, () -> {
                if (selSegIdx[0] + 1 < p.segments.size()) {
                    Ds2VideoProject.Segment tmp = p.segments.remove(selSegIdx[0]);
                    selSegIdx[0]++; p.segments.add(selSegIdx[0], tmp);
                    tl.setSelected(Ds2TimelineView.SEL_SEG, selSegIdx[0]); tl.invalidate(); refresh.run();
                }
            });
            Ds2StudioIcons.setRightIcon(k, mvR, "arrow_right", DsGlassKit.BONE, 12);
            addGapW(ord, k, mvR, 5);
            l.addView(ord, k.gap(k.match(), 5));
        }

        l.addView(k.section("Selected " + seg.displayTag(selSegIdx[0])));
        if (seg.kind == Ds2VideoProject.SEG_VIDEO) {
            long maxSrc = seg.mediaDurationMs > 0 ? seg.mediaDurationMs : srcDurMs;
            l.addView(k.studioSlider("Speed", 25, 400, Math.round(seg.speed * 100f), 100,
                    v -> String.format(Locale.ROOT, "%.2fx", v / 100f), v -> {
                        seg.speed = v / 100f; gl.notifyParamsChanged(); tl.invalidate(); updateHud.run();
                    }));
            l.addView(k.studioSlider("Segment Volume", 0, 200, seg.volume, 100, DsGlassKit.PERCENT, v -> {
                seg.volume = v; gl.notifyParamsChanged();
            }));
            l.addView(k.row("Mute Segment", null, k.toggle(seg.muted, on -> {
                seg.muted = on == 1; gl.notifyParamsChanged(); tl.invalidate();
            })));
            l.addView(Ds2SmoothSlider.timeMs(a, k, "Trim In (ms)", 0L, Math.max(200L, maxSrc - 100L), seg.startMs, 0L, ms -> {
                seg.startMs = Math.min(seg.endMs - 100L, ms);
                Ds2VideoProject.syncBoundsFromSegments(p);
                gl.notifyParamsChanged(); tl.invalidate(); updateHud.run();
            }));
            l.addView(Ds2SmoothSlider.timeMs(a, k, "Trim Out (ms)", 100L, maxSrc, seg.endMs, maxSrc, ms -> {
                seg.endMs = Math.max(seg.startMs + 100L, Math.min(maxSrc, ms));
                Ds2VideoProject.syncBoundsFromSegments(p);
                gl.notifyParamsChanged(); tl.invalidate(); updateHud.run();
            }));
        } else {
            l.addView(Ds2SmoothSlider.timeMs(a, k, "Display Duration (ms)", 250L, 30_000L, seg.endMs, 2500L, ms -> {
                seg.startMs = 0L; seg.endMs = Math.max(250L, ms);
                Ds2VideoProject.syncBoundsFromSegments(p);
                gl.notifyParamsChanged(); tl.invalidate(); updateHud.run();
            }));
        }
    }

    private static void buildCutRangePanel(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                           long[] rangeInMs, long[] rangeOutMs, int[] selSegIdx,
                                           Ds2VideoPreviewView gl, Ds2TimelineView tl,
                                           Runnable updateRangeBar, Runnable updateHud, Runnable refresh) {
        long tot = Ds2VideoProject.totalTimelineMs(p);
        l.addView(k.note("Scrub to any exact millisecond and mark [In .. Out] to ripple-cut out a middle section or keep only that area.", 2));

        LinearLayout mk = k.rowLayout();
        mk.addView(miniBtn(k, "Mark [In Here", true, () -> {
            rangeInMs[0] = gl.getPlayheadMs(); updateRangeBar.run(); refresh.run();
        }), k.weight(1));
        addGapW(mk, k, miniBtn(k, "Mark Out] Here", true, () -> {
            rangeOutMs[0] = gl.getPlayheadMs(); updateRangeBar.run(); refresh.run();
        }), 5);
        l.addView(mk, k.gap(k.match(), 6));

        long curIn = rangeInMs[0] >= 0 ? rangeInMs[0] : 0L;
        long curOut = rangeOutMs[0] >= 0 ? rangeOutMs[0] : tot;
        l.addView(Ds2SmoothSlider.timeMs(a, k, "Area Start [In (ms)", 0L, Math.max(200L, tot - 100L), curIn, 0L, ms -> {
            rangeInMs[0] = ms;
            if (rangeOutMs[0] < 0) rangeOutMs[0] = tot;
            gl.seekTimelineMs(ms); updateRangeBar.run();
        }));
        l.addView(Ds2SmoothSlider.timeMs(a, k, "Area End Out] (ms)", 100L, tot, curOut, tot, ms -> {
            rangeOutMs[0] = ms;
            if (rangeInMs[0] < 0) rangeInMs[0] = 0L;
            gl.seekTimelineMs(ms); updateRangeBar.run();
        }));

        if (rangeInMs[0] >= 0 && rangeOutMs[0] >= 0) {
            LinearLayout acts = k.rowLayout();
            TextView rcBtn = miniBtn(k, "Ripple Cut Area", true, () -> {
                gl.pauseVideo();
                if (Ds2VideoProject.rippleDeleteRange(p, rangeInMs[0], rangeOutMs[0])) {
                    rangeInMs[0] = -1L; rangeOutMs[0] = -1L;
                    selSegIdx[0] = Math.min(selSegIdx[0], p.segments.size() - 1);
                    gl.seekTimelineMs(Math.min(gl.getPlayheadMs(), Ds2VideoProject.totalTimelineMs(p)));
                    updateRangeBar.run(); updateHud.run(); tl.invalidate(); refresh.run();
                    Toast.makeText(a, "Removed selected area cleanly", Toast.LENGTH_SHORT).show();
                } else Toast.makeText(a, "Cannot cut the entire video", Toast.LENGTH_SHORT).show();
            });
            Ds2StudioIcons.setLeftIcon(k, rcBtn, "scissors", DsGlassKit.INK, 12);
            acts.addView(rcBtn, k.weight(1));
            addGapW(acts, k, miniBtn(k, "Keep Only Area", false, () -> {
                gl.pauseVideo();
                if (Ds2VideoProject.keepOnlyRange(p, rangeInMs[0], rangeOutMs[0])) {
                    rangeInMs[0] = -1L; rangeOutMs[0] = -1L; selSegIdx[0] = 0;
                    gl.seekTimelineMs(0L);
                    updateRangeBar.run(); updateHud.run(); tl.invalidate(); refresh.run();
                }
            }), 5);
            l.addView(acts, k.gap(k.match(), 8));
        }
    }

    private static void buildInsertBetweenPanel(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l,
                                                Ds2MediaStore.Item mainItem, Ds2MediaProcessor.VideoParams p,
                                                int[] selSegIdx, Ds2VideoPreviewView gl, Ds2TimelineView tl,
                                                Runnable updateHud, Runnable refresh) {
        l.addView(k.note("Inserts at exact playhead (" + Ds2VideoProject.fmtTimecode(gl.getPlayheadMs())
                + ") — automatically splits the current clip cleanly if playhead is in the middle!", 2));

        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("ins_vid", "video", "Insert Video Clip", "From Gallery or Studio", false, false, () -> {
            gl.pauseVideo();
            Ds2MediaPickerModal.open(a, k, host, Ds2MediaPickerModal.MODE_VIDEO, "Insert Video Clip", (file, name) -> {
                Ds2MediaStore.VideoMeta vm = Ds2MediaStore.videoMeta(file);
                long dur = Math.max(500L, vm.durationMs);
                Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.videoClip(file.getAbsolutePath(), name, dur);
                int idx = Ds2VideoProject.insertSegmentAtPlayhead(p, gl.getPlayheadMs(), seg);
                if (idx >= 0) {
                    selSegIdx[0] = idx; tl.setSelected(Ds2TimelineView.SEL_SEG, idx);
                    gl.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                    tl.invalidate(); updateHud.run(); refresh.run();
                    Toast.makeText(a, "Inserted video clip at Segment " + (idx + 1), Toast.LENGTH_SHORT).show();
                }
            });
        }));
        t.add(new Ds2StudioNav.ToolTile("ins_img", "image", "Insert Photo (2.5s)", "From Gallery or Studio", false, false, () -> {
            gl.pauseVideo();
            Ds2MediaPickerModal.open(a, k, host, Ds2MediaPickerModal.MODE_IMAGE, "Insert Photo into Timeline", (file, name) -> {
                Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.imageClip(file.getAbsolutePath(), name, 2500L);
                int idx = Ds2VideoProject.insertSegmentAtPlayhead(p, gl.getPlayheadMs(), seg);
                if (idx >= 0) {
                    selSegIdx[0] = idx; tl.setSelected(Ds2TimelineView.SEL_SEG, idx);
                    gl.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                    tl.invalidate(); updateHud.run(); refresh.run();
                    Toast.makeText(a, "Inserted photo at Segment " + (idx + 1), Toast.LENGTH_SHORT).show();
                }
            });
        }));
        t.add(new Ds2StudioNav.ToolTile("ins_freeze", "freeze", "Freeze Frame (2.0s)", "Pause current moment", false, false, () -> {
            gl.pauseVideo();
            Ds2VideoProject.SourcePos sp = new Ds2VideoProject.SourcePos();
            Ds2VideoProject.mapTimelineToSource(p, gl.getPlayheadMs(), sp);
            File srcF = sp.mediaPath != null ? new File(sp.mediaPath) : mainItem.file;
            File dir = new File(a.getCacheDir(), "studio_freeze");
            if (!dir.isDirectory()) dir.mkdirs();
            File dst = new File(dir, "freeze_" + System.currentTimeMillis() + ".png");
            Toast.makeText(a, "Creating freeze frame…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                try {
                    Ds2MediaProcessor.snapshotVideoFrame(srcF, sp.sourceMs, dst);
                    a.runOnUiThread(() -> {
                        Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.imageClip(dst.getAbsolutePath(), "Freeze", 2000L);
                        int idx = Ds2VideoProject.insertSegmentAtPlayhead(p, gl.getPlayheadMs(), seg);
                        if (idx >= 0) {
                            selSegIdx[0] = idx; tl.setSelected(Ds2TimelineView.SEL_SEG, idx);
                            gl.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                            tl.invalidate(); updateHud.run(); refresh.run();
                        }
                    });
                } catch (Throwable ex) {
                    a.runOnUiThread(() -> Toast.makeText(a, "Freeze failed: " + ex.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        }));
        t.add(new Ds2StudioNav.ToolTile("ins_gap", "gap", "Insert Black Gap", "1.5s Title / Pause", false, false, () -> {
            gl.pauseVideo();
            Ds2VideoProject.Segment seg = Ds2VideoProject.Segment.gapClip(1500L, 0xFF000000);
            int idx = Ds2VideoProject.insertSegmentAtPlayhead(p, gl.getPlayheadMs(), seg);
            if (idx >= 0) {
                selSegIdx[0] = idx; tl.setSelected(Ds2TimelineView.SEL_SEG, idx);
                gl.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, idx));
                tl.invalidate(); updateHud.run(); refresh.run();
            }
        }));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildTransitionsPanel(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                              int[] selSegIdx, Ds2VideoPreviewView gl, Ds2TimelineView tl, Runnable refresh) {
        if (selSegIdx[0] >= p.segments.size()) selSegIdx[0] = Math.max(0, p.segments.size() - 1);
        final Ds2VideoProject.Segment seg = p.segments.get(selSegIdx[0]);
        l.addView(k.section("Entrance Transition for Segment " + (selSegIdx[0] + 1)));
        for (int i = 0; i < Ds2VideoProject.TRANSITION_NAMES.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2VideoProject.TRANSITION_NAMES[i], seg.transitionIn == i, () -> {
                seg.transitionIn = idx;
                gl.seekTimelineMs(Ds2VideoProject.segmentStartOnTimeline(p, selSegIdx[0]));
                gl.notifyParamsChanged(); tl.invalidate(); refresh.run();
            }), k.gap(k.match(), 3));
        }
        if (seg.transitionIn > 0) {
            l.addView(k.studioSlider("Transition Duration", 150, 1500, seg.transitionMs, 400,
                    v -> String.format(Locale.ROOT, "%.2fs", v / 1000f), v -> { seg.transitionMs = v; gl.notifyParamsChanged(); }));
        }
    }

    // ---- GRADE & FX ----
    private static void buildGradeMap(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p, Ds2StudioNav nav) {
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("grade_looks", "sparkles", "16 GPU Looks", Ds2VideoProject.VIDEO_LOOKS_V2[p.lookIdx], p.lookIdx > 0, true,
                () -> nav.push("grade_looks", "16 Looks", "sparkles", true)));
        t.add(new Ds2StudioNav.ToolTile("grade_tone", "sun", "Light & Color", "Exp, Contrast, Sat, Temp",
                p.exposure != 0 || p.brightness != 0 || p.contrast != 100 || p.saturation != 100 || p.warmth != 0, true,
                () -> nav.push("grade_tone", "Light & Color", "sun", true)));
        t.add(new Ds2StudioNav.ToolTile("grade_fx", "bolt", "Lens & Glitch FX", "Blur, VHS, Grain, Letterbox",
                p.sharpen > 0 || p.blur > 0 || p.vignette > 0 || p.grain > 0 || p.glitch > 0 || p.letterbox, true,
                () -> nav.push("grade_fx", "Lens & FX", "bolt", true)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildGradeLooks(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l,
                                        Ds2MediaProcessor.VideoParams p, Ds2VideoPreviewView gl,
                                        Runnable snapUndo, Runnable refresh, Runnable onOpenLibrary) {
        LinearLayout topL = k.rowLayout();
        topL.addView(k.button("3D LUTs / Library", true, onOpenLibrary), k.weight(1));
        addGapW(topL, k, k.button("Save Preset", false, () ->
                Ds2CustomLibrary.promptSavePresetName(a, "Save Video Look Preset", nm -> {
                    Ds2CustomLibrary.savePreset(a, "video", Ds2CustomLibrary.encodeVideoPreset(nm, p));
                    Toast.makeText(a, "Saved Video Preset: " + nm, Toast.LENGTH_SHORT).show();
                })), 5);
        l.addView(topL, k.match());
        if (p.customLutPath != null && !p.customLutPath.isEmpty()) {
            l.addView(k.studioSlider("3D LUT: " + Ds2CustomLibrary.niceName(new File(p.customLutPath)), 0, 100, p.customLutIntensity, 100, DsGlassKit.PERCENT,
                    v -> { p.customLutIntensity = v; gl.notifyParamsChanged(); }));
            l.addView(k.button("Clear Custom .cube LUT", false, () -> {
                snapUndo.run(); p.customLutPath = null; gl.notifyParamsChanged(); refresh.run();
            }), k.gap(k.match(), 4));
        }
        l.addView(k.button("Reset All Looks, LUT & FX", false, () -> {
            snapUndo.run();
            p.lookIdx = 0; p.customLutPath = null; p.exposure = 0; p.brightness = 0; p.contrast = 100;
            p.saturation = 100; p.warmth = 0; p.tint = 0; p.fade = 0; p.vignette = 0; p.sharpen = 0;
            p.blur = 0; p.grain = 0; p.chromaAb = 0; p.scanlines = 0; p.glitch = 0; p.pixelate = 0;
            p.beatShake = 0; p.zoomPulse = 0; p.flashPulse = 0; p.prism = 0; p.filmBurn = 0; p.dreamyGlow = 0; p.radialBlur = 0;
            p.invert = false; p.letterbox = false;
            gl.notifyParamsChanged(); refresh.run();
            Toast.makeText(a, "Reset all looks & FX", Toast.LENGTH_SHORT).show();
        }), k.gap(k.match(), 4));
        l.addView(k.section("16 Built-In GPU Looks"));
        for (int i = 0; i < Ds2VideoProject.VIDEO_LOOKS_V2.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2VideoProject.VIDEO_LOOKS_V2[i], p.lookIdx == i, () -> {
                snapUndo.run(); p.lookIdx = idx; gl.notifyParamsChanged(); refresh.run();
            }), k.gap(k.match(), 3));
        }
    }

    private static void buildGradeTone(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p, Ds2VideoPreviewView gl) {
        l.addView(k.studioSlider("Exposure", -50, 50, p.exposure, 0, signedFmt(""), v -> { p.exposure = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Brightness", -50, 50, p.brightness, 0, signedFmt(""), v -> { p.brightness = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Contrast", 50, 180, p.contrast, 100, DsGlassKit.PERCENT, v -> { p.contrast = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Saturation", 0, 200, p.saturation, 100, DsGlassKit.PERCENT, v -> { p.saturation = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Warmth / Temp", -50, 50, p.warmth, 0, signedFmt(""), v -> { p.warmth = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Tint", -50, 50, p.tint, 0, signedFmt(""), v -> { p.tint = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Matte Fade", 0, 100, p.fade, 0, DsGlassKit.PERCENT, v -> { p.fade = v; gl.notifyParamsChanged(); }));
    }

    private static void buildGradeFx(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p, Ds2VideoPreviewView gl) {
        l.addView(k.studioSlider("Sharpen", 0, 100, p.sharpen, 0, DsGlassKit.PERCENT, v -> { p.sharpen = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Soft Blur", 0, 100, p.blur, 0, DsGlassKit.PERCENT, v -> { p.blur = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Vignette", 0, 100, p.vignette, 0, DsGlassKit.PERCENT, v -> { p.vignette = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Film Grain", 0, 100, p.grain, 0, DsGlassKit.PERCENT, v -> { p.grain = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Chromatic Aberration", 0, 100, p.chromaAb, 0, DsGlassKit.PERCENT, v -> { p.chromaAb = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("CRT Scanlines", 0, 100, p.scanlines, 0, DsGlassKit.PERCENT, v -> { p.scanlines = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("VHS Glitch", 0, 100, p.glitch, 0, DsGlassKit.PERCENT, v -> { p.glitch = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Pixelate / Mosaic", 0, 100, p.pixelate, 0, DsGlassKit.PERCENT, v -> { p.pixelate = v; gl.notifyParamsChanged(); }));
        l.addView(k.section("Pro Motion & Cinema FX"));
        l.addView(k.studioSlider("Beat Shake", 0, 100, p.beatShake, 0, DsGlassKit.PERCENT, v -> { p.beatShake = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Zoom Pulse", 0, 100, p.zoomPulse, 0, DsGlassKit.PERCENT, v -> { p.zoomPulse = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Flash Pulse", 0, 100, p.flashPulse, 0, DsGlassKit.PERCENT, v -> { p.flashPulse = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Prism Split", 0, 100, p.prism, 0, DsGlassKit.PERCENT, v -> { p.prism = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Film Burn", 0, 100, p.filmBurn, 0, DsGlassKit.PERCENT, v -> { p.filmBurn = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Dreamy Glow", 0, 100, p.dreamyGlow, 0, DsGlassKit.PERCENT, v -> { p.dreamyGlow = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Radial Zoom Blur", 0, 100, p.radialBlur, 0, DsGlassKit.PERCENT, v -> { p.radialBlur = v; gl.notifyParamsChanged(); }));
        l.addView(k.row("Invert Colors", null, k.toggle(p.invert, on -> { p.invert = on == 1; gl.notifyParamsChanged(); })));
        l.addView(k.row("2.35:1 Cinema Letterbox", null, k.toggle(p.letterbox, on -> { p.letterbox = on == 1; gl.notifyParamsChanged(); })));
    }

    // ---- TIMED FX CLIPS ----
    private static void buildFxMap(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p, int[] selFxId,
                                   long[] rangeInMs, long[] rangeOutMs, Ds2VideoPreviewView gl, Ds2TimelineView tl,
                                   Ds2StudioNav nav, Runnable refreshLayersCount) {
        l.addView(k.button("+ Add Timed FX Clip at Playhead", true, () -> {
            long tot = Ds2VideoProject.totalTimelineMs(p);
            long s, e;
            if (rangeInMs[0] >= 0 && rangeOutMs[0] >= 0 && Math.abs(rangeOutMs[0] - rangeInMs[0]) >= 150L) {
                s = Math.min(rangeInMs[0], rangeOutMs[0]); e = Math.max(rangeInMs[0], rangeOutMs[0]);
            } else {
                s = gl.getPlayheadMs();
                e = Math.min(tot, s + Math.min(3000L, Math.max(800L, tot / 3)));
                if (e <= s + 200L) { s = Math.max(0L, tot - 1500L); e = tot; }
            }
            Ds2VideoProject.EffectClip fx = new Ds2VideoProject.EffectClip("FX #" + (p.fxClips.size() + 1), s, e);
            fx.lookIdx = 2;
            p.fxClips.add(fx);
            selFxId[0] = fx.id;
            tl.setSelected(Ds2TimelineView.SEL_FX, fx.id);
            gl.notifyParamsChanged(); tl.invalidate(); refreshLayersCount.run();
            nav.push("fx_tone", "Clip Look & Tone", "palette", true);
        }), k.match());

        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("fx_list", "layers", "Timing & Clips", p.fxClips.size() + " FX clip(s)", !p.fxClips.isEmpty(), false,
                () -> nav.push("fx_list", "Manage FX", "layers", false)));
        t.add(new Ds2StudioNav.ToolTile("fx_tone", "palette", "Clip Look & Tone", "16 Looks & Color", false, true,
                () -> nav.push("fx_tone", "Clip Look & Tone", "palette", true)));
        t.add(new Ds2StudioNav.ToolTile("fx_style", "bolt", "Clip Blur & Glitch", "Blur, VHS, Scanlines", false, true,
                () -> nav.push("fx_style", "Clip FX", "bolt", true)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildFxListPanel(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                         int[] selFxId, Ds2VideoPreviewView gl, Ds2TimelineView tl,
                                         Runnable refreshLayersCount, Runnable refresh) {
        if (p.fxClips.isEmpty()) {
            l.addView(k.note("No timed FX clips yet. Go back to FX Clips and add one.", 8));
            return;
        }
        Ds2VideoProject.EffectClip active = findFx(p.fxClips, selFxId[0]);
        if (active == null) { active = p.fxClips.get(p.fxClips.size() - 1); selFxId[0] = active.id; }
        long totMs = Ds2VideoProject.totalTimelineMs(p);

        for (int i = 0; i < p.fxClips.size(); i++) {
            final int idx = i;
            final Ds2VideoProject.EffectClip fx = p.fxClips.get(i);
            boolean on = active.id == fx.id;
            LinearLayout row = k.rowLayout();
            row.setPadding(k.dp(8), k.dp(6), k.dp(8), k.dp(6));
            row.setBackground(on ? k.fill(0x329E6BFF, 10) : k.fill(0x16FFFFFF, 10));
            TextView tv = k.text(fx.name + " · " + Ds2VideoProject.fmtTimecode(fx.startMs) + "–" + Ds2VideoProject.fmtTimecode(fx.endMs),
                    11.5f, on ? 2 : 1, on ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
            tv.setSingleLine(true); tv.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(tv, k.weight(1));
            addGap(row, k, miniBtn(k, "Del", false, () -> {
                p.fxClips.remove(idx); selFxId[0] = -1; gl.notifyParamsChanged(); tl.invalidate(); refreshLayersCount.run(); refresh.run();
            }), 4);
            k.clickable(row, () -> { selFxId[0] = fx.id; tl.setSelected(Ds2TimelineView.SEL_FX, fx.id); gl.seekTimelineMs(fx.startMs + 40L); refresh.run(); });
            l.addView(row, k.gap(k.match(), 3));
        }

        final Ds2VideoProject.EffectClip fx = active;
        l.addView(k.section("Millisecond Timing (" + fx.name + ")"));
        l.addView(Ds2SmoothSlider.timeMs(a, k, "FX Start (ms)", 0L, Math.max(200L, totMs - 100L), fx.startMs, 0L, ms -> {
            fx.startMs = Math.min(fx.endMs - 100L, ms); gl.notifyParamsChanged(); tl.invalidate();
        }));
        l.addView(Ds2SmoothSlider.timeMs(a, k, "FX End (ms)", 100L, totMs, fx.endMs, totMs, ms -> {
            fx.endMs = Math.max(fx.startMs + 100L, Math.min(totMs, ms)); gl.notifyParamsChanged(); tl.invalidate();
        }));
        l.addView(k.studioSlider("Intensity", 0, 100, fx.intensity, 100, DsGlassKit.PERCENT, v -> { fx.intensity = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Fade In/Out", 0, 1000, fx.fadeMs, 250, v -> v + "ms", v -> { fx.fadeMs = v; gl.notifyParamsChanged(); }));
    }

    private static void buildFxTonePanel(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p, int[] selFxId,
                                         Ds2VideoPreviewView gl, Ds2TimelineView tl, Runnable refresh) {
        Ds2VideoProject.EffectClip fx = findFx(p.fxClips, selFxId[0]);
        if (fx == null && !p.fxClips.isEmpty()) { fx = p.fxClips.get(p.fxClips.size() - 1); selFxId[0] = fx.id; }
        if (fx == null) { l.addView(k.note("Add an FX Clip first.", 8)); return; }
        final Ds2VideoProject.EffectClip aFx = fx;
        for (int i = 0; i < Ds2VideoProject.VIDEO_LOOKS_V2.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2VideoProject.VIDEO_LOOKS_V2[i], aFx.lookIdx == i, () -> {
                aFx.lookIdx = idx; aFx.name = idx > 0 ? Ds2VideoProject.VIDEO_LOOKS_V2[idx] : "Custom FX";
                gl.notifyParamsChanged(); tl.invalidate(); refresh.run();
            }), k.gap(k.match(), 3));
        }
        l.addView(k.studioSlider("Exposure", -50, 50, aFx.exposure, 0, signedFmt(""), v -> { aFx.exposure = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Contrast", 50, 180, aFx.contrast, 100, DsGlassKit.PERCENT, v -> { aFx.contrast = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Saturation", 0, 200, aFx.saturation, 100, DsGlassKit.PERCENT, v -> { aFx.saturation = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Warmth", -50, 50, aFx.warmth, 0, signedFmt(""), v -> { aFx.warmth = v; gl.notifyParamsChanged(); }));
    }

    private static void buildFxStylePanel(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p, int[] selFxId, Ds2VideoPreviewView gl) {
        Ds2VideoProject.EffectClip fx = findFx(p.fxClips, selFxId[0]);
        if (fx == null && !p.fxClips.isEmpty()) { fx = p.fxClips.get(p.fxClips.size() - 1); selFxId[0] = fx.id; }
        if (fx == null) { l.addView(k.note("Add an FX Clip first.", 8)); return; }
        final Ds2VideoProject.EffectClip aFx = fx;
        l.addView(k.studioSlider("Soft Blur", 0, 100, aFx.blur, 0, DsGlassKit.PERCENT, v -> { aFx.blur = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Sharpen", 0, 100, aFx.sharpen, 0, DsGlassKit.PERCENT, v -> { aFx.sharpen = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("VHS Glitch", 0, 100, aFx.glitch, 0, DsGlassKit.PERCENT, v -> { aFx.glitch = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("CRT Scanlines", 0, 100, aFx.scanlines, 0, DsGlassKit.PERCENT, v -> { aFx.scanlines = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Chromatic Ab", 0, 100, aFx.chromaAb, 0, DsGlassKit.PERCENT, v -> { aFx.chromaAb = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Pixelate", 0, 100, aFx.pixelate, 0, DsGlassKit.PERCENT, v -> { aFx.pixelate = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Vignette", 0, 100, aFx.vignette, 0, DsGlassKit.PERCENT, v -> { aFx.vignette = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Film Grain", 0, 100, aFx.grain, 0, DsGlassKit.PERCENT, v -> { aFx.grain = v; gl.notifyParamsChanged(); }));
        l.addView(k.section("Timed Pro Motion & Cinema FX"));
        l.addView(k.studioSlider("Beat Shake", 0, 100, aFx.beatShake, 0, DsGlassKit.PERCENT, v -> { aFx.beatShake = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Zoom Pulse", 0, 100, aFx.zoomPulse, 0, DsGlassKit.PERCENT, v -> { aFx.zoomPulse = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Flash Pulse", 0, 100, aFx.flashPulse, 0, DsGlassKit.PERCENT, v -> { aFx.flashPulse = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Prism Split", 0, 100, aFx.prism, 0, DsGlassKit.PERCENT, v -> { aFx.prism = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Film Burn", 0, 100, aFx.filmBurn, 0, DsGlassKit.PERCENT, v -> { aFx.filmBurn = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Dreamy Glow", 0, 100, aFx.dreamyGlow, 0, DsGlassKit.PERCENT, v -> { aFx.dreamyGlow = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Radial Zoom Blur", 0, 100, aFx.radialBlur, 0, DsGlassKit.PERCENT, v -> { aFx.radialBlur = v; gl.notifyParamsChanged(); }));
        l.addView(k.row("Invert Colors", null, k.toggle(aFx.invert, on -> { aFx.invert = on == 1; gl.notifyParamsChanged(); })));
    }

    // ---- TIMED TEXT & OVERLAYS (with Millisecond Placement!) ----
    private static void buildTextMap(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                     Ds2StudioNav nav, Ds2StudioLayerPanels.Callbacks cb) {
        l.addView(k.button("+ Add Timed Text Here", true, () -> {
            Ds2StudioLayers.TextLayer nt = new Ds2StudioLayers.TextLayer();
            nt.text = "VOLVISION";
            p.textLayers.add(nt);
            cb.selectLayer(Ds2StudioLayers.LAYER_TEXT, nt.id);
            cb.onCanvasDirty();
            nav.push("text_font", "Font & Layout", "Aa", true);
            Ds2StudioLayerPanels.promptEditText(a, nt, cb);
        }), k.match());

        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("text_layers", "layers", "Timing & Layers", p.textLayers.size() + " text layer(s)", !p.textLayers.isEmpty(), false,
                () -> nav.push("text_layers", "Timing & Layers", "layers", false)));
        t.add(new Ds2StudioNav.ToolTile("text_font", "Aa", "Font & Layout", "16 Fonts, Curve, Align", false, true,
                () -> nav.push("text_font", "Font & Layout", "Aa", true)));
        t.add(new Ds2StudioNav.ToolTile("text_color", "palette", "Color & Palettes", "8 Palettes, Gradients", false, true,
                () -> nav.push("text_color", "Color & Palettes", "palette", true)));
        t.add(new Ds2StudioNav.ToolTile("text_style", "sparkles", "Stroke, Glow & Box", "Outline, Neon, Ribbon", false, true,
                () -> nav.push("text_style", "Stroke & Glow", "sparkles", true)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildTimedTextSection(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                              int st, int[] paletteIdx, Ds2VideoPreviewView gl, Ds2StudioLayerPanels.Callbacks cb) {
        Ds2StudioLayers.TextLayer active = Ds2StudioLayerPanels.activeText(p.textLayers, cb.selectedKind(), cb.selectedId());
        if (active != null && st == 0) {
            long tot = Ds2VideoProject.totalTimelineMs(p);
            long curEnd = Math.min(tot, active.endMs);
            l.addView(k.section("Millisecond Text Placement"));
            l.addView(Ds2SmoothSlider.timeMs(a, k, "Start Time (ms)", 0L, Math.max(200L, tot - 100L), active.startMs, 0L, ms -> {
                active.startMs = Math.min(Math.min(tot, active.endMs) - 100L, ms); cb.onCanvasDirty();
            }));
            l.addView(Ds2SmoothSlider.timeMs(a, k, "End Time (ms)", 100L, tot, curEnd, tot, ms -> {
                active.endMs = Math.max(active.startMs + 100L, Math.min(tot, ms)); cb.onCanvasDirty();
            }));
            LinearLayout tm = k.rowLayout();
            tm.addView(miniBtn(k, "In = Playhead", false, () -> { active.startMs = Math.min(curEnd - 150L, gl.getPlayheadMs()); cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.weight(1));
            addGapW(tm, k, miniBtn(k, "Out = Playhead", false, () -> { active.endMs = Math.max(active.startMs + 150L, gl.getPlayheadMs()); cb.onCanvasDirty(); cb.onRebuildPanel(); }), 4);
            addGapW(tm, k, miniBtn(k, "Full Video", false, () -> { active.startMs = 0L; active.endMs = tot; cb.onCanvasDirty(); cb.onRebuildPanel(); }), 4);
            l.addView(tm, k.gap(k.match(), 4));
            l.addView(k.section("Text Entrance / Exit Animation"));
            LinearLayout anRow = k.rowLayout();
            anRow.addView(miniBtn(k, "In: " + Ds2StudioLayers.ANIM_NAMES[Math.max(0, Math.min(Ds2StudioLayers.ANIM_NAMES.length - 1, active.animIn))], active.animIn > 0, () -> {
                cb.snapUndo(); active.animIn = (active.animIn + 1) % Ds2StudioLayers.ANIM_NAMES.length; cb.onCanvasDirty(); cb.onRebuildPanel();
            }), k.weight(1));
            addGapW(anRow, k, miniBtn(k, "Out: " + Ds2StudioLayers.ANIM_NAMES[Math.max(0, Math.min(Ds2StudioLayers.ANIM_NAMES.length - 1, active.animOut))], active.animOut > 0, () -> {
                cb.snapUndo(); active.animOut = (active.animOut + 1) % Ds2StudioLayers.ANIM_NAMES.length; cb.onCanvasDirty(); cb.onRebuildPanel();
            }), 4);
            l.addView(anRow, k.gap(k.match(), 4));
        }
        Ds2StudioLayerPanels.buildTextSubTabList(a, k, l, p.textLayers, st, paletteIdx, cb);
    }

    private static void buildOverlayMap(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l,
                                        Ds2MediaProcessor.VideoParams p, Ds2StudioNav nav, Ds2StudioLayerPanels.Callbacks cb,
                                        Runnable onAddVideoPip) {
        LinearLayout addRow = k.rowLayout();
        addRow.addView(k.button("+ Image Overlay", true, () -> {
            Ds2MediaPickerModal.open(a, k, host, Ds2MediaPickerModal.MODE_IMAGE, "Pick Image Overlay", (file, name) -> {
                cb.snapUndo();
                Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                nl.name = name; nl.imagePath = file.getAbsolutePath();
                p.overlayLayers.add(nl);
                cb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                cb.onCanvasDirty();
                nav.refreshCurrent();
            });
        }), k.weight(1));
        addGapW(addRow, k, k.button("+ Video PIP", false, onAddVideoPip), 5);
        l.addView(addRow, k.match());

        Ds2StudioLayers.OverlayLayer activeOv = Ds2StudioLayerPanels.activeOverlay(p.overlayLayers, cb.selectedKind(), cb.selectedId());
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("ov_layers", "layers", "Timing & Layers", p.overlayLayers.size() + " overlay(s)", !p.overlayLayers.isEmpty(), false,
                () -> nav.push("ov_layers", "Timing & Layers", "layers", false)));
        t.add(new Ds2StudioNav.ToolTile("ov_bg", "scissors", "Auto Remove BG", "Smart Cutout, Chroma", activeOv != null && activeOv.bgMode > 0, true,
                () -> nav.push("ov_bg", "Auto Remove BG", "scissors", true)));
        t.add(new Ds2StudioNav.ToolTile("ov_ws", "brush", "Crop & Zoom Brush", "Full-Screen Workshop", activeOv != null && activeOv.hasCrop(), false, () -> {
            Ds2StudioLayers.OverlayLayer curOv = Ds2StudioLayerPanels.activeOverlay(p.overlayLayers, cb.selectedKind(), cb.selectedId());
            if (curOv == null || curOv.isSticker) Toast.makeText(a, "Select an image overlay first", Toast.LENGTH_SHORT).show();
            else Ds2OverlayWorkshopModal.open(a, k, host, curOv, 0, () -> { cb.onCanvasDirty(); cb.onRebuildPanel(); });
        }));
        t.add(new Ds2StudioNav.ToolTile("ov_blend", "clarity", "Blend, Mask & FX", "Masks, Outline, Grade", activeOv != null && (activeOv.maskShape > 0 || activeOv.hasAdjustments()), true,
                () -> nav.push("ov_blend", "Blend & Adjust", "clarity", true)));
        t.add(new Ds2StudioNav.ToolTile("ov_stickers", "star", "16 Stickers", "Vector Shapes & Icons", false, true,
                () -> nav.push("ov_stickers", "16 Stickers", "star", true)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildTimedOverlaySection(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l,
                                                 Ds2MediaProcessor.VideoParams p, int st, int[] paletteIdx,
                                                 Ds2VideoPreviewView gl, Ds2TimelineView tl, Ds2StudioLayerPanels.Callbacks cb) {
        Ds2StudioLayers.OverlayLayer active = Ds2StudioLayerPanels.activeOverlay(p.overlayLayers, cb.selectedKind(), cb.selectedId());
        if (active != null && st == 0) {
            long tot = Ds2VideoProject.totalTimelineMs(p);
            long curEnd = Math.min(tot, active.endMs);
            l.addView(k.section(active.isVideo ? "Video Overlay (PIP) Timing & Audio" : "Millisecond Overlay Placement"));
            l.addView(Ds2SmoothSlider.timeMs(a, k, "Start Time (ms)", 0L, Math.max(200L, tot - 100L), active.startMs, 0L, ms -> {
                active.startMs = Math.min(Math.min(tot, active.endMs) - 100L, ms); cb.onCanvasDirty(); gl.notifyParamsChanged();
            }));
            l.addView(Ds2SmoothSlider.timeMs(a, k, "End Time (ms)", 100L, tot, curEnd, tot, ms -> {
                active.endMs = Math.max(active.startMs + 100L, Math.min(tot, ms)); cb.onCanvasDirty(); gl.notifyParamsChanged();
            }));
            LinearLayout tm = k.rowLayout();
            tm.addView(miniBtn(k, "In = Playhead", false, () -> { cb.snapUndo(); active.startMs = Math.min(curEnd - 150L, gl.getPlayheadMs()); cb.onCanvasDirty(); gl.notifyParamsChanged(); cb.onRebuildPanel(); }), k.weight(1));
            addGapW(tm, k, miniBtn(k, "Out = Playhead", false, () -> { cb.snapUndo(); active.endMs = Math.max(active.startMs + 150L, gl.getPlayheadMs()); cb.onCanvasDirty(); gl.notifyParamsChanged(); cb.onRebuildPanel(); }), 4);
            addGapW(tm, k, miniBtn(k, "Split PIP", false, () -> {
                cb.snapUndo();
                int rid = Ds2VideoProject.splitOverlayAt(p, active.id, gl.getPlayheadMs());
                if (rid >= 0) { cb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, rid); cb.onCanvasDirty(); gl.notifyParamsChanged(); cb.onRebuildPanel(); }
                else Toast.makeText(a, "Move playhead inside overlay to split", Toast.LENGTH_SHORT).show();
            }), 4);
            l.addView(tm, k.gap(k.match(), 4));
            l.addView(k.section("Overlay Entrance / Exit Animation"));
            LinearLayout oAnRow = k.rowLayout();
            oAnRow.addView(miniBtn(k, "In: " + Ds2StudioLayers.ANIM_NAMES[Math.max(0, Math.min(Ds2StudioLayers.ANIM_NAMES.length - 1, active.animIn))], active.animIn > 0, () -> {
                cb.snapUndo(); active.animIn = (active.animIn + 1) % Ds2StudioLayers.ANIM_NAMES.length; cb.onCanvasDirty(); cb.onRebuildPanel();
            }), k.weight(1));
            addGapW(oAnRow, k, miniBtn(k, "Out: " + Ds2StudioLayers.ANIM_NAMES[Math.max(0, Math.min(Ds2StudioLayers.ANIM_NAMES.length - 1, active.animOut))], active.animOut > 0, () -> {
                cb.snapUndo(); active.animOut = (active.animOut + 1) % Ds2StudioLayers.ANIM_NAMES.length; cb.onCanvasDirty(); cb.onRebuildPanel();
            }), 4);
            l.addView(oAnRow, k.gap(k.match(), 4));
            if (active.isVideo) {
                l.addView(Ds2SmoothSlider.timeMs(a, k, "PIP Video Trim-In (ms)", 0L, Math.max(200L, active.videoDurationMs - 200L), active.videoTrimInMs, 0L, ms -> {
                    active.videoTrimInMs = ms; cb.onCanvasDirty(); gl.notifyParamsChanged();
                }));
                l.addView(k.studioSlider("PIP Volume", 0, 200, active.videoVolume, 100, DsGlassKit.PERCENT, v -> {
                    active.videoVolume = v; gl.notifyParamsChanged();
                }));
                l.addView(k.row("Mute PIP Audio", null, k.toggle(active.videoMuted, on -> {
                    active.videoMuted = on == 1; gl.notifyParamsChanged(); tl.invalidate();
                })));
                l.addView(k.row("Loop PIP Video", null, k.toggle(active.videoLoop, on -> {
                    active.videoLoop = on == 1; cb.onCanvasDirty(); gl.notifyParamsChanged();
                })));
            }
        }
        Ds2StudioLayerPanels.buildOverlaySubTabList(a, k, host, l, p.overlayLayers, st, paletteIdx, cb);
    }

    // ---- MULTI-CLIP MUSIC & SFX TRACKS (Cleanly Separated from Standalone Audio Studio!) ----
    private static void buildMusicMap(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l,
                                      Ds2MediaProcessor.VideoParams p, int[] selAudioId,
                                      Ds2VideoPreviewView gl, Ds2TimelineView tl, Ds2StudioNav nav, Runnable refreshLayersCount,
                                      Runnable onExtractAudio) {
        l.addView(k.button("Extract Audio from Video Clip", true, onExtractAudio), k.match());
        l.addView(k.button("+ Add Music / SFX Track Here", false, () -> {
            gl.pauseVideo();
            Ds2MediaPickerModal.open(a, k, host, Ds2MediaPickerModal.MODE_AUDIO, "Pick Music / SFX Track", (file, name) -> {
                long tot = Ds2VideoProject.totalTimelineMs(p);
                long start = gl.getPlayheadMs();
                long srcDur = Ds2MediaStore.videoMeta(file).durationMs;
                if (srcDur <= 0L) srcDur = Math.max(3000L, tot);
                long clipDur = Math.min(srcDur, Math.max(500L, tot - start));
                if (clipDur < 400L) { start = 0L; clipDur = Math.min(srcDur, tot); }
                Ds2VideoProject.AudioClip ac = new Ds2VideoProject.AudioClip(file.getAbsolutePath(), name, start, srcDur, clipDur);
                p.audioClips.add(ac);
                p.audioMode = 1;
                selAudioId[0] = ac.id;
                Ds2VideoProject.syncBoundsFromSegments(p);
                tl.setSelected(Ds2TimelineView.SEL_AUDIO, ac.id);
                tl.invalidate(); gl.notifyParamsChanged(); refreshLayersCount.run();
                nav.push("music_tracks", "Music Tracks", "music", true);
            });
        }), k.match());

        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("music_tracks", "music", "Music & SFX Clips", p.audioClips.size() + " track(s) · Live Sync", !p.audioClips.isEmpty(), true,
                () -> nav.push("music_tracks", "Music Tracks", "music", true)));
        t.add(new Ds2StudioNav.ToolTile("music_video_aud", "volume", "Video Audio Mix", p.audioMode == 2 ? "Muted" : p.audioVolume + "% Gain", p.audioVolume != 100 || p.audioMode == 2 || p.bgmReplaceOriginal, false,
                () -> nav.push("music_video_aud", "Video Audio", "volume", false)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);

        l.addView(k.note("Need full 5-Band EQ, Compressor & Reverb? Export or open any audio clip directly in the standalone Audio Studio.", 6));
    }

    private static void buildMusicTracksPanel(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l,
                                              Ds2MediaProcessor.VideoParams p, int[] selAudioId,
                                              Ds2VideoPreviewView gl, Ds2TimelineView tl,
                                              Runnable refreshLayersCount, Runnable refresh,
                                              Runnable snapUndo, Runnable onExtractAudio,
                                              java.util.function.IntConsumer onEditInStudio) {
        LinearLayout topAud = k.rowLayout();
        topAud.addView(k.button("Extract Audio", true, onExtractAudio), k.weight(1));
        addGapW(topAud, k, k.button("+ Music / SFX", false, () -> {
            gl.pauseVideo();
            Ds2MediaPickerModal.open(a, k, host, Ds2MediaPickerModal.MODE_AUDIO, "Pick Music / SFX Track", (file, name) -> {
                long tot = Ds2VideoProject.totalTimelineMs(p);
                long start = gl.getPlayheadMs();
                long srcDur = Ds2MediaStore.videoMeta(file).durationMs;
                if (srcDur <= 0L) srcDur = Math.max(3000L, tot);
                long clipDur = Math.min(srcDur, Math.max(500L, tot - start));
                if (clipDur < 400L) { start = 0L; clipDur = Math.min(srcDur, tot); }
                Ds2VideoProject.AudioClip ac = new Ds2VideoProject.AudioClip(file.getAbsolutePath(), name, start, srcDur, clipDur);
                p.audioClips.add(ac);
                p.audioMode = 1;
                selAudioId[0] = ac.id;
                Ds2VideoProject.syncBoundsFromSegments(p);
                tl.setSelected(Ds2TimelineView.SEL_AUDIO, ac.id);
                tl.invalidate(); gl.notifyParamsChanged(); refreshLayersCount.run(); refresh.run();
            });
        }), 5);
        l.addView(topAud, k.match());

        if (p.audioClips.isEmpty()) {
            l.addView(k.note("No music tracks added yet. Tap above to pick songs or sound effects with live preview.", 8));
            return;
        }
        Ds2VideoProject.AudioClip active = findAudio(p.audioClips, selAudioId[0]);
        if (active == null) { active = p.audioClips.get(p.audioClips.size() - 1); selAudioId[0] = active.id; }
        long tot = Ds2VideoProject.totalTimelineMs(p);

        for (int i = 0; i < p.audioClips.size(); i++) {
            final int idx = i;
            final Ds2VideoProject.AudioClip ac = p.audioClips.get(i);
            boolean on = active.id == ac.id;
            LinearLayout row = k.rowLayout();
            row.setPadding(k.dp(8), k.dp(6), k.dp(8), k.dp(6));
            row.setBackground(on ? k.fill(0x325EE3A4, 10) : k.fill(0x16FFFFFF, 10));
            TextView tv = k.text(ac.name + " · " + Ds2VideoProject.fmtTimecode(ac.timelineStartMs),
                    11.5f, on ? 2 : 1, on ? DsGlassKit.OK : DsGlassKit.BONE);
            Ds2StudioIcons.setLeftIcon(k, tv, ac.muted ? "mute" : "music", on ? DsGlassKit.OK : DsGlassKit.BONE, 13);
            tv.setSingleLine(true); tv.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(tv, k.weight(1));
            addGap(row, k, miniBtn(k, "Del", false, () -> {
                p.audioClips.remove(idx); selAudioId[0] = -1;
                Ds2VideoProject.syncBoundsFromSegments(p);
                tl.invalidate(); gl.notifyParamsChanged(); refreshLayersCount.run(); refresh.run();
            }), 4);
            k.clickable(row, () -> { selAudioId[0] = ac.id; tl.setSelected(Ds2TimelineView.SEL_AUDIO, ac.id); gl.seekTimelineMs(ac.timelineStartMs); refresh.run(); });
            l.addView(row, k.gap(k.match(), 3));
        }

        final Ds2VideoProject.AudioClip ac = active;
        LinearLayout acAct = k.rowLayout();
        acAct.addView(miniBtn(k, "Split Audio", false, () -> {
            snapUndo.run();
            int rid = Ds2VideoProject.splitAudioClipAt(p, ac.id, gl.getPlayheadMs());
            if (rid >= 0) { selAudioId[0] = rid; tl.setSelected(Ds2TimelineView.SEL_AUDIO, rid); tl.invalidate(); gl.notifyParamsChanged(); refreshLayersCount.run(); refresh.run(); }
            else Toast.makeText(a, "Move playhead inside this audio track to split", Toast.LENGTH_SHORT).show();
        }), k.weight(1));
        addGapW(acAct, k, miniBtn(k, "Edit in Audio Studio", true, () -> onEditInStudio.accept(ac.id)), 5);
        l.addView(acAct, k.gap(k.match(), 6));
        l.addView(k.section("Selected Track Placement & Mix"));
        l.addView(Ds2SmoothSlider.timeMs(a, k, "Timeline Start (ms)", 0L, Math.max(200L, tot - 200L), ac.timelineStartMs, 0L, ms -> {
            ac.timelineStartMs = ms;
            if (ac.timelineEndMs() > tot) ac.durationMs = Math.max(200L, tot - ms);
            tl.invalidate(); gl.notifyParamsChanged();
        }));
        l.addView(Ds2SmoothSlider.timeMs(a, k, "Track Duration (ms)", 200L, Math.max(300L, tot - ac.timelineStartMs), ac.durationMs, Math.min(ac.sourceDurationMs, tot), ms -> {
            ac.durationMs = ms; tl.invalidate(); gl.notifyParamsChanged();
        }));
        l.addView(Ds2SmoothSlider.timeMs(a, k, "Song Start Offset / Trim-In", 0L, Math.max(200L, ac.sourceDurationMs - 200L), ac.trimInMs, 0L, ms -> {
            ac.trimInMs = ms; gl.notifyParamsChanged();
        }));
        l.addView(k.studioSlider("Track Volume", 0, 200, ac.volume, 85, DsGlassKit.PERCENT, v -> {
            ac.volume = v; Ds2VideoProject.syncBoundsFromSegments(p); gl.notifyParamsChanged();
        }));
        l.addView(k.studioSlider("Fade In", 0, 3000, ac.fadeInMs, 200, v -> v + "ms", v -> { ac.fadeInMs = v; gl.notifyParamsChanged(); }));
        l.addView(k.studioSlider("Fade Out", 0, 3000, ac.fadeOutMs, 300, v -> v + "ms", v -> { ac.fadeOutMs = v; gl.notifyParamsChanged(); }));
        l.addView(k.row("Loop Track", "Repeats audio to fill track duration", k.toggle(ac.loop, on -> {
            ac.loop = on == 1; Ds2VideoProject.syncBoundsFromSegments(p); gl.notifyParamsChanged();
        })));
        l.addView(k.row("Mute This Track", null, k.toggle(ac.muted, on -> {
            ac.muted = on == 1; Ds2VideoProject.syncBoundsFromSegments(p); tl.invalidate(); gl.notifyParamsChanged();
        })));
    }

    private static void buildVideoAudioPanel(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                             Ds2VideoPreviewView gl, Runnable refresh) {
        l.addView(k.row("Mute Original Video Audio", "Keep only your added Music/SFX tracks",
                k.toggle(p.audioMode == 2 || p.bgmReplaceOriginal, on -> {
                    p.bgmReplaceOriginal = on == 1;
                    p.audioMode = (on == 1 && p.audioClips.isEmpty()) ? 2 : 1;
                    gl.notifyParamsChanged(); refresh.run();
                })));
        if (p.audioMode != 2 && !p.bgmReplaceOriginal) {
            l.addView(k.studioSlider("Original Video Volume", 0, 250, p.audioVolume, 100, DsGlassKit.PERCENT, v -> {
                p.audioVolume = v; if (v != 100) p.audioMode = 1; gl.notifyParamsChanged();
            }));
            l.addView(k.studioSlider("Video Audio Fade In", 0, 50, p.fadeInDs, 0,
                    v -> String.format(Locale.ROOT, "%.1fs", v / 10f), v -> { p.fadeInDs = v; if (v > 0) p.audioMode = 1; }));
            l.addView(k.studioSlider("Video Audio Fade Out", 0, 50, p.fadeOutDs, 0,
                    v -> String.format(Locale.ROOT, "%.1fs", v / 10f), v -> { p.fadeOutDs = v; if (v > 0) p.audioMode = 1; }));
            l.addView(k.row("Auto-Normalize Peak", null, k.toggle(p.normalize, on -> {
                p.normalize = on == 1; if (on == 1) p.audioMode = 1;
            })));
        }
    }

    // ---- CROP & FLIP ----
    private static void buildCropMap(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p, Ds2StudioNav nav) {
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("crop_canvas", "frames", "Canvas & Blur-Fit",
                Ds2VideoProject.CANVAS_ASPECT_LABELS[Math.max(0, Math.min(Ds2VideoProject.CANVAS_ASPECT_LABELS.length - 1, p.canvasAspectIdx))],
                p.canvasAspectIdx > 0, false, () -> nav.push("crop_canvas", "Canvas & Blur-Fit", "frames", false)));
        t.add(new Ds2StudioNav.ToolTile("crop_aspect", "crop", "Crop & Aspect", "Interactive Live Frame",
                p.cropL > 0.004f || p.cropT > 0.004f || p.cropR < 0.996f || p.cropB < 0.996f, false,
                () -> nav.push("crop_aspect", "Crop & Aspect", "scissors", false)));
        t.add(new Ds2StudioNav.ToolTile("crop_rotate", "rotate", "Rotate & Flip", p.rotateDeg + "°" + (p.flipH ? " · H" : "") + (p.flipV ? " · V" : ""),
                p.rotateDeg != 0 || p.flipH || p.flipV, false,
                () -> nav.push("crop_rotate", "Rotate & Flip", "rotate", false)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildCanvasBlurFitPanel(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                                Ds2VideoPreviewView gl, Runnable snapUndo, Runnable refresh) {
        l.addView(k.note("Set output aspect ratio for YouTube, Shorts/Reels, Square or Cinema with live Blur-Fit or Fill background.", 2));
        l.addView(k.section("Canvas Aspect Ratio"));
        for (int i = 0; i < Ds2VideoProject.CANVAS_ASPECT_LABELS.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2VideoProject.CANVAS_ASPECT_LABELS[i], p.canvasAspectIdx == i, () -> {
                snapUndo.run(); p.canvasAspectIdx = idx; gl.notifyParamsChanged(); refresh.run();
            }), k.gap(k.match(), 3));
        }
        if (p.canvasAspectIdx > 0) {
            l.addView(k.section("Canvas Background Fill"));
            for (int i = 0; i < Ds2VideoProject.CANVAS_BG_LABELS.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2VideoProject.CANVAS_BG_LABELS[i], p.canvasBgMode == i, () -> {
                    snapUndo.run(); p.canvasBgMode = idx; gl.notifyParamsChanged(); refresh.run();
                }), k.gap(k.match(), 3));
            }
        }
        l.addView(k.section("Beat Markers (" + p.beatMarkersMs.size() + ")"));
        LinearLayout bmRow = k.rowLayout();
        bmRow.addView(miniBtn(k, "Toggle Beat Here", true, () -> {
            snapUndo.run(); Ds2VideoProject.toggleBeatMarker(p, gl.getPlayheadMs()); refresh.run();
        }), k.weight(1));
        addGapW(bmRow, k, miniBtn(k, "Clear Beats", false, () -> {
            if (!p.beatMarkersMs.isEmpty()) { snapUndo.run(); p.beatMarkersMs.clear(); refresh.run(); }
        }), 5);
        l.addView(bmRow, k.gap(k.match(), 4));
    }

    private static void buildCropAspect(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                        Ds2CropOverlayView vCrop, Ds2VideoPreviewView gl, Runnable refresh) {
        l.addView(k.note("Drag inside the box to move, or drag corners/edges to crop the live video frame.", 2));
        for (int i = 0; i < Ds2PhotoEngine.CROP_LABELS.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2PhotoEngine.CROP_LABELS[i], p.cropPreset == i, () -> {
                p.cropPreset = idx; vCrop.setAspectLock(Ds2PhotoEngine.CROP_RATIOS[idx]); refresh.run();
            }), k.gap(k.match(), 3));
        }
        l.addView(k.button("Reset Crop Box", false, () -> {
            p.cropPreset = 0; p.cropL = 0; p.cropT = 0; p.cropR = 1; p.cropB = 1;
            vCrop.resetCrop(); gl.notifyParamsChanged(); refresh.run();
        }), k.gap(k.match(), 6));
    }

    private static void buildCropRotate(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.VideoParams p,
                                        Ds2VideoPreviewView gl, Runnable refresh) {
        LinearLayout r1 = k.rowLayout();
        r1.addView(k.button("-90°", false, () -> { p.rotateDeg = (p.rotateDeg + 270) % 360; gl.notifyParamsChanged(); refresh.run(); }), k.weight(1));
        addGapW(r1, k, k.button("+90°", false, () -> { p.rotateDeg = (p.rotateDeg + 90) % 360; gl.notifyParamsChanged(); refresh.run(); }), 6);
        l.addView(r1, k.gap(k.match(), 4));
        LinearLayout r2 = k.rowLayout();
        r2.addView(k.button("Flip H", p.flipH, () -> { p.flipH = !p.flipH; gl.notifyParamsChanged(); refresh.run(); }), k.weight(1));
        addGapW(r2, k, k.button("Flip V", p.flipV, () -> { p.flipV = !p.flipV; gl.notifyParamsChanged(); refresh.run(); }), 6);
        l.addView(r2, k.gap(k.match(), 6));
    }

    /** Hardware Export Processing Modal (0-100% progress bar, stage status, live % badge, ETA & Cancel). */
    static void runVideoExportModal(Activity a, DsGlassKit k, FrameLayout overlayHost, File src, File dst,
                                    Ds2MediaProcessor.VideoParams p, Runnable onSaved) {
        runVideoExportModal(a, k, overlayHost, src, dst, p, null, onSaved);
    }

    static void runVideoExportModal(Activity a, DsGlassKit k, FrameLayout overlayHost, File src, File dst,
                                    Ds2MediaProcessor.VideoParams p, String draftId, Runnable onSaved) {
        final AtomicBoolean cancel = new AtomicBoolean(false);
        final long startMs = SystemClock.uptimeMillis();

        final FrameLayout scrim = new FrameLayout(a);
        scrim.setTag("vv_export_running");
        scrim.setBackgroundColor(0xD805060A);
        scrim.setClickable(true);

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(22), k.dp(18), k.dp(22), k.dp(16));
        card.addView(k.title(p.audioOnlyExtract ? "Processing Studio Audio" : "Processing Studio Video", 16.5f), k.match());

        LinearLayout stRow = k.rowLayout();
        final TextView stage = k.text("Initializing GPU pipeline…", 12.5f, 1, DsGlassKit.BONE);
        stage.setSingleLine(true); stage.setEllipsize(TextUtils.TruncateAt.END);
        stRow.addView(stage, k.weight(1));
        final TextView pctBadge = k.text("0%", 13f, 2, DsGlassKit.GOLD_BRIGHT);
        pctBadge.setPadding(k.dp(8), 0, 0, 0);
        stRow.addView(pctBadge, k.wrap());
        card.addView(stRow, k.gap(k.match(), 8));

        final ProgressBar pb = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100); pb.setProgress(0);
        pb.setProgressTintList(ColorStateList.valueOf(DsGlassKit.GOLD_BRIGHT));
        card.addView(pb, k.gap(k.match(), 8));

        String spec = p.audioOnlyExtract
                ? ("AAC Stereo 48kHz · " + p.segments.size() + " seg")
                : (Ds2MediaProcessor.RES_LABELS[p.resIdx] + " · " + Ds2VideoProject.FPS_LABELS[p.fpsIdx]
                + " · " + (p.useHevc ? "H.265" : "H.264") + " · " + p.segments.size() + " seg");
        final TextView meta = k.text(dst.getName() + "\n" + spec, 11f, 0, DsGlassKit.DIM);
        card.addView(meta, k.gap(k.match(), 6));

        card.addView(k.button("Cancel Export", false, () -> {
            cancel.set(true);
            stage.setText("Cancelling export…");
        }), k.gap(k.match(), 12));

        int w = Math.min(k.dp(400), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.60f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        new Thread(() -> {
            String err = null;
            try {
                Ds2MediaProcessor.processVideo(src, dst, p, new Ds2MediaProcessor.Progress() {
                    private String last = "Processing…";
                    @Override public void onProgress(int pct, String st) {
                        if (st != null) last = st;
                        long elapsedS = Math.max(0L, (SystemClock.uptimeMillis() - startMs) / 1000L);
                        String eta = "";
                        if (pct >= 5 && pct < 99 && elapsedS >= 1) {
                            long remS = Math.max(0L, Math.round(elapsedS * ((100 - pct) / (double) pct)));
                            eta = " · ~" + remS + "s left";
                        }
                        final String txt = last + eta;
                        final String pctTxt = pct + "%";
                        a.runOnUiThread(() -> { pb.setProgress(pct); stage.setText(txt); pctBadge.setText(pctTxt); });
                    }
                    @Override public boolean cancelled() { return cancel.get(); }
                });
                Ds2MediaStore.evict(dst);
            } catch (Throwable t) { err = t.getMessage(); }
            final String fe = err;
            a.runOnUiThread(() -> {
                overlayHost.removeView(scrim);
                if (cancel.get()) Toast.makeText(a, "Export cancelled", Toast.LENGTH_SHORT).show();
                else if (fe != null) Toast.makeText(a, "Export failed: " + fe, Toast.LENGTH_LONG).show();
                else {
                    Ds2StudioDrafts.recordExport(a, p.audioOnlyExtract ? Ds2StudioDrafts.KIND_AUDIO : Ds2StudioDrafts.KIND_VIDEO,
                            dst, src, draftId, spec, Ds2VideoProject.totalTimelineMs(p));
                    Toast.makeText(a, "Exported " + dst.getName() + " (" + Ds2MediaStore.formatSize(dst.length()) + ")", Toast.LENGTH_SHORT).show();
                    if (onSaved != null) onSaved.run();
                }
            });
        }, "ds2-video-export").start();
    }

    private static Ds2VideoProject.EffectClip findFx(List<Ds2VideoProject.EffectClip> list, int id) {
        for (Ds2VideoProject.EffectClip fx : list) if (fx.id == id) return fx;
        return null;
    }

    private static Ds2VideoProject.AudioClip findAudio(List<Ds2VideoProject.AudioClip> list, int id) {
        for (Ds2VideoProject.AudioClip ac : list) if (ac.id == id) return ac;
        return null;
    }

    private static View pickRow(DsGlassKit k, String label, boolean on, Runnable click) {
        LinearLayout r = k.rowLayout();
        r.setMinimumHeight(k.dp(34));
        r.setPadding(k.dp(10), k.dp(7), k.dp(10), k.dp(7));
        r.setBackground(on ? k.fill(0x2EC9A55C, 8) : k.glassState(8));
        TextView t = k.text(label, 12f, on ? 2 : 1, on ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        r.addView(t, k.weight(1));
        View chk = Ds2StudioIcons.view(k.ctx, "check", DsGlassKit.GOLD_BRIGHT, 14);
        chk.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        r.addView(chk, new LinearLayout.LayoutParams(k.dp(14), k.dp(14)));
        k.clickable(r, click);
        return r;
    }

    private static void addSideRailBtn(DsGlassKit k, LinearLayout col, String iconKey, String label,
                                       boolean active, boolean danger, Runnable onClick) {
        LinearLayout tile = k.column();
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(k.dp(2), k.dp(6), k.dp(2), k.dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(k.dp(9));
        bg.setColor(active ? 0x34DFC07A : 0x10FFFFFF);
        if (active) bg.setStroke(k.dp(1), 0xAADFC07A);
        tile.setBackground(bg);
        int icColor = danger ? DsGlassKit.EMBER : (active ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        tile.addView(Ds2StudioIcons.view(k.ctx, iconKey, icColor, 15),
                new LinearLayout.LayoutParams(k.dp(15), k.dp(15)));
        TextView tv = k.text(label, 8.6f, active ? 2 : 1, icColor);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tile.addView(tv, k.gap(k.wrap(), 2));
        k.clickable(tile, onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, k.dp(2), 0, k.dp(2));
        col.addView(tile, lp);
    }

    private static void addCapCutToolBtn(DsGlassKit k, LinearLayout row, String iconKey, String label,
                                         boolean active, boolean danger, Runnable onClick) {
        LinearLayout tile = k.column();
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(k.dp(9), k.dp(4), k.dp(9), k.dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(k.dp(9));
        bg.setColor(active ? 0x32DFC07A : 0x12FFFFFF);
        if (active) bg.setStroke(k.dp(1), 0xAADFC07A);
        tile.setBackground(bg);
        int icColor = danger ? DsGlassKit.EMBER : (active ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        tile.addView(Ds2StudioIcons.view(k.ctx, iconKey, icColor, 15),
                new LinearLayout.LayoutParams(k.dp(15), k.dp(15)));
        TextView tv = k.text(label, 9.2f, active ? 2 : 1, icColor);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tile.addView(tv, k.gap(k.wrap(), 2));
        k.clickable(tile, onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(k.dp(2), 0, k.dp(2), 0);
        tile.setMinimumWidth(k.dp(48));
        row.addView(tile, lp);
    }

    private static DsGlassKit.Format signedFmt(String suf) { return v -> (v > 0 ? "+" : "") + v + suf; }
    private static TextView smallBtn(DsGlassKit k, String l, boolean p) {
        TextView b = k.button(l, p, null);
        b.setTextSize(11.5f); b.setPadding(k.dp(9), k.dp(5), k.dp(9), k.dp(5)); b.setMinHeight(k.dp(30));
        return b;
    }
    private static TextView miniBtn(DsGlassKit k, String l, boolean p, Runnable c) {
        TextView b = k.button(l, p, c);
        b.setTextSize(11f); b.setPadding(k.dp(8), k.dp(5), k.dp(8), k.dp(5)); b.setMinHeight(k.dp(28));
        return b;
    }
    private static TextView tinyBtn(DsGlassKit k, String l, boolean p, Runnable c) {
        TextView b = k.button(l, p, c);
        b.setTextSize(10.5f); b.setPadding(k.dp(7), k.dp(4), k.dp(7), k.dp(4)); b.setMinHeight(k.dp(26));
        return b;
    }
    private static void addGap(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.wrap(); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
    private static void addGapW(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.weight(1); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
}
