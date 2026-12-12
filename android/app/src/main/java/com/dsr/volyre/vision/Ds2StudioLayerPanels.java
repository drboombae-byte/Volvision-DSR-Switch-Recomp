package com.dsr.volyre.vision;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;

/**
 * Reusable PicsArt-grade UI sub-tab panels for:
 *  - Text Tab:     Layers | Font & Layout | Color & Palettes | Stroke, Glow & Box
 *  - Overlays Tab: Layers | Auto Remove BG | Blend & Mask | Stickers & Shapes
 */
final class Ds2StudioLayerPanels {
    private Ds2StudioLayerPanels() { }

    interface Callbacks {
        void snapUndo();
        void onCanvasDirty();
        void onRebuildPanel();
        void selectLayer(int kind, int id);
        int selectedKind();
        int selectedId();
        void setBrush(int mode, float radiusNorm);
        int brushMode();
        float brushRadiusNorm();
    }

    static Ds2StudioLayers.TextLayer activeText(List<Ds2StudioLayers.TextLayer> list, int selKind, int selId) {
        if (list == null || list.isEmpty()) return null;
        if (selKind == Ds2StudioLayers.LAYER_TEXT) {
            for (Ds2StudioLayers.TextLayer t : list) if (t.id == selId) return t;
        }
        return list.get(list.size() - 1);
    }

    static Ds2StudioLayers.OverlayLayer activeOverlay(List<Ds2StudioLayers.OverlayLayer> list, int selKind, int selId) {
        if (list == null || list.isEmpty()) return null;
        if (selKind == Ds2StudioLayers.LAYER_OVERLAY) {
            for (Ds2StudioLayers.OverlayLayer o : list) if (o.id == selId) return o;
        }
        return list.get(list.size() - 1);
    }

    static void promptEditText(Activity a, Ds2StudioLayers.TextLayer tl, Callbacks cb) {
        EditText et = new EditText(a);
        et.setText(tl.text);
        et.setHint("Type multi-line text…");
        et.setSingleLine(false);
        et.setMinLines(2);
        et.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        et.setSelection(tl.text.length());
        new AlertDialog.Builder(a).setTitle("Edit Text Layer").setView(et)
                .setPositiveButton("Apply", (d, w) -> {
                    String s = et.getText().toString();
                    if (!s.trim().isEmpty()) {
                        cb.snapUndo();
                        tl.text = s;
                        cb.onCanvasDirty();
                        cb.onRebuildPanel();
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    static void promptHexColor(Activity a, int current, java.util.function.IntConsumer onPick) {
        EditText et = new EditText(a);
        et.setText(String.format(Locale.ROOT, "#%06X", current & 0xFFFFFF));
        et.setHint("#RRGGBB");
        et.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        new AlertDialog.Builder(a).setTitle("Custom Hex Color").setView(et)
                .setPositiveButton("Apply", (d, w) -> {
                    String raw = et.getText().toString().trim();
                    if (!raw.startsWith("#")) raw = "#" + raw;
                    try {
                        int c = Color.parseColor(raw);
                        onPick.accept(0xFF000000 | (c & 0xFFFFFF));
                    } catch (Throwable t) {
                        Toast.makeText(a, "Invalid hex color (use #RRGGBB)", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    // =========================================================================
    // TEXT TAB (Sub-Tabs: 0=Layers, 1=Font & Layout, 2=Color & Palettes, 3=Stroke/Glow/Box)
    // =========================================================================
    static void buildTextSubTabList(Activity a, DsGlassKit k, LinearLayout l,
                                    List<Ds2StudioLayers.TextLayer> layers, int subTab, int[] paletteIdx, Callbacks cb) {
        Ds2MediaProcessor.PhotoParams proxy = new Ds2MediaProcessor.PhotoParams();
        proxy.textLayers.addAll(layers);
        buildTextSubTab(a, k, l, proxy, subTab, paletteIdx, new Callbacks() {
            @Override public void snapUndo() { cb.snapUndo(); }
            @Override public void onCanvasDirty() { layers.clear(); layers.addAll(proxy.textLayers); cb.onCanvasDirty(); }
            @Override public void onRebuildPanel() { layers.clear(); layers.addAll(proxy.textLayers); cb.onRebuildPanel(); }
            @Override public void selectLayer(int kind, int id) { cb.selectLayer(kind, id); }
            @Override public int selectedKind() { return cb.selectedKind(); }
            @Override public int selectedId() { return cb.selectedId(); }
            @Override public void setBrush(int m, float r) { cb.setBrush(m, r); }
            @Override public int brushMode() { return cb.brushMode(); }
            @Override public float brushRadiusNorm() { return cb.brushRadiusNorm(); }
        });
    }

    static void buildOverlaySubTabList(Activity a, DsGlassKit k, FrameLayout host, LinearLayout l,
                                       List<Ds2StudioLayers.OverlayLayer> layers, int subTab, int[] paletteIdx, Callbacks cb) {
        Ds2MediaProcessor.PhotoParams proxy = new Ds2MediaProcessor.PhotoParams();
        proxy.overlayLayers.addAll(layers);
        buildOverlaySubTab(a, k, host, l, proxy, subTab, paletteIdx, new Callbacks() {
            @Override public void snapUndo() { cb.snapUndo(); }
            @Override public void onCanvasDirty() { layers.clear(); layers.addAll(proxy.overlayLayers); cb.onCanvasDirty(); }
            @Override public void onRebuildPanel() { layers.clear(); layers.addAll(proxy.overlayLayers); cb.onRebuildPanel(); }
            @Override public void selectLayer(int kind, int id) { cb.selectLayer(kind, id); }
            @Override public int selectedKind() { return cb.selectedKind(); }
            @Override public int selectedId() { return cb.selectedId(); }
            @Override public void setBrush(int m, float r) { cb.setBrush(m, r); }
            @Override public int brushMode() { return cb.brushMode(); }
            @Override public float brushRadiusNorm() { return cb.brushRadiusNorm(); }
        });
    }

    static void buildTextSubTab(Activity a, DsGlassKit k, LinearLayout l, Ds2MediaProcessor.PhotoParams p,
                                int subTab, int[] paletteIdx, Callbacks cb) {
        Ds2StudioLayers.TextLayer tl = activeText(p.textLayers, cb.selectedKind(), cb.selectedId());

        if (subTab == 0) {
            LinearLayout topAct = k.rowLayout();
            topAct.addView(k.button("+ Add Text Layer", true, () -> {
                cb.snapUndo();
                Ds2StudioLayers.TextLayer nt = new Ds2StudioLayers.TextLayer();
                nt.text = "VOLVISION";
                nt.y = Math.min(0.82f, 0.36f + (p.textLayers.size() % 5) * 0.11f);
                p.textLayers.add(nt);
                cb.selectLayer(Ds2StudioLayers.LAYER_TEXT, nt.id);
                cb.onCanvasDirty();
                cb.onRebuildPanel();
                promptEditText(a, nt, cb);
            }), k.weight(1));
            addGapW(topAct, k, k.button("+ DSR Title", false, () -> {
                cb.snapUndo();
                Ds2StudioLayers.TextLayer nt = new Ds2StudioLayers.TextLayer();
                nt.text = "YOU DIED";
                nt.fontIdx = 15;
                nt.color = 0xFFE63946;
                nt.fontSize = 62;
                nt.letterSpacing = 22;
                nt.shadowBlur = 14;
                nt.bgStyle = 2;
                nt.bgOpacity = 70;
                p.textLayers.add(nt);
                cb.selectLayer(Ds2StudioLayers.LAYER_TEXT, nt.id);
                cb.onCanvasDirty();
                cb.onRebuildPanel();
            }), 6);
            l.addView(topAct, k.match());

            l.addView(k.note("Drag text anywhere on photo · Pinch/twist to scale & rotate · Double-tap text to edit.", 4));

            if (p.textLayers.isEmpty()) {
                l.addView(k.note("No text layers yet. Tap '+ Add Text Layer' above to place movable text anywhere.", 8));
            } else {
                l.addView(k.section("Text Layers (" + p.textLayers.size() + ")"));
                for (int i = p.textLayers.size() - 1; i >= 0; i--) {
                    final int idx = i;
                    final Ds2StudioLayers.TextLayer item = p.textLayers.get(i);
                    boolean sel = (tl != null && tl.id == item.id);
                    LinearLayout row = k.rowLayout();
                    row.setPadding(k.dp(8), k.dp(6), k.dp(8), k.dp(6));
                    row.setBackground(sel ? k.fill(0x32DFC07A, 10) : k.fill(0x16FFFFFF, 10));
                    String previewTxt = item.text.replace('\n', ' ');
                    TextView name = k.text((item.visible ? "" : "[Hidden] ") + previewTxt,
                            12f, sel ? 2 : 1, sel ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
                    Ds2StudioIcons.setLeftIcon(k, name, item.locked ? "lock" : "text", sel ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE, 13);
                    name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
                    row.addView(name, k.weight(1));
                    addGap(row, k, miniBtn(k, "Edit", false, () -> { cb.selectLayer(Ds2StudioLayers.LAYER_TEXT, item.id); promptEditText(a, item, cb); }), 4);
                    addGap(row, k, miniBtn(k, item.visible ? "Eye" : "Off", item.visible, () -> { cb.snapUndo(); item.visible = !item.visible; cb.onCanvasDirty(); cb.onRebuildPanel(); }), 4);
                    addGap(row, k, miniBtn(k, "Del", false, () -> {
                        cb.snapUndo(); p.textLayers.remove(idx); cb.selectLayer(0, -1); cb.onCanvasDirty(); cb.onRebuildPanel();
                    }), 4);
                    k.clickable(row, () -> { cb.selectLayer(Ds2StudioLayers.LAYER_TEXT, item.id); cb.onRebuildPanel(); });
                    l.addView(row, k.gap(k.match(), 4));
                }

                if (tl != null) {
                    l.addView(k.section("Selected Layer Actions"));
                    LinearLayout act = k.rowLayout();
                    act.addView(miniBtn(k, "Duplicate", false, () -> {
                        cb.snapUndo();
                        Ds2StudioLayers.TextLayer dup = tl.copy();
                        dup.id = (int) (System.nanoTime() & 0x7FFFFFFF);
                        dup.x = Math.min(0.92f, tl.x + 0.05f);
                        dup.y = Math.min(0.92f, tl.y + 0.05f);
                        p.textLayers.add(dup);
                        cb.selectLayer(Ds2StudioLayers.LAYER_TEXT, dup.id);
                        cb.onCanvasDirty(); cb.onRebuildPanel();
                    }), k.weight(1));
                    addGapW(act, k, miniBtn(k, "Center", false, () -> {
                        cb.snapUndo(); tl.x = 0.5f; tl.y = 0.5f; tl.rotation = 0f; cb.onCanvasDirty();
                    }), 5);
                    addGapW(act, k, miniBtn(k, tl.locked ? "Unlock" : "Lock", tl.locked, () -> {
                        tl.locked = !tl.locked; cb.onRebuildPanel();
                    }), 5);
                    l.addView(act, k.gap(k.match(), 4));
                }
            }
            l.addView(k.row("Volvision Corner Watermark", "Adds subtle Volvision DSR tag on export", k.toggle(p.showWatermark, on -> {
                cb.snapUndo(); p.showWatermark = on == 1; cb.onCanvasDirty();
            })), k.gap(k.match(), 6));
            return;
        }

        if (tl == null) {
            l.addView(k.note("Add a text layer in the Layers sub-tab first to customize fonts, colors, gradients & glow.", 8));
            l.addView(k.button("+ Create Text Layer Now", true, () -> {
                cb.snapUndo();
                Ds2StudioLayers.TextLayer nt = new Ds2StudioLayers.TextLayer();
                p.textLayers.add(nt);
                cb.selectLayer(Ds2StudioLayers.LAYER_TEXT, nt.id);
                cb.onCanvasDirty(); cb.onRebuildPanel();
            }), k.gap(k.match(), 8));
            return;
        }

        if (subTab == 1) {
            l.addView(k.button("Edit Text: \"" + tl.text.replace('\n', ' ') + "\"", true, () -> promptEditText(a, tl, cb)), k.match());
            l.addView(k.studioSlider("Text Size", 16, 130, tl.fontSize, 48, v -> v + "pt", v -> { tl.fontSize = v; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Scale", 25, 350, Math.round(tl.scale * 100f), 100, DsGlassKit.PERCENT, v -> { tl.scale = v / 100f; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Rotate", -180, 180, Math.round(tl.rotation), 0, signedFmt("°"), v -> { tl.rotation = v; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Curved Arc Bend", -100, 100, tl.curve, 0, signedFmt(""), v -> { tl.curve = v; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Letter Spacing", -10, 60, tl.letterSpacing, 8, signedFmt(""), v -> { tl.letterSpacing = v; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Line Height", 80, 220, tl.lineSpacing, 115, DsGlassKit.PERCENT, v -> { tl.lineSpacing = v; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Slant / Italic Skew", -40, 40, tl.skewX, 0, signedFmt(""), v -> { tl.skewX = v; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Opacity", 5, 100, tl.opacity, 100, DsGlassKit.PERCENT, v -> { tl.opacity = v; cb.onCanvasDirty(); }));

            l.addView(k.section("Alignment & Formatting"));
            LinearLayout al = k.rowLayout();
            for (int i = 0; i < 3; i++) {
                final int idx = i;
                View b = miniBtn(k, Ds2StudioLayers.ALIGN_NAMES[i], tl.align == i, () -> { tl.align = idx; cb.onCanvasDirty(); cb.onRebuildPanel(); });
                if (i == 0) al.addView(b, k.weight(1)); else addGapW(al, k, b, 5);
            }
            l.addView(al, k.gap(k.match(), 4));

            LinearLayout fmt = k.rowLayout();
            fmt.addView(miniBtn(k, "ALL CAPS", tl.allCaps, () -> { tl.allCaps = !tl.allCaps; cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.weight(1));
            addGapW(fmt, k, miniBtn(k, "Underline", tl.underline, () -> { tl.underline = !tl.underline; cb.onCanvasDirty(); cb.onRebuildPanel(); }), 5);
            addGapW(fmt, k, miniBtn(k, "Strike", tl.strike, () -> { tl.strike = !tl.strike; cb.onCanvasDirty(); cb.onRebuildPanel(); }), 5);
            l.addView(fmt, k.gap(k.match(), 5));

            l.addView(k.section("Custom Fonts (.ttf / .otf)"));
            l.addView(k.button("+ Import Custom Font (.ttf / .otf)", false, () ->
                    Ds2CustomLibrary.importUriAsset(a, Ds2CustomLibrary.TAB_FONTS, cb::onRebuildPanel)), k.match());
            for (File ff : Ds2CustomLibrary.listFonts(a)) {
                final String fPath = ff.getAbsolutePath();
                boolean on = fPath.equals(tl.customFontPath);
                l.addView(pickRow(k, "Custom: " + Ds2CustomLibrary.niceName(ff), on, () -> {
                    cb.snapUndo(); tl.customFontPath = fPath; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 3));
            }
            l.addView(k.section("16 Built-In Font Families"));
            for (int i = 0; i < Ds2StudioLayers.FONT_NAMES.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2StudioLayers.FONT_NAMES[i], tl.customFontPath == null && tl.fontIdx == i, () -> {
                    cb.snapUndo(); tl.customFontPath = null; tl.fontIdx = idx; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
            }
        } else if (subTab == 2) {
            l.addView(k.section("Color Palettes (" + Ds2StudioLayers.PALETTE_NAMES[paletteIdx[0]] + ")"));
            l.addView(k.subTabs(Ds2StudioLayers.PALETTE_NAMES, paletteIdx[0], idx -> {
                paletteIdx[0] = idx; cb.onRebuildPanel();
            }), k.gap(k.match(), 4));

            // 8 swatches of selected palette
            int[] pal = Ds2StudioLayers.PALETTES[paletteIdx[0]];
            l.addView(swatchGrid(k, pal, tl.color, col -> {
                cb.snapUndo(); tl.color = col; cb.onCanvasDirty(); cb.onRebuildPanel();
            }), k.gap(k.match(), 6));

            LinearLayout hexRow = k.rowLayout();
            hexRow.addView(k.button("Custom Hex #", false, () -> promptHexColor(a, tl.color, col -> {
                cb.snapUndo(); tl.color = col; cb.onCanvasDirty(); cb.onRebuildPanel();
            })), k.weight(1));
            if (tl.gradMode > 0) {
                addGapW(hexRow, k, k.button("Color 2 Hex #", false, () -> promptHexColor(a, tl.color2, col -> {
                    cb.snapUndo(); tl.color2 = col; cb.onCanvasDirty(); cb.onRebuildPanel();
                })), 6);
            }
            l.addView(hexRow, k.gap(k.match(), 6));

            // Custom HSV fine color sliders for Color 1
            final float[] hsv = new float[3];
            Color.colorToHSV(tl.color, hsv);
            l.addView(k.studioSlider("Custom Hue", 0, 360, Math.round(hsv[0]), 40, v -> v + "°", v -> {
                float[] h2 = new float[3]; Color.colorToHSV(tl.color, h2); h2[0] = v;
                tl.color = Color.HSVToColor(h2); cb.onCanvasDirty();
            }));
            l.addView(k.studioSlider("Color Saturation", 0, 100, Math.round(hsv[1] * 100f), 50, DsGlassKit.PERCENT, v -> {
                float[] h2 = new float[3]; Color.colorToHSV(tl.color, h2); h2[1] = v / 100f;
                tl.color = Color.HSVToColor(h2); cb.onCanvasDirty();
            }));
            l.addView(k.studioSlider("Color Brightness", 5, 100, Math.round(hsv[2] * 100f), 95, DsGlassKit.PERCENT, v -> {
                float[] h2 = new float[3]; Color.colorToHSV(tl.color, h2); h2[2] = v / 100f;
                tl.color = Color.HSVToColor(h2); cb.onCanvasDirty();
            }));

            l.addView(k.section("Gradient Fill"));
            for (int i = 0; i < Ds2StudioLayers.GRAD_MODES.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2StudioLayers.GRAD_MODES[i], tl.gradMode == i, () -> {
                    cb.snapUndo(); tl.gradMode = idx; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
            }
            if (tl.gradMode > 0) {
                l.addView(k.section("Gradient End Color"));
                l.addView(swatchGrid(k, pal, tl.color2, col -> {
                    cb.snapUndo(); tl.color2 = col; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
                if (tl.gradMode == 3) {
                    l.addView(k.studioSlider("Gradient Angle", 0, 360, tl.gradAngle, 0, v -> v + "°", v -> { tl.gradAngle = v; cb.onCanvasDirty(); }));
                }
            }

            l.addView(k.section("Blend Mode"));
            for (int i = 0; i < Ds2StudioLayers.BLEND_NAMES.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2StudioLayers.BLEND_NAMES[i], tl.blendMode == i, () -> {
                    cb.snapUndo(); tl.blendMode = idx; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
            }
        } else {
            int[] pal = Ds2StudioLayers.PALETTES[paletteIdx[0]];
            l.addView(k.section("Outline / Stroke"));
            l.addView(k.studioSlider("Stroke Width", 0, 22, tl.strokeWidth, 4, v -> v + "px", v -> { tl.strokeWidth = v; cb.onCanvasDirty(); }));
            l.addView(swatchGrid(k, pal, tl.strokeColor, col -> { tl.strokeColor = col; cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.gap(k.match(), 4));

            l.addView(k.section("Neon Glow"));
            l.addView(k.studioSlider("Glow Radius", 0, 40, tl.glowRadius, 0, v -> v + "px", v -> { tl.glowRadius = v; cb.onCanvasDirty(); }));
            if (tl.glowRadius > 0) {
                l.addView(swatchGrid(k, Ds2StudioLayers.PALETTES[1], tl.glowColor, col -> { tl.glowColor = col; cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.gap(k.match(), 4));
            }

            l.addView(k.section("Drop Shadow"));
            l.addView(k.studioSlider("Shadow Blur", 0, 30, tl.shadowBlur, 8, v -> v + "px", v -> { tl.shadowBlur = v; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Shadow Offset X", -24, 24, tl.shadowDx, 0, signedFmt("px"), v -> { tl.shadowDx = v; cb.onCanvasDirty(); }));
            l.addView(k.studioSlider("Shadow Offset Y", -24, 24, tl.shadowDy, 4, signedFmt("px"), v -> { tl.shadowDy = v; cb.onCanvasDirty(); }));

            l.addView(k.section("Background Box / Badge"));
            for (int i = 0; i < Ds2StudioLayers.BG_STYLES.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2StudioLayers.BG_STYLES[i], tl.bgStyle == i, () -> {
                    cb.snapUndo(); tl.bgStyle = idx; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
            }
            if (tl.bgStyle > 0) {
                l.addView(k.studioSlider("Box Opacity", 10, 100, tl.bgOpacity, 72, DsGlassKit.PERCENT, v -> { tl.bgOpacity = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Box Padding", 4, 36, tl.bgPad, 14, v -> v + "px", v -> { tl.bgPad = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Box Corner Radius", 0, 40, tl.bgRadius, 14, v -> v + "px", v -> { tl.bgRadius = v; cb.onCanvasDirty(); }));
                l.addView(swatchGrid(k, pal, tl.bgColor, col -> { tl.bgColor = col; cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.gap(k.match(), 4));
            }
        }
    }

    // =========================================================================
    // OVERLAYS TAB (Sub-Tabs: 0=Layers, 1=Auto Remove BG, 2=Blend & Mask, 3=Stickers & Shapes)
    // =========================================================================
    static void buildOverlaySubTab(Activity a, DsGlassKit k, FrameLayout overlayHost, LinearLayout l,
                                   Ds2MediaProcessor.PhotoParams p, int subTab, int[] paletteIdx, Callbacks cb) {
        Ds2StudioLayers.OverlayLayer ov = activeOverlay(p.overlayLayers, cb.selectedKind(), cb.selectedId());
        if (subTab != 1 && cb.brushMode() != 0) cb.setBrush(0, cb.brushRadiusNorm());

        if (subTab == 0) {
            l.addView(k.button("+ Add Image Overlay (Gallery / Studio)", true, () -> {
                Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_IMAGE, "Pick Image Overlay", (file, displayName) -> {
                    cb.snapUndo();
                    Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                    nl.name = displayName;
                    nl.imagePath = file.getAbsolutePath();
                    nl.x = 0.5f; nl.y = 0.5f; nl.scale = 1.0f;
                    p.overlayLayers.add(nl);
                    cb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                    cb.onCanvasDirty(); cb.onRebuildPanel();
                });
            }), k.match());

            l.addView(k.note("Import any photo/logo/PNG, move/scale/rotate on canvas & remove its background offline in Auto Remove BG.", 4));

            if (p.overlayLayers.isEmpty()) {
                l.addView(k.note("No overlay layers yet. Import from Gallery/Studio or add a vector Sticker.", 8));
            } else {
                l.addView(k.section("Overlay Layers (" + p.overlayLayers.size() + ")"));
                for (int i = p.overlayLayers.size() - 1; i >= 0; i--) {
                    final int idx = i;
                    final Ds2StudioLayers.OverlayLayer item = p.overlayLayers.get(i);
                    boolean sel = (ov != null && ov.id == item.id);
                    LinearLayout row = k.rowLayout();
                    row.setPadding(k.dp(8), k.dp(6), k.dp(8), k.dp(6));
                    row.setBackground(sel ? k.fill(0x32DFC07A, 10) : k.fill(0x16FFFFFF, 10));
                    String tagKey = item.isSticker ? "star" : (item.bgMode > 0 ? "scissors" : "image");
                    TextView name = k.text((item.visible ? "" : "[Hidden] ") + item.name,
                            12f, sel ? 2 : 1, sel ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
                    Ds2StudioIcons.setLeftIcon(k, name, tagKey, sel ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE, 13);
                    name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
                    row.addView(name, k.weight(1));
                    addGap(row, k, miniBtn(k, item.visible ? "Eye" : "Off", item.visible, () -> { cb.snapUndo(); item.visible = !item.visible; cb.onCanvasDirty(); cb.onRebuildPanel(); }), 4);
                    addGap(row, k, miniBtn(k, "Del", false, () -> {
                        cb.snapUndo(); p.overlayLayers.remove(idx); cb.selectLayer(0, -1); cb.onCanvasDirty(); cb.onRebuildPanel();
                    }), 4);
                    k.clickable(row, () -> { cb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, item.id); cb.onRebuildPanel(); });
                    l.addView(row, k.gap(k.match(), 4));
                }

                if (ov != null) {
                    if (!ov.isSticker) {
                        LinearLayout wsRow = k.rowLayout();
                        TextView crBtn = miniBtn(k, "Crop Overlay", true, () -> Ds2OverlayWorkshopModal.open(a, k, overlayHost, ov, 0, () -> {
                            cb.onCanvasDirty(); cb.onRebuildPanel();
                        }));
                        Ds2StudioIcons.setLeftIcon(k, crBtn, "crop", DsGlassKit.INK, 13);
                        wsRow.addView(crBtn, k.weight(1));
                        TextView brBtn = miniBtn(k, "Zoom Cutout Brush", false, () -> Ds2OverlayWorkshopModal.open(a, k, overlayHost, ov, 1, () -> {
                            cb.onCanvasDirty(); cb.onRebuildPanel();
                        }));
                        Ds2StudioIcons.setLeftIcon(k, brBtn, "brush", DsGlassKit.BONE, 13);
                        addGapW(wsRow, k, brBtn, 5);
                        l.addView(wsRow, k.gap(k.match(), 6));
                    }
                    l.addView(k.section("Transform & Order"));
                    l.addView(k.studioSlider("Opacity", 5, 100, ov.opacity, 100, DsGlassKit.PERCENT, v -> { ov.opacity = v; cb.onCanvasDirty(); }));
                    l.addView(k.studioSlider("Scale", 20, 400, Math.round(ov.scale * 100f), 100, DsGlassKit.PERCENT, v -> { ov.scale = v / 100f; cb.onCanvasDirty(); }));
                    l.addView(k.studioSlider("Rotate", -180, 180, Math.round(ov.rotation), 0, signedFmt("°"), v -> { ov.rotation = v; cb.onCanvasDirty(); }));

                    LinearLayout fl = k.rowLayout();
                    fl.addView(miniBtn(k, "Flip H", ov.flipH, () -> { ov.flipH = !ov.flipH; cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.weight(1));
                    addGapW(fl, k, miniBtn(k, "Flip V", ov.flipV, () -> { ov.flipV = !ov.flipV; cb.onCanvasDirty(); cb.onRebuildPanel(); }), 5);
                    addGapW(fl, k, miniBtn(k, "Up", false, () -> {
                        int idx = p.overlayLayers.indexOf(ov);
                        if (idx >= 0 && idx + 1 < p.overlayLayers.size()) {
                            p.overlayLayers.remove(idx); p.overlayLayers.add(idx + 1, ov);
                            cb.onCanvasDirty(); cb.onRebuildPanel();
                        }
                    }), 5);
                    addGapW(fl, k, miniBtn(k, "Down", false, () -> {
                        int idx = p.overlayLayers.indexOf(ov);
                        if (idx > 0) {
                            p.overlayLayers.remove(idx); p.overlayLayers.add(idx - 1, ov);
                            cb.onCanvasDirty(); cb.onRebuildPanel();
                        }
                    }), 5);
                    l.addView(fl, k.gap(k.match(), 5));
                }
            }
        } else if (subTab == 1) {
            if (ov == null || ov.isSticker) {
                l.addView(k.note("Import an image overlay in the Layers sub-tab to use offline Auto Remove BG, Chroma Key, Luma Key & Cutout Brush.", 8));
                l.addView(k.button("+ Pick Image for Auto Cutout", true, () -> {
                    Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_IMAGE, "Pick Image for Cutout", (file, displayName) -> {
                        cb.snapUndo();
                        Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                        nl.name = displayName;
                        nl.imagePath = file.getAbsolutePath();
                        nl.bgMode = 1; // Auto-run Smart Auto Cutout immediately!
                        p.overlayLayers.add(nl);
                        cb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                        cb.onCanvasDirty(); cb.onRebuildPanel();
                    });
                }), k.gap(k.match(), 8));
                return;
            }
            l.addView(k.section("Offline Auto Remove Background"));
            for (int i = 0; i < Ds2StudioLayers.BG_REMOVE_MODES.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2StudioLayers.BG_REMOVE_MODES[i], ov.bgMode == i, () -> {
                    cb.snapUndo(); ov.bgMode = idx; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
            }
            if (ov.bgMode == 2) {
                l.addView(k.section("Chroma Key Color"));
                l.addView(swatchGrid(k, Ds2StudioLayers.CHROMA_PRESETS, ov.bgKeyColor, col -> {
                    cb.snapUndo(); ov.bgKeyColor = col; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
                l.addView(k.button("Custom Key Hex #", false, () -> promptHexColor(a, ov.bgKeyColor, col -> {
                    cb.snapUndo(); ov.bgKeyColor = col; cb.onCanvasDirty(); cb.onRebuildPanel();
                })), k.gap(k.match(), 5));
                l.addView(k.studioSlider("Color Spill Suppress", 0, 100, ov.bgSpill, 35, DsGlassKit.PERCENT, v -> { ov.bgSpill = v; cb.onCanvasDirty(); }));
            }
            if (ov.bgMode > 0) {
                l.addView(k.studioSlider("Cutout Tolerance", 5, 95, ov.bgTolerance, 32, DsGlassKit.PERCENT, v -> { ov.bgTolerance = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Edge Softness / Feather", 0, 8, ov.bgFeather, 2, v -> v + "px", v -> { ov.bgFeather = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Edge Choke / Expand", -4, 4, ov.bgChoke, 0, signedFmt("px"), v -> { ov.bgChoke = v; cb.onCanvasDirty(); }));
                l.addView(k.row("Auto-Trim Empty Space", "Tightly fits box to cutout subject (no giant border)", k.toggle(ov.autoTrimBounds, on -> {
                    cb.snapUndo(); ov.autoTrimBounds = on == 1; cb.onCanvasDirty();
                })));
                l.addView(k.row("Invert Cutout Mask", "Swap kept subject and removed background", k.toggle(ov.bgInvert, on -> {
                    cb.snapUndo(); ov.bgInvert = on == 1; cb.onCanvasDirty();
                })));
            }
            LinearLayout wsBtns = k.rowLayout();
            TextView ccBtn = miniBtn(k, "Crop Cutout", true, () -> Ds2OverlayWorkshopModal.open(a, k, overlayHost, ov, 0, () -> {
                cb.onCanvasDirty(); cb.onRebuildPanel();
            }));
            Ds2StudioIcons.setLeftIcon(k, ccBtn, "crop", DsGlassKit.INK, 13);
            wsBtns.addView(ccBtn, k.weight(1));
            TextView fsBrBtn = miniBtn(k, "Full-Screen Zoom Brush", false, () -> Ds2OverlayWorkshopModal.open(a, k, overlayHost, ov, 1, () -> {
                cb.onCanvasDirty(); cb.onRebuildPanel();
            }));
            Ds2StudioIcons.setLeftIcon(k, fsBrBtn, "expand", DsGlassKit.BONE, 13);
            addGapW(wsBtns, k, fsBrBtn, 5);
            l.addView(wsBtns, k.gap(k.match(), 6));

            l.addView(k.section("Manual Cutout Brush (Touch on Preview)"));
            LinearLayout br = k.rowLayout();
            br.addView(miniBtn(k, "Move", cb.brushMode() == 0, () -> { cb.setBrush(0, cb.brushRadiusNorm()); cb.onRebuildPanel(); }), k.weight(1));
            addGapW(br, k, miniBtn(k, "Erase Brush", cb.brushMode() == 1, () -> { cb.setBrush(1, cb.brushRadiusNorm()); cb.onRebuildPanel(); }), 5);
            addGapW(br, k, miniBtn(k, "Restore Brush", cb.brushMode() == 2, () -> { cb.setBrush(2, cb.brushRadiusNorm()); cb.onRebuildPanel(); }), 5);
            l.addView(br, k.gap(k.match(), 4));
            if (cb.brushMode() > 0) {
                l.addView(k.note("Drag directly over the overlay on the preview canvas to " + (cb.brushMode() == 1 ? "erase" : "restore") + " areas.", 3));
                l.addView(k.studioSlider("Brush Size", 2, 20, Math.round(cb.brushRadiusNorm() * 100f), 6, DsGlassKit.PERCENT, v -> cb.setBrush(cb.brushMode(), v / 100f)));
            }
            if (!ov.brushStrokes.isEmpty()) {
                LinearLayout bu = k.rowLayout();
                bu.addView(miniBtn(k, "Undo Stroke", false, () -> {
                    if (!ov.brushStrokes.isEmpty()) { ov.brushStrokes.remove(ov.brushStrokes.size() - 1); ov.brushRev++; cb.onCanvasDirty(); cb.onRebuildPanel(); }
                }), k.weight(1));
                addGapW(bu, k, miniBtn(k, "Clear Brush", false, () -> {
                    ov.brushStrokes.clear(); ov.brushRev++; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), 5);
                l.addView(bu, k.gap(k.match(), 5));
            }
        } else if (subTab == 2) {
            if (ov == null) {
                l.addView(k.note("Select or add an overlay layer first to change Blend Mode, Shape Mask, Tint or Border.", 8));
                return;
            }
            l.addView(k.section("Blend Mode"));
            for (int i = 0; i < Ds2StudioLayers.BLEND_NAMES.length; i++) {
                final int idx = i;
                l.addView(pickRow(k, Ds2StudioLayers.BLEND_NAMES[i], ov.blendMode == i, () -> {
                    cb.snapUndo(); ov.blendMode = idx; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
            }
            if (!ov.isSticker) {
                l.addView(k.section("Shape Mask"));
                for (int i = 0; i < Ds2StudioLayers.MASK_NAMES.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, Ds2StudioLayers.MASK_NAMES[i], ov.maskShape == i, () -> {
                        cb.snapUndo(); ov.maskShape = idx; cb.onCanvasDirty(); cb.onRebuildPanel();
                    }), k.gap(k.match(), 4));
                }
                if (ov.maskShape == 0) {
                    l.addView(k.studioSlider("Corner Radius", 0, 50, ov.cornerRadius, 0, DsGlassKit.PERCENT, v -> { ov.cornerRadius = v; cb.onCanvasDirty(); }));
                }
                l.addView(k.section("Tint, Border & Shadow"));
                l.addView(k.studioSlider("Color Tint", 0, 100, ov.tintAmount, 0, DsGlassKit.PERCENT, v -> { ov.tintAmount = v; cb.onCanvasDirty(); }));
                if (ov.tintAmount > 0) {
                    l.addView(swatchGrid(k, Ds2StudioLayers.PALETTES[paletteIdx[0]], ov.tintColor, col -> { ov.tintColor = col; cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.gap(k.match(), 4));
                }
                l.addView(k.studioSlider("Border Width", 0, 18, ov.borderWidth, 0, v -> v + "px", v -> { ov.borderWidth = v; cb.onCanvasDirty(); }));
                if (ov.borderWidth > 0) {
                    l.addView(swatchGrid(k, Ds2StudioLayers.PALETTES[paletteIdx[0]], ov.borderColor, col -> { ov.borderColor = col; cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.gap(k.match(), 4));
                }
            }
            if (!ov.isSticker) {
                l.addView(k.section("Cutout Sticker Outline (Around Subject)"));
                l.addView(k.studioSlider("Silhouette Outline", 0, 14, ov.cutoutOutlineWidth, 0, v -> v + "px", v -> { ov.cutoutOutlineWidth = v; cb.onCanvasDirty(); }));
                if (ov.cutoutOutlineWidth > 0) {
                    l.addView(swatchGrid(k, Ds2StudioLayers.PALETTES[paletteIdx[0]], ov.cutoutOutlineColor, col -> { ov.cutoutOutlineColor = col; cb.onCanvasDirty(); cb.onRebuildPanel(); }), k.gap(k.match(), 4));
                }
                l.addView(k.section("Per-Layer Light, Color & Blur"));
                l.addView(k.studioSlider("Layer Brightness", -100, 100, ov.brightness, 0, signedFmt(""), v -> { ov.brightness = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Layer Contrast", 40, 200, ov.contrast, 100, DsGlassKit.PERCENT, v -> { ov.contrast = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Layer Saturation", 0, 200, ov.saturation, 100, DsGlassKit.PERCENT, v -> { ov.saturation = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Layer Warmth", -100, 100, ov.warmth, 0, signedFmt(""), v -> { ov.warmth = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Layer Hue", -180, 180, ov.hue, 0, signedFmt("°"), v -> { ov.hue = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Layer Blur", 0, 12, ov.blur, 0, v -> v + "px", v -> { ov.blur = v; cb.onCanvasDirty(); }));
            }
            l.addView(k.section("Drop Shadow"));
            l.addView(k.studioSlider("Shadow Blur", 0, 30, ov.shadowRadius, 0, v -> v + "px", v -> { ov.shadowRadius = v; cb.onCanvasDirty(); }));
            if (ov.shadowRadius > 0) {
                l.addView(k.studioSlider("Shadow Offset X", -24, 24, ov.shadowDx, 0, signedFmt("px"), v -> { ov.shadowDx = v; cb.onCanvasDirty(); }));
                l.addView(k.studioSlider("Shadow Offset Y", -24, 24, ov.shadowDy, 4, signedFmt("px"), v -> { ov.shadowDy = v; cb.onCanvasDirty(); }));
            }
        } else {
            l.addView(k.section("16 Vector Stickers & Shapes"));
            for (int r = 0; r < Ds2StudioLayers.STICKER_NAMES.length; r += 2) {
                LinearLayout row = k.rowLayout();
                for (int c = 0; c < 2 && r + c < Ds2StudioLayers.STICKER_NAMES.length; c++) {
                    final int si = r + c;
                    View btn = miniBtn(k, "+ " + Ds2StudioLayers.STICKER_NAMES[si], false, () -> {
                        cb.snapUndo();
                        Ds2StudioLayers.OverlayLayer st = new Ds2StudioLayers.OverlayLayer();
                        st.isSticker = true;
                        st.stickerIdx = si;
                        st.name = Ds2StudioLayers.STICKER_NAMES[si];
                        st.scale = 0.75f;
                        p.overlayLayers.add(st);
                        cb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, st.id);
                        cb.onCanvasDirty(); cb.onRebuildPanel();
                    });
                    if (c == 0) row.addView(btn, k.weight(1)); else addGapW(row, k, btn, 5);
                }
                l.addView(row, k.gap(k.match(), 4));
            }
            if (ov != null && ov.isSticker) {
                l.addView(k.section("Selected Sticker Style"));
                l.addView(swatchGrid(k, Ds2StudioLayers.PALETTES[paletteIdx[0]], ov.stickerColor, col -> {
                    cb.snapUndo(); ov.stickerColor = col; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
                l.addView(k.studioSlider("Sticker Outline", 0, 12, ov.stickerStrokeWidth, 3, v -> v + "px", v -> { ov.stickerStrokeWidth = v; cb.onCanvasDirty(); }));
                l.addView(swatchGrid(k, Ds2StudioLayers.PALETTES[6], ov.stickerStrokeColor, col -> {
                    cb.snapUndo(); ov.stickerStrokeColor = col; cb.onCanvasDirty(); cb.onRebuildPanel();
                }), k.gap(k.match(), 4));
            }
        }
    }

    private static void importOverlayFromUri(Activity a, Uri uri, Ds2MediaProcessor.PhotoParams p, Callbacks cb) {
        if (uri == null) return;
        Toast.makeText(a, "Importing overlay image…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File dir = new File(a.getCacheDir(), "studio_overlays");
            if (!dir.isDirectory()) dir.mkdirs();
            File dst = new File(dir, "ov_" + System.currentTimeMillis() + ".img");
            try (InputStream in = a.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(dst)) {
                if (in == null) throw new java.io.IOException("Cannot read image");
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                a.runOnUiThread(() -> {
                    cb.snapUndo();
                    Ds2StudioLayers.OverlayLayer nl = new Ds2StudioLayers.OverlayLayer();
                    nl.name = "Imported Image";
                    nl.imagePath = dst.getAbsolutePath();
                    p.overlayLayers.add(nl);
                    cb.selectLayer(Ds2StudioLayers.LAYER_OVERLAY, nl.id);
                    cb.onCanvasDirty(); cb.onRebuildPanel();
                });
            } catch (Throwable t) {
                a.runOnUiThread(() -> Toast.makeText(a, "Import failed: " + t.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }, "ds2-ov-import").start();
    }

    private static void openStudioPhotoPicker(Activity a, DsGlassKit k, FrameLayout host, java.util.function.Consumer<File> onPick) {
        List<Ds2MediaStore.Stack> photos = Ds2MediaStore.listPhotoStacks(a);
        if (photos.isEmpty()) {
            Toast.makeText(a, "No Studio photos available yet", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[photos.size()];
        for (int i = 0; i < photos.size(); i++) names[i] = photos.get(i).latest().file.getName();
        k.showPicker(host, "Pick Studio Photo Overlay", names, -1, idx -> onPick.accept(photos.get(idx).latest().file));
    }

    private static View swatchGrid(DsGlassKit k, int[] colors, int selected, java.util.function.IntConsumer onPick) {
        return Ds2StudioNav.circleSwatchRow(k, colors, selected, onPick);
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

    private static TextView miniBtn(DsGlassKit k, String l, boolean p, Runnable c) {
        TextView b = k.button(l, p, c);
        b.setTextSize(11f); b.setPadding(k.dp(8), k.dp(5), k.dp(8), k.dp(5)); b.setMinHeight(k.dp(28));
        return b;
    }

    private static DsGlassKit.Format signedFmt(String suf) { return v -> (v > 0 ? "+" : "") + v + suf; }
    private static void addGap(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.wrap(); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
    private static void addGapW(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.weight(1); lp.leftMargin = k.dp(dp); r.addView(v, lp); }
}
