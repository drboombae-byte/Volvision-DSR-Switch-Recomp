package com.dsr.volyre.vision;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Volvision Studio v3 Full-Screen Overlay Crop & Zoomable Cutout Workshop:
 *  - Mode 0 (Crop): Interactive drag/corner crop box right over the overlay with Free / 1:1 / 16:9 / 4:5 / 9:16
 *    aspect locks, Auto-Trim Transparent Bounds toggle & Reset Crop.
 *  - Mode 1 (Cutout Brush): 1x–8x zoomable checkered transparency workspace with direct Erase / Restore touch
 *    painting, Brush Size, Undo Stroke, Clear Brush & live Auto Remove BG tolerance/feather/choke controls.
 */
final class Ds2OverlayWorkshopModal {
    private Ds2OverlayWorkshopModal() { }

    private static final String[] CROP_NAMES = {"Freeform", "1:1 Square", "16:9 Wide", "4:5 Portrait", "9:16 Vertical"};
    private static final float[] CROP_RATIOS = {0f, 1f, 16f / 9f, 4f / 5f, 9f / 16f};

    static void open(final Activity a, final DsGlassKit k, final FrameLayout host,
                     final Ds2StudioLayers.OverlayLayer ov, final int initialMode,
                     final Runnable onChanged) {
        if (ov == null || ov.isSticker || ov.imagePath == null) return;

        final int[] mode = {initialMode == 1 ? 1 : 0}; // 0=Crop, 1=Brush
        final int[] brushTool = {1}; // 0=Pan/Zoom, 1=Erase, 2=Restore
        final float[] brushRad = {0.06f};
        final int[] cropPreset = {0};

        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xFF06070B);
        scrim.setClickable(true);

        final Runnable close = () -> {
            host.removeView(scrim);
            if (onChanged != null) onChanged.run();
        };

        LinearLayout shell = k.column();
        shell.setPadding(k.dp(12), k.dp(8), k.dp(12), k.dp(8));

        // Top Bar
        LinearLayout top = k.rowLayout();
        top.addView(k.title("Overlay Workshop · " + ov.name, 15.5f), k.weight(1));
        TextView doneBtn = miniBtn(k, "Done", true, close);
        top.addView(doneBtn, k.wrap());
        shell.addView(top, k.match());

        LinearLayout split = k.rowLayout();

        // Left: Zoomable Checkered Transparency Viewport
        final Ds2ZoomPreviewLayout zoomBox = new Ds2ZoomPreviewLayout(a, k);
        zoomBox.addContentView(new CheckerView(a, k.dp(12)), new FrameLayout.LayoutParams(-1, -1));

        final ImageView previewIv = new ImageView(a);
        previewIv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        zoomBox.addContentView(previewIv, new FrameLayout.LayoutParams(-1, -1));

        final Ds2CropOverlayView cropOv = new Ds2CropOverlayView(a);
        zoomBox.addContentView(cropOv, new FrameLayout.LayoutParams(-1, -1));

        final BrushSurface brushSurface = new BrushSurface(a, ov);
        zoomBox.addContentView(brushSurface, new FrameLayout.LayoutParams(-1, -1));

        final TextView modeChip = k.chip("Interactive Overlay Crop", DsGlassKit.GOLD_BRIGHT);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        mlp.setMargins(k.dp(8), k.dp(8), 0, 0);
        zoomBox.addHudView(modeChip, mlp);

        split.addView(zoomBox, new LinearLayout.LayoutParams(0, -1, 1.32f));

        final Bitmap[] curBmp = new Bitmap[1];
        final Runnable refreshPreview = () -> {
            Bitmap bmp = Ds2StudioLayers.loadUncroppedCutoutPreview(ov, true);
            if (bmp != null) {
                curBmp[0] = bmp;
                previewIv.setImageBitmap(bmp);
                cropOv.setMediaSize(bmp.getWidth(), bmp.getHeight());
                cropOv.setCropNormalized(ov.cropL, ov.cropT, ov.cropR, ov.cropB);
                brushSurface.setMediaSize(bmp.getWidth(), bmp.getHeight());
            }
            boolean inCrop = (mode[0] == 0);
            cropOv.setVisibility(inCrop ? View.VISIBLE : View.GONE);
            brushSurface.setVisibility(!inCrop && brushTool[0] > 0 ? View.VISIBLE : View.GONE);
            brushSurface.setBrush(brushTool[0], brushRad[0]);
            if (inCrop) {
                zoomBox.resetZoom();
                modeChip.setText("Drag box or corners to crop overlay");
            } else {
                modeChip.setText(brushTool[0] == 0 ? "Pinch/Pan Zoom Mode"
                        : (brushTool[0] == 1 ? "Erase Brush · Zoom with − / +" : "Restore Brush · Zoom with − / +"));
            }
            if (onChanged != null) onChanged.run();
        };

        cropOv.setListener((l, t, r, b) -> {
            ov.cropL = l; ov.cropT = t; ov.cropR = r; ov.cropB = b;
            if (onChanged != null) onChanged.run();
        });
        brushSurface.setOnStrokeDone(refreshPreview);

        // Right: Mode Tabs + Compact Controls
        LinearLayout right = k.column();
        right.setBackground(k.fill(DsGlassKit.PANEL, 14));
        right.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));

        final FrameLayout bodyHost = new FrameLayout(a);
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            final int keepScrollY = DsGlassKit.captureHostScrollY(bodyHost);
            bodyHost.removeAllViews();
            LinearLayout l = k.column();
            l.setPadding(0, k.dp(2), k.dp(4), k.dp(12));

            if (mode[0] == 0) {
                l.addView(k.row("Auto-Trim Transparent Bounds", "Tightens box around BG cutout automatically",
                        k.toggle(ov.autoTrimBounds, on -> { ov.autoTrimBounds = on == 1; refreshPreview.run(); })));
                l.addView(k.section("Crop Aspect Lock"));
                for (int i = 0; i < CROP_NAMES.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, CROP_NAMES[i], cropPreset[0] == i, () -> {
                        cropPreset[0] = idx;
                        cropOv.setAspectLock(CROP_RATIOS[idx]);
                        rebuild[0].run();
                    }), k.gap(k.match(), 3));
                }
                LinearLayout cropActs = k.rowLayout();
                cropActs.addView(miniBtn(k, "Fit Cutout Now", true, () -> {
                    float[] b = Ds2StudioLayers.detectNonTransparentBounds(ov);
                    if (b != null) {
                        ov.cropL = b[0]; ov.cropT = b[1]; ov.cropR = b[2]; ov.cropB = b[3];
                        cropOv.setCropNormalized(ov.cropL, ov.cropT, ov.cropR, ov.cropB);
                        if (onChanged != null) onChanged.run();
                        Toast.makeText(a, "Fitted crop box to subject", Toast.LENGTH_SHORT).show();
                    }
                }), k.weight(1));
                addGapW(cropActs, k, miniBtn(k, "Reset Crop", false, () -> {
                    cropPreset[0] = 0;
                    ov.cropL = 0f; ov.cropT = 0f; ov.cropR = 1f; ov.cropB = 1f;
                    cropOv.resetCrop();
                    refreshPreview.run();
                    rebuild[0].run();
                }), 6);
                l.addView(cropActs, k.gap(k.match(), 8));
            } else {
                l.addView(k.section("Brush Tool"));
                LinearLayout tools = k.rowLayout();
                tools.addView(miniBtn(k, "Pan/Zoom", brushTool[0] == 0, () -> { brushTool[0] = 0; refreshPreview.run(); rebuild[0].run(); }), k.weight(1));
                addGapW(tools, k, miniBtn(k, "Erase", brushTool[0] == 1, () -> { brushTool[0] = 1; refreshPreview.run(); rebuild[0].run(); }), 4);
                addGapW(tools, k, miniBtn(k, "Restore", brushTool[0] == 2, () -> { brushTool[0] = 2; refreshPreview.run(); rebuild[0].run(); }), 4);
                l.addView(tools, k.gap(k.match(), 4));

                l.addView(k.studioSlider("Brush Size", 1, 22, Math.round(brushRad[0] * 100f), 6, DsGlassKit.PERCENT, v -> {
                    brushRad[0] = v / 100f;
                    brushSurface.setBrush(brushTool[0], brushRad[0]);
                }));

                LinearLayout undoRow = k.rowLayout();
                undoRow.addView(miniBtn(k, "Undo Stroke", false, () -> {
                    if (!ov.brushStrokes.isEmpty()) {
                        ov.brushStrokes.remove(ov.brushStrokes.size() - 1);
                        ov.brushRev++;
                        refreshPreview.run();
                        rebuild[0].run();
                    }
                }), k.weight(1));
                addGapW(undoRow, k, miniBtn(k, "Clear Brush", false, () -> {
                    ov.brushStrokes.clear();
                    ov.brushRev++;
                    refreshPreview.run();
                    rebuild[0].run();
                }), 5);
                l.addView(undoRow, k.gap(k.match(), 5));

                l.addView(k.section("Auto Remove BG Tuning"));
                for (int i = 0; i < Ds2StudioLayers.BG_REMOVE_MODES.length; i++) {
                    final int idx = i;
                    l.addView(pickRow(k, Ds2StudioLayers.BG_REMOVE_MODES[i], ov.bgMode == i, () -> {
                        ov.bgMode = idx; refreshPreview.run(); rebuild[0].run();
                    }), k.gap(k.match(), 3));
                }
                if (ov.bgMode > 0) {
                    l.addView(k.studioSlider("Tolerance", 5, 95, ov.bgTolerance, 32, DsGlassKit.PERCENT, v -> { ov.bgTolerance = v; refreshPreview.run(); }));
                    l.addView(k.studioSlider("Edge Feather", 0, 8, ov.bgFeather, 2, v -> v + "px", v -> { ov.bgFeather = v; refreshPreview.run(); }));
                    l.addView(k.studioSlider("Edge Choke", -4, 4, ov.bgChoke, 0, v -> (v > 0 ? "+" : "") + v + "px", v -> { ov.bgChoke = v; refreshPreview.run(); }));
                }
            }

            ScrollView sv = k.wrapScrollWithShadows(l);
            bodyHost.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            DsGlassKit.lockScrollY(sv, keepScrollY);
        };

        right.addView(k.tabs(new String[] {"Interactive Crop", "Zoom Cutout Brush"}, mode[0], idx -> {
            mode[0] = idx;
            refreshPreview.run();
            rebuild[0].run();
        }), k.match());
        right.addView(bodyHost, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 6));

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 1f);
        rlp.leftMargin = k.dp(10);
        split.addView(right, rlp);
        shell.addView(split, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 8));

        scrim.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        refreshPreview.run();
        rebuild[0].run();
    }

    /** Crisp dark checkerboard backdrop showing transparent cutout areas clearly. */
    private static final class CheckerView extends View {
        private final int cellPx;
        private final Paint darkP = new Paint();
        private final Paint lightP = new Paint();

        CheckerView(Context c, int cellPx) {
            super(c);
            this.cellPx = Math.max(8, cellPx);
            darkP.setColor(0xFF141822);
            lightP.setColor(0xFF222838);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            c.drawRect(0, 0, w, h, darkP);
            for (int y = 0; y < h; y += cellPx) {
                int row = y / cellPx;
                for (int x = (row & 1) * cellPx; x < w; x += cellPx * 2) {
                    c.drawRect(x, y, x + cellPx, y + cellPx, lightP);
                }
            }
        }
    }

    /** Transparent touch layer that maps brush coordinates accurately onto the FIT_CENTER overlay bitmap even when zoomed! */
    private static final class BrushSurface extends View {
        private final Ds2StudioLayers.OverlayLayer ov;
        private int mediaW = 512, mediaH = 512;
        private final RectF mediaRect = new RectF();
        private int tool = 1; // 1=erase, 2=restore
        private float radiusNorm = 0.06f;
        private Ds2StudioLayers.BrushStroke active;
        private Runnable onStrokeDone;
        private float cursorX = -1f, cursorY = -1f;
        private final Paint cursorP = new Paint(Paint.ANTI_ALIAS_FLAG);

        BrushSurface(Context c, Ds2StudioLayers.OverlayLayer ov) {
            super(c);
            this.ov = ov;
            cursorP.setStyle(Paint.Style.STROKE);
            cursorP.setStrokeWidth(2f * c.getResources().getDisplayMetrics().density);
        }

        void setMediaSize(int w, int h) {
            if (w > 0 && h > 0) { mediaW = w; mediaH = h; updateRect(); }
        }

        void setBrush(int tool, float radiusNorm) {
            this.tool = tool;
            this.radiusNorm = radiusNorm;
        }

        void setOnStrokeDone(Runnable r) { this.onStrokeDone = r; }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            updateRect();
        }

        private void updateRect() {
            float vw = getWidth(), vh = getHeight();
            if (vw <= 0 || vh <= 0) return;
            float s = Math.min(vw / mediaW, vh / mediaH);
            float dw = mediaW * s, dh = mediaH * s;
            mediaRect.set((vw - dw) * 0.5f, (vh - dh) * 0.5f, (vw + dw) * 0.5f, (vh + dh) * 0.5f);
        }

        @Override protected void onDraw(Canvas c) {
            if (cursorX >= 0 && cursorY >= 0 && mediaRect.width() > 2f) {
                cursorP.setColor(tool == 1 ? DsGlassKit.EMBER : DsGlassKit.OK);
                float r = Math.min(mediaRect.width(), mediaRect.height()) * radiusNorm;
                c.drawCircle(cursorX, cursorY, Math.max(8f, r), cursorP);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (tool == 0 || e.getPointerCount() > 1 || mediaRect.width() <= 2f) {
                cursorX = -1f; cursorY = -1f; active = null; invalidate();
                return false;
            }
            int act = e.getActionMasked();
            float x = e.getX(), y = e.getY();
            if (act == MotionEvent.ACTION_DOWN) {
                cursorX = x; cursorY = y;
                active = new Ds2StudioLayers.BrushStroke(tool == 1, radiusNorm);
                if (appendPt(x, y)) {
                    ov.brushStrokes.add(active);
                    ov.brushRev++;
                    if (onStrokeDone != null) onStrokeDone.run();
                }
                invalidate();
                return true;
            } else if (act == MotionEvent.ACTION_MOVE && active != null) {
                cursorX = x; cursorY = y;
                if (appendPt(x, y)) {
                    ov.brushRev++;
                    if (onStrokeDone != null) onStrokeDone.run();
                }
                invalidate();
                return true;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                cursorX = -1f; cursorY = -1f; active = null;
                invalidate();
                return true;
            }
            return true;
        }

        private boolean appendPt(float x, float y) {
            float u = (x - mediaRect.left) / Math.max(1f, mediaRect.width());
            float v = (y - mediaRect.top) / Math.max(1f, mediaRect.height());
            if (u < -0.05f || u > 1.05f || v < -0.05f || v > 1.05f) return false;
            active.pts.add(Math.max(0f, Math.min(1f, u)));
            active.pts.add(Math.max(0f, Math.min(1f, v)));
            return true;
        }
    }

    private static View pickRow(DsGlassKit k, String label, boolean on, Runnable click) {
        LinearLayout r = k.rowLayout();
        r.setPadding(k.dp(10), k.dp(6), k.dp(10), k.dp(6));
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
    private static void addGapW(LinearLayout r, DsGlassKit k, View v, int dp) {
        LinearLayout.LayoutParams lp = k.weight(1); lp.leftMargin = k.dp(dp); r.addView(v, lp);
    }
}
