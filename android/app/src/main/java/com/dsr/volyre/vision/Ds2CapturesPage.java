package com.dsr.volyre.vision;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Volvision Studio Media Hub:
 *  - Categories: All | Photos | Videos | Audio + Filter sub-tabs (All / Edited / Originals / Favorites).
 *  - 5 sort modes (Newest, Oldest, Largest, Name A-Z, Duration) + 2x/3x/4x grid switcher + scroll-position lock.
 *  - High-contrast multi-select overlays (gold outer border + tinted scrim + top-right checkmark badge) & Select All toggle.
 *  - Long-press on any photo, video, or audio opens a frosted glass action menu (Edit, Favorite, Rename, Duplicate, Save, Share, Versions, Info, Delete).
 */
final class Ds2CapturesPage {
    private static final int TAB_ALL = 0, TAB_DRAFTS = 1, TAB_HISTORY = 2, TAB_PHOTOS = 3, TAB_VIDEOS = 4, TAB_AUDIO = 5;
    private static final int FLT_ALL = 0, FLT_EDITED = 1, FLT_ORIG = 2, FLT_FAV = 3;
    private static final String[] FILTER_LABELS = {"All", "Edited", "Originals", "Favorites"};
    private static final String[] KIND_FILTER_LABELS = {"All", "Video", "Photo", "Audio"};
    private static final String[] KIND_FILTER_KEYS = {null, Ds2StudioDrafts.KIND_VIDEO, Ds2StudioDrafts.KIND_PHOTO, Ds2StudioDrafts.KIND_AUDIO};
    private static final String[] SORTS = {"Newest", "Oldest", "Largest", "Name A-Z", "Duration"};
    private static final int[] GRID_OPTS = {0, 2, 3, 4};

    private static int sTab = TAB_ALL, sFilter = FLT_ALL, sSort = 0, sGridIdx = 0;
    private static int sDraftKind = 0, sHistoryKind = 0;
    private static boolean sSelect = false;
    private static int sSavedScrollY = 0;
    private static final Set<String> sPicked = new HashSet<>();

    private Ds2CapturesPage() { }

    public static View build(final Activity a, final DsGlassKit k, final FrameLayout overlayHost, final Runnable refresh) {
        final List<Ds2MediaStore.Stack> allP = Ds2MediaStore.listPhotoStacks(a);
        final List<Ds2MediaStore.Stack> allV = Ds2MediaStore.listVideoStacks(a);
        final List<Ds2MediaStore.Item> allA = Ds2MediaStore.listAudio(a);
        final Set<String> favs = Ds2MediaStore.getFavorites(a);
        final List<Ds2StudioDrafts.DraftEntry> allDrafts = Ds2StudioDrafts.listDrafts(a, null);
        final List<Ds2StudioDrafts.ExportRecord> allExports = Ds2StudioDrafts.listExports(a, null);

        final List<Ds2MediaStore.Stack> stacks = new ArrayList<>();
        final List<Ds2MediaStore.Item> audios = new ArrayList<>();

        if (sTab == TAB_ALL || sTab == TAB_PHOTOS) {
            for (Ds2MediaStore.Stack st : allP) if (matchesFilter(st, favs)) stacks.add(st);
        }
        if (sTab == TAB_ALL || sTab == TAB_VIDEOS) {
            for (Ds2MediaStore.Stack st : allV) if (matchesFilter(st, favs)) stacks.add(st);
        }
        if (sTab == TAB_ALL || sTab == TAB_AUDIO) {
            for (Ds2MediaStore.Item it : allA) {
                if (sFilter == FLT_FAV && !favs.contains(it.favKey())) continue;
                if (sFilter == FLT_EDITED) continue;
                audios.add(it);
            }
        }
        Ds2MediaStore.sortStacks(stacks, sSort);
        Ds2MediaStore.sortItems(audios, sSort);

        final int totalVisible = stacks.size() + audios.size();
        Set<String> validKeys = new HashSet<>();
        for (Ds2MediaStore.Stack st : stacks) validKeys.add(st.favKey());
        for (Ds2MediaStore.Item it : audios) validKeys.add(it.favKey());
        sPicked.retainAll(validKeys);

        LinearLayout root = k.column();

        // Top Header: Studio title + 6 scrollable tabs (All | Drafts | History | Photos | Videos | Audio)
        LinearLayout head = k.rowLayout();
        head.addView(k.title("Volvision Studio", 18.5f), k.wrap());
        int totalAll = allP.size() + allV.size() + allA.size();
        String[] labels = {
                "All (" + totalAll + ")",
                "Drafts (" + allDrafts.size() + ")",
                "History (" + allExports.size() + ")",
                "Photos (" + allP.size() + ")",
                "Videos (" + allV.size() + ")",
                "Audio (" + allA.size() + ")"
        };
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = k.dp(12);
        head.addView(k.tabs(labels, sTab, i -> {
            sTab = i; sSelect = false; sPicked.clear(); sSavedScrollY = 0; refresh.run();
        }), tlp);
        root.addView(head, k.match());

        // Quick-Create Studio Action Strip (1-Tap New Video / Photo / Audio Edit + Custom Library)
        LinearLayout quickStrip = k.rowLayout();
        quickStrip.addView(quickCreateCard(k, "video", "+ Edit Video", "Multi-Track & FX", 0x26DFC07A, DsGlassKit.GOLD_BRIGHT, () ->
                Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_VIDEO, "Open in Video Studio",
                        (file, name) -> Ds2VideoStudioUI.open(a, k, overlayHost,
                                new Ds2MediaStore.Item(file, stripExt(file.getName()), 0, true, false), refresh))), k.weight(1));
        addGapW(quickStrip, k, quickCreateCard(k, "camera", "+ Edit Photo", "Curve, Draw, Wipe", 0x244ED4C6, DsGlassKit.ACCENT2, () ->
                Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_IMAGE, "Open in Photo Studio",
                        (file, name) -> Ds2PhotoStudioUI.open(a, k, overlayHost,
                                new Ds2MediaStore.Item(file, stripExt(file.getName()), 0, false, false), refresh))), 6);
        addGapW(quickStrip, k, quickCreateCard(k, "music", "+ Audio Studio", "5-Band EQ & DSP", 0x245EE3A4, DsGlassKit.OK, () ->
                Ds2MediaPickerModal.open(a, k, overlayHost, Ds2MediaPickerModal.MODE_AUDIO, "Open in Audio Studio",
                        (file, name) -> Ds2AudioStudioUI.open(a, k, overlayHost, file, refresh))), 6);
        addGapW(quickStrip, k, quickCreateCard(k, "folder", "Custom Library", "LUTs, Fonts, Stickers", 0x1EFFFFFF, DsGlassKit.BONE, () ->
                Ds2CustomLibrary.openModal(a, k, overlayHost, Ds2CustomLibrary.TAB_LUTS, null, null)), 6);
        root.addView(quickStrip, k.gap(k.match(), 6));

        // Contextual Sub-Header Row (Adapts cleanly for Media Tabs vs Drafts Tab vs Export History Tab!)
        LinearLayout subRow = k.rowLayout();
        if (sTab == TAB_DRAFTS) {
            subRow.addView(k.subTabs(KIND_FILTER_LABELS, sDraftKind, i -> {
                sDraftKind = i; sSavedScrollY = 0; refresh.run();
            }), k.weight(1));
            addM(subRow, k, smallBtn(k, "History (" + allExports.size() + ")", false, () -> {
                sTab = TAB_HISTORY; sSavedScrollY = 0; refresh.run();
            }), 6);
        } else if (sTab == TAB_HISTORY) {
            subRow.addView(k.subTabs(KIND_FILTER_LABELS, sHistoryKind, i -> {
                sHistoryKind = i; sSavedScrollY = 0; refresh.run();
            }), k.weight(1));
            if (!allExports.isEmpty()) {
                addM(subRow, k, smallBtn(k, "Clear Missing", false, () -> {
                    int n = Ds2StudioDrafts.pruneMissingExports(a);
                    Toast.makeText(a, n > 0 ? ("Cleaned " + n + " missing entry(s)") : "All exported files are present", Toast.LENGTH_SHORT).show();
                    if (n > 0) refresh.run();
                }), 6);
            }
        } else {
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, -2, 1f);
            subRow.addView(k.subTabs(FILTER_LABELS, sFilter, i -> {
                sFilter = i; sSavedScrollY = 0; refresh.run();
            }), flp);

            addM(subRow, k, smallBtn(k, "Sort: " + SORTS[sSort], false, () ->
                    k.showPicker(overlayHost, "Sort Volvision Studio", SORTS, sSort, i -> { sSort = i; sSavedScrollY = 0; refresh.run(); })), 6);

            if (sTab != TAB_AUDIO) {
                String gLbl = GRID_OPTS[sGridIdx] == 0 ? "Grid: Auto" : (GRID_OPTS[sGridIdx] + "×");
                addM(subRow, k, smallBtn(k, gLbl, false, () -> { sGridIdx = (sGridIdx + 1) % GRID_OPTS.length; refresh.run(); }), 6);
            }
            if (totalVisible > 0) {
                addM(subRow, k, smallBtn(k, sSelect ? "Done" : "Select", sSelect, () -> {
                    sSelect = !sSelect; sPicked.clear(); refresh.run();
                }), 6);
            }
        }
        root.addView(subRow, k.gap(k.match(), 6));

        // Multi-Select Action Bar (Media Tabs only)
        if (sSelect && sTab != TAB_DRAFTS && sTab != TAB_HISTORY) {
            LinearLayout batch = k.rowLayout();
            batch.setPadding(k.dp(12), k.dp(7), k.dp(12), k.dp(7));
            batch.setBackground(k.fill(0x2A1A2236, 12));
            boolean allSelected = totalVisible > 0 && sPicked.size() == totalVisible;
            batch.addView(k.text(sPicked.size() + " of " + totalVisible + " selected", 12.5f, 2, DsGlassKit.GOLD_BRIGHT), k.weight(1));
            batch.addView(smallBtn(k, allSelected ? "Clear All" : "Select All", allSelected, () -> {
                if (allSelected) sPicked.clear();
                else sPicked.addAll(validKeys);
                refresh.run();
            }), k.wrap());
            TextView favBatchBtn = smallBtn(k, "Fav", false, () -> {
                if (sPicked.isEmpty()) { Toast.makeText(a, "Select items first", Toast.LENGTH_SHORT).show(); return; }
                for (String key : sPicked) Ds2MediaStore.setFavorite(a, key, true);
                Toast.makeText(a, "Added " + sPicked.size() + " item(s) to Favorites", Toast.LENGTH_SHORT).show();
                refresh.run();
            });
            Ds2StudioIcons.setLeftIcon(k, favBatchBtn, "star_filled", DsGlassKit.GOLD_BRIGHT, 12);
            addM(batch, k, favBatchBtn, 6);
            addM(batch, k, smallBtn(k, "Save", true, () -> saveBatch(a, stacks, audios, refresh)), 6);
            addM(batch, k, smallBtn(k, "Share", false, () -> shareBatch(a, stacks, audios)), 6);
            TextView del = smallBtn(k, "Delete", false, () -> {
                if (sPicked.isEmpty()) { Toast.makeText(a, "Select items first", Toast.LENGTH_SHORT).show(); return; }
                k.showDialog(overlayHost, "Delete Selected Media?",
                        "Permanently delete " + sPicked.size() + " selected item(s) from Volvision Studio?",
                        "Delete", () -> deleteBatch(a, stacks, audios, refresh), "Cancel", null);
            });
            del.setTextColor(DsGlassKit.EMBER);
            addM(batch, k, del, 6);
            root.addView(batch, k.gap(k.match(), 6));
        }

        // Scrollable Content Area (zero-jump DsGlassKit.lockScrollY across updates!)
        LinearLayout body = k.column();
        body.setPadding(0, k.dp(2), 0, k.dp(14));

        if (sTab == TAB_DRAFTS) {
            buildDraftsTabBody(a, k, overlayHost, body, refresh);
        } else if (sTab == TAB_HISTORY) {
            buildHistoryTabBody(a, k, overlayHost, body, refresh);
        } else {
            // CapCut-Style Recent Drafts Carousel right inside the All Home view!
            if (sTab == TAB_ALL && sFilter == FLT_ALL && !allDrafts.isEmpty() && !sSelect) {
                LinearLayout dhdr = k.rowLayout();
                dhdr.addView(k.section("Recent Project Drafts (" + allDrafts.size() + ")"), k.weight(1));
                TextView seeAll = smallBtn(k, "All Drafts", false, () -> {
                    sTab = TAB_DRAFTS; sSavedScrollY = 0; refresh.run();
                });
                Ds2StudioIcons.setRightIcon(k, seeAll, "arrow_right", DsGlassKit.GOLD_BRIGHT, 11);
                dhdr.addView(seeAll, k.wrap());
                body.addView(dhdr, k.gap(k.match(), 2));

                HorizontalScrollView hsv = new HorizontalScrollView(a);
                hsv.setHorizontalScrollBarEnabled(false);
                hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
                LinearLayout dRow = k.rowLayout();
                int limit = Math.min(allDrafts.size(), 10);
                for (int i = 0; i < limit; i++) {
                    View card = compactDraftCard(a, k, overlayHost, allDrafts.get(i), refresh);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(k.dp(208), k.dp(82));
                    if (i > 0) dlp.leftMargin = k.dp(7);
                    dRow.addView(card, dlp);
                }
                hsv.addView(dRow, k.wrap());
                body.addView(hsv, k.gap(k.match(), 4));

                if (totalVisible > 0) {
                    body.addView(k.section("Media Library (" + totalVisible + ")"), k.gap(k.match(), 8));
                }
            }

            if (totalVisible == 0) {
                DsGlassKit.Panel emp = k.panel(null);
                emp.body.setGravity(Gravity.CENTER);
                emp.body.setPadding(k.dp(20), k.dp(28), k.dp(20), k.dp(28));
                String title = sFilter == FLT_FAV ? "No Favorites Yet"
                        : (sFilter == FLT_EDITED ? "No Edited Media Yet"
                        : (sTab == TAB_PHOTOS ? "No Screenshots Yet"
                        : (sTab == TAB_VIDEOS ? "No Recorded Videos Yet"
                        : (sTab == TAB_AUDIO ? "No Extracted Audio Clips" : "Volvision Studio Library Is Empty"))));
                String hint = sFilter == FLT_FAV ? "Long-press any photo, video, or audio clip to star it as a favorite."
                        : "Use + Edit Video, + Edit Photo, or + Audio Studio above to import from your device, or capture gameplay in-game.";
                emp.body.addView(k.title(title, 16f), k.wrap());
                emp.body.addView(k.note(hint, 6), k.wrap());
                body.addView(emp.card, k.gap(k.match(), 8));
            } else {
                if (!stacks.isEmpty()) {
                    int availW = Math.max(k.dp(420), a.getResources().getDisplayMetrics().widthPixels - k.dp(130));
                    int cols = GRID_OPTS[sGridIdx] > 0 ? GRID_OPTS[sGridIdx] : Math.max(2, Math.min(4, availW / k.dp(205)));
                    int gap = k.dp(7);
                    int cell = (availW - gap * (cols - 1)) / cols;
                    LinearLayout row = null;
                    for (int i = 0; i < stacks.size(); i++) {
                        if (i % cols == 0) {
                            row = k.rowLayout();
                            body.addView(row, k.gap(k.match(), i == 0 ? 4 : gap));
                        }
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell, Math.max(k.dp(92), cell * 9 / 16));
                        if (i % cols != 0) lp.leftMargin = gap;
                        row.addView(stackTile(a, k, overlayHost, stacks.get(i), favs.contains(stacks.get(i).favKey()), cell, refresh), lp);
                    }
                }
                if (!audios.isEmpty()) {
                    if (!stacks.isEmpty()) body.addView(k.section("Extracted Audio (" + audios.size() + ")"), k.gap(k.match(), 8));
                    for (int i = 0; i < audios.size(); i++) {
                        Ds2MediaStore.Item it = audios.get(i);
                        body.addView(audioRow(a, k, overlayHost, it, favs.contains(it.favKey()), refresh), k.gap(k.match(), i == 0 ? 6 : 5));
                    }
                }
            }
        }

        final ScrollView sv = k.wrapScrollWithShadows(body);
        sv.setOnScrollChangeListener((v, sx, sy, osx, osy) -> sSavedScrollY = sy);
        if (sSavedScrollY > 0) {
            DsGlassKit.lockScrollY(sv, sSavedScrollY);
        }
        root.addView(sv, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 6));
        return root;
    }
    private static boolean matchesFilter(Ds2MediaStore.Stack st, Set<String> favs) {
        if (sFilter == FLT_EDITED) return st.hasEdits();
        if (sFilter == FLT_ORIG) return !st.hasEdits();
        if (sFilter == FLT_FAV) return favs.contains(st.favKey());
        return true;
    }

    /** Crisp glass media tile with unmistakable multi-select frame + checkmark badge + long-press action menu. */
    private static View stackTile(Activity a, DsGlassKit k, FrameLayout overlayHost, Ds2MediaStore.Stack stack,
                                  boolean isFav, int cellW, Runnable refresh) {
        final Ds2MediaStore.Item latest = stack.latest();
        final String key = stack.favKey();
        final boolean sel = sSelect && sPicked.contains(key);

        FrameLayout tile = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0A0D16);
        bg.setCornerRadius(k.dp(10));
        tile.setBackground(bg);
        tile.setClipToOutline(true);

        ImageView thumb = new ImageView(a);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(thumb, new FrameLayout.LayoutParams(-1, -1));

        new Thread(() -> {
            Bitmap b = stack.video ? Ds2MediaStore.videoThumb(latest.file, cellW) : decode(latest.file, cellW);
            if (b != null) a.runOnUiThread(() -> thumb.setImageBitmap(b));
        }).start();

        // Top-left badges (Edited / Version / Star)
        LinearLayout topLeft = k.rowLayout();
        if (stack.hasEdits()) {
            String tag = stack.versions.size() > 1 ? ("v" + latest.version + " · " + stack.versions.size()) : "EDITED";
            TextView vb = k.text(tag, 9.5f, 2, DsGlassKit.INK);
            vb.setPadding(k.dp(6), k.dp(2), k.dp(6), k.dp(2));
            vb.setBackground(k.fill(DsGlassKit.GOLD_BRIGHT, 6));
            topLeft.addView(vb, k.wrap());
        }
        if (isFav) {
            FrameLayout star = new FrameLayout(k.ctx);
            star.setBackground(k.fill(0xC0080C16, 6));
            star.addView(Ds2StudioIcons.view(k.ctx, "star_filled", DsGlassKit.GOLD_BRIGHT, 11),
                    new FrameLayout.LayoutParams(k.dp(11), k.dp(11), Gravity.CENTER));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(k.dp(20), k.dp(18));
            if (topLeft.getChildCount() > 0) slp.leftMargin = k.dp(4);
            topLeft.addView(star, slp);
        }
        if (topLeft.getChildCount() > 0) {
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            tlp.setMargins(k.dp(6), k.dp(6), 0, 0);
            tile.addView(topLeft, tlp);
        }

        // Bottom info gradient bar
        LinearLayout foot = k.rowLayout();
        foot.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0xE005070D, 0x00000000}));
        foot.setPadding(k.dp(7), k.dp(16), k.dp(7), k.dp(5));
        TextView meta = k.text((stack.video ? "MP4 · " : "") + Ds2MediaStore.formatSize(latest.bytes), 10f, 1, DsGlassKit.BONE);
        meta.setSingleLine(true); meta.setEllipsize(TextUtils.TruncateAt.END);
        foot.addView(meta, k.weight(1));
        if (stack.video) {
            TextView dur = k.text("…", 10f, 2, DsGlassKit.GOLD_BRIGHT);
            dur.setPadding(k.dp(5), k.dp(1), k.dp(5), k.dp(1));
            dur.setBackground(k.fill(0xC4070911, 5));
            foot.addView(dur, k.wrap());
            new Thread(() -> {
                Ds2MediaStore.VideoMeta vm = Ds2MediaStore.videoMeta(latest.file);
                a.runOnUiThread(() -> {
                    dur.setText(Ds2MediaStore.formatDuration(vm.durationMs));
                    meta.setText((vm.height > 0 ? vm.height + "p · " : "") + Ds2MediaStore.formatSize(latest.bytes));
                });
            }).start();
        }
        tile.addView(foot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        // Selection Overlay Layer DRAWN ON TOP OF THUMBNAIL so selection is 100% unmistakable!
        if (sSelect) {
            View frameOv = new View(a);
            GradientDrawable fd = new GradientDrawable();
            fd.setCornerRadius(k.dp(10));
            if (sel) {
                fd.setColor(0x38DFC07A);
                fd.setStroke(k.dp(3), DsGlassKit.GOLD_BRIGHT);
            } else {
                fd.setColor(0x28000000);
                fd.setStroke(k.dp(1), 0x44FFFFFF);
            }
            frameOv.setBackground(fd);
            tile.addView(frameOv, new FrameLayout.LayoutParams(-1, -1));

            TextView chk = k.text(sel ? "✓" : "", 13f, 2, DsGlassKit.INK);
            chk.setGravity(Gravity.CENTER);
            GradientDrawable cd = new GradientDrawable();
            cd.setShape(GradientDrawable.OVAL);
            if (sel) {
                cd.setColor(DsGlassKit.GOLD_BRIGHT);
            } else {
                cd.setColor(0x88080C16);
                cd.setStroke(k.dp(2), 0xCCFFFFFF);
            }
            chk.setBackground(cd);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(k.dp(24), k.dp(24), Gravity.TOP | Gravity.END);
            clp.setMargins(0, k.dp(6), k.dp(6), 0);
            tile.addView(chk, clp);
        }

        tile.setClickable(true);
        tile.setOnClickListener(v -> {
            if (sSelect) {
                if (!sPicked.add(key)) sPicked.remove(key);
                refresh.run();
            } else if (stack.video) {
                openVideoViewer(a, k, overlayHost, stack, stack.versions.size() - 1, refresh);
            } else {
                openPhotoViewer(a, k, overlayHost, stack, stack.versions.size() - 1, refresh);
            }
        });
        tile.setOnLongClickListener(v -> {
            openStackContextMenu(a, k, overlayHost, stack, isFav, refresh);
            return true;
        });
        return tile;
    }

    private static View audioRow(Activity a, DsGlassKit k, FrameLayout host, Ds2MediaStore.Item item, boolean isFav, Runnable refresh) {
        final String key = item.favKey();
        final boolean sel = sSelect && sPicked.contains(key);
        LinearLayout r = k.rowLayout();
        r.setPadding(k.dp(12), k.dp(10), k.dp(12), k.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(k.dp(12));
        bg.setColor(sel ? 0x36DFC07A : DsGlassKit.PANEL);
        if (sel) bg.setStroke(k.dp(2), DsGlassKit.GOLD_BRIGHT);
        r.setBackground(bg);

        if (sSelect) {
            TextView chk = k.text(sel ? "✓" : "", 12f, 2, DsGlassKit.INK);
            chk.setGravity(Gravity.CENTER);
            GradientDrawable cd = new GradientDrawable();
            cd.setShape(GradientDrawable.OVAL);
            if (sel) cd.setColor(DsGlassKit.GOLD_BRIGHT);
            else { cd.setColor(0x55080C16); cd.setStroke(k.dp(2), 0xAAFFFFFF); }
            chk.setBackground(cd);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(k.dp(22), k.dp(22));
            clp.rightMargin = k.dp(10);
            r.addView(chk, clp);
        }

        LinearLayout col = k.column();
        TextView aName = k.text(item.file.getName(), 13f, 1, sel ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        Ds2StudioIcons.setLeftIcon(k, aName, isFav ? "star_filled" : "music", DsGlassKit.GOLD_BRIGHT, 14);
        col.addView(aName, k.match());
        col.addView(k.text("Internal audio · " + Ds2MediaStore.formatSize(item.bytes) + " · "
                + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(item.modified)), 11f, 0, DsGlassKit.DIM), k.match());
        r.addView(col, k.weight(1));
        if (!sSelect) {
            addM(r, k, smallBtn(k, "Edit Audio", true, () -> Ds2AudioStudioUI.open(a, k, host, item.file, refresh)), 8);
        }

        r.setClickable(true);
        r.setOnClickListener(v -> {
            if (sSelect) {
                if (!sPicked.add(key)) sPicked.remove(key);
                refresh.run();
            } else {
                Ds2AudioStudioUI.open(a, k, host, item.file, refresh);
            }
        });
        r.setOnLongClickListener(v -> {
            openAudioContextMenu(a, k, host, item, isFav, refresh);
            return true;
        });
        return r;
    }

    /** Long-press action sheet for any photo or video stack. */
    private static void openStackContextMenu(Activity a, DsGlassKit k, FrameLayout host, Ds2MediaStore.Stack stack,
                                             boolean isFav, Runnable refresh) {
        final Ds2MediaStore.Item latest = stack.latest();
        List<String> opts = new ArrayList<>();
        List<Boolean> danger = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();

        opts.add(stack.video ? "Play Video" : "Open Full Screen"); danger.add(false);
        runs.add(() -> {
            if (stack.video) openVideoViewer(a, k, host, stack, stack.versions.size() - 1, refresh);
            else openPhotoViewer(a, k, host, stack, stack.versions.size() - 1, refresh);
        });

        opts.add("Edit in Volvision Studio"); danger.add(false);
        runs.add(() -> {
            if (stack.video) Ds2MediaEditor.openVideoEditor(a, k, host, latest, refresh);
            else Ds2MediaEditor.openPhotoEditor(a, k, host, latest, refresh);
        });

        opts.add(isFav ? "Remove from Favorites" : "Add to Favorites"); danger.add(false);
        runs.add(() -> {
            boolean now = Ds2MediaStore.toggleFavorite(a, stack.favKey());
            Toast.makeText(a, now ? "Added to Favorites" : "Removed from Favorites", Toast.LENGTH_SHORT).show();
            refresh.run();
        });

        opts.add("Select Item"); danger.add(false);
        runs.add(() -> { sSelect = true; sPicked.add(stack.favKey()); refresh.run(); });

        opts.add("Rename"); danger.add(false);
        runs.add(() -> promptRenameStack(a, stack, refresh));

        opts.add("Duplicate"); danger.add(false);
        runs.add(() -> {
            File cp = Ds2MediaStore.duplicateItem(a, latest);
            Toast.makeText(a, cp != null ? "Duplicated: " + cp.getName() : "Duplicate failed", Toast.LENGTH_SHORT).show();
            refresh.run();
        });

        opts.add("Save to Device Gallery"); danger.add(false);
        runs.add(() -> saveOne(a, latest));

        opts.add("Share"); danger.add(false);
        runs.add(() -> shareOne(a, latest));

        if (stack.versions.size() > 1) {
            opts.add("Version History (" + stack.versions.size() + " versions)"); danger.add(false);
            runs.add(() -> openStackMgr(a, k, host, stack, stack.versions.size() - 1, refresh));
        }

        opts.add("File Details"); danger.add(false);
        runs.add(() -> k.showDialog(host, "File Details", Ds2MediaStore.describeItem(latest, stack), "OK", null, null, null));

        opts.add(stack.versions.size() > 1 ? "Delete Entire Stack" : "Delete"); danger.add(true);
        runs.add(() -> k.showDialog(host, "Delete Media?",
                "Permanently delete " + latest.file.getName() + (stack.versions.size() > 1 ? " and all " + stack.versions.size() + " versions?" : "?"),
                "Delete", () -> { Ds2MediaStore.deleteStack(stack); refresh.run(); }, "Cancel", null));

        boolean[] dArr = new boolean[danger.size()];
        for (int i = 0; i < danger.size(); i++) dArr[i] = danger.get(i);
        k.showActionSheet(host, latest.file.getName(),
                (stack.video ? "Video" : "Photo") + " · " + Ds2MediaStore.formatSize(latest.bytes),
                opts.toArray(new String[0]), dArr, i -> runs.get(i).run());
    }

    /** Long-press action sheet for any audio clip. */
    private static void openAudioContextMenu(Activity a, DsGlassKit k, FrameLayout host, Ds2MediaStore.Item item,
                                             boolean isFav, Runnable refresh) {
        String[] opts = {
                "Edit in Audio Studio",
                "Quick Play Audio",
                isFav ? "Remove from Favorites" : "Add to Favorites",
                "Select Item",
                "Rename",
                "Duplicate",
                "Save to Music",
                "Share",
                "File Details",
                "Delete"
        };
        boolean[] danger = {false, false, false, false, false, false, false, false, false, true};
        k.showActionSheet(host, item.file.getName(), "Internal Audio · " + Ds2MediaStore.formatSize(item.bytes),
                opts, danger, idx -> {
                    switch (idx) {
                        case 0: Ds2AudioStudioUI.open(a, k, host, item.file, refresh); break;
                        case 1: playAudioDialog(a, k, host, item); break;
                        case 2:
                            boolean now = Ds2MediaStore.toggleFavorite(a, item.favKey());
                            Toast.makeText(a, now ? "Added to Favorites" : "Removed from Favorites", Toast.LENGTH_SHORT).show();
                            refresh.run();
                            break;
                        case 3: sSelect = true; sPicked.add(item.favKey()); refresh.run(); break;
                        case 4: promptRenameAudio(a, item, refresh); break;
                        case 5:
                            File cp = Ds2MediaStore.duplicateItem(a, item);
                            Toast.makeText(a, cp != null ? "Duplicated: " + cp.getName() : "Duplicate failed", Toast.LENGTH_SHORT).show();
                            refresh.run();
                            break;
                        case 6: saveOne(a, item); break;
                        case 7: shareOne(a, item); break;
                        case 8: k.showDialog(host, "File Details", Ds2MediaStore.describeItem(item, null), "OK", null, null, null); break;
                        case 9:
                            k.showDialog(host, "Delete Audio?", "Permanently delete " + item.file.getName() + "?",
                                    "Delete", () -> { item.file.delete(); refresh.run(); }, "Cancel", null);
                            break;
                    }
                });
    }

    private static void promptRenameStack(Activity a, Ds2MediaStore.Stack st, Runnable refresh) {
        EditText et = new EditText(a);
        et.setText(st.rootId);
        et.setSelection(st.rootId.length());
        new AlertDialog.Builder(a).setTitle("Rename Media").setView(et)
                .setPositiveButton("Rename", (d, w) -> {
                    boolean ok = Ds2MediaStore.renameStack(a, st, et.getText().toString());
                    Toast.makeText(a, ok ? "Renamed" : "Rename failed (name may exist)", Toast.LENGTH_SHORT).show();
                    refresh.run();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private static void promptRenameAudio(Activity a, Ds2MediaStore.Item it, Runnable refresh) {
        EditText et = new EditText(a);
        et.setText(it.rootId);
        et.setSelection(it.rootId.length());
        new AlertDialog.Builder(a).setTitle("Rename Audio").setView(et)
                .setPositiveButton("Rename", (d, w) -> {
                    boolean ok = Ds2MediaStore.renameAudio(a, it, et.getText().toString());
                    Toast.makeText(a, ok ? "Renamed" : "Rename failed (name may exist)", Toast.LENGTH_SHORT).show();
                    refresh.run();
                })
                .setNegativeButton("Cancel", null).show();
    }

    private static void playAudioDialog(Activity a, DsGlassKit k, FrameLayout host, Ds2MediaStore.Item item) {
        LauncherMusic.pushDuck();
        MediaPlayer mp = new MediaPlayer();
        try { mp.setDataSource(item.file.getAbsolutePath()); mp.prepare(); mp.start(); }
        catch (Throwable t) { LauncherMusic.popDuck(); Toast.makeText(a, "Cannot play audio", Toast.LENGTH_SHORT).show(); return; }
        final boolean[] unducked = {false};
        Runnable stopAudio = () -> {
            try { mp.stop(); mp.release(); } catch (Throwable ignored) { }
            if (!unducked[0]) { unducked[0] = true; LauncherMusic.popDuck(); }
        };
        k.showDialog(host, item.file.getName(), "Playing extracted audio (" + Ds2MediaStore.formatDuration(mp.getDuration()) + ").",
                "Save to Music", () -> { stopAudio.run(); saveOne(a, item); },
                "Stop", stopAudio);
    }

    private static void openPhotoViewer(Activity a, DsGlassKit k, FrameLayout host, Ds2MediaStore.Stack stack, int verIdx, Runnable refresh) {
        final int idx = Math.max(0, Math.min(stack.versions.size() - 1, verIdx));
        final Ds2MediaStore.Item item = stack.versions.get(idx);
        final FrameLayout layer = new FrameLayout(a);
        layer.setBackgroundColor(0xFF000000); layer.setClickable(true);
        Runnable close = () -> host.removeView(layer);

        final ImageView iv = new ImageView(a); iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        layer.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        final int tw = Math.max(1280, a.getResources().getDisplayMetrics().widthPixels);
        new Thread(() -> { Bitmap b = decode(item.file, tw); if (b != null) a.runOnUiThread(() -> iv.setImageBitmap(b)); }).start();

        LinearLayout top = k.rowLayout();
        top.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10));
        top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xE0000000, 0x00000000}));
        top.addView(smallBtn(k, "Back", false, close), k.wrap());
        TextView info = k.text((item.version == 0 ? "Original" : "Edit v" + item.version) + " · " + Ds2MediaStore.formatSize(item.bytes), 12.5f, 1, DsGlassKit.BONE);
        info.setPadding(k.dp(10), 0, k.dp(10), 0);
        top.addView(info, k.weight(1));
        if (stack.versions.size() > 1) {
            top.addView(smallBtn(k, "Versions (" + stack.versions.size() + ")", false, () -> { close.run(); openStackMgr(a, k, host, stack, idx, refresh); }), k.wrap());
            if (idx > 0) {
                TextView cmp = smallBtn(k, "Hold: Original", false, null);
                cmp.setOnTouchListener((v, e) -> {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { new Thread(() -> { Bitmap b = decode(stack.original().file, tw); if (b != null) a.runOnUiThread(() -> iv.setImageBitmap(b)); }).start(); return true; }
                    if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) { new Thread(() -> { Bitmap b = decode(item.file, tw); if (b != null) a.runOnUiThread(() -> iv.setImageBitmap(b)); }).start(); return true; }
                    return false;
                });
                addM(top, k, cmp, 6);
            }
        }
        layer.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        LinearLayout bot = k.rowLayout();
        bot.setBackground(k.fill(0xE80A0C12, 999, DsGlassKit.BORDER));
        bot.setPadding(k.dp(10), k.dp(7), k.dp(10), k.dp(7));
        bot.addView(smallBtn(k, "Edit in Studio", true, () -> { close.run(); Ds2MediaEditor.openPhotoEditor(a, k, host, item, refresh); }), k.wrap());
        addM(bot, k, smallBtn(k, "Save", false, () -> saveOne(a, item)), 6);
        addM(bot, k, smallBtn(k, "Share", false, () -> shareOne(a, item)), 6);
        TextView del = smallBtn(k, stack.versions.size() > 1 ? "Delete Stack" : "Delete", false, () -> { Ds2MediaStore.deleteStack(stack); close.run(); refresh.run(); });
        del.setTextColor(DsGlassKit.EMBER);
        addM(bot, k, del, 6);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = k.dp(16);
        layer.addView(bot, blp);

        final float[] sc = {1f};
        ScaleGestureDetector sgd = new ScaleGestureDetector(a, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) { sc[0] = Math.max(1f, Math.min(4f, sc[0] * d.getScaleFactor())); iv.setScaleX(sc[0]); iv.setScaleY(sc[0]); return true; }
        });
        final long[] downT = {0}; final boolean[] hud = {true};
        iv.setOnTouchListener((v, e) -> {
            sgd.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) downT[0] = e.getEventTime();
            else if (e.getActionMasked() == MotionEvent.ACTION_UP && e.getPointerCount() == 1 && e.getEventTime() - downT[0] < 220) {
                hud[0] = !hud[0]; top.setVisibility(hud[0] ? View.VISIBLE : View.GONE); bot.setVisibility(hud[0] ? View.VISIBLE : View.GONE);
            }
            return true;
        });
        host.addView(layer, new FrameLayout.LayoutParams(-1, -1));
    }

    private static void openVideoViewer(Activity a, DsGlassKit k, FrameLayout host, Ds2MediaStore.Stack stack, int verIdx, Runnable refresh) {
        final int idx = Math.max(0, Math.min(stack.versions.size() - 1, verIdx));
        final Ds2MediaStore.Item item = stack.versions.get(idx);
        final FrameLayout layer = new FrameLayout(a);
        layer.setBackgroundColor(0xFF000000); layer.setClickable(true);

        final VideoView vv = new VideoView(a);
        layer.addView(vv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        final Handler ui = new Handler(Looper.getMainLooper());
        final MediaPlayer[] mpRef = new MediaPlayer[1];
        final boolean[] alive = {true}, drag = {false}, unducked = {false};
        LauncherMusic.pushDuck();

        final LinearLayout top = k.rowLayout();
        top.setPadding(k.dp(14), k.dp(10), k.dp(14), k.dp(10));
        top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xE0000000, 0x00000000}));
        TextView backBtn = smallBtn(k, "Back", false, null);
        top.addView(backBtn, k.wrap());
        TextView info = k.text((item.version == 0 ? "Original" : "Edit v" + item.version) + " · " + Ds2MediaStore.formatSize(item.bytes), 12.5f, 1, DsGlassKit.BONE);
        info.setPadding(k.dp(10), 0, k.dp(10), 0);
        top.addView(info, k.weight(1));
        if (stack.versions.size() > 1) top.addView(smallBtn(k, "Versions (" + stack.versions.size() + ")", false, () -> { alive[0] = false; try { vv.stopPlayback(); } catch (Throwable ignored) { } if (!unducked[0]) { unducked[0] = true; LauncherMusic.popDuck(); } host.removeView(layer); openStackMgr(a, k, host, stack, idx, refresh); }), k.wrap());
        TextView editBtn = smallBtn(k, "Edit in Studio", true, null);
        addM(top, k, editBtn, 6);
        addM(top, k, smallBtn(k, "Save", false, () -> saveOne(a, item)), 6);
        addM(top, k, smallBtn(k, "Share", false, () -> shareOne(a, item)), 6);
        TextView delBtn = smallBtn(k, "Delete", false, null); delBtn.setTextColor(DsGlassKit.EMBER);
        addM(top, k, delBtn, 6);
        layer.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        LinearLayout bot = k.column();
        bot.setPadding(k.dp(16), k.dp(8), k.dp(16), k.dp(12));
        bot.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0xE6000000, 0x00000000}));
        SeekBar seek = new SeekBar(a); bot.addView(seek, k.match());
        LinearLayout ctrl = k.rowLayout();
        TextView tLbl = k.text("00:00 / 00:00", 12f, 1, DsGlassKit.BONE);
        ctrl.addView(tLbl, k.weight(1));
        ctrl.addView(smallBtn(k, "-5s", false, () -> vv.seekTo(Math.max(0, vv.getCurrentPosition() - 5000))), k.wrap());
        TextView playBtn = smallBtn(k, "Pause", true, null);
        addM(ctrl, k, playBtn, 6);
        addM(ctrl, k, smallBtn(k, "+5s", false, () -> vv.seekTo(Math.min(Math.max(0, vv.getDuration()), vv.getCurrentPosition() + 5000))), 6);
        float[] sps = {0.5f, 1f, 1.5f, 2f}; int[] spi = {1};
        TextView spBtn = smallBtn(k, "1.0x", false, null);
        k.clickable(spBtn, () -> { spi[0] = (spi[0] + 1) % sps.length; spBtn.setText(sps[spi[0]] + "x"); if (mpRef[0] != null) try { mpRef[0].setPlaybackParams(mpRef[0].getPlaybackParams().setSpeed(sps[spi[0]])); } catch (Throwable ignored) { } });
        addM(ctrl, k, spBtn, 6);
        bot.addView(ctrl, k.gap(k.match(), 6));
        layer.addView(bot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        Runnable tick = new Runnable() {
            @Override public void run() {
                if (!alive[0]) return;
                try {
                    int dur = vv.getDuration(), pos = vv.getCurrentPosition();
                    if (dur > 0) { seek.setMax(dur); if (!drag[0]) seek.setProgress(pos); tLbl.setText(Ds2MediaStore.formatDuration(pos) + " / " + Ds2MediaStore.formatDuration(dur)); }
                } catch (Throwable ignored) { }
                ui.postDelayed(this, 200);
            }
        };
        vv.setVideoPath(item.file.getAbsolutePath());
        vv.setOnPreparedListener(mp -> { mpRef[0] = mp; mp.setLooping(true); vv.start(); ui.post(tick); });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int pr, boolean u) { if (u) vv.seekTo(pr); }
            @Override public void onStartTrackingTouch(SeekBar sb) { drag[0] = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) { drag[0] = false; }
        });
        k.clickable(playBtn, () -> { if (vv.isPlaying()) { vv.pause(); playBtn.setText("Play"); } else { vv.start(); playBtn.setText("Pause"); } });

        Runnable close = () -> { alive[0] = false; ui.removeCallbacks(tick); try { vv.stopPlayback(); } catch (Throwable ignored) { } host.removeView(layer); if (!unducked[0]) { unducked[0] = true; LauncherMusic.popDuck(); } };
        k.clickable(backBtn, close);
        k.clickable(editBtn, () -> { Ds2MediaEditor.openVideoEditor(a, k, host, item, refresh); close.run(); });
        k.clickable(delBtn, () -> { close.run(); Ds2MediaStore.deleteStack(stack); refresh.run(); });
        final boolean[] hud = {true};
        layer.setOnClickListener(v -> { hud[0] = !hud[0]; top.setVisibility(hud[0] ? View.VISIBLE : View.GONE); bot.setVisibility(hud[0] ? View.VISIBLE : View.GONE); });
        host.addView(layer, new FrameLayout.LayoutParams(-1, -1));
    }

    private static void openStackMgr(Activity a, DsGlassKit k, FrameLayout host, Ds2MediaStore.Stack stack, int activeIdx, Runnable refresh) {
        FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xC0030408); scrim.setClickable(true);
        Runnable close = () -> host.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 16, DsGlassKit.BORDER));
        card.setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(12));
        card.setClickable(true);
        card.addView(k.title("Version Stack (" + stack.versions.size() + ")", 16f));
        card.addView(k.note("All edits derived from this capture stay grouped here cleanly.", 2));

        LinearLayout list = k.column();
        for (int i = stack.versions.size() - 1; i >= 0; i--) {
            final int vi = i; Ds2MediaStore.Item v = stack.versions.get(i);
            LinearLayout r = k.rowLayout();
            r.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
            r.setBackground(i == activeIdx ? k.fill(0x2EC9A55C, 8, DsGlassKit.BORDER) : k.glassState(8));
            r.addView(k.text((v.version == 0 ? "Original" : "Edit v" + v.version) + " · " + Ds2MediaStore.formatSize(v.bytes), 13f, i == activeIdx ? 2 : 1, i == activeIdx ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE), k.weight(1));
            k.clickable(r, () -> { close.run(); if (stack.video) openVideoViewer(a, k, host, stack, vi, refresh); else openPhotoViewer(a, k, host, stack, vi, refresh); });
            list.addView(r, k.gap(k.match(), 4));
        }
        card.addView(list, k.gap(k.match(), 8));

        LinearLayout acts = k.rowLayout();
        acts.addView(smallBtn(k, "Keep Latest Only", false, () -> { int n = Ds2MediaStore.flattenStack(stack); close.run(); Toast.makeText(a, "Flattened (" + n + " removed)", Toast.LENGTH_SHORT).show(); refresh.run(); }), k.weight(1));
        TextView rev = smallBtn(k, "Revert to Original", false, () -> { int n = Ds2MediaStore.revertStackToOriginal(stack); close.run(); Toast.makeText(a, "Reverted (" + n + " removed)", Toast.LENGTH_SHORT).show(); refresh.run(); });
        rev.setTextColor(DsGlassKit.EMBER);
        LinearLayout.LayoutParams rlp = k.weight(1); rlp.leftMargin = k.dp(8);
        acts.addView(rev, rlp);
        card.addView(acts, k.gap(k.match(), 10));

        scrim.addView(card, new FrameLayout.LayoutParams(Math.min(k.dp(380), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.62f)), -2, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
    }

    static Bitmap decode(File f, int targetW) {
        try {
            BitmapFactory.Options b = new BitmapFactory.Options(); b.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), b);
            int sample = 1; while (b.outWidth / (sample * 2) >= targetW) sample *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (Throwable e) { return null; }
    }

    private static void saveOne(Activity a, Ds2MediaStore.Item it) {
        if (Build.VERSION.SDK_INT < 29) { Toast.makeText(a, "Requires Android 10+", Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            boolean ok; try { ok = Ds2MediaStore.publishToDevice(a, it) != null; } catch (IOException e) { ok = false; }
            final boolean f = ok;
            a.runOnUiThread(() -> Toast.makeText(a, f ? "Saved to device gallery" : "Save failed", Toast.LENGTH_SHORT).show());
        }).start();
    }

    private static void shareOne(Activity a, Ds2MediaStore.Item it) {
        if (Build.VERSION.SDK_INT < 29) { Toast.makeText(a, "Requires Android 10+", Toast.LENGTH_SHORT).show(); return; }
        new Thread(() -> {
            Uri u = null; try { u = Ds2MediaStore.publishToDevice(a, it); } catch (IOException ignored) { }
            final Uri fu = u;
            a.runOnUiThread(() -> {
                if (fu == null) { Toast.makeText(a, "Share failed", Toast.LENGTH_SHORT).show(); return; }
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType(it.video ? "video/mp4" : (it.audioOnly ? "audio/mp4" : "image/png"));
                i.putExtra(Intent.EXTRA_STREAM, fu); i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { a.startActivity(Intent.createChooser(i, "Share")); } catch (Throwable ignored) { }
            });
        }).start();
    }

    private static List<Ds2MediaStore.Item> collectPickedItems(List<Ds2MediaStore.Stack> stacks, List<Ds2MediaStore.Item> audios) {
        List<Ds2MediaStore.Item> list = new ArrayList<>();
        for (Ds2MediaStore.Stack st : stacks) if (sPicked.contains(st.favKey())) list.add(st.latest());
        for (Ds2MediaStore.Item it : audios) if (sPicked.contains(it.favKey())) list.add(it);
        return list;
    }

    private static void saveBatch(Activity a, List<Ds2MediaStore.Stack> stacks, List<Ds2MediaStore.Item> audios, Runnable refresh) {
        if (sPicked.isEmpty() || Build.VERSION.SDK_INT < 29) { Toast.makeText(a, "Select items first", Toast.LENGTH_SHORT).show(); return; }
        final List<Ds2MediaStore.Item> list = collectPickedItems(stacks, audios);
        new Thread(() -> {
            int ok = 0; for (Ds2MediaStore.Item it : list) try { if (Ds2MediaStore.publishToDevice(a, it) != null) ok++; } catch (Throwable ignored) { }
            final int n = ok;
            a.runOnUiThread(() -> { sSelect = false; sPicked.clear(); Toast.makeText(a, "Saved " + n + " item(s) to gallery", Toast.LENGTH_SHORT).show(); refresh.run(); });
        }).start();
    }

    private static void shareBatch(Activity a, List<Ds2MediaStore.Stack> stacks, List<Ds2MediaStore.Item> audios) {
        if (sPicked.isEmpty() || Build.VERSION.SDK_INT < 29) { Toast.makeText(a, "Select items first", Toast.LENGTH_SHORT).show(); return; }
        final List<Ds2MediaStore.Item> list = collectPickedItems(stacks, audios);
        if (list.size() == 1) { shareOne(a, list.get(0)); return; }
        new Thread(() -> {
            ArrayList<Uri> uris = new ArrayList<>();
            for (Ds2MediaStore.Item it : list) try { Uri u = Ds2MediaStore.publishToDevice(a, it); if (u != null) uris.add(u); } catch (Throwable ignored) { }
            a.runOnUiThread(() -> {
                if (uris.isEmpty()) { Toast.makeText(a, "Share failed", Toast.LENGTH_SHORT).show(); return; }
                Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE);
                i.setType("*/*");
                i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { a.startActivity(Intent.createChooser(i, "Share " + uris.size() + " items")); } catch (Throwable ignored) { }
            });
        }).start();
    }

    private static void deleteBatch(Activity a, List<Ds2MediaStore.Stack> stacks, List<Ds2MediaStore.Item> audios, Runnable refresh) {
        int n = 0;
        for (Ds2MediaStore.Stack st : stacks) if (sPicked.contains(st.favKey())) n += Ds2MediaStore.deleteStack(st);
        for (Ds2MediaStore.Item it : audios) if (sPicked.contains(it.favKey()) && it.file.delete()) n++;
        sSelect = false; sPicked.clear();
        Toast.makeText(a, "Deleted " + n + " file(s)", Toast.LENGTH_SHORT).show();
        refresh.run();
    }

    private static TextView smallBtn(DsGlassKit k, String l, boolean p, Runnable c) {
        TextView b = k.button(l, p, c);
        b.setTextSize(11.5f); b.setPadding(k.dp(10), k.dp(5), k.dp(10), k.dp(5)); b.setMinHeight(k.dp(30));
        return b;
    }
    private static void addM(LinearLayout r, DsGlassKit k, View v, int dp) { LinearLayout.LayoutParams lp = k.wrap(); lp.leftMargin = k.dp(dp); r.addView(v, lp); }

    // =========================================================================
    // VOLVISION STUDIO v5 HUB: QUICK-CREATE STRIP, DRAFTS TAB & EXPORT HISTORY TAB
    // =========================================================================
    private static View quickCreateCard(DsGlassKit k, String iconKey, String title, String sub,
                                        int tintBg, int accentColor, Runnable onClick) {
        LinearLayout card = k.rowLayout();
        card.setPadding(k.dp(9), k.dp(7), k.dp(9), k.dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(k.dp(11));
        bg.setColor(tintBg);
        bg.setStroke(k.dp(1), (accentColor & 0x00FFFFFF) | 0x44000000);
        card.setBackground(bg);

        FrameLayout ic = new FrameLayout(k.ctx);
        ic.setBackground(k.fill((accentColor & 0x00FFFFFF) | 0x33000000, 8));
        ic.addView(Ds2StudioIcons.view(k.ctx, iconKey, accentColor, 15),
                new FrameLayout.LayoutParams(k.dp(15), k.dp(15), Gravity.CENTER));
        card.addView(ic, new LinearLayout.LayoutParams(k.dp(28), k.dp(28)));

        LinearLayout txt = k.column();
        TextView t1 = k.text(title, 11.8f, 2, DsGlassKit.BONE);
        t1.setSingleLine(true); t1.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(t1, k.match());
        TextView t2 = k.text(sub, 9.5f, 0, DsGlassKit.DIM);
        t2.setSingleLine(true); t2.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(t2, k.match());
        LinearLayout.LayoutParams tlp = k.weight(1); tlp.leftMargin = k.dp(7);
        card.addView(txt, tlp);

        k.clickable(card, onClick);
        return card;
    }

    private static View compactDraftCard(Activity a, DsGlassKit k, FrameLayout host,
                                         Ds2StudioDrafts.DraftEntry de, Runnable refresh) {
        LinearLayout card = k.rowLayout();
        card.setPadding(k.dp(8), k.dp(7), k.dp(8), k.dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(k.dp(12));
        bg.setColor(de.exported ? 0x224ED4C6 : 0x1AFFFFFF);
        bg.setStroke(k.dp(1), de.exported ? 0x664ED4C6 : 0x33DFC07A);
        card.setBackground(bg);

        card.addView(draftThumbView(a, k, de.kind, de.sourcePath, 68, 64), new LinearLayout.LayoutParams(k.dp(68), k.dp(64)));

        LinearLayout info = k.column();
        LinearLayout top = k.rowLayout();
        TextView tag = k.text(de.exported ? "EXPORTED" : "DRAFT", 8.5f, 2, DsGlassKit.INK);
        tag.setPadding(k.dp(5), k.dp(1), k.dp(5), k.dp(1));
        tag.setBackground(k.fill(de.exported ? DsGlassKit.ACCENT2 : DsGlassKit.GOLD_BRIGHT, 5));
        top.addView(tag, k.wrap());
        TextView dt = k.text(DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(de.updatedAt)), 9f, 0, DsGlassKit.DIM);
        LinearLayout.LayoutParams dtlp = k.wrap(); dtlp.leftMargin = k.dp(5);
        top.addView(dt, dtlp);
        info.addView(top, k.match());

        TextView title = k.text(de.title, 11.5f, 2, DsGlassKit.BONE);
        title.setSingleLine(true); title.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title, k.gap(k.match(), 3));

        TextView sum = k.text(de.summary, 9.5f, 0, DsGlassKit.DIM);
        sum.setSingleLine(true); sum.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(sum, k.gap(k.match(), 1));

        LinearLayout.LayoutParams ilp = k.weight(1); ilp.leftMargin = k.dp(8);
        card.addView(info, ilp);

        card.setClickable(true);
        card.setOnClickListener(v -> Ds2StudioDrafts.openDraft(a, k, host, de, refresh));
        card.setOnLongClickListener(v -> {
            openDraftContextMenu(a, k, host, de, refresh);
            return true;
        });
        return card;
    }

    private static void buildDraftsTabBody(Activity a, DsGlassKit k, FrameLayout host, LinearLayout body, Runnable refresh) {
        String kindFilter = KIND_FILTER_KEYS[Math.max(0, Math.min(KIND_FILTER_KEYS.length - 1, sDraftKind))];
        List<Ds2StudioDrafts.DraftEntry> list = Ds2StudioDrafts.listDrafts(a, kindFilter);
        if (list.isEmpty()) {
            DsGlassKit.Panel emp = k.panel(null);
            emp.body.setGravity(Gravity.CENTER);
            emp.body.setPadding(k.dp(20), k.dp(30), k.dp(20), k.dp(30));
            emp.body.addView(k.title("No Saved Project Drafts", 16f), k.wrap());
            emp.body.addView(k.note("Choose 'Save Draft & Exit' or export from Video, Photo, or Audio Studio to keep fully editable CapCut-style drafts here.", 6), k.wrap());
            body.addView(emp.card, k.gap(k.match(), 8));
            return;
        }
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        for (int i = 0; i < list.size(); i++) {
            final Ds2StudioDrafts.DraftEntry de = list.get(i);
            LinearLayout row = k.rowLayout();
            row.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(k.dp(12));
            bg.setColor(de.exported ? 0x1E4ED4C6 : DsGlassKit.PANEL);
            bg.setStroke(k.dp(1), de.exported ? 0x554ED4C6 : 0x26FFFFFF);
            row.setBackground(bg);

            row.addView(draftThumbView(a, k, de.kind, de.sourcePath, 88, 54), new LinearLayout.LayoutParams(k.dp(88), k.dp(54)));

            LinearLayout col = k.column();
            LinearLayout top = k.rowLayout();
            TextView tag = k.text(de.exported ? "EXPORTED" : "DRAFT", 8.8f, 2, DsGlassKit.INK);
            tag.setPadding(k.dp(6), k.dp(1), k.dp(6), k.dp(1));
            tag.setBackground(k.fill(de.exported ? DsGlassKit.ACCENT2 : DsGlassKit.GOLD_BRIGHT, 5));
            top.addView(tag, k.wrap());
            TextView nm = k.text(de.title, 12.8f, 2, DsGlassKit.BONE);
            nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = k.weight(1); nlp.leftMargin = k.dp(7);
            top.addView(nm, nlp);
            col.addView(top, k.match());

            TextView sb = k.text(de.summary + " · " + df.format(new Date(de.updatedAt)), 10.2f, 0, DsGlassKit.DIM);
            sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sb, k.gap(k.match(), 3));

            boolean missingSrc = de.sourcePath == null || de.sourcePath.isEmpty() || !new File(de.sourcePath).isFile();
            if (missingSrc) {
                col.addView(k.text("Source media missing on device", 9.5f, 1, DsGlassKit.EMBER), k.gap(k.match(), 2));
            }

            LinearLayout.LayoutParams clp = k.weight(1); clp.leftMargin = k.dp(10);
            row.addView(col, clp);

            row.addView(smallBtn(k, "Resume", true, () -> Ds2StudioDrafts.openDraft(a, k, host, de, refresh)), k.wrap());
            addM(row, k, Ds2StudioIcons.iconBtn(k, "font", DsGlassKit.BONE, 13, 30, 28, 0x1AFFFFFF, 8,
                    () -> promptRenameDraft(a, de, refresh)), 5);
            addM(row, k, Ds2StudioIcons.iconBtn(k, "copy", DsGlassKit.BONE, 13, 30, 28, 0x1AFFFFFF, 8, () -> {
                Ds2StudioDrafts.duplicateDraft(a, de.id);
                Toast.makeText(a, "Duplicated draft", Toast.LENGTH_SHORT).show();
                refresh.run();
            }), 5);
            addM(row, k, Ds2StudioIcons.iconBtn(k, "trash", DsGlassKit.EMBER, 13, 30, 28, 0x1AFFFFFF, 8, () ->
                    k.showDialog(host, "Delete Project Draft?", "Remove draft \"" + de.title + "\"? Original media files are kept safe.",
                            "Delete", () -> { Ds2StudioDrafts.deleteDraft(a, de.id); refresh.run(); }, "Cancel", null)), 5);

            row.setClickable(true);
            row.setOnClickListener(v -> Ds2StudioDrafts.openDraft(a, k, host, de, refresh));
            row.setOnLongClickListener(v -> { openDraftContextMenu(a, k, host, de, refresh); return true; });
            body.addView(row, k.gap(k.match(), i == 0 ? 4 : 6));
        }
    }

    private static void buildHistoryTabBody(Activity a, DsGlassKit k, FrameLayout host, LinearLayout body, Runnable refresh) {
        String kindFilter = KIND_FILTER_KEYS[Math.max(0, Math.min(KIND_FILTER_KEYS.length - 1, sHistoryKind))];
        List<Ds2StudioDrafts.ExportRecord> list = Ds2StudioDrafts.listExports(a, kindFilter);
        if (list.isEmpty()) {
            DsGlassKit.Panel emp = k.panel(null);
            emp.body.setGravity(Gravity.CENTER);
            emp.body.setPadding(k.dp(20), k.dp(30), k.dp(20), k.dp(30));
            emp.body.addView(k.title("No Export History Yet", 16f), k.wrap());
            emp.body.addView(k.note("Every exported MP4, Photo & M4A is logged here with output specs, 1-tap Preview, Share & Re-Edit Draft.", 6), k.wrap());
            body.addView(emp.card, k.gap(k.match(), 8));
            return;
        }
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        for (int i = 0; i < list.size(); i++) {
            final Ds2StudioDrafts.ExportRecord er = list.get(i);
            final File outF = new File(er.outputPath);
            final boolean exists = outF.isFile();
            final Ds2StudioDrafts.DraftEntry linked = Ds2StudioDrafts.loadDraft(a, er.draftId);

            LinearLayout row = k.rowLayout();
            row.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(k.dp(12));
            bg.setColor(DsGlassKit.PANEL);
            bg.setStroke(k.dp(1), exists ? 0x305EE3A4 : 0x30E85B5B);
            row.setBackground(bg);

            row.addView(draftThumbView(a, k, er.kind, exists ? er.outputPath : er.sourcePath, 88, 54),
                    new LinearLayout.LayoutParams(k.dp(88), k.dp(54)));

            LinearLayout col = k.column();
            TextView nm = k.text(er.fileName, 12.5f, 2, exists ? DsGlassKit.BONE : DsGlassKit.DIM);
            nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(nm, k.match());

            String specStr = (er.specs != null && !er.specs.isEmpty()) ? er.specs : er.kind.toUpperCase(java.util.Locale.ROOT);
            String sub = specStr + " · " + Ds2MediaStore.formatSize(exists ? outF.length() : er.bytes)
                    + " · " + df.format(new Date(er.exportedAt)) + (exists ? "" : " (Deleted)");
            TextView sb = k.text(sub, 10f, 0, exists ? DsGlassKit.DIM : DsGlassKit.EMBER);
            sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sb, k.gap(k.match(), 3));

            LinearLayout.LayoutParams clp = k.weight(1); clp.leftMargin = k.dp(10);
            row.addView(col, clp);

            if (exists) {
                final Runnable previewAct = () -> {
                    if (Ds2StudioDrafts.KIND_VIDEO.equals(er.kind)) {
                        Ds2MediaStore.Item it = new Ds2MediaStore.Item(outF, stripExt(outF.getName()), 1, true, false);
                        List<Ds2MediaStore.Item> vs = new ArrayList<>(); vs.add(it);
                        openVideoViewer(a, k, host, new Ds2MediaStore.Stack(it.rootId, true, vs), 0, refresh);
                    } else if (Ds2StudioDrafts.KIND_PHOTO.equals(er.kind)) {
                        Ds2MediaStore.Item it = new Ds2MediaStore.Item(outF, stripExt(outF.getName()), 1, false, false);
                        List<Ds2MediaStore.Item> vs = new ArrayList<>(); vs.add(it);
                        openPhotoViewer(a, k, host, new Ds2MediaStore.Stack(it.rootId, false, vs), 0, refresh);
                    } else {
                        Ds2AudioStudioUI.open(a, k, host, outF, refresh);
                    }
                };
                row.addView(smallBtn(k, "Preview", false, previewAct), k.wrap());
                row.setClickable(true);
                row.setOnClickListener(v -> previewAct.run());
            }

            if (linked != null) {
                addM(row, k, smallBtn(k, "Re-Edit", true, () -> Ds2StudioDrafts.openDraft(a, k, host, linked, refresh)), 5);
            } else if (exists) {
                addM(row, k, smallBtn(k, "Edit", false, () -> {
                    if (Ds2StudioDrafts.KIND_VIDEO.equals(er.kind)) {
                        Ds2VideoStudioUI.open(a, k, host, new Ds2MediaStore.Item(outF, stripExt(outF.getName()), 1, true, false), refresh);
                    } else if (Ds2StudioDrafts.KIND_PHOTO.equals(er.kind)) {
                        Ds2PhotoStudioUI.open(a, k, host, new Ds2MediaStore.Item(outF, stripExt(outF.getName()), 1, false, false), refresh);
                    } else {
                        Ds2AudioStudioUI.open(a, k, host, outF, refresh);
                    }
                }), 5);
            }

            if (exists) {
                addM(row, k, Ds2StudioIcons.iconBtn(k, "arrow_up", DsGlassKit.GOLD_BRIGHT, 13, 30, 28, 0x1AFFFFFF, 8, () -> {
                    boolean isVid = Ds2StudioDrafts.KIND_VIDEO.equals(er.kind);
                    boolean isAud = Ds2StudioDrafts.KIND_AUDIO.equals(er.kind);
                    shareOne(a, new Ds2MediaStore.Item(outF, stripExt(outF.getName()), 1, isVid, isAud));
                }), 5);
            }

            addM(row, k, Ds2StudioIcons.iconBtn(k, "trash", DsGlassKit.EMBER, 13, 30, 28, 0x1AFFFFFF, 8, () -> {
                Ds2StudioDrafts.deleteExportRecord(a, er.id);
                refresh.run();
            }), 5);

            body.addView(row, k.gap(k.match(), i == 0 ? 4 : 6));
        }
    }

    private static View draftThumbView(Activity a, DsGlassKit k, String kind, String mediaPath, int wDp, int hDp) {
        FrameLayout box = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(k.dp(8));
        bg.setColor(0xFF0A0D16);
        box.setBackground(bg);
        box.setClipToOutline(true);

        String icKey = Ds2StudioDrafts.KIND_VIDEO.equals(kind) ? "video"
                : (Ds2StudioDrafts.KIND_PHOTO.equals(kind) ? "camera" : "music");
        int icCol = Ds2StudioDrafts.KIND_VIDEO.equals(kind) ? DsGlassKit.GOLD_BRIGHT
                : (Ds2StudioDrafts.KIND_PHOTO.equals(kind) ? DsGlassKit.ACCENT2 : DsGlassKit.OK);

        if (Ds2StudioDrafts.KIND_AUDIO.equals(kind) || mediaPath == null || mediaPath.isEmpty()) {
            box.addView(Ds2StudioIcons.view(a, icKey, icCol, 20),
                    new FrameLayout.LayoutParams(k.dp(20), k.dp(20), Gravity.CENTER));
        } else {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            final File f = new File(mediaPath);
            final int tw = k.dp(wDp);
            if (f.isFile()) {
                new Thread(() -> {
                    Bitmap b = Ds2StudioDrafts.KIND_VIDEO.equals(kind) ? Ds2MediaStore.videoThumb(f, tw) : decode(f, tw);
                    if (b != null) a.runOnUiThread(() -> iv.setImageBitmap(b));
                }).start();
            }
            FrameLayout badge = new FrameLayout(a);
            badge.setBackground(k.fill(0xB8080C16, 5));
            badge.addView(Ds2StudioIcons.view(a, icKey, icCol, 10),
                    new FrameLayout.LayoutParams(k.dp(10), k.dp(10), Gravity.CENTER));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(k.dp(16), k.dp(16), Gravity.BOTTOM | Gravity.START);
            blp.setMargins(k.dp(3), 0, 0, k.dp(3));
            box.addView(badge, blp);
        }
        return box;
    }

    private static void openDraftContextMenu(Activity a, DsGlassKit k, FrameLayout host,
                                             Ds2StudioDrafts.DraftEntry de, Runnable refresh) {
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xB805070E);
        scrim.setClickable(true);
        final Runnable close = () -> host.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 16, DsGlassKit.BORDER));
        card.setPadding(k.dp(14), k.dp(12), k.dp(14), k.dp(10));
        card.setClickable(true);
        card.addView(k.title(de.title, 15f), k.match());
        card.addView(k.note(de.summary, 2), k.match());

        String[] opts = {"Resume Project", "Rename Draft", "Duplicate Draft", "Delete Draft"};
        boolean[] danger = {false, false, false, true};
        Runnable[] acts = {
                () -> Ds2StudioDrafts.openDraft(a, k, host, de, refresh),
                () -> promptRenameDraft(a, de, refresh),
                () -> { Ds2StudioDrafts.duplicateDraft(a, de.id); Toast.makeText(a, "Duplicated draft", Toast.LENGTH_SHORT).show(); refresh.run(); },
                () -> k.showDialog(host, "Delete Project Draft?", "Remove draft \"" + de.title + "\"?",
                        "Delete", () -> { Ds2StudioDrafts.deleteDraft(a, de.id); refresh.run(); }, "Cancel", null)
        };
        for (int i = 0; i < opts.length; i++) {
            final Runnable act = acts[i];
            TextView b = k.button(opts[i], i == 0, () -> { close.run(); act.run(); });
            if (danger[i]) b.setTextColor(DsGlassKit.EMBER);
            card.addView(b, k.gap(k.match(), i == 0 ? 8 : 5));
        }
        int w = Math.min(k.dp(340), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.56f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
    }

    private static void promptRenameDraft(Activity a, Ds2StudioDrafts.DraftEntry de, Runnable refresh) {
        final EditText ed = new EditText(a);
        ed.setText(de.title);
        ed.setSingleLine(true);
        ed.setSelection(ed.getText().length());
        new AlertDialog.Builder(a)
                .setTitle("Rename Project Draft")
                .setView(ed)
                .setPositiveButton("Rename", (d, w) -> {
                    String n = ed.getText().toString().trim();
                    if (!n.isEmpty() && Ds2StudioDrafts.renameDraft(a, de.id, n)) {
                        Toast.makeText(a, "Renamed draft", Toast.LENGTH_SHORT).show();
                        refresh.run();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String stripExt(String n) {
        return n != null ? n.replaceFirst("\\.[^.]+$", "") : "Untitled";
    }

    private static void addGapW(LinearLayout row, DsGlassKit k, View v, int dp) {
        LinearLayout.LayoutParams lp = k.weight(1);
        lp.leftMargin = k.dp(dp);
        row.addView(v, lp);
    }
}
