package com.dsr.volyre.vision;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Volvision Photo Studio v3:
 *  - Zero stacked pill bars! Uses Ds2StudioNav compact 2x Tool Maps + clickable Breadcrumb Path
 *    (Tools › Light › Basic Tone, Tools › Text › Color & Palettes, etc.) + full-screen focus mode (⤢).
 *  - Minimal header: Photo Studio | Layers (N) ▾ | ↶ | ↷ | Export (Original Quality default) | ×
 *  - Left viewport: 1x–8x Zoomable/Pannable Preview + Long-Press Original compare + Interactive Text/Overlay Canvas.
 */
final class Ds2PhotoStudioUI {
    private Ds2PhotoStudioUI() { }

    static void open(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                     final Ds2MediaStore.Item item, final Runnable onSaved) {
        openDraft(a, k, overlayHost, item, null, null, onSaved);
    }

    static void openDraft(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                          final Ds2MediaStore.Item item, final String existingDraftId,
                          final Ds2MediaProcessor.PhotoParams initialParams, final Runnable onSaved) {
        final String[] activeDraftId = {existingDraftId};
        final Ds2MediaProcessor.PhotoParams[] cur = {initialParams != null ? initialParams.copy() : new Ds2MediaProcessor.PhotoParams()};
        final Deque<Ds2MediaProcessor.PhotoParams> undo = new ArrayDeque<>();
        final Deque<Ds2MediaProcessor.PhotoParams> redo = new ArrayDeque<>();
        final int[] hslBand = {0};
        final int[] paletteIdx = {0};
        final int[] brushMode = {0};
        final float[] brushRad = {0.06f};

        final ExecutorService renderExec = Executors.newSingleThreadExecutor();
        final AtomicInteger renderGen = new AtomicInteger(0);
        final boolean[] alive = {true};

        final FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0xFF06070B);
        root.setClickable(true);

        final Bitmap[] srcBmp = new Bitmap[1], shownBmp = new Bitmap[1];
        final Handler ui = new Handler(Looper.getMainLooper());
        final boolean[] comparing = {false};
        final Ds2StudioNav[] navRef = new Ds2StudioNav[1];
        final LauncherActivity.StudioBackHandler[] backHandlerRef = new LauncherActivity.StudioBackHandler[1];
        final Runnable[] savePhotoDraftAndExitRef = new Runnable[1];

        final Runnable close = () -> {
            LauncherActivity.popBackHandler(backHandlerRef[0]);
            alive[0] = false;
            if (navRef[0] != null) navRef[0].exitFullscreen();
            renderGen.incrementAndGet();
            renderExec.shutdownNow();
            if (shownBmp[0] != null && shownBmp[0] != srcBmp[0] && !shownBmp[0].isRecycled()) shownBmp[0].recycle();
            if (srcBmp[0] != null && !srcBmp[0].isRecycled()) srcBmp[0].recycle();
            overlayHost.removeView(root);
        };

        LinearLayout shell = k.column();
        shell.setPadding(k.dp(10), k.dp(7), k.dp(10), k.dp(7));

        // Minimal, Clutter-Free Top Bar
        LinearLayout top = k.rowLayout();
        top.addView(k.title("Volvision Studio · Photo", 15.5f), k.weight(1));
        final TextView layersBtn = smallBtn(k, "Layers (1)", false);
        Ds2StudioIcons.setLeftIcon(k, layersBtn, "layers", DsGlassKit.GOLD_BRIGHT, 13);
        Ds2StudioIcons.setRightIcon(k, layersBtn, "chevron_down", DsGlassKit.DIM, 11);
        TextView undoBtn = smallBtn(k, "", false);
        Ds2StudioIcons.setLeftIcon(k, undoBtn, "undo", DsGlassKit.BONE, 14);
        undoBtn.setCompoundDrawablePadding(0);
        TextView redoBtn = smallBtn(k, "", false);
        Ds2StudioIcons.setLeftIcon(k, redoBtn, "redo", DsGlassKit.BONE, 14);
        redoBtn.setCompoundDrawablePadding(0);
        TextView exportBtn = smallBtn(k, "Export", true);
        TextView closeBtn = smallBtn(k, "", false);
        Ds2StudioIcons.setLeftIcon(k, closeBtn, "close", DsGlassKit.BONE, 13);
        closeBtn.setCompoundDrawablePadding(0);
        top.addView(layersBtn, k.wrap());
        addGap(top, k, undoBtn, 5);
        addGap(top, k, redoBtn, 4);
        addGap(top, k, exportBtn, 6);
        addGap(top, k, closeBtn, 4);
        shell.addView(top, k.match());

        LinearLayout split = k.rowLayout();

        final boolean[] splitWipeOn = {false};
        final int[] drawMode = {Ds2PhotoDrawOverlayView.MODE_PEN};
        final int[] drawColor = {0xFFF3D99B};
        final int[] drawSizePct = {28};
        final int[] drawOpacity = {100};
        final Runnable[] refreshPhotoRailsRef = new Runnable[1];

        // LEFT Vertical Scrollable Quick-Action Rail (54dp wide -> zero vertical space stolen from photo canvas!)
        final LinearLayout leftRailCol = k.column();
        leftRailCol.setGravity(Gravity.CENTER_HORIZONTAL);
        leftRailCol.setPadding(k.dp(2), k.dp(3), k.dp(2), k.dp(6));
        final ScrollView leftRailScroll = k.wrapScrollWithShadows(leftRailCol);
        leftRailScroll.setBackground(k.fill(DsGlassKit.PANEL, 12));
        LinearLayout.LayoutParams lrlp = new LinearLayout.LayoutParams(k.dp(54), -1);
        lrlp.rightMargin = k.dp(5);
        split.addView(leftRailScroll, lrlp);

        // CENTER: HUGE Zoomable (1x–8x) Photo Preview + Layer Canvas + Draw Brush + Interactive Split-Wipe
        final Ds2ZoomPreviewLayout previewBox = new Ds2ZoomPreviewLayout(a, k);
        final ImageView preview = new ImageView(a);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewBox.addContentView(preview, new FrameLayout.LayoutParams(-1, -1));

        final Ds2StudioCanvasView layerCanvas = new Ds2StudioCanvasView(a);
        previewBox.addContentView(layerCanvas, new FrameLayout.LayoutParams(-1, -1));

        final Ds2PhotoDrawOverlayView drawOverlay = new Ds2PhotoDrawOverlayView(a);
        drawOverlay.setStrokes(cur[0].drawStrokes);
        previewBox.addContentView(drawOverlay, new FrameLayout.LayoutParams(-1, -1));

        final Ds2CropOverlayView cropOv = new Ds2CropOverlayView(a);
        cropOv.setVisibility(View.GONE);
        previewBox.addContentView(cropOv, new FrameLayout.LayoutParams(-1, -1));

        final Ds2PhotoSplitWipeView splitWipeView = new Ds2PhotoSplitWipeView(a);
        splitWipeView.setVisibility(View.GONE);
        previewBox.addContentView(splitWipeView, new FrameLayout.LayoutParams(-1, -1));

        final TextView chip = k.chip("Loading preview…", DsGlassKit.GOLD_BRIGHT);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        clp.setMargins(k.dp(8), k.dp(8), 0, 0);
        previewBox.addHudView(chip, clp);
        split.addView(previewBox, new LinearLayout.LayoutParams(0, -1, 1.75f));

        final Runnable renderNow = () -> {
            if (!alive[0] || srcBmp[0] == null) return;
            if (comparing[0]) {
                preview.setImageBitmap(srcBmp[0]);
                chip.setText("Original (Before)");
                cropOv.setVisibility(View.GONE);
                layerCanvas.setVisibility(View.GONE);
                return;
            }
            final int myGen = renderGen.incrementAndGet();
            final String curNodeId = navRef[0] != null ? navRef[0].currentId() : "root";
            final boolean inCrop = "crop_aspect".equals(curNodeId);
            if (!inCrop) cropOv.setVisibility(View.GONE);

            final Ds2MediaProcessor.PhotoParams snap = cur[0].copy();
            final Bitmap base = srcBmp[0];
            renderExec.execute(() -> {
                if (!alive[0] || renderGen.get() != myGen) return;
                Bitmap next = Ds2PhotoEngine.renderPhoto(base, snap, !inCrop, true);
                if (!alive[0] || renderGen.get() != myGen) {
                    if (next != null && next != base && !next.isRecycled()) next.recycle();
                    return;
                }
                ui.post(() -> {
                    if (!alive[0] || renderGen.get() != myGen) {
                        if (next != null && next != base && !next.isRecycled()) next.recycle();
                        return;
                    }
                    if (next != null) {
                        Bitmap old = shownBmp[0];
                        shownBmp[0] = next;
                        preview.setImageBitmap(next);
                        if (old != null && old != base && !old.isRecycled()) old.recycle();
                        previewBox.setMediaAspect(next.getWidth(), next.getHeight());
                        layerCanvas.setMediaSize(next.getWidth(), next.getHeight());
                        layerCanvas.setLayers(cur[0].textLayers, cur[0].overlayLayers);
                        drawOverlay.setMediaSize(next.getWidth(), next.getHeight());
                        drawOverlay.setStrokes(cur[0].drawStrokes);
                        boolean inDraw = navRef[0] != null && navRef[0].view().getVisibility() == View.VISIBLE
                                && ("draw_brush".equals(curNodeId) || "draw_censor".equals(curNodeId));
                        if (splitWipeOn[0] && !inCrop) {
                            previewBox.resetZoom();
                            cropOv.setVisibility(View.GONE);
                            drawOverlay.setBrush(false, drawMode[0], drawColor[0], drawSizePct[0] / 1000f, drawOpacity[0]);
                            layerCanvas.setInteractive(false, false);
                            splitWipeView.setOriginalBitmap(base);
                            splitWipeView.setVisibility(View.VISIBLE);
                            chip.setText("Drag gold divider: Before / After");
                        } else if (inCrop) {
                            splitWipeView.setVisibility(View.GONE);
                            drawOverlay.setBrush(false, drawMode[0], drawColor[0], drawSizePct[0] / 1000f, drawOpacity[0]);
                            previewBox.resetZoom();
                            layerCanvas.setVisibility(View.GONE);
                            cropOv.setMediaSize(next.getWidth(), next.getHeight());
                            cropOv.setCropNormalized(cur[0].cropL, cur[0].cropT, cur[0].cropR, cur[0].cropB);
                            cropOv.setVisibility(View.VISIBLE);
                            chip.setText("Drag box or corners to crop");
                        } else {
                            splitWipeView.setVisibility(View.GONE);
                            cropOv.setVisibility(View.GONE);
                            layerCanvas.setVisibility(View.VISIBLE);
                            drawOverlay.setBrush(inDraw, drawMode[0], drawColor[0], drawSizePct[0] / 1000f, drawOpacity[0]);
                            boolean inLayerNode = !inDraw && navRef[0] != null && (navRef[0].isIn("text") || navRef[0].isIn("ov"));
                            layerCanvas.setInteractive(!inDraw, !inDraw && (inLayerNode || layerCanvas.getSelectedKind() != 0));
                            if (inDraw) {
                                chip.setText("Draw: " + Ds2PhotoDrawOverlayView.MODE_NAMES[drawMode[0]] + " (" + cur[0].drawStrokes.size() + " stroke)");
                            } else if (brushMode[0] > 0) {
                                chip.setText(brushMode[0] == 1 ? "Brush: Drag to Erase Cutout" : "Brush: Drag to Restore Cutout");
                            } else {
                                String lkName = snap.look > 0 && snap.look < Ds2PhotoEngine.PHOTO_LOOKS.length
                                        ? (" · " + Ds2PhotoEngine.PHOTO_LOOKS[snap.look]) : "";
                                chip.setText(next.getWidth() + "×" + next.getHeight() + lkName);
                            }
                        }
                    }
                });
            });
        };
        final long[] lastSchedMs = {0L};
        final boolean[] pendingSched = {false};
        final Runnable schedTick = () -> { pendingSched[0] = false; lastSchedMs[0] = SystemClock.uptimeMillis(); renderNow.run(); };
        final Runnable sched = () -> {
            long now = SystemClock.uptimeMillis();
            if (now - lastSchedMs[0] >= 28L) {
                ui.removeCallbacks(schedTick);
                pendingSched[0] = false;
                lastSchedMs[0] = now;
                renderNow.run();
            } else if (!pendingSched[0]) {
                pendingSched[0] = true;
                ui.postDelayed(schedTick, Math.max(8L, 28L - (now - lastSchedMs[0])));
            }
        };
        final Runnable snapUndo = () -> { if (undo.size() >= 30) undo.removeFirst(); undo.addLast(cur[0].copy()); redo.clear(); };
        final Runnable refreshLayersCount = () ->
                layersBtn.setText("Layers (" + (1 + cur[0].textLayers.size() + cur[0].overlayLayers.size()) + ")");

        cropOv.setListener((l, t, r, b) -> { cur[0].cropL = l; cur[0].cropT = t; cur[0].cropR = r; cur[0].cropB = b; });
        drawOverlay.setListener(new Ds2PhotoDrawOverlayView.Listener() {
            @Override public void onBeginStroke() { snapUndo.run(); }
            @Override public void onStrokeFinished() { renderNow.run(); if (navRef[0] != null) navRef[0].refreshCurrent(); }
        });

        new Thread(() -> {
            Bitmap b = Ds2CapturesPage.decode(item.file, 960);
            ui.post(() -> { if (alive[0]) { srcBmp[0] = b; renderNow.run(); } });
        }, "ds2-photo-decode").start();

        previewBox.setCompareListener(orig -> {
            comparing[0] = orig;
            renderNow.run();
        });

        final Ds2StudioLayerPanels.Callbacks layerCb = new Ds2StudioLayerPanels.Callbacks() {
            @Override public void snapUndo() { snapUndo.run(); }
            @Override public void onCanvasDirty() {
                layerCanvas.setLayers(cur[0].textLayers, cur[0].overlayLayers);
                layerCanvas.invalidate();
                refreshLayersCount.run();
            }
            @Override public void onRebuildPanel() { if (navRef[0] != null) navRef[0].refreshCurrent(); }
            @Override public void selectLayer(int kind, int id) { layerCanvas.setSelected(kind, id); }
            @Override public int selectedKind() { return layerCanvas.getSelectedKind(); }
            @Override public int selectedId() { return layerCanvas.getSelectedId(); }
            @Override public void setBrush(int mode, float r) {
                brushMode[0] = mode; brushRad[0] = r;
                layerCanvas.setBrushMode(mode, r);
                if (mode > 0) chip.setText(mode == 1 ? "Brush: Drag to Erase Cutout" : "Brush: Drag to Restore Cutout");
            }
            @Override public int brushMode() { return brushMode[0]; }
            @Override public float brushRadiusNorm() { return brushRad[0]; }
        };

        layerCanvas.setHost(new Ds2StudioCanvasView.Host() {
            @Override public void onSelectionChanged(int kind, int layerId) {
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
                    for (int i = 0; i < cur[0].textLayers.size(); i++) if (cur[0].textLayers.get(i).id == layerId) { cur[0].textLayers.remove(i); break; }
                } else if (kind == Ds2StudioLayers.LAYER_OVERLAY) {
                    for (int i = 0; i < cur[0].overlayLayers.size(); i++) if (cur[0].overlayLayers.get(i).id == layerId) { cur[0].overlayLayers.remove(i); break; }
                }
                layerCanvas.setSelected(0, -1);
                layerCb.onCanvasDirty();
                if (navRef[0] != null) navRef[0].refreshCurrent();
            }
            @Override public void onDuplicateSelected(int kind, int layerId) {
                snapUndo.run();
                if (kind == Ds2StudioLayers.LAYER_TEXT) {
                    for (Ds2StudioLayers.TextLayer t : cur[0].textLayers) if (t.id == layerId) {
                        Ds2StudioLayers.TextLayer d = t.copy();
                        d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                        d.x = Math.min(0.92f, t.x + 0.05f); d.y = Math.min(0.92f, t.y + 0.05f);
                        cur[0].textLayers.add(d);
                        layerCanvas.setSelected(Ds2StudioLayers.LAYER_TEXT, d.id);
                        break;
                    }
                } else if (kind == Ds2StudioLayers.LAYER_OVERLAY) {
                    for (Ds2StudioLayers.OverlayLayer o : cur[0].overlayLayers) if (o.id == layerId) {
                        Ds2StudioLayers.OverlayLayer d = o.copy();
                        d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                        d.x = Math.min(0.92f, o.x + 0.05f); d.y = Math.min(0.92f, o.y + 0.05f);
                        cur[0].overlayLayers.add(d);
                        layerCanvas.setSelected(Ds2StudioLayers.LAYER_OVERLAY, d.id);
                        break;
                    }
                }
                layerCb.onCanvasDirty();
                if (navRef[0] != null) navRef[0].refreshCurrent();
            }
            @Override public void onBrushFinished() {
                if (navRef[0] != null) navRef[0].refreshCurrent();
            }
        });

        // Right: Compact Drill-Down Tool Map + Clickable Breadcrumb Navigator
        final Ds2StudioNav nav = new Ds2StudioNav(a, k, overlayHost, "Tools", (node, l) -> {
            final Ds2MediaProcessor.PhotoParams p = cur[0];
            final Runnable refresh = () -> navRef[0].refreshCurrent();
            String id = node.id;

            if ("root".equals(id)) {
                buildRootMap(a, k, l, p, navRef[0], srcBmp, cropOv, layerCanvas, brushMode, brushRad,
                        snapUndo, renderNow, refreshLayersCount, refresh);
            } else if ("light".equals(id)) {
                buildLightMap(k, l, p, navRef[0], snapUndo, renderNow, refresh);
            } else if ("light_basic".equals(id)) {
                buildLightBasic(k, l, p, sched);
            } else if ("light_curve".equals(id)) {
                buildLightCurvePanel(a, k, l, p, snapUndo, sched, renderNow, refresh);
            } else if ("light_levels".equals(id)) {
                buildLightLevels(k, l, p, sched);
            } else if ("light_clarity".equals(id)) {
                buildLightClarity(k, l, p, snapUndo, sched, renderNow, refresh);
            } else if ("color".equals(id)) {
                buildColorMap(k, l, p, navRef[0]);
            } else if ("color_balance".equals(id)) {
                buildColorBalance(k, l, p, sched);
            } else if ("color_hsl".equals(id)) {
                buildColorHsl(k, l, p, hslBand, snapUndo, sched, renderNow, refresh);
            } else if ("color_rgb".equals(id)) {
                buildColorRgbSplit(k, l, p, sched);
            } else if ("color_bw".equals(id)) {
                buildColorBw(k, l, p, snapUndo, sched, renderNow, refresh);
            } else if ("color_style".equals(id)) {
                buildColorStylize(k, l, p, snapUndo, sched, renderNow, refresh);
            } else if ("looks".equals(id)) {
                buildLooksMap(a, k, overlayHost, l, p, navRef[0], snapUndo, sched, renderNow, refresh);
            } else if (id.startsWith("looks_cat_")) {
                int cat = 0;
                try { cat = Integer.parseInt(id.substring("looks_cat_".length())); } catch (Throwable ignored) { }
                buildLooksCategory(k, l, p, cat, snapUndo, sched, renderNow, refresh);
            } else if ("fx".equals(id)) {
                buildFxMap(k, l, p, navRef[0]);
            } else if ("fx_blur".equals(id)) {
                buildFxBlur(k, l, p, sched);
            } else if ("fx_glitch".equals(id)) {
                buildFxGlitch(k, l, p, sched);
            } else if ("fx_glow".equals(id)) {
                buildFxGlow(k, l, p, sched);
            } else if ("fx_leaks".equals(id)) {
                buildFxLeaks(k, l, p, snapUndo, sched, renderNow, refresh);
            } else if ("fx_frames".equals(id)) {
                buildFxFrames(k, l, p, snapUndo, sched, renderNow, refresh);
            } else if ("text".equals(id)) {
                buildTextMap(a, k, l, p, navRef[0], layerCb);
            } else if ("text_layers".equals(id)) {
                Ds2StudioLayerPanels.buildTextSubTab(a, k, l, p, 0, paletteIdx, layerCb);
            } else if ("text_font".equals(id)) {
                Ds2StudioLayerPanels.buildTextSubTab(a, k, l, p, 1, paletteIdx, layerCb);
            } else if ("text_color".equals(id)) {
                Ds2StudioLayerPanels.buildTextSubTab(a, k, l, p, 2, paletteIdx, layerCb);
            } else if ("text_style".equals(id)) {
                Ds2StudioLayerPanels.buildTextSubTab(a, k, l, p, 3, paletteIdx, layerCb);
            } else if ("ov".equals(id)) {
                buildOverlayMap(a, k, overlayHost, l, p, navRef[0], layerCb);
            } else if ("ov_layers".equals(id)) {
                Ds2StudioLayerPanels.buildOverlaySubTab(a, k, overlayHost, l, p, 0, paletteIdx, layerCb);
            } else if ("ov_bg".equals(id)) {
                Ds2StudioLayerPanels.buildOverlaySubTab(a, k, overlayHost, l, p, 1, paletteIdx, layerCb);
            } else if ("ov_blend".equals(id)) {
                Ds2StudioLayerPanels.buildOverlaySubTab(a, k, overlayHost, l, p, 2, paletteIdx, layerCb);
            } else if ("ov_stickers".equals(id)) {
                Ds2StudioLayerPanels.buildOverlaySubTab(a, k, overlayHost, l, p, 3, paletteIdx, layerCb);
            } else if ("crop".equals(id)) {
                buildCropMap(k, l, p, navRef[0]);
            } else if ("crop_aspect".equals(id)) {
                buildCropAspect(k, l, p, cropOv, snapUndo, refresh);
            } else if ("crop_rotate".equals(id)) {
                buildCropRotate(k, l, p, snapUndo, sched, renderNow, refresh);
            } else if ("crop_social".equals(id)) {
                buildCropSocialPanel(a, k, l, p, snapUndo, renderNow, refresh);
            } else if ("crop_mirror".equals(id)) {
                buildCropMirror(k, l, p, snapUndo, renderNow, refresh);
            } else if ("draw_brush".equals(id) || "draw_censor".equals(id)) {
                buildDrawBrushPanel(a, k, l, p, "draw_censor".equals(id), drawMode, drawColor, drawSizePct, drawOpacity, drawOverlay, snapUndo, renderNow, refresh);
            }
        });
        navRef[0] = nav;
        nav.setSubTabsProvider(nodeId -> {
            List<Ds2StudioNav.SubTab> tabs = new ArrayList<>();
            if (nodeId.startsWith("light")) {
                tabs.add(new Ds2StudioNav.SubTab("light_basic", "Basic", "sun", true, () -> nav.replacePath(new Ds2StudioNav.Node("light", "Light", "sun", false), new Ds2StudioNav.Node("light_basic", "Basic Tone", "sun", true))));
                tabs.add(new Ds2StudioNav.SubTab("light_curve", "Curve", "levels", true, () -> nav.replacePath(new Ds2StudioNav.Node("light", "Light", "sun", false), new Ds2StudioNav.Node("light_curve", "5-Point Curve", "levels", true))));
                tabs.add(new Ds2StudioNav.SubTab("light_levels", "Levels", "levels", true, () -> nav.replacePath(new Ds2StudioNav.Node("light", "Light", "sun", false), new Ds2StudioNav.Node("light_levels", "Levels", "levels", true))));
                tabs.add(new Ds2StudioNav.SubTab("light_clarity", "Clarity", "clarity", true, () -> nav.replacePath(new Ds2StudioNav.Node("light", "Light", "sun", false), new Ds2StudioNav.Node("light_clarity", "Clarity & HDR", "clarity", true))));
            } else if (nodeId.startsWith("color")) {
                tabs.add(new Ds2StudioNav.SubTab("color_balance", "Balance", "balance", true, () -> nav.replacePath(new Ds2StudioNav.Node("color", "Color", "palette", false), new Ds2StudioNav.Node("color_balance", "Balance & Temp", "balance", true))));
                tabs.add(new Ds2StudioNav.SubTab("color_hsl", "HSL", "hsl", true, () -> nav.replacePath(new Ds2StudioNav.Node("color", "Color", "palette", false), new Ds2StudioNav.Node("color_hsl", "8-Band HSL", "hsl", true))));
                tabs.add(new Ds2StudioNav.SubTab("color_rgb", "RGB/Split", "rgb", true, () -> nav.replacePath(new Ds2StudioNav.Node("color", "Color", "palette", false), new Ds2StudioNav.Node("color_rgb", "RGB & Split", "rgb", true))));
                tabs.add(new Ds2StudioNav.SubTab("color_bw", "B&W", "bw", true, () -> nav.replacePath(new Ds2StudioNav.Node("color", "Color", "palette", false), new Ds2StudioNav.Node("color_bw", "B&W Mixer", "bw", true))));
                tabs.add(new Ds2StudioNav.SubTab("color_style", "Duotone", "duotone", true, () -> nav.replacePath(new Ds2StudioNav.Node("color", "Color", "palette", false), new Ds2StudioNav.Node("color_style", "Duotone & Style", "duotone", true))));
            } else if (nodeId.startsWith("looks")) {
                tabs.add(new Ds2StudioNav.SubTab("looks", "LUTs/All", "sparkles", false, () -> nav.replacePath(new Ds2StudioNav.Node("looks", "Looks", "sparkles", false))));
                for (int ci = 0; ci < Ds2PhotoEngine.LOOK_CATS.length; ci++) {
                    final int cIdx = ci;
                    String lbl = Ds2PhotoEngine.LOOK_CATS[ci].split(" ")[0];
                    tabs.add(new Ds2StudioNav.SubTab("looks_cat_" + ci, lbl, "palette", true, () -> nav.replacePath(new Ds2StudioNav.Node("looks", "Looks", "sparkles", false), new Ds2StudioNav.Node("looks_cat_" + cIdx, Ds2PhotoEngine.LOOK_CATS[cIdx], "palette", true))));
                }
            } else if (nodeId.startsWith("fx")) {
                tabs.add(new Ds2StudioNav.SubTab("fx_blur", "Blur", "blur", true, () -> nav.replacePath(new Ds2StudioNav.Node("fx", "FX", "bolt", false), new Ds2StudioNav.Node("fx_blur", "Blur & Lens", "blur", true))));
                tabs.add(new Ds2StudioNav.SubTab("fx_glitch", "Glitch", "bolt", true, () -> nav.replacePath(new Ds2StudioNav.Node("fx", "FX", "bolt", false), new Ds2StudioNav.Node("fx_glitch", "Glitch & Stylize", "bolt", true))));
                tabs.add(new Ds2StudioNav.SubTab("fx_glow", "Glow", "sparkles", true, () -> nav.replacePath(new Ds2StudioNav.Node("fx", "FX", "bolt", false), new Ds2StudioNav.Node("fx_glow", "Light & Glow", "sparkles", true))));
                tabs.add(new Ds2StudioNav.SubTab("fx_leaks", "Leaks", "sun", true, () -> nav.replacePath(new Ds2StudioNav.Node("fx", "FX", "bolt", false), new Ds2StudioNav.Node("fx_leaks", "Light Leaks", "sun", true))));
                tabs.add(new Ds2StudioNav.SubTab("fx_frames", "Frames", "frames", true, () -> nav.replacePath(new Ds2StudioNav.Node("fx", "FX", "bolt", false), new Ds2StudioNav.Node("fx_frames", "Frames & Canvas", "frames", true))));
            } else if (nodeId.startsWith("draw")) {
                tabs.add(new Ds2StudioNav.SubTab("draw_brush", "Draw Pen", "brush", false, () -> { if (drawMode[0] >= 3) drawMode[0] = 0; nav.replacePath(new Ds2StudioNav.Node("draw_brush", "Freehand Draw", "brush", false)); }));
                tabs.add(new Ds2StudioNav.SubTab("draw_censor", "Blur/Mosaic", "blur", false, () -> { if (drawMode[0] < 3) drawMode[0] = 3; nav.replacePath(new Ds2StudioNav.Node("draw_censor", "Blur & Mosaic", "blur", false)); }));
            } else if (nodeId.startsWith("text")) {
                tabs.add(new Ds2StudioNav.SubTab("text_layers", "Layers", "layers", false, () -> nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false), new Ds2StudioNav.Node("text_layers", "Text Layers", "layers", false))));
                tabs.add(new Ds2StudioNav.SubTab("text_font", "Font", "font", true, () -> nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false), new Ds2StudioNav.Node("text_font", "Font & Layout", "font", true))));
                tabs.add(new Ds2StudioNav.SubTab("text_color", "Color", "palette", true, () -> nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false), new Ds2StudioNav.Node("text_color", "Color & Palettes", "palette", true))));
                tabs.add(new Ds2StudioNav.SubTab("text_style", "Style", "sparkles", true, () -> nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false), new Ds2StudioNav.Node("text_style", "Stroke & Box", "sparkles", true))));
            } else if (nodeId.startsWith("ov")) {
                tabs.add(new Ds2StudioNav.SubTab("ov_layers", "Layers", "layers", false, () -> nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false), new Ds2StudioNav.Node("ov_layers", "Overlays", "layers", false))));
                tabs.add(new Ds2StudioNav.SubTab("ov_bg", "Cutout BG", "scissors", true, () -> nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false), new Ds2StudioNav.Node("ov_bg", "Auto Remove BG", "scissors", true))));
                tabs.add(new Ds2StudioNav.SubTab("ov_blend", "Blend/Mask", "clarity", true, () -> nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false), new Ds2StudioNav.Node("ov_blend", "Blend & Mask", "clarity", true))));
                tabs.add(new Ds2StudioNav.SubTab("ov_stickers", "Stickers", "star", true, () -> nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false), new Ds2StudioNav.Node("ov_stickers", "Stickers", "star", true))));
            } else if (nodeId.startsWith("crop")) {
                tabs.add(new Ds2StudioNav.SubTab("crop_social", "Social Fit", "frames", false, () -> nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false), new Ds2StudioNav.Node("crop_social", "Social Presets", "frames", false))));
                tabs.add(new Ds2StudioNav.SubTab("crop_aspect", "Crop Box", "crop", false, () -> nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false), new Ds2StudioNav.Node("crop_aspect", "Crop & Aspect", "crop", false))));
                tabs.add(new Ds2StudioNav.SubTab("crop_rotate", "Rotate/Tilt", "rotate", false, () -> nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false), new Ds2StudioNav.Node("crop_rotate", "Rotate & Tilt", "rotate", false))));
                tabs.add(new Ds2StudioNav.SubTab("crop_mirror", "Mirror", "mirror", false, () -> nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false), new Ds2StudioNav.Node("crop_mirror", "Mirror / Kaleido", "mirror", false))));
            }
            return tabs;
        });
        nav.setOnPathChanged(() -> {
            if (!"ov_bg".equals(nav.currentId()) && brushMode[0] != 0) {
                brushMode[0] = 0;
                layerCanvas.setBrushMode(0, brushRad[0]);
            }
            renderNow.run();
            if (refreshPhotoRailsRef[0] != null) refreshPhotoRailsRef[0].run();
        });
        nav.render();

        // Collapsible Sub-Tool / Sub-of-Sub-Tool Inspector Drawer (starts collapsed -> HUGE centered Photo Canvas!)
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 0.96f);
        rlp.leftMargin = k.dp(5);
        nav.view().setVisibility(View.GONE);
        split.addView(nav.view(), rlp);

        // RIGHT Vertical Scrollable Creative Rail (54dp wide)
        final LinearLayout rightRailCol = k.column();
        rightRailCol.setGravity(Gravity.CENTER_HORIZONTAL);
        rightRailCol.setPadding(k.dp(2), k.dp(3), k.dp(2), k.dp(6));
        final ScrollView rightRailScroll = k.wrapScrollWithShadows(rightRailCol);
        rightRailScroll.setBackground(k.fill(DsGlassKit.PANEL, 12));
        LinearLayout.LayoutParams rrlp = new LinearLayout.LayoutParams(k.dp(54), -1);
        rrlp.leftMargin = k.dp(5);
        split.addView(rightRailScroll, rrlp);

        shell.addView(split, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 6));

        final Runnable hideInspector = () -> {
            nav.exitFullscreen();
            nav.view().setVisibility(View.GONE);
            if (brushMode[0] != 0) { brushMode[0] = 0; layerCanvas.setBrushMode(0, brushRad[0]); }
            renderNow.run();
            if (refreshPhotoRailsRef[0] != null) refreshPhotoRailsRef[0].run();
        };
        final Runnable showInspector = () -> {
            if (splitWipeOn[0]) { splitWipeOn[0] = false; splitWipeView.setVisibility(View.GONE); }
            if (nav.view().getVisibility() != View.VISIBLE) nav.view().setVisibility(View.VISIBLE);
            renderNow.run();
            if (refreshPhotoRailsRef[0] != null) refreshPhotoRailsRef[0].run();
        };
        nav.setOnDismiss(hideInspector);

        // Unified Expand / Collapse Layers Drawer
        final Ds2LayersDrawer.Host drawerHost = new Ds2LayersDrawer.Host() {
            @Override public boolean isVideoMode() { return false; }
            @Override public String baseMediaLabel() { return item.file.getName(); }
            @Override public List<Ds2StudioLayers.TextLayer> textLayers() { return cur[0].textLayers; }
            @Override public List<Ds2StudioLayers.OverlayLayer> overlayLayers() { return cur[0].overlayLayers; }
            @Override public List<Ds2VideoProject.EffectClip> fxClips() { return null; }
            @Override public String bgmLabel() { return null; }
            @Override public int selectedKind() { return layerCanvas.getSelectedKind(); }
            @Override public int selectedId() { return layerCanvas.getSelectedId(); }
            @Override public void snapUndo() { snapUndo.run(); }
            @Override public void onJumpToText(int id) {
                layerCanvas.setSelected(Ds2StudioLayers.LAYER_TEXT, id);
                nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false),
                        new Ds2StudioNav.Node("text_font", "Font & Layout", "Aa", true));
                showInspector.run();
            }
            @Override public void onJumpToOverlay(int id) {
                layerCanvas.setSelected(Ds2StudioLayers.LAYER_OVERLAY, id);
                nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                        new Ds2StudioNav.Node("ov_layers", "Manage", "layers", false));
                showInspector.run();
            }
            @Override public void onJumpToFx(int id) { }
            @Override public void onJumpToMusic() { }
            @Override public void onRemoveBgm() { }
            @Override public void onAddNewText() {
                snapUndo.run();
                Ds2StudioLayers.TextLayer nt = new Ds2StudioLayers.TextLayer();
                cur[0].textLayers.add(nt);
                layerCanvas.setSelected(Ds2StudioLayers.LAYER_TEXT, nt.id);
                layerCb.onCanvasDirty();
                nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false),
                        new Ds2StudioNav.Node("text_font", "Font & Layout", "Aa", true));
                Ds2StudioLayerPanels.promptEditText(a, nt, layerCb);
            }
            @Override public void onAddNewOverlay() {
                Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_IMAGE, "Pick Image Overlay", (file, name) -> {
                    snapUndo.run();
                    Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                    nl.name = name; nl.imagePath = file.getAbsolutePath();
                    cur[0].overlayLayers.add(nl);
                    layerCanvas.setSelected(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                    layerCb.onCanvasDirty();
                    nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                            new Ds2StudioNav.Node("ov_bg", "Auto Remove BG", "scissors", true));
                });
            }
            @Override public void onAddNewSticker() {
                nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                        new Ds2StudioNav.Node("ov_stickers", "16 Stickers", "star", true));
            }
            @Override public void onLayersChanged() {
                layerCb.onCanvasDirty();
                nav.refreshCurrent();
            }
        };

        k.clickable(layersBtn, () -> Ds2LayersDrawer.toggle(a, k, overlayHost, drawerHost, layersBtn));
        k.clickable(undoBtn, () -> {
            if (!undo.isEmpty()) {
                redo.addLast(cur[0].copy()); cur[0] = undo.removeLast();
                layerCanvas.setLayers(cur[0].textLayers, cur[0].overlayLayers);
                refreshLayersCount.run(); nav.refreshCurrent(); renderNow.run();
            }
        });
        k.clickable(redoBtn, () -> {
            if (!redo.isEmpty()) {
                undo.addLast(cur[0].copy()); cur[0] = redo.removeLast();
                layerCanvas.setLayers(cur[0].textLayers, cur[0].overlayLayers);
                refreshLayersCount.run(); nav.refreshCurrent(); renderNow.run();
            }
        });
        final Runnable requestExit = () -> {
            boolean hasEdits = !undo.isEmpty() || !cur[0].textLayers.isEmpty() || !cur[0].overlayLayers.isEmpty() || !cur[0].drawStrokes.isEmpty() || cur[0].hasToneCurveEdits()
                    || cur[0].look > 0 || (cur[0].customLutPath != null && !cur[0].customLutPath.isEmpty())
                    || cur[0].exposure != 0 || cur[0].brightness != 0 || cur[0].contrast != 100 || cur[0].saturation != 100;
            String msg = hasEdits
                    ? "You have active edits in Photo Studio. Leaving now will discard unsaved changes unless saved."
                    : "Exit Photo Studio and return to Volvision Studio?";
            String saveLbl = savePhotoDraftAndExitRef[0] != null ? "Save Draft & Exit" : null;
            k.showStudioExitDialog(overlayHost, "Leave Photo Studio?", msg,
                    saveLbl, savePhotoDraftAndExitRef[0],
                    hasEdits ? "Discard & Exit" : "Exit Editor", close);
        };
        final Runnable openPhotoLibrary = () -> Ds2CustomLibrary.openModal(a, k, overlayHost, Ds2CustomLibrary.TAB_LUTS, "photo", new Ds2CustomLibrary.LibraryCallbacks() {
            @Override public void onSelectLut(File lutFile) {
                snapUndo.run(); cur[0].customLutPath = lutFile.getAbsolutePath(); cur[0].customLutIntensity = 100;
                renderNow.run(); nav.refreshCurrent();
                Toast.makeText(a, "Applied 3D LUT: " + Ds2CustomLibrary.niceName(lutFile), Toast.LENGTH_SHORT).show();
            }
            @Override public void onSelectFont(File fontFile) {
                Ds2StudioLayers.TextLayer activeT = Ds2StudioLayerPanels.activeText(cur[0].textLayers, layerCanvas.getSelectedKind(), layerCanvas.getSelectedId());
                if (activeT == null) {
                    snapUndo.run(); activeT = new Ds2StudioLayers.TextLayer(); activeT.text = "VOLVISION";
                    cur[0].textLayers.add(activeT); layerCanvas.setSelected(Ds2StudioLayers.LAYER_TEXT, activeT.id);
                } else snapUndo.run();
                activeT.customFontPath = fontFile.getAbsolutePath();
                layerCb.onCanvasDirty(); nav.refreshCurrent();
            }
            @Override public void onSelectSticker(File imgFile, String name) {
                snapUndo.run(); Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                nl.name = name; nl.imagePath = imgFile.getAbsolutePath();
                cur[0].overlayLayers.add(nl); layerCanvas.setSelected(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                layerCb.onCanvasDirty(); nav.refreshCurrent();
            }
            @Override public void onApplyPhotoPreset(org.json.JSONObject po) {
                snapUndo.run(); Ds2CustomLibrary.applyPhotoPreset(po, cur[0]);
                renderNow.run(); nav.refreshCurrent();
                Toast.makeText(a, "Applied Preset: " + po.optString("name", "Preset"), Toast.LENGTH_SHORT).show();
            }
        });

        refreshPhotoRailsRef[0] = () -> {
            final int keepLeftY = leftRailScroll.getScrollY();
            final int keepRightY = rightRailScroll.getScrollY();
            leftRailCol.removeAllViews();
            rightRailCol.removeAllViews();
            boolean open = nav.view().getVisibility() == View.VISIBLE;
            String curId = open ? nav.currentId() : "";
            Ds2MediaProcessor.PhotoParams cp = cur[0];

            // ---- LEFT RAIL: Quick Pro Photo Actions ----
            addPhotoRailBtn(k, leftRailCol, "wand", "Auto", false, false, () -> {
                if (srcBmp[0] != null) {
                    snapUndo.run(); Ds2PhotoEngine.applyAutoEnhance(srcBmp[0], cur[0]);
                    renderNow.run(); nav.refreshCurrent();
                    Toast.makeText(a, "Auto Enhanced!", Toast.LENGTH_SHORT).show();
                }
            });
            addPhotoRailBtn(k, leftRailCol, "mirror", "Wipe", splitWipeOn[0], false, () -> {
                splitWipeOn[0] = !splitWipeOn[0];
                if (splitWipeOn[0]) { splitWipeView.resetDivider(); hideInspector.run(); }
                else { splitWipeView.setVisibility(View.GONE); renderNow.run(); refreshPhotoRailsRef[0].run(); }
            });
            addPhotoRailBtn(k, leftRailCol, "brush", "Draw", open && "draw_brush".equals(curId), false, () -> {
                if (open && "draw_brush".equals(curId)) { hideInspector.run(); return; }
                if (drawMode[0] >= 3) drawMode[0] = Ds2PhotoDrawOverlayView.MODE_PEN;
                nav.replacePath(new Ds2StudioNav.Node("draw_brush", "Freehand Draw", "brush", false));
                showInspector.run();
            });
            addPhotoRailBtn(k, leftRailCol, "blur", "Censor", open && "draw_censor".equals(curId), false, () -> {
                if (open && "draw_censor".equals(curId)) { hideInspector.run(); return; }
                if (drawMode[0] < 3) drawMode[0] = Ds2PhotoDrawOverlayView.MODE_BLUR;
                nav.replacePath(new Ds2StudioNav.Node("draw_censor", "Blur & Mosaic", "blur", false));
                showInspector.run();
            });
            addPhotoRailBtn(k, leftRailCol, "levels", "Curve", (open && "light_curve".equals(curId)) || cp.hasToneCurveEdits(), false, () -> {
                if (open && "light_curve".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("light", "Light", "sun", false),
                        new Ds2StudioNav.Node("light_curve", "5-Point Curve", "levels", true));
                showInspector.run();
            });
            addPhotoRailBtn(k, leftRailCol, "frames", "Social", (open && "crop_social".equals(curId)) || cp.canvasFitIdx > 0, false, () -> {
                if (open && "crop_social".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false),
                        new Ds2StudioNav.Node("crop_social", "Social Presets", "frames", false));
                showInspector.run();
            });
            addPhotoRailBtn(k, leftRailCol, "rotate", "+90°", cp.rotateDeg != 0, false, () -> {
                snapUndo.run(); cur[0].rotateDeg = (cur[0].rotateDeg + 90) % 360; renderNow.run(); refreshPhotoRailsRef[0].run();
            });
            addPhotoRailBtn(k, leftRailCol, "mirror", "Flip", cp.flipH, false, () -> {
                snapUndo.run(); cur[0].flipH = !cur[0].flipH; renderNow.run(); refreshPhotoRailsRef[0].run();
            });
            addPhotoRailBtn(k, leftRailCol, "layers", "Tools", open && "root".equals(curId), false, () -> {
                if (open && "root".equals(curId)) { hideInspector.run(); return; }
                nav.resetToRoot(); showInspector.run();
            });

            // ---- RIGHT RAIL: Pro Photo Grading, Overlays, Crop & Custom Library ----
            addPhotoRailBtn(k, rightRailCol, "sun", "Light", open && curId.startsWith("light") && !"light_curve".equals(curId), false, () -> {
                if (open && curId.startsWith("light") && !"light_curve".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("light", "Light", "sun", false),
                        new Ds2StudioNav.Node("light_basic", "Basic Tone", "sun", true));
                showInspector.run();
            });
            addPhotoRailBtn(k, rightRailCol, "palette", "Color", open && curId.startsWith("color"), false, () -> {
                if (open && curId.startsWith("color")) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("color", "Color", "palette", false),
                        new Ds2StudioNav.Node("color_balance", "Balance & Temp", "balance", true));
                showInspector.run();
            });
            addPhotoRailBtn(k, rightRailCol, "sparkles", "Looks", open && curId.startsWith("looks"), false, () -> {
                if (open && curId.startsWith("looks")) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("looks", "Looks & LUTs", "sparkles", false));
                showInspector.run();
            });
            addPhotoRailBtn(k, rightRailCol, "bolt", "FX", open && curId.startsWith("fx") && !"fx_frames".equals(curId), false, () -> {
                if (open && curId.startsWith("fx") && !"fx_frames".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("fx", "FX", "bolt", false),
                        new Ds2StudioNav.Node("fx_blur", "Blur & Lens", "blur", true));
                showInspector.run();
            });
            addPhotoRailBtn(k, rightRailCol, "text", "Text", open && curId.startsWith("text"), false, () -> {
                if (open && curId.startsWith("text")) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("text", "Text", "T", false),
                        new Ds2StudioNav.Node("text_layers", "Text Layers", "layers", false));
                showInspector.run();
            });
            addPhotoRailBtn(k, rightRailCol, "image", "Overlay", open && curId.startsWith("ov"), false, () -> {
                if (open && curId.startsWith("ov")) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("ov", "Overlays", "image", false),
                        new Ds2StudioNav.Node("ov_layers", "Overlays", "layers", false));
                showInspector.run();
            });
            addPhotoRailBtn(k, rightRailCol, "crop", "Crop", open && curId.startsWith("crop") && !"crop_social".equals(curId), false, () -> {
                if (open && curId.startsWith("crop") && !"crop_social".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("crop", "Crop", "crop", false),
                        new Ds2StudioNav.Node("crop_aspect", "Crop & Aspect", "crop", false));
                showInspector.run();
            });
            addPhotoRailBtn(k, rightRailCol, "frames", "Frames", open && "fx_frames".equals(curId), false, () -> {
                if (open && "fx_frames".equals(curId)) { hideInspector.run(); return; }
                nav.replacePath(new Ds2StudioNav.Node("fx", "FX", "bolt", false),
                        new Ds2StudioNav.Node("fx_frames", "Frames & Canvas", "frames", true));
                showInspector.run();
            });
            addPhotoRailBtn(k, rightRailCol, "folder", "Library", false, false, openPhotoLibrary);

            DsGlassKit.lockScrollY(leftRailScroll, keepLeftY);
            DsGlassKit.lockScrollY(rightRailScroll, keepRightY);
        };
        refreshPhotoRailsRef[0].run();

        backHandlerRef[0] = () -> {
            int topIdx = overlayHost.getChildCount() - 1;
            if (topIdx >= 0 && overlayHost.getChildAt(topIdx) != root) {
                View topV = overlayHost.getChildAt(topIdx);
                if (!"vv_export_running".equals(topV.getTag())) overlayHost.removeViewAt(topIdx);
                return true;
            }
            if (splitWipeOn[0]) { splitWipeOn[0] = false; splitWipeView.setVisibility(View.GONE); renderNow.run(); refreshPhotoRailsRef[0].run(); return true; }
            if (nav.view().getVisibility() == View.VISIBLE) {
                if (nav.popBack()) return true;
                hideInspector.run();
                return true;
            }
            requestExit.run();
            return true;
        };
        LauncherActivity.pushBackHandler(backHandlerRef[0]);
        savePhotoDraftAndExitRef[0] = () -> {
            activeDraftId[0] = Ds2StudioDrafts.savePhotoDraft(a, activeDraftId[0], item.file, null, cur[0], false, null);
            close.run();
            Toast.makeText(a, "Saved photo project to Drafts", Toast.LENGTH_SHORT).show();
            if (onSaved != null) onSaved.run();
        };
        k.clickable(closeBtn, requestExit);
        k.clickable(exportBtn, () -> Ds2StudioExportModal.showPhotoExport(a, k, overlayHost, item, cur[0], dst -> {
            activeDraftId[0] = Ds2StudioDrafts.savePhotoDraft(a, activeDraftId[0], item.file, null, cur[0], true, dst.getAbsolutePath());
            runPhotoExportModal(a, k, overlayHost, close, item.file, dst, cur[0].copy(), activeDraftId[0], onSaved);
        }));

        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        overlayHost.addView(root, new FrameLayout.LayoutParams(-1, -1));
    }

    // =========================================================================
    // ROOT TOOL MAP (Zero Stacked Pills — Tap Any Category to Drill Down!)
    // =========================================================================
    private static void buildRootMap(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                     Ds2StudioNav nav, Bitmap[] srcBmp, Ds2CropOverlayView cropOv,
                                     Ds2StudioCanvasView layerCanvas, int[] brushMode, float[] brushRad,
                                     Runnable snapUndo, Runnable renderNow, Runnable refreshLayersCount, Runnable refresh) {
        boolean lightOn = p.exposure != 0 || p.brightness != 0 || p.contrast != 100 || p.highlights != 0
                || p.shadows != 0 || p.whites != 0 || p.blacks != 0 || p.gamma != 100 || p.fade != 0
                || p.clarity != 0 || p.structure != 0 || p.hdrTone != 0 || p.dehaze != 0 || p.sCurve != 0;
        boolean colorOn = p.saturation != 100 || p.vibrance != 0 || p.warmth != 0 || p.tint != 0 || p.hue != 0
                || p.hasHslEdits() || p.bwMode || p.duotoneMode > 0 || p.bleachBypass > 0 || p.crossProcess > 0;
        boolean looksOn = p.look > 0;
        boolean fxOn = p.sharpen > 0 || p.blur > 0 || p.motionBlur > 0 || p.radialBlur > 0 || p.tiltShift > 0
                || p.vignette != 0 || p.chromaAb > 0 || p.rgbSplit > 0 || p.scanlines > 0 || p.vhsGlitch > 0
                || p.pixelate > 1 || p.halftone > 0 || p.sketchEdge > 0 || p.grain > 0 || p.bloom > 0
                || p.ortonGlow > 0 || p.halation > 0 || p.lightLeakPreset > 0 || p.frameStyle > 0 || p.canvasFitIdx > 0 || p.letterbox;
        boolean textOn = !p.textLayers.isEmpty() || p.showWatermark;
        boolean ovOn = !p.overlayLayers.isEmpty();
        boolean cropOn = p.cropL > 0.004f || p.cropT > 0.004f || p.cropR < 0.996f || p.cropB < 0.996f
                || p.rotateDeg != 0 || p.straightenDeg != 0 || p.tiltH != 0 || p.tiltV != 0 || p.flipH || p.flipV || p.mirrorMode > 0;

        List<Ds2StudioNav.ToolTile> tiles = new ArrayList<>();
        tiles.add(new Ds2StudioNav.ToolTile("light", "sun", "Light", "Tone, Levels, HDR", lightOn, false,
                () -> nav.push("light", "Light", "sun", false)));
        tiles.add(new Ds2StudioNav.ToolTile("color", "palette", "Color", "HSL, RGB, B&W", colorOn, false,
                () -> nav.push("color", "Color", "palette", false)));
        tiles.add(new Ds2StudioNav.ToolTile("looks", "sparkles", "Looks", p.look > 0 ? Ds2PhotoEngine.PHOTO_LOOKS[p.look] : "32 Cinema Grades", looksOn, false,
                () -> nav.push("looks", "Looks", "sparkles", false)));
        tiles.add(new Ds2StudioNav.ToolTile("fx", "bolt", "FX & Frames", "Blur, Glitch, Glow", fxOn, false,
                () -> nav.push("fx", "FX", "bolt", false)));
        tiles.add(new Ds2StudioNav.ToolTile("text", "T", "Text", p.textLayers.isEmpty() ? "Fonts, Palettes, Arc" : p.textLayers.size() + " layer(s)", textOn, false,
                () -> nav.push("text", "Text", "T", false)));
        tiles.add(new Ds2StudioNav.ToolTile("ov", "image", "Overlays", p.overlayLayers.isEmpty() ? "Remove BG, Stickers" : p.overlayLayers.size() + " layer(s)", ovOn, false,
                () -> nav.push("ov", "Overlays", "image", false)));
        tiles.add(new Ds2StudioNav.ToolTile("crop", "crop", "Crop & Tilt", "Aspect, Rotate, Mirror", cropOn, false,
                () -> nav.push("crop", "Crop", "scissors", false)));
        tiles.add(new Ds2StudioNav.ToolTile("auto", "wand", "Auto Enhance", "1-Tap Light & Color", false, false, () -> {
            if (srcBmp[0] == null) return;
            snapUndo.run();
            Ds2PhotoEngine.applyAutoEnhance(srcBmp[0], p);
            refresh.run();
            renderNow.run();
            Toast.makeText(a, "Auto-Enhanced Light & Color", Toast.LENGTH_SHORT).show();
        }));

        Ds2StudioNav.addToolGrid(k, l, tiles, 2);

        TextView resetAllBtn = k.button("Reset All Photo Edits", false, () -> {
            snapUndo.run();
            p.resetLight(); p.resetHsl();
            p.saturation = 100; p.vibrance = 0; p.warmth = 0; p.tint = 0; p.hue = 0;
            p.colorBoost = 0; p.warmProtect = 0; p.sepia = 0;
            p.redGain = 100; p.greenGain = 100; p.blueGain = 100;
            p.splitHiStr = 0; p.splitShStr = 0; p.splitBalance = 0;
            p.bwMode = false; p.invertColors = false; p.bleachBypass = 0; p.crossProcess = 0; p.solarize = 0; p.duotoneMode = 0;
            p.look = 0; p.lookIntensity = 100; p.lookFade = 0;
            p.sharpen = 0; p.blur = 0; p.motionBlur = 0; p.radialBlur = 0; p.tiltShift = 0;
            p.vignette = 0; p.chromaAb = 0; p.rgbSplit = 0; p.scanlines = 0; p.vhsGlitch = 0;
            p.pixelate = 0; p.halftone = 0; p.sketchEdge = 0; p.posterize = 0; p.oilSmooth = 0;
            p.grain = 0; p.bloom = 0; p.ortonGlow = 0; p.halation = 0; p.lightLeakPreset = 0;
            p.letterbox = false; p.canvasFitIdx = 0; p.frameStyle = 0; p.frameCustomColor = false;
            p.cropPreset = 0; p.mirrorMode = 0; p.cropL = 0; p.cropT = 0; p.cropR = 1; p.cropB = 1;
            p.rotateDeg = 0; p.straightenDeg = 0; p.tiltH = 0; p.tiltV = 0; p.canvasZoom = 100; p.flipH = false; p.flipV = false;
            p.textLayers.clear(); p.overlayLayers.clear(); p.drawStrokes.clear(); p.resetToneCurve(); p.showWatermark = false;
            cropOv.resetCrop();
            layerCanvas.setSelected(0, -1); layerCanvas.setBrushMode(0, brushRad[0]); brushMode[0] = 0;
            layerCanvas.setLayers(p.textLayers, p.overlayLayers);
            refreshLayersCount.run(); refresh.run(); renderNow.run();
        });
        Ds2StudioIcons.setLeftIcon(k, resetAllBtn, "reset", DsGlassKit.BONE, 14);
        l.addView(resetAllBtn, k.gap(k.match(), 8));
    }

    // ---- LIGHT ----
    private static void buildLightMap(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                      Ds2StudioNav nav, Runnable snapUndo, Runnable renderNow, Runnable refresh) {
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("light_basic", "sun", "Basic Tone", "Exposure, Contrast, Fade",
                p.exposure != 0 || p.brightness != 0 || p.contrast != 100 || p.highlights != 0 || p.shadows != 0, false,
                () -> nav.push("light_basic", "Basic Tone", "sun", true)));
        t.add(new Ds2StudioNav.ToolTile("light_curve", "levels", "5-Point Tone Curve", "Interactive Spline",
                p.hasToneCurveEdits(), true, () -> nav.push("light_curve", "5-Point Curve", "levels", true)));
        t.add(new Ds2StudioNav.ToolTile("light_levels", "levels", "Levels & Curve", "Black/White, S-Curve",
                p.levelBlack > 0 || p.levelWhite < 255 || p.sCurve != 0 || p.highlightRolloff > 0, false,
                () -> nav.push("light_levels", "Levels & Curve", "levels", true)));
        t.add(new Ds2StudioNav.ToolTile("light_clarity", "clarity", "Clarity & HDR", "Structure, Dehaze, Glow",
                p.clarity != 0 || p.structure > 0 || p.hdrTone > 0 || p.dehaze != 0, false,
                () -> nav.push("light_clarity", "Clarity & HDR", "clarity", true)));
        t.add(new Ds2StudioNav.ToolTile("light_reset", "reset", "Reset Light", "Restore tone defaults", false, false, () -> {
            snapUndo.run(); p.resetLight(); refresh.run(); renderNow.run();
        }));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildLightBasic(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Runnable sched) {
        l.addView(k.studioSlider("Exposure", -100, 100, p.exposure, 0, signedFmt(""), v -> { p.exposure = v; sched.run(); }));
        l.addView(k.studioSlider("Brightness", -100, 100, p.brightness, 0, signedFmt(""), v -> { p.brightness = v; sched.run(); }));
        l.addView(k.studioSlider("Contrast", 40, 200, p.contrast, 100, DsGlassKit.PERCENT, v -> { p.contrast = v; sched.run(); }));
        l.addView(k.studioSlider("Highlights", -100, 100, p.highlights, 0, signedFmt(""), v -> { p.highlights = v; sched.run(); }));
        l.addView(k.studioSlider("Shadows", -100, 100, p.shadows, 0, signedFmt(""), v -> { p.shadows = v; sched.run(); }));
        l.addView(k.studioSlider("Whites", -100, 100, p.whites, 0, signedFmt(""), v -> { p.whites = v; sched.run(); }));
        l.addView(k.studioSlider("Blacks", -100, 100, p.blacks, 0, signedFmt(""), v -> { p.blacks = v; sched.run(); }));
        l.addView(k.studioSlider("Gamma", 50, 180, p.gamma, 100, DsGlassKit.PERCENT, v -> { p.gamma = v; sched.run(); }));
        l.addView(k.studioSlider("Matte Fade", 0, 100, p.fade, 0, DsGlassKit.PERCENT, v -> { p.fade = v; sched.run(); }));
    }

    private static void buildLightLevels(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Runnable sched) {
        l.addView(k.section("Input & Output Levels"));
        l.addView(k.studioSlider("Black Point (In)", 0, 120, p.levelBlack, 0, v -> String.valueOf(v), v -> { p.levelBlack = v; sched.run(); }));
        l.addView(k.studioSlider("Midtone Balance", -50, 50, p.levelMid, 0, signedFmt(""), v -> { p.levelMid = v; sched.run(); }));
        l.addView(k.studioSlider("White Point (In)", 135, 255, p.levelWhite, 255, v -> String.valueOf(v), v -> { p.levelWhite = v; sched.run(); }));
        l.addView(k.studioSlider("Output Black Lift", 0, 100, p.outBlack, 0, v -> String.valueOf(v), v -> { p.outBlack = v; sched.run(); }));
        l.addView(k.studioSlider("Output White Cap", 155, 255, p.outWhite, 255, v -> String.valueOf(v), v -> { p.outWhite = v; sched.run(); }));
        l.addView(k.section("Tone Curve Shaping"));
        l.addView(k.studioSlider("S-Curve Punch", -100, 100, p.sCurve, 0, signedFmt(""), v -> { p.sCurve = v; sched.run(); }));
        l.addView(k.studioSlider("Highlight Roll-off", 0, 100, p.highlightRolloff, 0, DsGlassKit.PERCENT, v -> { p.highlightRolloff = v; sched.run(); }));
        l.addView(k.studioSlider("Shadow Lift", 0, 100, p.shadowLift, 0, DsGlassKit.PERCENT, v -> { p.shadowLift = v; sched.run(); }));
    }

    private static void buildLightClarity(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                          Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        l.addView(k.studioSlider("Clarity", -100, 100, p.clarity, 0, signedFmt(""), v -> { p.clarity = v; sched.run(); }));
        l.addView(k.studioSlider("Micro-Structure", 0, 100, p.structure, 0, DsGlassKit.PERCENT, v -> { p.structure = v; sched.run(); }));
        l.addView(k.studioSlider("HDR Tone Map", 0, 100, p.hdrTone, 0, DsGlassKit.PERCENT, v -> { p.hdrTone = v; sched.run(); }));
        l.addView(k.studioSlider("Dehaze", -50, 100, p.dehaze, 0, signedFmt(""), v -> { p.dehaze = v; sched.run(); }));
        l.addView(k.studioSlider("Local Contrast", 0, 100, p.localContrast, 0, DsGlassKit.PERCENT, v -> { p.localContrast = v; sched.run(); }));
        l.addView(k.studioSlider("Ambient Glow Lift", 0, 100, p.ambientGlow, 0, DsGlassKit.PERCENT, v -> { p.ambientGlow = v; sched.run(); }));
        l.addView(k.button("Reset Light Section", false, () -> {
            snapUndo.run(); p.resetLight(); refresh.run(); renderNow.run();
        }), k.gap(k.match(), 8));
    }

    // ---- COLOR ----
    private static void buildColorMap(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Ds2StudioNav nav) {
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("color_balance", "balance", "Balance & Temp", "Sat, Vibrance, Temp, Hue",
                p.saturation != 100 || p.vibrance != 0 || p.warmth != 0 || p.tint != 0 || p.hue != 0, false,
                () -> nav.push("color_balance", "Balance", "balance", true)));
        t.add(new Ds2StudioNav.ToolTile("color_hsl", "hsl", "8-Band HSL", "24 Selective Channels",
                p.hasHslEdits(), true,
                () -> nav.push("color_hsl", "8-Band HSL", "hsl", true)));
        t.add(new Ds2StudioNav.ToolTile("color_rgb", "rgb", "RGB & Split Tone", "Channel Gains & Tints",
                p.redGain != 100 || p.greenGain != 100 || p.blueGain != 100 || p.splitHiStr > 0 || p.splitShStr > 0, false,
                () -> nav.push("color_rgb", "RGB & Split", "rgb", true)));
        t.add(new Ds2StudioNav.ToolTile("color_bw", "bw", "B&W Mixer", "5-Channel Monochrome",
                p.bwMode, false,
                () -> nav.push("color_bw", "B&W Mixer", "bw", false)));
        t.add(new Ds2StudioNav.ToolTile("color_style", "duotone", "Duotone & Style", "Bleach, Cross, Solarize",
                p.duotoneMode > 0 || p.bleachBypass > 0 || p.crossProcess > 0 || p.solarize > 0 || p.invertColors, true,
                () -> nav.push("color_style", "Duotone & Style", "duotone", true)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildColorBalance(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Runnable sched) {
        l.addView(k.studioSlider("Saturation", 0, 200, p.saturation, 100, DsGlassKit.PERCENT, v -> { p.saturation = v; sched.run(); }));
        l.addView(k.studioSlider("Vibrance", -100, 100, p.vibrance, 0, signedFmt(""), v -> { p.vibrance = v; sched.run(); }));
        l.addView(k.studioSlider("Temperature", -100, 100, p.warmth, 0, signedFmt(""), v -> { p.warmth = v; sched.run(); }));
        l.addView(k.studioSlider("Tint (Green / Magenta)", -100, 100, p.tint, 0, signedFmt(""), v -> { p.tint = v; sched.run(); }));
        l.addView(k.studioSlider("Master Hue Shift", -180, 180, p.hue, 0, signedFmt("°"), v -> { p.hue = v; sched.run(); }));
        l.addView(k.studioSlider("Color Boost", 0, 100, p.colorBoost, 0, DsGlassKit.PERCENT, v -> { p.colorBoost = v; sched.run(); }));
        l.addView(k.studioSlider("Warm / Skin Protect", 0, 100, p.warmProtect, 0, DsGlassKit.PERCENT, v -> { p.warmProtect = v; sched.run(); }));
        l.addView(k.studioSlider("Sepia Tone", 0, 100, p.sepia, 0, DsGlassKit.PERCENT, v -> { p.sepia = v; sched.run(); }));
    }

    private static void buildColorHsl(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, int[] hslBand,
                                      Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        for (int r = 0; r < 2; r++) {
            LinearLayout row = k.rowLayout();
            for (int c = 0; c < 4; c++) {
                final int bi = r * 4 + c;
                boolean on = hslBand[0] == bi;
                boolean edited = p.hslHue[bi] != 0 || p.hslSat[bi] != 0 || p.hslLum[bi] != 0;
                TextView pill = k.text(Ds2PhotoEngine.HSL_BAND_NAMES[bi] + (edited ? " •" : ""), 11f, on ? 2 : 1,
                        on ? DsGlassKit.INK : DsGlassKit.BONE);
                pill.setGravity(Gravity.CENTER);
                pill.setPadding(k.dp(6), k.dp(6), k.dp(6), k.dp(6));
                GradientDrawable gd = new GradientDrawable();
                gd.setCornerRadius(k.dp(999));
                if (on) gd.setColor(Ds2PhotoEngine.HSL_BAND_COLORS[bi]);
                else { gd.setColor(0x1EFFFFFF); gd.setStroke(k.dp(1), Ds2PhotoEngine.HSL_BAND_COLORS[bi]); }
                pill.setBackground(gd);
                k.clickable(pill, () -> { hslBand[0] = bi; refresh.run(); });
                LinearLayout.LayoutParams lp = k.weight(1);
                if (c > 0) lp.leftMargin = k.dp(5);
                row.addView(pill, lp);
            }
            l.addView(row, k.gap(k.match(), r == 0 ? 4 : 5));
        }
        final int b = hslBand[0];
        String bn = Ds2PhotoEngine.HSL_BAND_NAMES[b];
        l.addView(k.section(bn + " Channel Controls"));
        l.addView(k.studioSlider(bn + " Hue", -60, 60, p.hslHue[b], 0, signedFmt("°"), v -> { p.hslHue[b] = v; sched.run(); }));
        l.addView(k.studioSlider(bn + " Saturation", -100, 100, p.hslSat[b], 0, signedFmt("%"), v -> { p.hslSat[b] = v; sched.run(); }));
        l.addView(k.studioSlider(bn + " Luminance", -100, 100, p.hslLum[b], 0, signedFmt("%"), v -> { p.hslLum[b] = v; sched.run(); }));

        LinearLayout act = k.rowLayout();
        act.addView(k.button("Reset " + bn, false, () -> {
            snapUndo.run(); p.hslHue[b] = 0; p.hslSat[b] = 0; p.hslLum[b] = 0; refresh.run(); renderNow.run();
        }), k.weight(1));
        addGapW(act, k, k.button("Reset All HSL", false, () -> {
            snapUndo.run(); p.resetHsl(); refresh.run(); renderNow.run();
        }), 6);
        l.addView(act, k.gap(k.match(), 8));
    }

    private static void buildColorRgbSplit(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Runnable sched) {
        l.addView(k.section("RGB Channel Mixer"));
        l.addView(k.studioSlider("Red Gain", 50, 150, p.redGain, 100, DsGlassKit.PERCENT, v -> { p.redGain = v; sched.run(); }));
        l.addView(k.studioSlider("Green Gain", 50, 150, p.greenGain, 100, DsGlassKit.PERCENT, v -> { p.greenGain = v; sched.run(); }));
        l.addView(k.studioSlider("Blue Gain", 50, 150, p.blueGain, 100, DsGlassKit.PERCENT, v -> { p.blueGain = v; sched.run(); }));
        l.addView(k.section("Split Toning"));
        l.addView(k.studioSlider("Highlight Hue", 0, 360, p.splitHiHue, 40, v -> v + "°", v -> { p.splitHiHue = v; sched.run(); }));
        l.addView(k.studioSlider("Highlight Tint", 0, 100, p.splitHiStr, 0, DsGlassKit.PERCENT, v -> { p.splitHiStr = v; sched.run(); }));
        l.addView(k.studioSlider("Shadow Hue", 0, 360, p.splitShHue, 215, v -> v + "°", v -> { p.splitShHue = v; sched.run(); }));
        l.addView(k.studioSlider("Shadow Tint", 0, 100, p.splitShStr, 0, DsGlassKit.PERCENT, v -> { p.splitShStr = v; sched.run(); }));
        l.addView(k.studioSlider("Split Balance", -100, 100, p.splitBalance, 0, signedFmt(""), v -> { p.splitBalance = v; sched.run(); }));
    }

    private static void buildColorBw(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                     Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        l.addView(k.row("Monochrome B&W Mode", "Enable 5-channel B&W tonal mixer", k.toggle(p.bwMode, on -> {
            snapUndo.run(); p.bwMode = on == 1; refresh.run(); renderNow.run();
        })));
        if (p.bwMode) {
            l.addView(k.studioSlider("B&W Red", -50, 200, p.bwRed, 100, DsGlassKit.PERCENT, v -> { p.bwRed = v; sched.run(); }));
            l.addView(k.studioSlider("B&W Yellow", -50, 200, p.bwYellow, 100, DsGlassKit.PERCENT, v -> { p.bwYellow = v; sched.run(); }));
            l.addView(k.studioSlider("B&W Green", -50, 200, p.bwGreen, 100, DsGlassKit.PERCENT, v -> { p.bwGreen = v; sched.run(); }));
            l.addView(k.studioSlider("B&W Cyan", -50, 200, p.bwCyan, 100, DsGlassKit.PERCENT, v -> { p.bwCyan = v; sched.run(); }));
            l.addView(k.studioSlider("B&W Blue", -50, 200, p.bwBlue, 100, DsGlassKit.PERCENT, v -> { p.bwBlue = v; sched.run(); }));
        }
    }

    private static void buildColorStylize(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                          Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        l.addView(k.studioSlider("Bleach Bypass", 0, 100, p.bleachBypass, 0, DsGlassKit.PERCENT, v -> { p.bleachBypass = v; sched.run(); }));
        l.addView(k.studioSlider("Cross Process", 0, 100, p.crossProcess, 0, DsGlassKit.PERCENT, v -> { p.crossProcess = v; sched.run(); }));
        l.addView(k.studioSlider("Solarize", 0, 100, p.solarize, 0, DsGlassKit.PERCENT, v -> { p.solarize = v; sched.run(); }));
        l.addView(k.row("Invert Colors (Negative)", null, k.toggle(p.invertColors, on -> {
            snapUndo.run(); p.invertColors = on == 1; renderNow.run();
        })));
        l.addView(k.section("2-Color Duotone"));
        l.addView(k.studioSlider("Duotone Strength", 0, 100, p.duotoneStrength, 85, DsGlassKit.PERCENT, v -> { p.duotoneStrength = v; sched.run(); }));
        for (int i = 0; i < Ds2PhotoEngine.DUOTONE_NAMES.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2PhotoEngine.DUOTONE_NAMES[i], p.duotoneMode == i, () -> {
                snapUndo.run(); p.duotoneMode = idx; renderNow.run(); refresh.run();
            }), k.gap(k.match(), 3));
        }
    }

    // ---- LOOKS (32 Grades in 4 Clean Sub-Maps) ----
    private static void buildLooksMap(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                      Ds2StudioNav nav, Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        LinearLayout libRow = k.rowLayout();
        libRow.addView(k.button("3D LUTs & Library", true, () ->
                Ds2CustomLibrary.openModal(a, k, host, Ds2CustomLibrary.TAB_LUTS, "photo", new Ds2CustomLibrary.LibraryCallbacks() {
                    @Override public void onSelectLut(File lutFile) {
                        snapUndo.run(); p.customLutPath = lutFile.getAbsolutePath(); p.customLutIntensity = 100;
                        renderNow.run(); refresh.run();
                    }
                    @Override public void onApplyPhotoPreset(org.json.JSONObject po) {
                        snapUndo.run(); Ds2CustomLibrary.applyPhotoPreset(po, p); renderNow.run(); refresh.run();
                    }
                })), k.weight(1));
        LinearLayout.LayoutParams slp = k.weight(1); slp.leftMargin = k.dp(5);
        libRow.addView(k.button("Save Preset", false, () ->
                Ds2CustomLibrary.promptSavePresetName(a, "Save Photo Preset", nm -> {
                    Ds2CustomLibrary.savePreset(a, "photo", Ds2CustomLibrary.encodePhotoPreset(nm, p));
                    Toast.makeText(a, "Saved Photo Preset: " + nm, Toast.LENGTH_SHORT).show();
                })), slp);
        l.addView(libRow, k.match());
        if (p.customLutPath != null && !p.customLutPath.isEmpty()) {
            l.addView(k.studioSlider("LUT: " + Ds2CustomLibrary.niceName(new File(p.customLutPath)), 0, 100, p.customLutIntensity, 100, DsGlassKit.PERCENT, v -> { p.customLutIntensity = v; sched.run(); }));
            l.addView(k.button("Clear Custom .cube LUT", false, () -> { snapUndo.run(); p.customLutPath = null; renderNow.run(); refresh.run(); }), k.gap(k.match(), 4));
        }
        l.addView(k.studioSlider("Look Intensity", 0, 100, p.lookIntensity, 100, DsGlassKit.PERCENT, v -> { p.lookIntensity = v; sched.run(); }));
        l.addView(k.studioSlider("Look Matte Fade", 0, 100, p.lookFade, 0, DsGlassKit.PERCENT, v -> { p.lookFade = v; sched.run(); }));

        String[] icons = {"flame", "bolt", "film", "bw"};
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        for (int i = 0; i < Ds2PhotoEngine.LOOK_CATS.length; i++) {
            final int cat = i;
            boolean inCat = p.look >= cat * 8 + 1 && p.look <= cat * 8 + 8;
            String sub = inCat ? Ds2PhotoEngine.PHOTO_LOOKS[p.look] : "8 Grades";
            t.add(new Ds2StudioNav.ToolTile("looks_cat_" + cat, icons[cat], Ds2PhotoEngine.LOOK_CATS[cat], sub, inCat, true,
                    () -> nav.push("looks_cat_" + cat, Ds2PhotoEngine.LOOK_CATS[cat], icons[cat], true)));
        }
        Ds2StudioNav.addToolGrid(k, l, t, 2);

        if (p.look > 0) {
            l.addView(k.button("Clear Look (Original)", false, () -> {
                snapUndo.run(); p.look = 0; renderNow.run(); refresh.run();
            }), k.gap(k.match(), 8));
        }
    }

    private static void buildLooksCategory(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, int cat,
                                           Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        l.addView(k.studioSlider("Intensity", 0, 100, p.lookIntensity, 100, DsGlassKit.PERCENT, v -> { p.lookIntensity = v; sched.run(); }));
        l.addView(pickRow(k, "Original (No Look)", p.look == 0, () -> {
            snapUndo.run(); p.look = 0; renderNow.run(); refresh.run();
        }), k.gap(k.match(), 3));
        int start = cat * 8 + 1;
        int end = Math.min(Ds2PhotoEngine.PHOTO_LOOKS.length - 1, start + 7);
        for (int i = start; i <= end; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2PhotoEngine.PHOTO_LOOKS[i], p.look == i, () -> {
                snapUndo.run(); p.look = idx; renderNow.run(); refresh.run();
            }), k.gap(k.match(), 3));
        }
    }

    // ---- FX & FRAMES ----
    private static void buildFxMap(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Ds2StudioNav nav) {
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("fx_blur", "blur", "Blur & Lens", "Sharpen, Motion, Vignette",
                p.sharpen > 0 || p.blur > 0 || p.motionBlur > 0 || p.radialBlur > 0 || p.tiltShift > 0 || p.vignette != 0, false,
                () -> nav.push("fx_blur", "Blur & Lens", "blur", true)));
        t.add(new Ds2StudioNav.ToolTile("fx_glitch", "bolt", "Glitch & Stylize", "RGB Split, VHS, Grain",
                p.chromaAb > 0 || p.rgbSplit > 0 || p.scanlines > 0 || p.vhsGlitch > 0 || p.pixelate > 1 || p.grain > 0, false,
                () -> nav.push("fx_glitch", "Glitch & Stylize", "bolt", true)));
        t.add(new Ds2StudioNav.ToolTile("fx_glow", "sparkles", "Light & Glow", "Bloom, Orton, Halation",
                p.bloom > 0 || p.ortonGlow > 0 || p.halation > 0, false,
                () -> nav.push("fx_glow", "Light & Glow", "sparkles", false)));
        t.add(new Ds2StudioNav.ToolTile("fx_leaks", "sun", "Light Leaks", p.lightLeakPreset > 0 ? Ds2PhotoEngine.LIGHT_LEAK_NAMES[p.lightLeakPreset] : "6 Prism Flares",
                p.lightLeakPreset > 0, false,
                () -> nav.push("fx_leaks", "Light Leaks", "sun", false)));
        t.add(new Ds2StudioNav.ToolTile("fx_frames", "frames", "Frames & Canvas", "Blur-Fit, 8 Borders",
                p.frameStyle > 0 || p.canvasFitIdx > 0 || p.letterbox, true,
                () -> nav.push("fx_frames", "Frames & Canvas", "frames", true)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildFxBlur(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Runnable sched) {
        l.addView(k.studioSlider("Sharpen", 0, 100, p.sharpen, 0, DsGlassKit.PERCENT, v -> { p.sharpen = v; sched.run(); }));
        l.addView(k.studioSlider("Sharpen Radius", 1, 4, p.sharpenRadius, 1, v -> v + "px", v -> { p.sharpenRadius = v; sched.run(); }));
        l.addView(k.studioSlider("Gaussian Blur", 0, 24, p.blur, 0, v -> v + "px", v -> { p.blur = v; sched.run(); }));
        l.addView(k.studioSlider("Motion Blur", 0, 24, p.motionBlur, 0, v -> v + "px", v -> { p.motionBlur = v; sched.run(); }));
        l.addView(k.studioSlider("Motion Angle", 0, 180, p.motionAngle, 0, v -> v + "°", v -> { p.motionAngle = v; sched.run(); }));
        l.addView(k.studioSlider("Radial Zoom Blur", 0, 100, p.radialBlur, 0, DsGlassKit.PERCENT, v -> { p.radialBlur = v; sched.run(); }));
        l.addView(k.studioSlider("Tilt-Shift Focus", 0, 100, p.tiltShift, 0, DsGlassKit.PERCENT, v -> { p.tiltShift = v; sched.run(); }));
        l.addView(k.studioSlider("Tilt-Shift Band Y", 10, 90, p.tiltShiftY, 50, DsGlassKit.PERCENT, v -> { p.tiltShiftY = v; sched.run(); }));
        l.addView(k.section("Lens Vignette"));
        l.addView(k.studioSlider("Vignette (-Light / +Dark)", -100, 100, p.vignette, 0, signedFmt(""), v -> { p.vignette = v; sched.run(); }));
        l.addView(k.studioSlider("Vignette Feather", 10, 100, p.vignetteFeather, 55, DsGlassKit.PERCENT, v -> { p.vignetteFeather = v; sched.run(); }));
        l.addView(k.studioSlider("Vignette Roundness", 0, 100, p.vignetteRoundness, 50, DsGlassKit.PERCENT, v -> { p.vignetteRoundness = v; sched.run(); }));
    }

    private static void buildFxGlitch(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Runnable sched) {
        l.addView(k.studioSlider("Chromatic Aberration", 0, 100, p.chromaAb, 0, DsGlassKit.PERCENT, v -> { p.chromaAb = v; sched.run(); }));
        l.addView(k.studioSlider("RGB Split Offset", 0, 30, p.rgbSplit, 0, v -> v + "px", v -> { p.rgbSplit = v; sched.run(); }));
        l.addView(k.studioSlider("RGB Split Angle", 0, 180, p.rgbSplitAngle, 0, v -> v + "°", v -> { p.rgbSplitAngle = v; sched.run(); }));
        l.addView(k.studioSlider("CRT Scanlines", 0, 100, p.scanlines, 0, DsGlassKit.PERCENT, v -> { p.scanlines = v; sched.run(); }));
        l.addView(k.studioSlider("VHS Glitch Noise", 0, 100, p.vhsGlitch, 0, DsGlassKit.PERCENT, v -> { p.vhsGlitch = v; sched.run(); }));
        l.addView(k.studioSlider("Pixelate / Mosaic", 0, 40, p.pixelate, 0, v -> v <= 1 ? "Off" : v + "px", v -> { p.pixelate = v <= 1 ? 0 : v; sched.run(); }));
        l.addView(k.studioSlider("Halftone Print", 0, 100, p.halftone, 0, DsGlassKit.PERCENT, v -> { p.halftone = v; sched.run(); }));
        l.addView(k.studioSlider("Sketch / Edge Glow", 0, 100, p.sketchEdge, 0, DsGlassKit.PERCENT, v -> { p.sketchEdge = v; sched.run(); }));
        l.addView(k.studioSlider("Posterize Levels", 0, 16, p.posterize, 0, v -> v < 3 ? "Off" : v + " lvls", v -> { p.posterize = v < 3 ? 0 : v; sched.run(); }));
        l.addView(k.studioSlider("Oil Paint Smooth", 0, 100, p.oilSmooth, 0, DsGlassKit.PERCENT, v -> { p.oilSmooth = v; sched.run(); }));
        l.addView(k.studioSlider("Film Grain", 0, 100, p.grain, 0, DsGlassKit.PERCENT, v -> { p.grain = v; sched.run(); }));
        l.addView(k.studioSlider("Grain Size", 1, 3, p.grainSize, 1, v -> v + "×", v -> { p.grainSize = v; sched.run(); }));
    }

    private static void buildFxGlow(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Runnable sched) {
        l.addView(k.studioSlider("Bloom / Soft Glow", 0, 100, p.bloom, 0, DsGlassKit.PERCENT, v -> { p.bloom = v; sched.run(); }));
        l.addView(k.studioSlider("Bloom Threshold", 20, 95, p.bloomThreshold, 68, DsGlassKit.PERCENT, v -> { p.bloomThreshold = v; sched.run(); }));
        l.addView(k.studioSlider("Orton Dream Glow", 0, 100, p.ortonGlow, 0, DsGlassKit.PERCENT, v -> { p.ortonGlow = v; sched.run(); }));
        l.addView(k.studioSlider("Film Halation (Red Rim)", 0, 100, p.halation, 0, DsGlassKit.PERCENT, v -> { p.halation = v; sched.run(); }));
    }

    private static void buildFxLeaks(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                     Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        l.addView(k.studioSlider("Leak Opacity", 0, 100, p.lightLeakOpacity, 70, DsGlassKit.PERCENT, v -> { p.lightLeakOpacity = v; sched.run(); }));
        for (int i = 0; i < Ds2PhotoEngine.LIGHT_LEAK_NAMES.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2PhotoEngine.LIGHT_LEAK_NAMES[i], p.lightLeakPreset == i, () -> {
                snapUndo.run(); p.lightLeakPreset = idx; renderNow.run(); refresh.run();
            }), k.gap(k.match(), 3));
        }
    }

    private static void buildFxFrames(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                      Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        l.addView(k.row("2.35:1 Cinema Letterbox", null, k.toggle(p.letterbox, on -> {
            snapUndo.run(); p.letterbox = on == 1; renderNow.run();
        })));
        l.addView(k.section("Blur-Fit Canvas Ratio"));
        for (int i = 0; i < Ds2PhotoEngine.CANVAS_FIT_NAMES.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2PhotoEngine.CANVAS_FIT_NAMES[i], p.canvasFitIdx == i, () -> {
                snapUndo.run(); p.canvasFitIdx = idx; renderNow.run(); refresh.run();
            }), k.gap(k.match(), 3));
        }
        if (p.canvasFitIdx > 0) {
            l.addView(k.studioSlider("Backdrop Blur", 4, 24, p.canvasBlur, 12, v -> v + "px", v -> { p.canvasBlur = v; sched.run(); }));
        }
        l.addView(k.section("Frame Border Style"));
        for (int i = 0; i < Ds2PhotoEngine.FRAME_LABELS.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2PhotoEngine.FRAME_LABELS[i], p.frameStyle == i, () -> {
                snapUndo.run(); p.frameStyle = idx; p.frameCustomColor = false; renderNow.run(); refresh.run();
            }), k.gap(k.match(), 3));
        }
        if (p.frameStyle > 0) {
            l.addView(k.studioSlider("Border Width", 1, 14, p.frameWidth, 4, DsGlassKit.PERCENT, v -> { p.frameWidth = v; sched.run(); }));
            l.addView(k.studioSlider("Inner Corner Radius", 0, 48, p.frameRadius, 0, v -> v + "px", v -> { p.frameRadius = v; sched.run(); }));
            l.addView(k.section("Custom Frame Color"));
            l.addView(Ds2StudioNav.circleSwatchRow(k, Ds2PhotoEngine.FRAME_SWATCHES,
                    p.frameCustomColor ? p.frameColor : -1,
                    col -> { snapUndo.run(); p.frameColor = col; p.frameCustomColor = true; renderNow.run(); refresh.run(); }), k.gap(k.match(), 4));
        }
    }

    // ---- TEXT TOOL MAP ----
    private static void buildTextMap(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                     Ds2StudioNav nav, Ds2StudioLayerPanels.Callbacks cb) {
        l.addView(k.button("+ Add New Text Layer", true, () -> {
            cb.snapUndo();
            Ds2StudioLayers.TextLayer nt = new Ds2StudioLayers.TextLayer();
            nt.text = "VOLVISION";
            nt.y = Math.min(0.82f, 0.38f + (p.textLayers.size() % 4) * 0.11f);
            p.textLayers.add(nt);
            cb.selectLayer(Ds2StudioLayers.LAYER_TEXT, nt.id);
            cb.onCanvasDirty();
            nav.push("text_font", "Font & Layout", "Aa", true);
            Ds2StudioLayerPanels.promptEditText(a, nt, cb);
        }), k.match());

        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("text_layers", "layers", "Manage Layers", p.textLayers.size() + " text layer(s)", !p.textLayers.isEmpty(), false,
                () -> nav.push("text_layers", "Layers", "layers", false)));
        t.add(new Ds2StudioNav.ToolTile("text_font", "Aa", "Font & Layout", "16 Fonts, Curve, Align", false, true,
                () -> nav.push("text_font", "Font & Layout", "Aa", true)));
        t.add(new Ds2StudioNav.ToolTile("text_color", "palette", "Color & Palettes", "8 Palettes, Gradients", false, true,
                () -> nav.push("text_color", "Color & Palettes", "palette", true)));
        t.add(new Ds2StudioNav.ToolTile("text_style", "sparkles", "Stroke, Glow & Box", "Outline, Neon, Ribbon", false, true,
                () -> nav.push("text_style", "Stroke & Glow", "sparkles", true)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    // ---- OVERLAYS TOOL MAP ----
    private static void buildOverlayMap(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l,
                                        Ds2MediaProcessor.PhotoParams p, Ds2StudioNav nav, Ds2StudioLayerPanels.Callbacks cb) {
        l.addView(k.button("+ Add Image Overlay (Gallery / Studio)", true, () -> {
            Ds2MediaPickerModal.open(a, k, host, Ds2MediaPickerModal.MODE_IMAGE, "Pick Image Overlay", (file, name) -> {
                cb.snapUndo();
                Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                nl.name = name; nl.imagePath = file.getAbsolutePath();
                p.overlayLayers.add(nl);
                cb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                cb.onCanvasDirty();
                nav.refreshCurrent();
            });
        }), k.match());

        Ds2StudioLayers.OverlayLayer activeOv = Ds2StudioLayerPanels.activeOverlay(p.overlayLayers, cb.selectedKind(), cb.selectedId());
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("ov_layers", "layers", "Manage & Transform", p.overlayLayers.size() + " overlay(s)", !p.overlayLayers.isEmpty(), false,
                () -> nav.push("ov_layers", "Manage", "layers", false)));
        t.add(new Ds2StudioNav.ToolTile("ov_bg", "scissors", "Auto Remove BG", "Smart Cutout, Chroma", activeOv != null && activeOv.bgMode > 0, true,
                () -> nav.push("ov_bg", "Auto Remove BG", "scissors", true)));
        t.add(new Ds2StudioNav.ToolTile("ov_workshop", "brush", "Crop & Zoom Brush", "Full-Screen Workshop", activeOv != null && activeOv.hasCrop(), false, () -> {
            Ds2StudioLayers.OverlayLayer curOv = Ds2StudioLayerPanels.activeOverlay(p.overlayLayers, cb.selectedKind(), cb.selectedId());
            if (curOv == null || curOv.isSticker) {
                Toast.makeText(a, "Add or select an image overlay first", Toast.LENGTH_SHORT).show();
            } else {
                Ds2OverlayWorkshopModal.open(a, k, host, curOv, 0, () -> { cb.onCanvasDirty(); cb.onRebuildPanel(); });
            }
        }));
        t.add(new Ds2StudioNav.ToolTile("ov_blend", "clarity", "Blend, Mask & FX", "Masks, Outline, Grade", activeOv != null && (activeOv.maskShape > 0 || activeOv.hasAdjustments()), true,
                () -> nav.push("ov_blend", "Blend & Adjust", "clarity", true)));
        t.add(new Ds2StudioNav.ToolTile("ov_stickers", "star", "16 Stickers", "Vector Shapes & Icons", false, true,
                () -> nav.push("ov_stickers", "16 Stickers", "star", true)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    // ---- CROP & GEOMETRY TOOL MAP ----
    private static void buildCropMap(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p, Ds2StudioNav nav) {
        List<Ds2StudioNav.ToolTile> t = new ArrayList<>();
        t.add(new Ds2StudioNav.ToolTile("crop_social", "frames", "Social / Thumb Presets", "YouTube, Shorts, 1:1, 4:5",
                p.canvasFitIdx > 0, false, () -> nav.push("crop_social", "Social Presets", "frames", false)));
        t.add(new Ds2StudioNav.ToolTile("crop_aspect", "crop", "Crop & Aspect", "Interactive Box & Ratios",
                p.cropL > 0.004f || p.cropT > 0.004f || p.cropR < 0.996f || p.cropB < 0.996f, false,
                () -> nav.push("crop_aspect", "Crop & Aspect", "scissors", false)));
        t.add(new Ds2StudioNav.ToolTile("crop_rotate", "rotate", "Rotate & Keystone", "Straighten, Tilt, Flip",
                p.rotateDeg != 0 || p.straightenDeg != 0 || p.tiltH != 0 || p.tiltV != 0 || p.flipH || p.flipV, false,
                () -> nav.push("crop_rotate", "Rotate & Tilt", "rotate", false)));
        t.add(new Ds2StudioNav.ToolTile("crop_mirror", "mirror", "Mirror / Kaleido", Ds2PhotoEngine.MIRROR_LABELS[p.mirrorMode],
                p.mirrorMode > 0, false,
                () -> nav.push("crop_mirror", "Mirror Tile", "levels", false)));
        Ds2StudioNav.addToolGrid(k, l, t, 2);
    }

    private static void buildLightCurvePanel(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                             Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        l.addView(k.note("Drag any of the 5 points (Blacks → Whites) up or down for pro film contrast or matte lift.", 2));
        Ds2ToneCurveView cv = new Ds2ToneCurveView(a);
        cv.setCurve(p.toneCurveY);
        cv.setListener(new Ds2ToneCurveView.Listener() {
            @Override public void onBeginEdit() { snapUndo.run(); }
            @Override public void onCurveChanged(int[] curveY) {
                System.arraycopy(curveY, 0, p.toneCurveY, 0, 5);
                sched.run();
            }
        });
        l.addView(cv, k.gap(k.match(), 6));

        l.addView(k.section("Quick Curve Presets"));
        String[] names = {"Linear (Reset)", "S-Contrast", "Matte Film", "Bright Lift", "Deep Shadows"};
        int[][] presets = {
                {0, 64, 128, 192, 255},
                {0, 44, 128, 212, 255},
                {28, 66, 130, 194, 240},
                {14, 86, 152, 212, 255},
                {0, 36, 108, 184, 248}
        };
        for (int i = 0; i < names.length; i++) {
            final int[] py = presets[i];
            boolean on = p.toneCurveY[0] == py[0] && p.toneCurveY[1] == py[1] && p.toneCurveY[2] == py[2]
                    && p.toneCurveY[3] == py[3] && p.toneCurveY[4] == py[4];
            l.addView(pickRow(k, names[i], on, () -> {
                snapUndo.run();
                System.arraycopy(py, 0, p.toneCurveY, 0, 5);
                renderNow.run();
                refresh.run();
            }), k.gap(k.match(), 3));
        }
    }

    private static void buildDrawBrushPanel(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                            boolean censorTab, int[] drawMode, int[] drawColor, int[] drawSizePct,
                                            int[] drawOpacity, Ds2PhotoDrawOverlayView drawOverlay,
                                            Runnable snapUndo, Runnable renderNow, Runnable refresh) {
        l.addView(k.note(censorTab
                ? "Paint directly on the photo to apply soft Spot Blur or pixelated Mosaic Censor blocks."
                : "Draw directly on the photo with crisp Pen, translucent Highlighter, or glowing Neon.", 2));

        l.addView(k.section(censorTab ? "Privacy / Censor Brush" : "Drawing Brush Type"));
        int[] modes = censorTab
                ? new int[] {Ds2PhotoDrawOverlayView.MODE_BLUR, Ds2PhotoDrawOverlayView.MODE_MOSAIC}
                : new int[] {Ds2PhotoDrawOverlayView.MODE_PEN, Ds2PhotoDrawOverlayView.MODE_HIGHLIGHTER, Ds2PhotoDrawOverlayView.MODE_NEON};
        LinearLayout mRow = k.rowLayout();
        for (int i = 0; i < modes.length; i++) {
            final int m = modes[i];
            TextView b = k.button(Ds2PhotoDrawOverlayView.MODE_NAMES[m], drawMode[0] == m, () -> {
                drawMode[0] = m;
                drawOverlay.setBrush(true, drawMode[0], drawColor[0], drawSizePct[0] / 1000f, drawOpacity[0]);
                renderNow.run(); refresh.run();
            });
            b.setTextSize(10.5f); b.setPadding(k.dp(6), k.dp(6), k.dp(6), k.dp(6));
            LinearLayout.LayoutParams lp = k.weight(1);
            if (i > 0) lp.leftMargin = k.dp(5);
            mRow.addView(b, lp);
        }
        l.addView(mRow, k.gap(k.match(), 4));

        l.addView(k.studioSlider("Brush Size", 8, 120, drawSizePct[0], 28, v -> v + "px", v -> {
            drawSizePct[0] = v;
            drawOverlay.setBrush(true, drawMode[0], drawColor[0], drawSizePct[0] / 1000f, drawOpacity[0]);
        }));
        l.addView(k.studioSlider("Opacity", 20, 100, drawOpacity[0], 100, DsGlassKit.PERCENT, v -> {
            drawOpacity[0] = v;
            drawOverlay.setBrush(true, drawMode[0], drawColor[0], drawSizePct[0] / 1000f, drawOpacity[0]);
        }));

        if (!censorTab) {
            l.addView(k.section("Brush Color"));
            int[] swCols = {0xFFF3D99B, 0xFFFFFFFF, 0xFF0A0D16, 0xFFFF4D5A, 0xFFFF9640, 0xFF4ADE80, 0xFF4ED4C6, 0xFF4B9BFF, 0xFFA46BFF, 0xFFFF5EC4};
            LinearLayout swRow1 = k.rowLayout();
            LinearLayout swRow2 = k.rowLayout();
            for (int i = 0; i < swCols.length; i++) {
                final int colVal = swCols[i];
                View sw = new View(a);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.OVAL);
                bg.setColor(colVal);
                bg.setStroke(k.dp(drawColor[0] == colVal ? 2 : 1), drawColor[0] == colVal ? 0xFFFFFFFF : 0x55FFFFFF);
                sw.setBackground(bg);
                k.clickable(sw, () -> {
                    drawColor[0] = colVal;
                    drawOverlay.setBrush(true, drawMode[0], drawColor[0], drawSizePct[0] / 1000f, drawOpacity[0]);
                    refresh.run();
                });
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(k.dp(26), k.dp(26));
                slp.setMargins(k.dp(3), k.dp(2), k.dp(3), k.dp(2));
                (i < 5 ? swRow1 : swRow2).addView(sw, slp);
            }
            l.addView(swRow1, k.gap(k.wrap(), 4));
            l.addView(swRow2, k.gap(k.wrap(), 3));
        }

        l.addView(k.section("Strokes (" + p.drawStrokes.size() + ")"));
        LinearLayout actRow = k.rowLayout();
        actRow.addView(k.button("Undo Stroke", false, () -> {
            if (!p.drawStrokes.isEmpty()) {
                snapUndo.run();
                p.drawStrokes.remove(p.drawStrokes.size() - 1);
                renderNow.run(); refresh.run();
            }
        }), k.weight(1));
        addGapW(actRow, k, k.button("Clear All", false, () -> {
            if (!p.drawStrokes.isEmpty()) {
                snapUndo.run();
                p.drawStrokes.clear();
                renderNow.run(); refresh.run();
            }
        }), 6);
        l.addView(actRow, k.gap(k.match(), 4));
    }

    private static void buildCropSocialPanel(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                             Runnable snapUndo, Runnable renderNow, Runnable refresh) {
        l.addView(k.note("1-Tap Social & Thumbnail Canvas Presets with automatic Blur-Fit backdrop (zero clipping!).", 2));
        l.addView(k.section("Social & Thumbnail Aspect Canvas"));
        String[] labels = {
                "Original (No Canvas Fit)",
                "16:9 YouTube Thumbnail",
                "9:16 Shorts / Reels / Story",
                "1:1 Square Post / Avatar",
                "4:5 Instagram Portrait",
                "21:9 Cinema Banner"
        };
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, labels[i], p.canvasFitIdx == i, () -> {
                snapUndo.run();
                p.canvasFitIdx = idx;
                renderNow.run();
                refresh.run();
            }), k.gap(k.match(), 3));
        }
        if (p.canvasFitIdx > 0) {
            l.addView(k.studioSlider("Backdrop Blur Strength", 2, 24, p.canvasBlur, 12, v -> v + "px", v -> {
                p.canvasBlur = v; renderNow.run();
            }));
        }
    }

    private static void addPhotoRailBtn(DsGlassKit k, LinearLayout col, String iconKey, String label,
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

    private static void buildCropAspect(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                        Ds2CropOverlayView cropOv, Runnable snapUndo, Runnable refresh) {
        l.addView(k.note("Drag inside the box to move, or drag corners/edges to resize.", 2));
        for (int i = 0; i < Ds2PhotoEngine.CROP_LABELS.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2PhotoEngine.CROP_LABELS[i], p.cropPreset == i, () -> {
                snapUndo.run(); p.cropPreset = idx; cropOv.setAspectLock(Ds2PhotoEngine.CROP_RATIOS[idx]); refresh.run();
            }), k.gap(k.match(), 3));
        }
        l.addView(k.button("Reset Crop Box", false, () -> {
            snapUndo.run(); p.cropPreset = 0; p.cropL = 0; p.cropT = 0; p.cropR = 1; p.cropB = 1; cropOv.resetCrop(); refresh.run();
        }), k.gap(k.match(), 6));
    }

    private static void buildCropRotate(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                        Runnable snapUndo, Runnable sched, Runnable renderNow, Runnable refresh) {
        l.addView(k.studioSlider("Fine Straighten", -45, 45, p.straightenDeg, 0, signedFmt("°"), v -> { p.straightenDeg = v; sched.run(); }));
        l.addView(k.studioSlider("Horizontal Tilt (Keystone)", -40, 40, p.tiltH, 0, signedFmt(""), v -> { p.tiltH = v; sched.run(); }));
        l.addView(k.studioSlider("Vertical Tilt (Keystone)", -40, 40, p.tiltV, 0, signedFmt(""), v -> { p.tiltV = v; sched.run(); }));
        l.addView(k.studioSlider("Canvas Zoom", 100, 180, p.canvasZoom, 100, DsGlassKit.PERCENT, v -> { p.canvasZoom = v; sched.run(); }));
        LinearLayout xf = k.rowLayout();
        xf.addView(k.button("-90°", false, () -> { snapUndo.run(); p.rotateDeg = (p.rotateDeg + 270) % 360; renderNow.run(); }), k.weight(1));
        addGapW(xf, k, k.button("+90°", false, () -> { snapUndo.run(); p.rotateDeg = (p.rotateDeg + 90) % 360; renderNow.run(); }), 6);
        l.addView(xf, k.gap(k.match(), 6));
        LinearLayout fl = k.rowLayout();
        fl.addView(k.button("Flip H", p.flipH, () -> { snapUndo.run(); p.flipH = !p.flipH; renderNow.run(); refresh.run(); }), k.weight(1));
        addGapW(fl, k, k.button("Flip V", p.flipV, () -> { snapUndo.run(); p.flipV = !p.flipV; renderNow.run(); refresh.run(); }), 6);
        l.addView(fl, k.gap(k.match(), 6));
    }

    private static void buildCropMirror(DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                        Runnable snapUndo, Runnable renderNow, Runnable refresh) {
        for (int i = 0; i < Ds2PhotoEngine.MIRROR_LABELS.length; i++) {
            final int idx = i;
            l.addView(pickRow(k, Ds2PhotoEngine.MIRROR_LABELS[i], p.mirrorMode == i, () -> {
                snapUndo.run(); p.mirrorMode = idx; renderNow.run(); refresh.run();
            }), k.gap(k.match(), 3));
        }
    }

    /** Dedicated Photo Processing Modal (0-100% progress bar, stage name, live timer & Cancel button). */
    private static void runPhotoExportModal(Activity a, DsGlassKit k, FrameLayout host, Runnable closeStudio,
                                            File src, File dst, Ds2MediaProcessor.PhotoParams p, String draftId, Runnable onSaved) {
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final long startMs = SystemClock.uptimeMillis();
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setTag("vv_export_running");
        scrim.setBackgroundColor(0xD204060D);
        scrim.setClickable(true);

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(22), k.dp(18), k.dp(22), k.dp(16));
        card.addView(k.title("Processing Photo Export", 16.5f), k.match());

        final TextView stageView = k.text("Starting full-resolution pipeline… 0%", 12.5f, 1, DsGlassKit.GOLD_BRIGHT);
        card.addView(stageView, k.gap(k.match(), 8));

        final ProgressBar pb = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100); pb.setProgress(0);
        pb.setProgressTintList(ColorStateList.valueOf(DsGlassKit.GOLD_BRIGHT));
        card.addView(pb, k.gap(k.match(), 10));

        final TextView meta = k.text("Output: " + dst.getName(), 11f, 0, DsGlassKit.DIM);
        card.addView(meta, k.gap(k.match(), 6));

        card.addView(k.button("Cancel Export", false, () -> {
            cancelled.set(true);
            stageView.setText("Cancelling…");
        }), k.gap(k.match(), 12));

        int w = Math.min(k.dp(390), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.58f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        new Thread(() -> {
            String err = null;
            try {
                Ds2PhotoEngine.exportPhotoWithProgress(src, dst, p, new Ds2MediaProcessor.Progress() {
                    @Override public void onProgress(int pct, String st) {
                        long sec = Math.max(0L, (SystemClock.uptimeMillis() - startMs) / 1000L);
                        a.runOnUiThread(() -> {
                            pb.setProgress(pct);
                            stageView.setText(st + " · " + pct + "% (" + sec + "s)");
                        });
                    }
                    @Override public boolean cancelled() { return cancelled.get(); }
                });
                Ds2MediaStore.evict(dst);
            } catch (Throwable t) { err = t.getMessage(); }
            final String fe = err;
            a.runOnUiThread(() -> {
                host.removeView(scrim);
                if (cancelled.get()) {
                    Toast.makeText(a, "Export cancelled", Toast.LENGTH_SHORT).show();
                } else if (fe != null) {
                    Toast.makeText(a, "Export failed: " + fe, Toast.LENGTH_LONG).show();
                } else {
                    String pSpec = Ds2MediaProcessor.PHOTO_FORMAT_LABELS[Math.max(0, Math.min(Ds2MediaProcessor.PHOTO_FORMAT_LABELS.length - 1, p.formatIdx))]
                            + " · " + Ds2PhotoEngine.EXPORT_RES_LABELS[Math.max(0, Math.min(Ds2PhotoEngine.EXPORT_RES_LABELS.length - 1, p.exportResIdx))];
                    Ds2StudioDrafts.recordExport(a, Ds2StudioDrafts.KIND_PHOTO, dst, src, draftId, pSpec, 0L);
                    closeStudio.run();
                    Toast.makeText(a, "Saved into Volvision Studio: " + dst.getName(), Toast.LENGTH_SHORT).show();
                    if (onSaved != null) onSaved.run();
                }
            });
        }, "ds2-photo-export").start();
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

    private static DsGlassKit.Format signedFmt(String suf) { return v -> (v > 0 ? "+" : "") + v + suf; }

    private static TextView smallBtn(DsGlassKit k, String l, boolean p) {
        TextView b = k.button(l, p, null);
        b.setTextSize(11.5f); b.setPadding(k.dp(9), k.dp(5), k.dp(9), k.dp(5)); b.setMinHeight(k.dp(30));
        return b;
    }
    private static void addGap(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.wrap(); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
    private static void addGapW(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.weight(1); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
}
