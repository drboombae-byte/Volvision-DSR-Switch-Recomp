package com.dsr.volyre.vision;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;

/**
 * Unified Volvision Studio Export Modal (opened from top header "Export" button):
 *  - Eliminates duplicate Export tabs and top-bar Save/Replace clutter.
 *  - Defaults to Original Quality / Original Resolution / Original FPS / Lossless PNG everywhere.
 */
final class Ds2StudioExportModal {
    private Ds2StudioExportModal() { }

    interface PhotoExportAction {
        void onExport(File destFile);
    }

    interface VideoExportAction {
        void onExportMp4(File destFile);
        void onExtractAudio(File destFile);
    }

    static void showPhotoExport(final Activity a, final DsGlassKit k, final FrameLayout host,
                                final Ds2MediaStore.Item item, final Ds2MediaProcessor.PhotoParams p,
                                final PhotoExportAction action) {
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xC804060D);
        scrim.setClickable(true);
        final Runnable close = () -> host.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        final LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(18), k.dp(16), k.dp(18), k.dp(14));
        card.setClickable(true);

        final FrameLayout contentHost = new FrameLayout(a);
        final boolean[] overwrite = {false};

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            final int keepScrollY = DsGlassKit.captureHostScrollY(contentHost);
            contentHost.removeAllViews();
            LinearLayout l = k.column();
            l.addView(k.section("Save Destination"));
            LinearLayout dstRow = k.rowLayout();
            dstRow.addView(pillBtn(k, "New Version (v" + (item.version + 1) + ")", !overwrite[0], () -> { overwrite[0] = false; rebuild[0].run(); }), k.weight(1));
            LinearLayout.LayoutParams rlp = k.weight(1); rlp.leftMargin = k.dp(6);
            dstRow.addView(pillBtn(k, "Replace Original", overwrite[0], () -> { overwrite[0] = true; rebuild[0].run(); }), rlp);
            l.addView(dstRow, k.gap(k.match(), 4));

            l.addView(k.section("Format (Default: Original Lossless PNG)"));
            for (int i = 0; i < Ds2MediaProcessor.PHOTO_FORMAT_LABELS.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2MediaProcessor.PHOTO_FORMAT_LABELS[i], p.formatIdx == i, () -> { p.formatIdx = idx; rebuild[0].run(); }), k.gap(k.match(), 3));
            }
            if (p.formatIdx != 0) {
                l.addView(k.studioSlider("Quality", 50, 100, p.exportQuality, 100, DsGlassKit.PERCENT, v -> p.exportQuality = v));
            }

            l.addView(k.section("Output Resolution (Default: Original)"));
            for (int i = 0; i < Ds2PhotoEngine.EXPORT_RES_LABELS.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2PhotoEngine.EXPORT_RES_LABELS[i], p.exportResIdx == i, () -> { p.exportResIdx = idx; rebuild[0].run(); }), k.gap(k.match(), 3));
            }

            ScrollView sv = k.wrapScrollWithShadows(l);
            contentHost.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            DsGlassKit.lockScrollY(sv, keepScrollY);
        };

        LinearLayout hdr = k.rowLayout();
        hdr.addView(k.title("Export Photo", 17f), k.weight(1));
        hdr.addView(k.chip("Original Default", DsGlassKit.GOLD_BRIGHT), k.wrap());
        card.addView(hdr, k.match());

        int maxH = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.56f);
        card.addView(contentHost, k.gap(new LinearLayout.LayoutParams(-1, maxH), 8));
        rebuild[0].run();

        LinearLayout footer = k.rowLayout();
        footer.addView(k.button("Cancel", false, close), k.weight(1));
        LinearLayout.LayoutParams exLp = k.weight(1.4f); exLp.leftMargin = k.dp(8);
        footer.addView(k.button("Start Export", true, () -> {
            close.run();
            File dst = overwrite[0] ? item.file : Ds2MediaStore.nextEditFile(a, item, Ds2MediaProcessor.photoExt(p.formatIdx));
            if (action != null) action.onExport(dst);
        }), exLp);
        card.addView(footer, k.gap(k.match(), 10));

        int w = Math.min(k.dp(460), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.66f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
    }

    static void showVideoExport(final Activity a, final DsGlassKit k, final FrameLayout host,
                                final Ds2MediaStore.Item item, final Ds2MediaProcessor.VideoParams p,
                                final VideoExportAction action) {
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xC804060D);
        scrim.setClickable(true);
        final Runnable close = () -> host.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        final LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(18), k.dp(16), k.dp(18), k.dp(14));
        card.setClickable(true);

        final FrameLayout contentHost = new FrameLayout(a);
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            final int keepScrollY = DsGlassKit.captureHostScrollY(contentHost);
            contentHost.removeAllViews();
            LinearLayout l = k.column();
            long outDur = Ds2VideoProject.totalTimelineMs(p);
            l.addView(k.note("Duration: " + Ds2VideoProject.fmtTimecode(outDur)
                    + " · " + p.segments.size() + " segment(s) · "
                    + p.fxClips.size() + " FX · " + (p.textLayers.size() + p.overlayLayers.size()) + " layer(s)", 0));

            l.addView(k.section("Resolution (Default: Original)"));
            for (int i = 0; i < Ds2MediaProcessor.RES_LABELS.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2MediaProcessor.RES_LABELS[i], p.resIdx == i, () -> { p.resIdx = idx; rebuild[0].run(); }), k.gap(k.match(), 3));
            }
            l.addView(k.section("Frame Rate (Default: Original FPS)"));
            for (int i = 0; i < Ds2VideoProject.FPS_LABELS.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2VideoProject.FPS_LABELS[i], p.fpsIdx == i, () -> { p.fpsIdx = idx; rebuild[0].run(); }), k.gap(k.match(), 3));
            }
            l.addView(k.section("Video Quality / Bitrate (Default: Original Quality)"));
            for (int i = 0; i < Ds2MediaProcessor.BITRATE_LABELS.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2MediaProcessor.BITRATE_LABELS[i], p.bitrateIdx == i, () -> { p.bitrateIdx = idx; rebuild[0].run(); }), k.gap(k.match(), 3));
            }
            l.addView(k.row("H.265 (HEVC) Codec", "Smaller file at same quality", k.toggle(p.useHevc, on -> p.useHevc = on == 1)));

            ScrollView sv = k.wrapScrollWithShadows(l);
            contentHost.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            DsGlassKit.lockScrollY(sv, keepScrollY);
        };

        LinearLayout hdr = k.rowLayout();
        hdr.addView(k.title("Export Video", 17f), k.weight(1));
        hdr.addView(k.chip("Original Default", DsGlassKit.GOLD_BRIGHT), k.wrap());
        card.addView(hdr, k.match());

        int maxH = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.56f);
        card.addView(contentHost, k.gap(new LinearLayout.LayoutParams(-1, maxH), 8));
        rebuild[0].run();

        LinearLayout footer = k.rowLayout();
        footer.addView(k.button("Cancel", false, close), k.weight(0.85f));
        LinearLayout.LayoutParams audLp = k.weight(1f); audLp.leftMargin = k.dp(6);
        footer.addView(k.button("Audio .m4a", false, () -> {
            close.run();
            String st = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date());
            if (action != null) action.onExtractAudio(new File(Ds2MediaStore.audioDir(a), "audio-" + st + ".m4a"));
        }), audLp);
        LinearLayout.LayoutParams expLp = k.weight(1.35f); expLp.leftMargin = k.dp(6);
        footer.addView(k.button("Export MP4", true, () -> {
            close.run();
            if (action != null) action.onExportMp4(Ds2MediaStore.nextEditFile(a, item, "mp4"));
        }), expLp);
        card.addView(footer, k.gap(k.match(), 10));

        int w = Math.min(k.dp(480), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.68f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
    }

    private static View pickRow(DsGlassKit k, String label, boolean on, Runnable click) {
        LinearLayout r = k.rowLayout();
        r.setPadding(k.dp(10), k.dp(7), k.dp(10), k.dp(7));
        r.setBackground(on ? k.fill(0x2EC9A55C, 8) : k.glassState(8));
        TextView t = k.text(label, 12f, on ? 2 : 1, on ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        r.addView(t, k.weight(1));
        if (on) r.addView(k.text("✓", 12f, 2, DsGlassKit.GOLD_BRIGHT), k.wrap());
        k.clickable(r, click);
        return r;
    }

    private static TextView pillBtn(DsGlassKit k, String label, boolean active, Runnable click) {
        TextView b = k.button(label, active, click);
        b.setTextSize(11.5f);
        b.setPadding(k.dp(10), k.dp(6), k.dp(10), k.dp(6));
        b.setMinHeight(k.dp(32));
        return b;
    }
}
