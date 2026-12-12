package com.dsr.volyre.vision;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;

/**
 * Dark Souls Obsidian/Gold Glass Pro Studio:
 *  - Photo Studio (Light | Color | FX | Looks | Crop | Text) + Undo/Redo + Hold-Before + Interactive Cropper.
 *  - Video & Audio Studio (Trim | Crop | Grade | Audio) + 5-Band EQ + Dynamics + Reverb + Snap Frame + Extract .m4a.
 */
final class Ds2MediaEditor {
    private Ds2MediaEditor() { }

    static void openPhotoEditor(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                                final Ds2MediaStore.Item item, final Runnable onSaved) {
        Ds2PhotoStudioUI.open(a, k, overlayHost, item, onSaved);
    }

    private static void openPhotoEditorLegacy(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                                final Ds2MediaStore.Item item, final Runnable onSaved) {
        final Ds2MediaProcessor.PhotoParams[] cur = {new Ds2MediaProcessor.PhotoParams()};
        final Deque<Ds2MediaProcessor.PhotoParams> undo = new ArrayDeque<>();
        final Deque<Ds2MediaProcessor.PhotoParams> redo = new ArrayDeque<>();
        final int[] tab = {0};

        final FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0xFA06070B);
        root.setClickable(true);
        Runnable close = () -> overlayHost.removeView(root);

        LinearLayout shell = k.column();
        shell.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10));

        LinearLayout top = k.rowLayout();
        top.addView(k.title("Volvision Studio · Photo", 17f), k.weight(1));
        TextView undoBtn = smallBtn(k, "Undo", false);
        TextView redoBtn = smallBtn(k, "Redo", false);
        TextView cmpBtn = smallBtn(k, "Before", false);
        TextView resetBtn = smallBtn(k, "Reset", false);
        TextView saveBtn = smallBtn(k, "Save v" + (item.version + 1), true);
        TextView replaceBtn = smallBtn(k, "Replace", false);
        TextView closeBtn = smallBtn(k, "Close", false);
        top.addView(undoBtn, k.wrap());
        addGap(top, k, redoBtn, 5);
        addGap(top, k, cmpBtn, 5);
        addGap(top, k, resetBtn, 5);
        addGap(top, k, saveBtn, 7);
        addGap(top, k, replaceBtn, 5);
        addGap(top, k, closeBtn, 5);
        shell.addView(top, k.match());

        LinearLayout split = k.rowLayout();
        FrameLayout previewBox = new FrameLayout(a);
        previewBox.setBackgroundColor(0xFF000000);
        final ImageView preview = new ImageView(a);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewBox.addView(preview, new FrameLayout.LayoutParams(-1, -1));

        final Ds2CropOverlayView cropOv = new Ds2CropOverlayView(a);
        cropOv.setVisibility(View.GONE);
        previewBox.addView(cropOv, new FrameLayout.LayoutParams(-1, -1));

        final TextView chip = k.chip("Live Preview", DsGlassKit.GOLD_BRIGHT);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        clp.setMargins(k.dp(8), k.dp(8), 0, 0);
        previewBox.addView(chip, clp);
        split.addView(previewBox, new LinearLayout.LayoutParams(0, -1, 1.32f));

        final Bitmap[] srcBmp = new Bitmap[1], shownBmp = new Bitmap[1];
        final Handler ui = new Handler(Looper.getMainLooper());
        final boolean[] comparing = {false};

        final Runnable renderNow = () -> {
            if (srcBmp[0] == null) return;
            if (comparing[0]) {
                preview.setImageBitmap(srcBmp[0]);
                chip.setText("Original (Before)");
                cropOv.setVisibility(View.GONE);
                return;
            }
            boolean inCrop = tab[0] == 4;
            Bitmap next = Ds2MediaProcessor.renderPhoto(srcBmp[0], cur[0], !inCrop);
            if (next != null) {
                Bitmap old = shownBmp[0];
                shownBmp[0] = next;
                preview.setImageBitmap(next);
                if (old != null && old != srcBmp[0] && !old.isRecycled()) old.recycle();
                if (inCrop) {
                    cropOv.setMediaSize(next.getWidth(), next.getHeight());
                    cropOv.setCropNormalized(cur[0].cropL, cur[0].cropT, cur[0].cropR, cur[0].cropB);
                    cropOv.setVisibility(View.VISIBLE);
                    chip.setText("Drag box or corners to crop");
                } else {
                    cropOv.setVisibility(View.GONE);
                    chip.setText("Edited · " + next.getWidth() + "×" + next.getHeight());
                }
            }
        };
        final Runnable sched = () -> { ui.removeCallbacks(renderNow); ui.postDelayed(renderNow, 30); };
        final Runnable snapUndo = () -> { if (undo.size() >= 25) undo.removeFirst(); undo.addLast(cur[0].copy()); redo.clear(); };

        cropOv.setListener((l, t, r, b) -> { cur[0].cropL = l; cur[0].cropT = t; cur[0].cropR = r; cur[0].cropB = b; });

        new Thread(() -> {
            Bitmap b = Ds2CapturesPage.decode(item.file, 1280);
            ui.post(() -> { srcBmp[0] = b; renderNow.run(); });
        }).start();

        cmpBtn.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { comparing[0] = true; renderNow.run(); return true; }
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) { comparing[0] = false; renderNow.run(); return true; }
            return false;
        });

        LinearLayout right = k.column();
        right.setBackground(k.fill(DsGlassKit.PANEL, 12, DsGlassKit.BORDER));
        right.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
        final FrameLayout tabBody = new FrameLayout(a);
        final int[] photoScrollY = {0};
        final int[] lastPhotoTab = {-1};
        final ScrollView[] activePhotoSv = new ScrollView[1];
        final Runnable[] buildTab = new Runnable[1];
        buildTab[0] = () -> {
            if (activePhotoSv[0] != null && lastPhotoTab[0] == tab[0]) {
                photoScrollY[0] = activePhotoSv[0].getScrollY();
            } else if (lastPhotoTab[0] != tab[0]) {
                photoScrollY[0] = 0;
            }
            lastPhotoTab[0] = tab[0];
            tabBody.removeAllViews();
            final Ds2MediaProcessor.PhotoParams p = cur[0];
            LinearLayout l = k.column();
            if (tab[0] == 0) {
                l.addView(k.studioSlider("Exposure", -100, 100, p.exposure, 0, signedFmt(""), v -> { p.exposure = v; sched.run(); }));
                l.addView(k.studioSlider("Brightness", -100, 100, p.brightness, 0, signedFmt(""), v -> { p.brightness = v; sched.run(); }));
                l.addView(k.studioSlider("Contrast", 40, 200, p.contrast, 100, DsGlassKit.PERCENT, v -> { p.contrast = v; sched.run(); }));
                l.addView(k.studioSlider("Highlights", -100, 100, p.highlights, 0, signedFmt(""), v -> { p.highlights = v; sched.run(); }));
                l.addView(k.studioSlider("Shadows", -100, 100, p.shadows, 0, signedFmt(""), v -> { p.shadows = v; sched.run(); }));
                l.addView(k.studioSlider("Gamma", 50, 180, p.gamma, 100, DsGlassKit.PERCENT, v -> { p.gamma = v; sched.run(); }));
                l.addView(k.studioSlider("Matte Fade", 0, 100, p.fade, 0, DsGlassKit.PERCENT, v -> { p.fade = v; sched.run(); }));
            } else if (tab[0] == 1) {
                l.addView(k.studioSlider("Saturation", 0, 200, p.saturation, 100, DsGlassKit.PERCENT, v -> { p.saturation = v; sched.run(); }));
                l.addView(k.studioSlider("Vibrance", -50, 100, p.vibrance, 0, signedFmt(""), v -> { p.vibrance = v; sched.run(); }));
                l.addView(k.studioSlider("Temperature", -100, 100, p.warmth, 0, signedFmt(""), v -> { p.warmth = v; sched.run(); }));
                l.addView(k.studioSlider("Tint", -100, 100, p.tint, 0, signedFmt(""), v -> { p.tint = v; sched.run(); }));
                l.addView(k.studioSlider("Hue Shift", -180, 180, p.hue, 0, signedFmt("°"), v -> { p.hue = v; sched.run(); }));
                l.addView(k.section("RGB Channel Mixer"));
                l.addView(k.studioSlider("Red", 50, 150, p.redGain, 100, DsGlassKit.PERCENT, v -> { p.redGain = v; sched.run(); }));
                l.addView(k.studioSlider("Green", 50, 150, p.greenGain, 100, DsGlassKit.PERCENT, v -> { p.greenGain = v; sched.run(); }));
                l.addView(k.studioSlider("Blue", 50, 150, p.blueGain, 100, DsGlassKit.PERCENT, v -> { p.blueGain = v; sched.run(); }));
            } else if (tab[0] == 2) {
                l.addView(k.studioSlider("Sharpen", 0, 100, p.sharpen, 0, DsGlassKit.PERCENT, v -> { p.sharpen = v; sched.run(); }));
                l.addView(k.studioSlider("Blur", 0, 20, p.blur, 0, v -> v + "px", v -> { p.blur = v; sched.run(); }));
                l.addView(k.studioSlider("Vignette", 0, 100, p.vignette, 0, DsGlassKit.PERCENT, v -> { p.vignette = v; sched.run(); }));
                l.addView(k.studioSlider("Film Grain", 0, 100, p.grain, 0, DsGlassKit.PERCENT, v -> { p.grain = v; sched.run(); }));
                l.addView(k.studioSlider("Chromatic Aberration", 0, 100, p.chromaAb, 0, DsGlassKit.PERCENT, v -> { p.chromaAb = v; sched.run(); }));
                l.addView(k.studioSlider("Posterize", 0, 12, p.posterize, 0, v -> v < 3 ? "Off" : v + " lvls", v -> { p.posterize = v < 3 ? 0 : v; sched.run(); }));
                l.addView(k.row("2.35:1 Cinema Letterbox", null, k.toggle(p.letterbox, on -> { snapUndo.run(); p.letterbox = on == 1; renderNow.run(); })));
                l.addView(k.section("Frame Border"));
                for (int i = 0; i < Ds2MediaProcessor.FRAME_LABELS.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, Ds2MediaProcessor.FRAME_LABELS[i], p.frameStyle == i, () -> { snapUndo.run(); p.frameStyle = idx; renderNow.run(); buildTab[0].run(); }), k.gap(k.match(), 4));
                }
            } else if (tab[0] == 3) {
                l.addView(k.studioSlider("Look Intensity", 0, 100, p.lookIntensity, 100, DsGlassKit.PERCENT, v -> { p.lookIntensity = v; sched.run(); }));
                for (int i = 0; i < Ds2MediaProcessor.PHOTO_LOOKS.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, Ds2MediaProcessor.PHOTO_LOOKS[i], p.look == i, () -> { snapUndo.run(); p.look = idx; renderNow.run(); buildTab[0].run(); }), k.gap(k.match(), 4));
                }
            } else if (tab[0] == 4) {
                l.addView(k.note("Drag inside the box to move, or drag corners/edges to resize.", 2));
                l.addView(k.section("Aspect Ratio Lock"));
                for (int i = 0; i < Ds2MediaProcessor.CROP_LABELS.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, Ds2MediaProcessor.CROP_LABELS[i], p.cropPreset == i, () -> {
                        snapUndo.run(); p.cropPreset = idx; cropOv.setAspectLock(Ds2MediaProcessor.CROP_RATIOS[idx]); buildTab[0].run();
                    }), k.gap(k.match(), 4));
                }
                l.addView(k.button("Reset Crop Box", false, () -> { snapUndo.run(); p.cropPreset = 0; p.cropL = 0; p.cropT = 0; p.cropR = 1; p.cropB = 1; cropOv.resetCrop(); buildTab[0].run(); }), k.gap(k.match(), 6));
                l.addView(k.studioSlider("Fine Straighten", -45, 45, p.straightenDeg, 0, signedFmt("°"), v -> { p.straightenDeg = v; sched.run(); }));
                LinearLayout xf = k.rowLayout();
                xf.addView(k.button("-90°", false, () -> { snapUndo.run(); p.rotateDeg = (p.rotateDeg + 270) % 360; renderNow.run(); }), k.weight(1));
                addGapW(xf, k, k.button("+90°", false, () -> { snapUndo.run(); p.rotateDeg = (p.rotateDeg + 90) % 360; renderNow.run(); }), 6);
                l.addView(xf, k.gap(k.match(), 5));
                LinearLayout fl = k.rowLayout();
                fl.addView(k.button("Flip H", p.flipH, () -> { snapUndo.run(); p.flipH = !p.flipH; renderNow.run(); buildTab[0].run(); }), k.weight(1));
                addGapW(fl, k, k.button("Flip V", p.flipV, () -> { snapUndo.run(); p.flipV = !p.flipV; renderNow.run(); buildTab[0].run(); }), 6);
                l.addView(fl, k.gap(k.match(), 5));
            } else {
                l.addView(k.button(p.caption.isEmpty() ? "Add Text Caption…" : "Edit Text: \"" + p.caption + "\"", true, () -> {
                    EditText et = new EditText(a); et.setText(p.caption); et.setHint("Type caption…");
                    new AlertDialog.Builder(a).setTitle("Overlay Caption").setView(et)
                            .setPositiveButton("Apply", (d, w) -> { snapUndo.run(); p.caption = et.getText().toString(); renderNow.run(); buildTab[0].run(); })
                            .setNeutralButton("Clear", (d, w) -> { snapUndo.run(); p.caption = ""; renderNow.run(); buildTab[0].run(); })
                            .setNegativeButton("Cancel", null).show();
                }), k.match());
                l.addView(k.row("Volvision DSR Tag", "Subtle corner watermark when caption is empty", k.toggle(p.showWatermark, on -> { snapUndo.run(); p.showWatermark = on == 1; renderNow.run(); })));
                l.addView(k.studioSlider("Text Size", 18, 72, p.textSize, 32, v -> v + "pt", v -> { p.textSize = v; sched.run(); }));
                l.addView(k.section("Position"));
                for (int i = 0; i < Ds2MediaProcessor.TEXT_POS_LABELS.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, Ds2MediaProcessor.TEXT_POS_LABELS[i], p.textPos == i, () -> { p.textPos = idx; renderNow.run(); buildTab[0].run(); }), k.gap(k.match(), 4));
                }
                l.addView(k.section("Export Format"));
                for (int i = 0; i < Ds2MediaProcessor.PHOTO_FORMAT_LABELS.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, Ds2MediaProcessor.PHOTO_FORMAT_LABELS[i], p.formatIdx == i, () -> { p.formatIdx = idx; buildTab[0].run(); }), k.gap(k.match(), 4));
                }
            }
            final ScrollView sv = k.wrapScrollWithShadows(l);
            activePhotoSv[0] = sv;
            sv.setOnScrollChangeListener((v, sx, sy, osx, osy) -> photoScrollY[0] = sy);
            tabBody.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            if (photoScrollY[0] > 0) {
                final int keepY = photoScrollY[0];
                sv.post(() -> sv.scrollTo(0, keepY));
            }
        };

        right.addView(k.tabs(new String[] {"Light", "Color", "FX", "Looks", "Crop", "Text"}, 0, i -> { tab[0] = i; buildTab[0].run(); renderNow.run(); }), k.match());
        right.addView(tabBody, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 8));
        buildTab[0].run();

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 1f);
        rlp.leftMargin = k.dp(10);
        split.addView(right, rlp);
        shell.addView(split, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 8));

        k.clickable(undoBtn, () -> { if (!undo.isEmpty()) { redo.addLast(cur[0].copy()); cur[0] = undo.removeLast(); buildTab[0].run(); renderNow.run(); } });
        k.clickable(redoBtn, () -> { if (!redo.isEmpty()) { undo.addLast(cur[0].copy()); cur[0] = redo.removeLast(); buildTab[0].run(); renderNow.run(); } });
        k.clickable(resetBtn, () -> { snapUndo.run(); cur[0] = new Ds2MediaProcessor.PhotoParams(); cropOv.resetCrop(); buildTab[0].run(); renderNow.run(); });
        k.clickable(closeBtn, close);
        k.clickable(saveBtn, () -> savePhotoAsync(a, k, overlayHost, root, item.file,
                Ds2MediaStore.nextEditFile(a, item, Ds2MediaProcessor.photoExt(cur[0].formatIdx)), cur[0], onSaved));
        k.clickable(replaceBtn, () -> savePhotoAsync(a, k, overlayHost, root, item.file, item.file, cur[0], onSaved));

        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        overlayHost.addView(root, new FrameLayout.LayoutParams(-1, -1));
    }

    private static void savePhotoAsync(Activity a, DsGlassKit k, FrameLayout host, View studioView, File src, File dst,
                                       Ds2MediaProcessor.PhotoParams p, Runnable onSaved) {
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xC804060D);
        scrim.setClickable(true);
        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 18));
        card.setPadding(k.dp(20), k.dp(18), k.dp(20), k.dp(16));
        card.addView(k.title("Processing Photo Export", 16f), k.match());
        final TextView stage = k.text("Decoding full-resolution source…", 12.5f, 1, DsGlassKit.GOLD_BRIGHT);
        card.addView(stage, k.gap(k.match(), 8));
        final ProgressBar pb = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100); pb.setProgress(20);
        pb.setProgressTintList(android.content.res.ColorStateList.valueOf(DsGlassKit.GOLD_BRIGHT));
        card.addView(pb, k.gap(k.match(), 10));
        scrim.addView(card, new FrameLayout.LayoutParams(Math.min(k.dp(360), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.56f)), -2, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        new Thread(() -> {
            String err = null;
            try {
                a.runOnUiThread(() -> { pb.setProgress(50); stage.setText("Applying Studio grade, FX & overlays…"); });
                Ds2MediaProcessor.exportPhoto(src, dst, p);
                Ds2MediaStore.evict(dst);
                a.runOnUiThread(() -> { pb.setProgress(100); stage.setText("Export complete!"); });
            } catch (Throwable t) { err = t.getMessage(); }
            final String fe = err;
            a.runOnUiThread(() -> {
                host.removeView(scrim);
                if (fe != null) Toast.makeText(a, "Export failed: " + fe, Toast.LENGTH_LONG).show();
                else { Toast.makeText(a, "Saved into stack: " + dst.getName(), Toast.LENGTH_SHORT).show(); host.removeView(studioView); if (onSaved != null) onSaved.run(); }
            });
        }, "ds2-photo-save").start();
    }

    static void openVideoEditor(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                                final Ds2MediaStore.Item item, final Runnable onSaved) {
        Ds2VideoStudioUI.open(a, k, overlayHost, item, onSaved);
    }

    private static void openVideoEditorLegacy(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                                final Ds2MediaStore.Item item, final Runnable onSaved) {
        final Ds2MediaStore.VideoMeta meta = Ds2MediaStore.videoMeta(item.file);
        final long durMs = Math.max(1000L, meta.durationMs);
        final int durDs = Math.max(10, (int) Math.ceil(durMs / 100.0));
        final Ds2MediaProcessor.VideoParams p = new Ds2MediaProcessor.VideoParams();
        p.startMs = 0; p.endMs = durMs;
        final int[] tab = {0};

        LauncherMusic.pushDuck();
        final boolean[] unducked = {false};
        final FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0xFA06070B);
        root.setClickable(true);

        LinearLayout shell = k.column();
        shell.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10));

        LinearLayout top = k.rowLayout();
        top.addView(k.title("Volvision Studio · Video", 17f), k.weight(1));
        TextView snapBtn = smallBtn(k, "Snap Frame", false);
        TextView audBtn = smallBtn(k, "Extract .m4a", false);
        TextView expBtn = smallBtn(k, "Save v" + (item.version + 1) + " MP4", true);
        TextView closeBtn = smallBtn(k, "Close", false);
        top.addView(snapBtn, k.wrap());
        addGap(top, k, audBtn, 6);
        addGap(top, k, expBtn, 8);
        addGap(top, k, closeBtn, 6);
        shell.addView(top, k.match());

        LinearLayout split = k.rowLayout();
        LinearLayout left = k.column();
        FrameLayout vBox = new FrameLayout(a);
        vBox.setBackgroundColor(0xFF000000);
        final VideoView vv = new VideoView(a);
        vBox.addView(vv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        final Ds2CropOverlayView vCrop = new Ds2CropOverlayView(a);
        vCrop.setMediaSize(Math.max(16, meta.width > 0 ? meta.width : 1280), Math.max(16, meta.height > 0 ? meta.height : 720));
        vCrop.setVisibility(View.GONE);
        vCrop.setListener((l, t, r, b) -> { p.cropL = l; p.cropT = t; p.cropR = r; p.cropB = b; });
        vBox.addView(vCrop, new FrameLayout.LayoutParams(-1, -1));

        final TextView chip = k.chip("Original · 1.0x", DsGlassKit.GOLD_BRIGHT);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        clp.setMargins(k.dp(8), k.dp(8), 0, 0);
        vBox.addView(chip, clp);
        left.addView(vBox, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout transport = k.rowLayout();
        transport.setPadding(k.dp(8), k.dp(6), k.dp(8), k.dp(6));
        transport.setBackground(k.fill(DsGlassKit.PANEL, 10, DsGlassKit.BORDER));
        final TextView playBtn = smallBtn(k, "Pause", false);
        transport.addView(playBtn, k.wrap());
        final TextView rangeLbl = k.text("Trim: " + fmtDs(0) + " – " + fmtDs(durDs), 11.5f, 1, DsGlassKit.BONE);
        rangeLbl.setPadding(k.dp(10), 0, 0, 0);
        transport.addView(rangeLbl, k.weight(1));
        left.addView(transport, k.gap(k.match(), 6));
        split.addView(left, new LinearLayout.LayoutParams(0, -1, 1.25f));

        final Handler ui = new Handler(Looper.getMainLooper());
        final MediaPlayer[] mpRef = new MediaPlayer[1];
        final boolean[] alive = {true};
        final Runnable loopGuard = new Runnable() {
            @Override public void run() {
                if (!alive[0]) return;
                try { if (vv.isPlaying()) { int pos = vv.getCurrentPosition(); if (pos >= p.endMs || pos < p.startMs - 400) vv.seekTo((int) p.startMs); } } catch (Throwable ignored) { }
                ui.postDelayed(this, 160);
            }
        };

        vv.setVideoPath(item.file.getAbsolutePath());
        vv.setOnPreparedListener(mp -> { mpRef[0] = mp; mp.setLooping(true); vv.seekTo((int) p.startMs); vv.start(); ui.post(loopGuard); });
        k.clickable(playBtn, () -> { if (vv.isPlaying()) { vv.pause(); playBtn.setText("Play"); } else { vv.start(); playBtn.setText("Pause"); } });

        final Runnable sync = () -> {
            rangeLbl.setText("Trim: " + fmtDs((int) (p.startMs / 100L)) + " – " + fmtDs((int) (p.endMs / 100L)));
            float sp = Ds2MediaProcessor.SPEED_VALUES[p.speedIdx];
            chip.setText(tab[0] == 1 ? "Drag box or corners to crop" : Ds2MediaProcessor.VIDEO_LOOKS[p.lookIdx] + " · " + sp + "x");
            vCrop.setVisibility(tab[0] == 1 ? View.VISIBLE : View.GONE);
            if (mpRef[0] != null) try { float vol = p.audioMode == 2 ? 0f : Math.min(1f, p.audioVolume / 100f); mpRef[0].setVolume(vol, vol); mpRef[0].setPlaybackParams(mpRef[0].getPlaybackParams().setSpeed(sp)); } catch (Throwable ignored) { }
        };

        LinearLayout right = k.column();
        right.setBackground(k.fill(DsGlassKit.PANEL, 12, DsGlassKit.BORDER));
        right.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
        final FrameLayout tabBody = new FrameLayout(a);
        final int[] videoScrollY = {0};
        final int[] lastVideoTab = {-1};
        final ScrollView[] activeVideoSv = new ScrollView[1];
        final Runnable[] buildTab = new Runnable[1];
        buildTab[0] = () -> {
            if (activeVideoSv[0] != null && lastVideoTab[0] == tab[0]) {
                videoScrollY[0] = activeVideoSv[0].getScrollY();
            } else if (lastVideoTab[0] != tab[0]) {
                videoScrollY[0] = 0;
            }
            lastVideoTab[0] = tab[0];
            tabBody.removeAllViews();
            LinearLayout l = k.column();
            if (tab[0] == 0) {
                l.addView(k.stacked("Trim Start (0.1s)", null, k.slider(0, Math.max(5, durDs - 5), (int) (p.startMs / 100L), v -> fmtDs(v), v -> {
                    p.startMs = v * 100L; if (p.endMs <= p.startMs + 500) p.endMs = Math.min(durMs, p.startMs + 500);
                    try { vv.seekTo((int) p.startMs); } catch (Throwable ignored) { } sync.run();
                })));
                l.addView(k.stacked("Trim End (0.1s)", null, k.slider(5, durDs, (int) Math.min(durDs, Math.max(5, p.endMs / 100L)), v -> fmtDs(v), v -> {
                    p.endMs = Math.min(durMs, v * 100L); if (p.endMs <= p.startMs + 500) p.startMs = Math.max(0L, p.endMs - 500); sync.run();
                })));
                l.addView(k.section("Speed"));
                for (int i = 0; i < Ds2MediaProcessor.SPEED_LABELS.length; i++) { final int idx = i; l.addView(pickRow(k, Ds2MediaProcessor.SPEED_LABELS[i], p.speedIdx == i, () -> { p.speedIdx = idx; sync.run(); buildTab[0].run(); }), k.gap(k.match(), 4)); }
                l.addView(k.section("Resolution & Codec"));
                for (int i = 0; i < Ds2MediaProcessor.RES_LABELS.length; i++) { final int idx = i; l.addView(pickRow(k, Ds2MediaProcessor.RES_LABELS[i], p.resIdx == i, () -> { p.resIdx = idx; buildTab[0].run(); }), k.gap(k.match(), 4)); }
                l.addView(k.row("H.265 (HEVC) export", null, k.toggle(p.useHevc, on -> p.useHevc = on == 1)));
            } else if (tab[0] == 1) {
                l.addView(k.note("Drag inside the box to move, or drag corners/edges to resize.", 2));
                for (int i = 0; i < Ds2MediaProcessor.CROP_LABELS.length; i++) { final int idx = i; l.addView(pickRow(k, Ds2MediaProcessor.CROP_LABELS[i], p.cropPreset == i, () -> { p.cropPreset = idx; vCrop.setAspectLock(Ds2MediaProcessor.CROP_RATIOS[idx]); buildTab[0].run(); }), k.gap(k.match(), 4)); }
                l.addView(k.button("Reset Crop", false, () -> { p.cropPreset = 0; p.cropL = 0; p.cropT = 0; p.cropR = 1; p.cropB = 1; vCrop.resetCrop(); buildTab[0].run(); }), k.gap(k.match(), 6));
                LinearLayout r1 = k.rowLayout();
                r1.addView(k.button("-90°", false, () -> { p.rotateDeg = (p.rotateDeg + 270) % 360; Toast.makeText(a, "Rotation: " + p.rotateDeg + "°", Toast.LENGTH_SHORT).show(); }), k.weight(1));
                addGapW(r1, k, k.button("+90°", false, () -> { p.rotateDeg = (p.rotateDeg + 90) % 360; Toast.makeText(a, "Rotation: " + p.rotateDeg + "°", Toast.LENGTH_SHORT).show(); }), 6);
                l.addView(r1, k.gap(k.match(), 5));
            } else if (tab[0] == 2) {
                l.addView(k.section("GPU Shader Look"));
                for (int i = 0; i < Ds2MediaProcessor.VIDEO_LOOKS.length; i++) { final int idx = i; l.addView(pickRow(k, Ds2MediaProcessor.VIDEO_LOOKS[i], p.lookIdx == i, () -> { p.lookIdx = idx; sync.run(); buildTab[0].run(); }), k.gap(k.match(), 4)); }
                l.addView(k.section("Tone & FX"));
                l.addView(k.studioSlider("Brightness", -50, 50, p.brightness, 0, signedFmt(""), v -> p.brightness = v));
                l.addView(k.studioSlider("Contrast", 50, 180, p.contrast, 100, DsGlassKit.PERCENT, v -> p.contrast = v));
                l.addView(k.studioSlider("Saturation", 0, 200, p.saturation, 100, DsGlassKit.PERCENT, v -> p.saturation = v));
                l.addView(k.studioSlider("Warmth", -50, 50, p.warmth, 0, signedFmt(""), v -> p.warmth = v));
                l.addView(k.studioSlider("Sharpen", 0, 100, p.sharpen, 0, DsGlassKit.PERCENT, v -> p.sharpen = v));
                l.addView(k.studioSlider("Vignette", 0, 100, p.vignette, 0, DsGlassKit.PERCENT, v -> p.vignette = v));
                l.addView(k.studioSlider("Film Grain", 0, 100, p.grain, 0, DsGlassKit.PERCENT, v -> p.grain = v));
                l.addView(k.row("2.35:1 Letterbox", null, k.toggle(p.letterbox, on -> p.letterbox = on == 1)));
            } else {
                l.addView(k.section("Audio Track"));
                for (int i = 0; i < Ds2MediaProcessor.AUDIO_MODES.length; i++) { final int idx = i; l.addView(pickRow(k, Ds2MediaProcessor.AUDIO_MODES[i], p.audioMode == i, () -> { p.audioMode = idx; sync.run(); buildTab[0].run(); }), k.gap(k.match(), 4)); }
                if (p.audioMode != 2) {
                    l.addView(k.section("EQ Presets"));
                    for (int i = 0; i < Ds2MediaProcessor.EQ_PRESET_NAMES.length; i++) {
                        final int idx = i;
                        l.addView(pickRow(k, Ds2MediaProcessor.EQ_PRESET_NAMES[i], p.eqPresetIdx == i, () -> {
                            p.eqPresetIdx = idx; p.audioMode = 1; int[] eq = Ds2MediaProcessor.EQ_PRESET_VALUES[idx];
                            p.eq60 = eq[0]; p.eq230 = eq[1]; p.eq910 = eq[2]; p.eq3600 = eq[3]; p.eq12000 = eq[4]; buildTab[0].run();
                        }), k.gap(k.match(), 4));
                    }
                    l.addView(k.section("5-Band Parametric EQ"));
                    l.addView(k.studioSlider("60 Hz (Sub-Bass)", -12, 12, p.eq60, 0, signedFmt(" dB"), v -> { p.eq60 = v; p.audioMode = 1; }));
                    l.addView(k.studioSlider("230 Hz (Warmth)", -12, 12, p.eq230, 0, signedFmt(" dB"), v -> { p.eq230 = v; p.audioMode = 1; }));
                    l.addView(k.studioSlider("910 Hz (Mid)", -12, 12, p.eq910, 0, signedFmt(" dB"), v -> { p.eq910 = v; p.audioMode = 1; }));
                    l.addView(k.studioSlider("3.6 kHz (Presence)", -12, 12, p.eq3600, 0, signedFmt(" dB"), v -> { p.eq3600 = v; p.audioMode = 1; }));
                    l.addView(k.studioSlider("12 kHz (Air)", -12, 12, p.eq12000, 0, signedFmt(" dB"), v -> { p.eq12000 = v; p.audioMode = 1; }));
                    l.addView(k.section("Dynamics & Mastering"));
                    l.addView(k.studioSlider("Master Gain", 0, 250, p.audioVolume, 100, DsGlassKit.PERCENT, v -> { p.audioVolume = v; if (v != 100) p.audioMode = 1; sync.run(); }));
                    l.addView(k.studioSlider("Compressor", 0, 100, p.compressor, 0, DsGlassKit.PERCENT, v -> { p.compressor = v; if (v > 0) p.audioMode = 1; }));
                    l.addView(k.studioSlider("Noise Gate", 0, 100, p.noiseGate, 0, DsGlassKit.PERCENT, v -> { p.noiseGate = v; if (v > 0) p.audioMode = 1; }));
                    l.addView(k.studioSlider("Stereo Width", 0, 180, p.stereoWidth, 100, DsGlassKit.PERCENT, v -> { p.stereoWidth = v; if (v != 100) p.audioMode = 1; }));
                    l.addView(k.studioSlider("Hall Reverb", 0, 100, p.reverb, 0, DsGlassKit.PERCENT, v -> { p.reverb = v; if (v > 0) p.audioMode = 1; }));
                    l.addView(k.studioSlider("Fade In", 0, 50, p.fadeInDs, 0, v -> String.format(Locale.ROOT, "%.1fs", v / 10f), v -> { p.fadeInDs = v; if (v > 0) p.audioMode = 1; }));
                    l.addView(k.studioSlider("Fade Out", 0, 50, p.fadeOutDs, 0, v -> String.format(Locale.ROOT, "%.1fs", v / 10f), v -> { p.fadeOutDs = v; if (v > 0) p.audioMode = 1; }));
                    l.addView(k.row("Auto-Normalize Peak", null, k.toggle(p.normalize, on -> { p.normalize = on == 1; if (on == 1) p.audioMode = 1; })));
                }
            }
            final ScrollView sv = k.wrapScrollWithShadows(l);
            activeVideoSv[0] = sv;
            sv.setOnScrollChangeListener((v, sx, sy, osx, osy) -> videoScrollY[0] = sy);
            tabBody.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            if (videoScrollY[0] > 0) {
                final int keepY = videoScrollY[0];
                sv.post(() -> sv.scrollTo(0, keepY));
            }
        };

        right.addView(k.tabs(new String[] {"Trim", "Crop", "Grade", "Audio"}, 0, i -> { tab[0] = i; buildTab[0].run(); sync.run(); }), k.match());
        right.addView(tabBody, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 8));
        buildTab[0].run();

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 1f);
        rlp.leftMargin = k.dp(10);
        split.addView(right, rlp);
        shell.addView(split, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 8));

        Runnable cleanup = () -> { alive[0] = false; ui.removeCallbacks(loopGuard); try { vv.stopPlayback(); } catch (Throwable ignored) { } if (!unducked[0]) { unducked[0] = true; LauncherMusic.popDuck(); } };
        k.clickable(closeBtn, () -> { cleanup.run(); overlayHost.removeView(root); });
        k.clickable(snapBtn, () -> {
            long pos = Math.max(0L, vv.getCurrentPosition());
            String st = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            File dst = new File(Ds2MediaStore.photosDir(a), "snap-" + st + ".png");
            new Thread(() -> {
                String err = null;
                try { Ds2MediaProcessor.snapshotVideoFrame(item.file, pos, dst); } catch (Throwable t) { err = t.getMessage(); }
                final String fe = err;
                a.runOnUiThread(() -> Toast.makeText(a, fe != null ? "Snapshot failed: " + fe : "Saved frame to Photos: " + dst.getName(), Toast.LENGTH_SHORT).show());
            }).start();
        });
        k.clickable(expBtn, () -> {
            p.audioOnlyExtract = false; cleanup.run(); overlayHost.removeView(root);
            runVideoExport(a, k, overlayHost, item.file, Ds2MediaStore.nextEditFile(a, item, "mp4"), p, onSaved);
        });
        k.clickable(audBtn, () -> {
            p.audioOnlyExtract = true; if (p.audioMode == 2) p.audioMode = 1; cleanup.run(); overlayHost.removeView(root);
            String st = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            runVideoExport(a, k, overlayHost, item.file, new File(Ds2MediaStore.audioDir(a), "audio-" + st + ".m4a"), p, onSaved);
        });

        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        overlayHost.addView(root, new FrameLayout.LayoutParams(-1, -1));
    }

    private static void runVideoExport(Activity a, DsGlassKit k, FrameLayout overlayHost, File src, File dst,
                                       Ds2MediaProcessor.VideoParams p, Runnable onSaved) {
        final boolean[] cancel = {false};
        FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xD805060A);
        scrim.setClickable(true);
        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 14, DsGlassKit.BORDER));
        card.setPadding(k.dp(20), k.dp(18), k.dp(20), k.dp(16));
        card.addView(k.title(p.audioOnlyExtract ? "Extracting Studio Audio…" : "Rendering Studio MP4…", 17f));
        final TextView stage = k.text("Preparing… 0%", 13f, 1, DsGlassKit.GOLD_BRIGHT);
        stage.setPadding(0, k.dp(10), 0, k.dp(12));
        card.addView(stage);
        card.addView(k.button("Cancel", false, () -> { cancel[0] = true; stage.setText("Cancelling…"); }), k.match());
        scrim.addView(card, new FrameLayout.LayoutParams(Math.min(k.dp(380), a.getResources().getDisplayMetrics().widthPixels - k.dp(40)), -2, Gravity.CENTER));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        new Thread(() -> {
            String err = null;
            try {
                Ds2MediaProcessor.processVideo(src, dst, p, new Ds2MediaProcessor.Progress() {
                    private String last = "Processing…";
                    @Override public void onProgress(int pct, String st) {
                        if (st != null) last = st;
                        final String txt = last + " (" + pct + "%)";
                        a.runOnUiThread(() -> stage.setText(txt));
                    }
                    @Override public boolean cancelled() { return cancel[0]; }
                });
            } catch (Throwable t) { err = t.getMessage(); }
            final String fe = err;
            a.runOnUiThread(() -> {
                overlayHost.removeView(scrim);
                if (cancel[0]) Toast.makeText(a, "Export cancelled", Toast.LENGTH_SHORT).show();
                else if (fe != null) Toast.makeText(a, "Export failed: " + fe, Toast.LENGTH_LONG).show();
                else { Toast.makeText(a, "Exported " + dst.getName() + " (" + Ds2MediaStore.formatSize(dst.length()) + ")", Toast.LENGTH_SHORT).show(); if (onSaved != null) onSaved.run(); }
            });
        }).start();
    }

    private static TextView smallBtn(DsGlassKit k, String label, boolean primary) {
        TextView b = k.button(label, primary, null);
        b.setTextSize(12f); b.setPadding(k.dp(10), k.dp(6), k.dp(10), k.dp(6)); b.setMinHeight(k.dp(32));
        return b;
    }
    private static void addGap(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.wrap(); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
    private static void addGapW(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.weight(1); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
    private static View pickRow(DsGlassKit k, String label, boolean on, Runnable click) {
        LinearLayout r = k.rowLayout();
        r.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
        r.setBackground(on ? k.fill(0x2EC9A55C, 8, DsGlassKit.BORDER) : k.glassState(8));
        TextView t = k.text(label, 12.5f, on ? 2 : 1, on ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(t, k.weight(1));
        if (on) r.addView(k.text("✓", 12f, 2, DsGlassKit.GOLD), k.wrap());
        k.clickable(r, click);
        return r;
    }
    private static DsGlassKit.Format signedFmt(String s) { return v -> (v > 0 ? "+" : "") + v + s; }
    private static String fmtDs(int ds) { return String.format(Locale.ROOT, "%02d:%02d.%d", (ds / 10) / 60, (ds / 10) % 60, ds % 10); }
}
