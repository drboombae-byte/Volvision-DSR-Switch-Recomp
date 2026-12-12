package com.dsr.volyre.vision;

import android.app.Activity;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/**
 * Volvision Studio v3 Unified Expand / Collapse Layers Drawer:
 *  - Shows EVERY layer in one clean stack (Text Layers, Image Overlays & Cutouts, Stickers,
 *    plus Video FX Clips & BGM Music Track when in Video Studio, above the locked Base Media layer).
 *  - Every row supports: Select & Jump to Edit, Eye (Show/Hide), Lock, Z-Order Up/Down, Duplicate & Delete.
 *  - Quick footer buttons to add new Text, Image Overlay or Sticker directly from the drawer.
 */
final class Ds2LayersDrawer {
    private Ds2LayersDrawer() { }

    interface Host {
        boolean isVideoMode();
        String baseMediaLabel();
        List<Ds2StudioLayers.TextLayer> textLayers();
        List<Ds2StudioLayers.OverlayLayer> overlayLayers();
        List<Ds2VideoProject.EffectClip> fxClips(); // null in Photo Studio
        String bgmLabel();                          // null if none
        int selectedKind();
        int selectedId();
        void snapUndo();
        void onJumpToText(int layerId);
        void onJumpToOverlay(int layerId);
        void onJumpToFx(int fxId);
        void onJumpToMusic();
        void onRemoveBgm();
        void onAddNewText();
        void onAddNewOverlay();
        void onAddNewSticker();
        void onLayersChanged();
        default List<Ds2VideoProject.AudioClip> audioClips() { return null; }
        default void onJumpToAudio(int clipId) { onJumpToMusic(); }
        default void onEditAudioInStudio(int clipId) { }
        default void onAddNewVideoOverlay() { }
        default void onExtractAudioLayer() { }
    }

    static int countAllLayers(Host h) {
        int n = 1; // Base Photo/Video
        if (h.textLayers() != null) n += h.textLayers().size();
        if (h.overlayLayers() != null) n += h.overlayLayers().size();
        if (h.fxClips() != null) n += h.fxClips().size();
        List<Ds2VideoProject.AudioClip> acs = h.audioClips();
        if (acs != null) n += acs.size();
        else if (h.bgmLabel() != null && !h.bgmLabel().isEmpty()) n++;
        return n;
    }

    static String pillLabel(Host h, boolean expanded) {
        return "Layers (" + countAllLayers(h) + ")";
    }

    private static void syncTriggerIcon(DsGlassKit k, TextView btn, Host h, boolean expanded) {
        if (btn == null) return;
        btn.setText(pillLabel(h, expanded));
        Ds2StudioIcons.setLeftIcon(k, btn, "layers", DsGlassKit.GOLD_BRIGHT, 13);
        Ds2StudioIcons.setRightIcon(k, btn, expanded ? "chevron_up" : "chevron_down", DsGlassKit.DIM, 11);
    }

    static void toggle(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                       final Host h, final TextView triggerBtn) {
        final String TAG = "vv_layers_drawer";
        for (int i = overlayHost.getChildCount() - 1; i >= 0; i--) {
            View child = overlayHost.getChildAt(i);
            if (TAG.equals(child.getTag())) {
                overlayHost.removeViewAt(i);
                syncTriggerIcon(k, triggerBtn, h, false);
                return;
            }
        }
        open(a, k, overlayHost, h, triggerBtn, TAG);
    }

    private static void open(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                             final Host h, final TextView triggerBtn, final String tag) {
        syncTriggerIcon(k, triggerBtn, h, true);

        final FrameLayout scrim = new FrameLayout(a);
        scrim.setTag(tag);
        scrim.setBackgroundColor(0x8804060D);
        scrim.setClickable(true);

        final Runnable close = () -> {
            overlayHost.removeView(scrim);
            syncTriggerIcon(k, triggerBtn, h, false);
        };
        scrim.setOnClickListener(v -> close.run());

        LinearLayout drawer = k.column();
        drawer.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 18));
        drawer.setPadding(k.dp(14), k.dp(12), k.dp(14), k.dp(12));
        drawer.setClickable(true);

        LinearLayout hdr = k.rowLayout();
        final TextView titleTv = k.title("Layers (" + countAllLayers(h) + ")", 15.5f);
        hdr.addView(titleTv, k.weight(1));
        TextView colBtn = miniBtn(k, "Collapse", false, close);
        Ds2StudioIcons.setRightIcon(k, colBtn, "chevron_up", DsGlassKit.BONE, 12);
        hdr.addView(colBtn, k.wrap());
        drawer.addView(hdr, k.match());

        final FrameLayout listHost = new FrameLayout(a);
        drawer.addView(listHost, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 8));

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            titleTv.setText("Layers (" + countAllLayers(h) + ")");
            syncTriggerIcon(k, triggerBtn, h, true);
            final int keepScrollY = DsGlassKit.captureHostScrollY(listHost);
            listHost.removeAllViews();

            LinearLayout col = k.column();
            col.setPadding(0, k.dp(2), k.dp(3), k.dp(8));

            // 1. Text Layers (top-most first)
            List<Ds2StudioLayers.TextLayer> texts = h.textLayers();
            if (texts != null && !texts.isEmpty()) {
                col.addView(k.section("Text Layers (" + texts.size() + ")"));
                for (int i = texts.size() - 1; i >= 0; i--) {
                    final int idx = i;
                    final Ds2StudioLayers.TextLayer tl = texts.get(i);
                    boolean sel = (h.selectedKind() == Ds2StudioLayers.LAYER_TEXT && h.selectedId() == tl.id);
                    String timing = (h.isVideoMode() && tl.endMs < Long.MAX_VALUE)
                            ? (" · " + Ds2VideoProject.fmtTimecode(tl.startMs) + "–" + Ds2VideoProject.fmtTimecode(tl.endMs)) : "";
                    col.addView(layerRow(k, "T", tl.text.replace('\n', ' '), (tl.visible ? "Visible" : "Hidden") + timing,
                            sel, tl.visible, tl.locked, 0xFFDFC07A,
                            () -> { close.run(); h.onJumpToText(tl.id); },
                            () -> { h.snapUndo(); tl.visible = !tl.visible; h.onLayersChanged(); rebuild[0].run(); },
                            () -> { tl.locked = !tl.locked; h.onLayersChanged(); rebuild[0].run(); },
                            idx + 1 < texts.size() ? () -> { texts.remove(idx); texts.add(idx + 1, tl); h.onLayersChanged(); rebuild[0].run(); } : null,
                            idx > 0 ? () -> { texts.remove(idx); texts.add(idx - 1, tl); h.onLayersChanged(); rebuild[0].run(); } : null,
                            () -> {
                                h.snapUndo();
                                Ds2StudioLayers.TextLayer d = tl.copy();
                                d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                                d.x = Math.min(0.92f, tl.x + 0.04f); d.y = Math.min(0.92f, tl.y + 0.04f);
                                texts.add(d); h.onLayersChanged(); rebuild[0].run();
                            },
                            () -> { h.snapUndo(); texts.remove(idx); h.onLayersChanged(); rebuild[0].run(); }
                    ), k.gap(k.match(), 4));
                }
            }

            // 2. Image Overlays & Stickers (top-most first)
            List<Ds2StudioLayers.OverlayLayer> ovs = h.overlayLayers();
            if (ovs != null && !ovs.isEmpty()) {
                col.addView(k.section("Overlays & Cutouts (" + ovs.size() + ")"));
                for (int i = ovs.size() - 1; i >= 0; i--) {
                    final int idx = i;
                    final Ds2StudioLayers.OverlayLayer ov = ovs.get(i);
                    boolean sel = (h.selectedKind() == Ds2StudioLayers.LAYER_OVERLAY && h.selectedId() == ov.id);
                    String icon = ov.isVideo ? "video" : (ov.isSticker ? "star" : (ov.bgMode > 0 ? "scissors" : "image"));
                    String meta = (ov.isVideo ? ("Video PIP" + (ov.videoMuted ? " · Muted" : "")) : (ov.isSticker ? "Sticker" : (ov.bgMode > 0 ? "BG Cutout" : "Image")))
                            + (ov.hasCrop() ? " · Cropped" : "")
                            + (h.isVideoMode() && ov.endMs < Long.MAX_VALUE
                            ? (" · " + Ds2VideoProject.fmtTimecode(ov.startMs) + "–" + Ds2VideoProject.fmtTimecode(ov.endMs)) : "");
                    col.addView(layerRow(k, icon, ov.name, meta, sel, ov.visible, ov.locked, 0xFF4ED4C6,
                            () -> { close.run(); h.onJumpToOverlay(ov.id); },
                            () -> { h.snapUndo(); ov.visible = !ov.visible; h.onLayersChanged(); rebuild[0].run(); },
                            () -> { ov.locked = !ov.locked; h.onLayersChanged(); rebuild[0].run(); },
                            idx + 1 < ovs.size() ? () -> { ovs.remove(idx); ovs.add(idx + 1, ov); h.onLayersChanged(); rebuild[0].run(); } : null,
                            idx > 0 ? () -> { ovs.remove(idx); ovs.add(idx - 1, ov); h.onLayersChanged(); rebuild[0].run(); } : null,
                            () -> {
                                h.snapUndo();
                                Ds2StudioLayers.OverlayLayer d = ov.copy();
                                d.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                                d.x = Math.min(0.92f, ov.x + 0.04f); d.y = Math.min(0.92f, ov.y + 0.04f);
                                ovs.add(d); h.onLayersChanged(); rebuild[0].run();
                            },
                            () -> { h.snapUndo(); ovs.remove(idx); h.onLayersChanged(); rebuild[0].run(); }
                    ), k.gap(k.match(), 4));
                }
            }

            // 3. Video Studio: Timed FX Clips
            List<Ds2VideoProject.EffectClip> fxs = h.fxClips();
            if (fxs != null && !fxs.isEmpty()) {
                col.addView(k.section("Timed FX Clips (" + fxs.size() + ")"));
                for (int i = fxs.size() - 1; i >= 0; i--) {
                    final int idx = i;
                    final Ds2VideoProject.EffectClip fx = fxs.get(i);
                    String meta = Ds2VideoProject.fmtTimecode(fx.startMs) + " – " + Ds2VideoProject.fmtTimecode(fx.endMs);
                    col.addView(simpleTrackRow(k, "sparkles", fx.name, meta, 0xFF9E6BFF,
                            () -> { close.run(); h.onJumpToFx(fx.id); },
                            () -> { fxs.remove(idx); h.onLayersChanged(); rebuild[0].run(); }), k.gap(k.match(), 4));
                }
            }

            // 4. Video Studio: Extracted Audio & Music / SFX Layers (Every Track Individually Editable!)
            List<Ds2VideoProject.AudioClip> acs = h.audioClips();
            if (acs != null && !acs.isEmpty()) {
                col.addView(k.section("Audio & Extracted Tracks (" + acs.size() + ")"));
                for (int i = acs.size() - 1; i >= 0; i--) {
                    final int idx = i;
                    final Ds2VideoProject.AudioClip ac = acs.get(i);
                    String audioMeta = (ac.extracted ? "Extracted Audio" : "Music / SFX")
                            + " · " + Ds2VideoProject.fmtTimecode(ac.timelineStartMs) + "–" + Ds2VideoProject.fmtTimecode(ac.timelineEndMs())
                            + (ac.muted ? " · Muted" : (" · " + ac.volume + "%"));
                    col.addView(audioLayerRow(k, ac, audioMeta,
                            () -> { close.run(); h.onJumpToAudio(ac.id); },
                            () -> { close.run(); h.onEditAudioInStudio(ac.id); },
                            () -> { h.snapUndo(); ac.muted = !ac.muted; h.onLayersChanged(); rebuild[0].run(); },
                            () -> { h.snapUndo(); acs.remove(idx); h.onLayersChanged(); rebuild[0].run(); }), k.gap(k.match(), 4));
                }
            } else {
                String bgm = h.bgmLabel();
                if (bgm != null && !bgm.isEmpty()) {
                    col.addView(k.section("Music Track"));
                    col.addView(simpleTrackRow(k, "music", bgm, "Background Music Track", 0xFF5EE3A4,
                            () -> { close.run(); h.onJumpToMusic(); },
                            () -> { h.onRemoveBgm(); h.onLayersChanged(); rebuild[0].run(); }), k.gap(k.match(), 4));
                }
            }

            // 5. Locked Base Media Layer
            col.addView(k.section("Base Media"));
            LinearLayout base = k.rowLayout();
            base.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
            base.setBackground(k.fill(0x18FFFFFF, 10));
            TextView baseTv = k.text(h.baseMediaLabel(), 12f, 1, DsGlassKit.BONE);
            Ds2StudioIcons.setLeftIcon(k, baseTv, h.isVideoMode() ? "video" : "camera", DsGlassKit.GOLD_BRIGHT, 14);
            base.addView(baseTv, k.weight(1));
            base.addView(k.chip("Base", DsGlassKit.DIM), k.wrap());
            col.addView(base, k.gap(k.match(), 3));

            ScrollView sv = k.wrapScrollWithShadows(col);
            listHost.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            DsGlassKit.lockScrollY(sv, keepScrollY);
        };

        // Footer quick-add bar
        LinearLayout foot = k.rowLayout();
        foot.addView(miniBtn(k, "+ Text", true, () -> { close.run(); h.onAddNewText(); }), k.weight(1));
        addGapW(foot, k, miniBtn(k, "+ Image", false, () -> { close.run(); h.onAddNewOverlay(); }), 4);
        addGapW(foot, k, miniBtn(k, "+ Sticker", false, () -> { close.run(); h.onAddNewSticker(); }), 4);
        drawer.addView(foot, k.gap(k.match(), 8));
        if (h.isVideoMode()) {
            LinearLayout foot2 = k.rowLayout();
            foot2.addView(miniBtn(k, "+ Video PIP", false, () -> { close.run(); h.onAddNewVideoOverlay(); }), k.weight(1));
            addGapW(foot2, k, miniBtn(k, "Extract Audio", false, () -> { close.run(); h.onExtractAudioLayer(); }), 4);
            drawer.addView(foot2, k.gap(k.match(), 5));
        }

        rebuild[0].run();

        int dw = Math.min(k.dp(420), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.56f));
        int dh = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.84f);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dw, dh, Gravity.TOP | Gravity.END);
        dlp.setMargins(0, k.dp(46), k.dp(12), 0);
        scrim.addView(drawer, dlp);
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
    }

    private static View layerRow(DsGlassKit k, String icon, String title, String sub, boolean selected,
                                 boolean visible, boolean locked, int badgeColor,
                                 Runnable onEdit, Runnable onVis, Runnable onLock,
                                 Runnable onUp, Runnable onDown, Runnable onDup, Runnable onDel) {
        LinearLayout card = k.column();
        card.setPadding(k.dp(9), k.dp(7), k.dp(9), k.dp(7));
        card.setBackground(k.fill(selected ? 0x30DFC07A : 0x16FFFFFF, 10));

        LinearLayout top = k.rowLayout();
        FrameLayout ic = new FrameLayout(k.ctx);
        ic.setBackground(k.fill(badgeColor, 7));
        ic.addView(Ds2StudioIcons.view(k.ctx, icon, DsGlassKit.INK, 14),
                new FrameLayout.LayoutParams(k.dp(14), k.dp(14), Gravity.CENTER));
        top.addView(ic, new LinearLayout.LayoutParams(k.dp(26), k.dp(24)));

        LinearLayout txt = k.column();
        TextView nm = k.text(title, 12f, selected ? 2 : 1, visible ? (selected ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE) : DsGlassKit.DIM);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(nm, k.match());
        TextView sb = k.text(sub, 10f, 0, DsGlassKit.DIM);
        sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(sb, k.match());
        LinearLayout.LayoutParams tlp = k.weight(1);
        tlp.leftMargin = k.dp(8);
        top.addView(txt, tlp);

        top.addView(tinyBtn(k, "Edit", true, onEdit), k.wrap());
        card.addView(top, k.match());

        LinearLayout acts = k.rowLayout();
        acts.addView(Ds2StudioIcons.iconBtn(k, visible ? "eye" : "eye_off", visible ? DsGlassKit.INK : DsGlassKit.DIM, 13, 28, 24,
                visible ? DsGlassKit.GOLD_BRIGHT : 0x1AFFFFFF, 8, onVis), k.weight(1));
        addGapW(acts, k, Ds2StudioIcons.iconBtn(k, locked ? "lock" : "unlock", locked ? DsGlassKit.INK : DsGlassKit.BONE, 13, 28, 24,
                locked ? DsGlassKit.GOLD_BRIGHT : 0x1AFFFFFF, 8, onLock), 3);
        addGapW(acts, k, Ds2StudioIcons.iconBtn(k, "arrow_up", onUp != null ? DsGlassKit.BONE : DsGlassKit.DIM, 13, 28, 24,
                0x1AFFFFFF, 8, onUp != null ? onUp : () -> { }), 3);
        addGapW(acts, k, Ds2StudioIcons.iconBtn(k, "arrow_down", onDown != null ? DsGlassKit.BONE : DsGlassKit.DIM, 13, 28, 24,
                0x1AFFFFFF, 8, onDown != null ? onDown : () -> { }), 3);
        addGapW(acts, k, Ds2StudioIcons.iconBtn(k, "copy", DsGlassKit.BONE, 13, 28, 24, 0x1AFFFFFF, 8, onDup), 3);
        addGapW(acts, k, Ds2StudioIcons.iconBtn(k, "trash", DsGlassKit.EMBER, 13, 28, 24, 0x1AFFFFFF, 8, onDel), 3);
        card.addView(acts, k.gap(k.match(), 5));

        k.clickable(top, onEdit);
        return card;
    }

    private static View simpleTrackRow(DsGlassKit k, String icon, String title, String sub, int badgeColor,
                                       Runnable onEdit, Runnable onDel) {
        LinearLayout row = k.rowLayout();
        row.setPadding(k.dp(9), k.dp(7), k.dp(9), k.dp(7));
        row.setBackground(k.fill(0x16FFFFFF, 10));
        FrameLayout ic = new FrameLayout(k.ctx);
        ic.setBackground(k.fill(badgeColor, 7));
        ic.addView(Ds2StudioIcons.view(k.ctx, icon, DsGlassKit.INK, 14),
                new FrameLayout.LayoutParams(k.dp(14), k.dp(14), Gravity.CENTER));
        row.addView(ic, new LinearLayout.LayoutParams(k.dp(26), k.dp(24)));

        LinearLayout txt = k.column();
        TextView nm = k.text(title, 12f, 1, DsGlassKit.BONE);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(nm, k.match());
        TextView sb = k.text(sub, 10f, 0, DsGlassKit.DIM);
        sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(sb, k.match());
        LinearLayout.LayoutParams tlp = k.weight(1); tlp.leftMargin = k.dp(8);
        row.addView(txt, tlp);

        row.addView(tinyBtn(k, "Edit", false, onEdit), k.wrap());
        View del = Ds2StudioIcons.iconBtn(k, "trash", DsGlassKit.EMBER, 13, 26, 24, 0x1AFFFFFF, 8, onDel);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(k.dp(26), k.dp(24)); dlp.leftMargin = k.dp(4);
        row.addView(del, dlp);
        k.clickable(row, onEdit);
        return row;
    }

    private static View audioLayerRow(DsGlassKit k, Ds2VideoProject.AudioClip ac, String sub,
                                      Runnable onEdit, Runnable onStudio, Runnable onMute, Runnable onDel) {
        LinearLayout card = k.column();
        card.setPadding(k.dp(9), k.dp(7), k.dp(9), k.dp(7));
        card.setBackground(k.fill(0x16FFFFFF, 10));
        LinearLayout top = k.rowLayout();
        FrameLayout ic = new FrameLayout(k.ctx);
        ic.setBackground(k.fill(0xFF5EE3A4, 7));
        ic.addView(Ds2StudioIcons.view(k.ctx, ac.muted ? "mute" : (ac.extracted ? "volume" : "music"), DsGlassKit.INK, 14),
                new FrameLayout.LayoutParams(k.dp(14), k.dp(14), Gravity.CENTER));
        top.addView(ic, new LinearLayout.LayoutParams(k.dp(26), k.dp(24)));
        LinearLayout txt = k.column();
        TextView nm = k.text(ac.name, 12f, 1, ac.muted ? DsGlassKit.DIM : DsGlassKit.BONE);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(nm, k.match());
        TextView sb = k.text(sub, 10f, 0, DsGlassKit.DIM);
        sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(sb, k.match());
        LinearLayout.LayoutParams tlp = k.weight(1); tlp.leftMargin = k.dp(8);
        top.addView(txt, tlp);
        top.addView(tinyBtn(k, "Mix", true, onEdit), k.wrap());
        card.addView(top, k.match());
        LinearLayout acts = k.rowLayout();
        acts.addView(tinyBtn(k, "Audio Studio (EQ/FX)", false, onStudio), k.weight(1));
        View mBtn = Ds2StudioIcons.iconBtn(k, ac.muted ? "mute" : "volume", ac.muted ? DsGlassKit.EMBER : DsGlassKit.BONE, 13, 28, 24, 0x1AFFFFFF, 8, onMute);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(k.dp(28), k.dp(24)); mlp.leftMargin = k.dp(4);
        acts.addView(mBtn, mlp);
        View dBtn = Ds2StudioIcons.iconBtn(k, "trash", DsGlassKit.EMBER, 13, 28, 24, 0x1AFFFFFF, 8, onDel);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(k.dp(28), k.dp(24)); dlp.leftMargin = k.dp(4);
        acts.addView(dBtn, dlp);
        card.addView(acts, k.gap(k.match(), 5));
        k.clickable(top, onEdit);
        return card;
    }

    private static TextView miniBtn(DsGlassKit k, String l, boolean p, Runnable c) {
        TextView b = k.button(l, p, c);
        b.setTextSize(11f); b.setPadding(k.dp(9), k.dp(5), k.dp(9), k.dp(5)); b.setMinHeight(k.dp(28));
        return b;
    }

    private static TextView tinyBtn(DsGlassKit k, String l, boolean p, Runnable c) {
        TextView b = k.button(l, p, c);
        b.setTextSize(10f); b.setPadding(k.dp(5), k.dp(3), k.dp(5), k.dp(3)); b.setMinHeight(k.dp(24));
        return b;
    }

    private static void addGapW(LinearLayout r, DsGlassKit k, View v, int dp) {
        LinearLayout.LayoutParams lp = k.weight(1); lp.leftMargin = k.dp(dp); r.addView(v, lp);
    }
}
