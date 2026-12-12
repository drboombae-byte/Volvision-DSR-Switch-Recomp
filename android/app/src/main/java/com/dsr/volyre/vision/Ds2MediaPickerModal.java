package com.dsr.volyre.vision;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Volvision Studio v3 Custom In-App Visual Media Picker:
 *  - Replaces the raw Android file manager with a clean visual thumbnail grid (Photos/Videos) and
 *    playable Music/Audio track browser!
 *  - Tabs: Device Gallery (MediaStore) | Studio Library, plus Folder/Album filter, inline search,
 *    audio preview playback & an always-available "Files…" fallback button.
 *  - Automatically copies picked MediaStore URIs into cacheDir/studio_picked/ so all Studio layers,
 *    cutouts, video clips & BGM tracks get a fast, durable local File path.
 */
final class Ds2MediaPickerModal {
    private Ds2MediaPickerModal() { }

    static final int MODE_IMAGE = 0;
    static final int MODE_VIDEO = 1;
    static final int MODE_AUDIO = 2;

    interface OnPick {
        void onPicked(File localFile, String displayName);
    }

    private static final class Entry {
        final File localFile; // non-null for Studio Library items
        final Uri uri;        // non-null for Device Gallery MediaStore items
        final String name;
        final String folder;
        final String subInfo;
        final long durationMs;
        final long sizeBytes;
        final int mode;

        Entry(File localFile, Uri uri, String name, String folder, String subInfo, long durationMs, long sizeBytes, int mode) {
            this.localFile = localFile;
            this.uri = uri;
            this.name = name != null ? name : "Media";
            this.folder = folder != null && !folder.isEmpty() ? folder : "Other";
            this.subInfo = subInfo != null ? subInfo : "";
            this.durationMs = durationMs;
            this.sizeBytes = sizeBytes;
            this.mode = mode;
        }
    }

    private static final LruCache<String, Bitmap> THUMB_CACHE = new LruCache<String, Bitmap>(96) {
        @Override protected int sizeOf(String k, Bitmap v) { return 1; }
    };

    static void open(final Activity a, final DsGlassKit k, final FrameLayout host,
                     final int mode, final String title, final OnPick onPick) {
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xD604060D);
        scrim.setClickable(true);

        final ExecutorService thumbExec = Executors.newFixedThreadPool(2);
        final MediaPlayer[] previewMp = new MediaPlayer[1];
        final String[] previewKey = {null};
        final boolean[] alive = {true};

        final Runnable stopPreview = () -> {
            if (previewMp[0] != null) {
                try { previewMp[0].stop(); } catch (Throwable ignored) { }
                try { previewMp[0].release(); } catch (Throwable ignored) { }
                previewMp[0] = null;
                previewKey[0] = null;
            }
        };

        final Runnable close = () -> {
            alive[0] = false;
            stopPreview.run();
            thumbExec.shutdownNow();
            host.removeView(scrim);
        };
        scrim.setOnClickListener(v -> close.run());

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(12));
        card.setClickable(true);

        // Header Row: Title + Source Tabs (Gallery | Studio) + Files… fallback + Close
        LinearLayout hdr = k.rowLayout();
        String headTitle = title != null ? title
                : (mode == MODE_AUDIO ? "Pick Music / Audio" : (mode == MODE_VIDEO ? "Pick Video" : "Pick Image"));
        hdr.addView(k.title(headTitle, 16f), k.wrap());

        final int[] sourceTab = {0}; // 0 = Device Gallery, 1 = Studio Library
        final String[] selectedFolder = {"All"};
        final String[] searchQuery = {""};
        final List<Entry> allLoaded = new ArrayList<>();
        final List<String> folders = new ArrayList<>();
        folders.add("All");

        final FrameLayout bodyHost = new FrameLayout(a);
        final TextView folderBtn = miniBtn(k, "Folder: All", false, null);
        Ds2StudioIcons.setLeftIcon(k, folderBtn, "folder", DsGlassKit.GOLD_BRIGHT, 12);
        Ds2StudioIcons.setRightIcon(k, folderBtn, "chevron_down", DsGlassKit.DIM, 11);
        final Runnable[] loadSource = new Runnable[1];
        final Runnable[] renderGrid = new Runnable[1];

        String[] srcLabels = {
                mode == MODE_AUDIO ? "Device Music" : "Device Gallery",
                "Volvision Studio"
        };
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = k.dp(10);
        hdr.addView(k.tabs(srcLabels, 0, idx -> {
            sourceTab[0] = idx;
            selectedFolder[0] = "All";
            folderBtn.setText("Folder: All");
            stopPreview.run();
            loadSource[0].run();
        }), tlp);

        TextView filesBtn = miniBtn(k, "Files…", false, () -> {
            stopPreview.run();
            String mime = mode == MODE_AUDIO ? "audio/*" : (mode == MODE_VIDEO ? "video/*" : "image/*");
            int req = mode == MODE_AUDIO ? LauncherActivity.REQ_STUDIO_PICK_AUDIO
                    : (mode == MODE_VIDEO ? LauncherActivity.REQ_STUDIO_PICK_VIDEO : LauncherActivity.REQ_STUDIO_PICK_IMAGE);
            LauncherActivity.pickStudioUri(a, mime, req, uri -> {
                if (uri != null) {
                    close.run();
                    resolveUriToLocal(a, uri, headTitle, mode, onPick);
                }
            });
        });
        addGap(hdr, k, filesBtn, 6);
        TextView closeBtn = miniBtn(k, "Close", false, close);
        addGap(hdr, k, closeBtn, 6);
        card.addView(hdr, k.match());

        // Filter Row: Inline Search + Folder Picker
        LinearLayout filterRow = k.rowLayout();
        EditText searchEt = new EditText(a);
        searchEt.setHint(mode == MODE_AUDIO ? "Search songs or folders…" : "Filter by name or album…");
        searchEt.setTextColor(DsGlassKit.BONE);
        searchEt.setHintTextColor(DsGlassKit.DIM);
        searchEt.setTextSize(12.5f);
        searchEt.setSingleLine(true);
        searchEt.setPadding(k.dp(12), k.dp(6), k.dp(12), k.dp(6));
        searchEt.setBackground(k.fill(0x18FFFFFF, 999));
        searchEt.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_ACTION_SEARCH);
        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery[0] = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                if (renderGrid[0] != null) renderGrid[0].run();
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        filterRow.addView(searchEt, k.weight(1));

        k.clickable(folderBtn, () -> {
            String[] arr = folders.toArray(new String[0]);
            int curIdx = Math.max(0, folders.indexOf(selectedFolder[0]));
            k.showPicker(host, "Filter by Folder / Album", arr, curIdx, idx -> {
                selectedFolder[0] = arr[idx];
                folderBtn.setText("Folder: " + arr[idx]);
                renderGrid[0].run();
            });
        });
        addGap(filterRow, k, folderBtn, 8);
        card.addView(filterRow, k.gap(k.match(), 8));

        card.addView(bodyHost, k.gap(new LinearLayout.LayoutParams(-1, 0, 1f), 8));

        renderGrid[0] = () -> {
            if (!alive[0]) return;
            final int keepScrollY = DsGlassKit.captureHostScrollY(bodyHost);
            bodyHost.removeAllViews();

            List<Entry> filtered = new ArrayList<>();
            String q = searchQuery[0];
            String fltF = selectedFolder[0];
            for (Entry e : allLoaded) {
                if (!"All".equals(fltF) && !fltF.equals(e.folder)) continue;
                if (!q.isEmpty() && !e.name.toLowerCase(Locale.ROOT).contains(q)
                        && !e.folder.toLowerCase(Locale.ROOT).contains(q)
                        && !e.subInfo.toLowerCase(Locale.ROOT).contains(q)) continue;
                filtered.add(e);
            }

            LinearLayout list = k.column();
            list.setPadding(0, k.dp(2), k.dp(4), k.dp(10));

            if (filtered.isEmpty()) {
                LinearLayout emp = k.column();
                emp.setGravity(Gravity.CENTER);
                emp.setPadding(k.dp(20), k.dp(34), k.dp(20), k.dp(34));
                emp.addView(k.title(sourceTab[0] == 1 ? "No Studio Items Found" : "No Matching Media Found", 15f), k.wrap());
                emp.addView(k.note("Try switching tabs, clearing search, or tapping 'Files…' to browse any folder.", 6), k.wrap());
                list.addView(emp, k.match());
            } else if (mode == MODE_AUDIO) {
                for (int i = 0; i < filtered.size(); i++) {
                    final Entry e = filtered.get(i);
                    final String itemKey = e.localFile != null ? e.localFile.getAbsolutePath() : String.valueOf(e.uri);
                    boolean playingNow = itemKey.equals(previewKey[0]);

                    LinearLayout row = k.rowLayout();
                    row.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
                    row.setBackground(k.fill(playingNow ? 0x2E4ED4C6 : 0x16FFFFFF, 10));

                    TextView playPreview = miniBtn(k, "", playingNow, () -> {
                        if (itemKey.equals(previewKey[0])) {
                            stopPreview.run();
                            renderGrid[0].run();
                            return;
                        }
                        stopPreview.run();
                        MediaPlayer mp = new MediaPlayer();
                        try {
                            if (e.localFile != null) mp.setDataSource(e.localFile.getAbsolutePath());
                            else mp.setDataSource(a, e.uri);
                            mp.prepare();
                            mp.start();
                            mp.setOnCompletionListener(m -> a.runOnUiThread(() -> { stopPreview.run(); if (alive[0]) renderGrid[0].run(); }));
                            previewMp[0] = mp;
                            previewKey[0] = itemKey;
                            renderGrid[0].run();
                        } catch (Throwable t) {
                            try { mp.release(); } catch (Throwable ignored) { }
                            Toast.makeText(a, "Cannot preview audio track", Toast.LENGTH_SHORT).show();
                        }
                    });
                    Ds2StudioIcons.setLeftIcon(k, playPreview, playingNow ? "stop" : "play", playingNow ? DsGlassKit.INK : DsGlassKit.BONE, 12);
                    playPreview.setCompoundDrawablePadding(0);
                    row.addView(playPreview, k.wrap());

                    LinearLayout info = k.column();
                    TextView nm = k.text(e.name, 12.5f, 1, playingNow ? DsGlassKit.ACCENT2 : DsGlassKit.BONE);
                    Ds2StudioIcons.setLeftIcon(k, nm, "music", playingNow ? DsGlassKit.ACCENT2 : DsGlassKit.GOLD_BRIGHT, 13);
                    nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
                    info.addView(nm, k.match());
                    String metaStr = e.folder + (e.durationMs > 0 ? " · " + Ds2MediaStore.formatDuration(e.durationMs) : "")
                            + (e.sizeBytes > 0 ? " · " + Ds2MediaStore.formatSize(e.sizeBytes) : "");
                    TextView sub = k.text(metaStr, 10.5f, 0, DsGlassKit.DIM);
                    sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END);
                    info.addView(sub, k.match());
                    LinearLayout.LayoutParams ilp = k.weight(1);
                    ilp.leftMargin = k.dp(8);
                    row.addView(info, ilp);

                    TextView pickBtn = miniBtn(k, "Select", true, () -> {
                        close.run();
                        if (e.localFile != null) onPick.onPicked(e.localFile, e.name);
                        else resolveUriToLocal(a, e.uri, e.name, mode, onPick);
                    });
                    addGap(row, k, pickBtn, 6);
                    list.addView(row, k.gap(k.match(), i == 0 ? 2 : 5));
                }
            } else {
                // Visual 4-column Thumbnail Grid for Photos & Videos
                int modalW = Math.min(k.dp(760), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.88f)) - k.dp(40);
                int cols = Math.max(3, Math.min(5, modalW / k.dp(130)));
                int gap = k.dp(6);
                int cellW = Math.max(k.dp(84), (modalW - gap * (cols - 1)) / cols);
                int cellH = mode == MODE_VIDEO ? (cellW * 9 / 16) : (cellW * 3 / 4);

                LinearLayout row = null;
                int limit = Math.min(filtered.size(), 160);
                for (int i = 0; i < limit; i++) {
                    if (i % cols == 0) {
                        row = k.rowLayout();
                        list.addView(row, k.gap(k.match(), i == 0 ? 2 : gap));
                    }
                    final Entry e = filtered.get(i);
                    FrameLayout tile = new FrameLayout(a);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(0xFF0B0E17);
                    bg.setCornerRadius(k.dp(8));
                    bg.setStroke(k.dp(1), 0x26FFFFFF);
                    tile.setBackground(bg);
                    tile.setClipToOutline(true);

                    final ImageView iv = new ImageView(a);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    tile.addView(iv, new FrameLayout.LayoutParams(-1, -1));

                    final String cacheKey = (e.localFile != null ? e.localFile.getAbsolutePath() : String.valueOf(e.uri)) + "@" + cellW;
                    Bitmap cached = THUMB_CACHE.get(cacheKey);
                    if (cached != null && !cached.isRecycled()) {
                        iv.setImageBitmap(cached);
                    } else {
                        thumbExec.execute(() -> {
                            if (!alive[0]) return;
                            Bitmap bmp = loadThumb(a, e, cellW, cellH);
                            if (bmp != null) {
                                THUMB_CACHE.put(cacheKey, bmp);
                                a.runOnUiThread(() -> { if (alive[0]) iv.setImageBitmap(bmp); });
                            }
                        });
                    }

                    // Bottom label + video duration badge
                    LinearLayout foot = k.rowLayout();
                    foot.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0xDC05070D, 0x00000000}));
                    foot.setPadding(k.dp(5), k.dp(12), k.dp(5), k.dp(3));
                    TextView nm = k.text(e.name, 9.5f, 1, DsGlassKit.BONE);
                    nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
                    foot.addView(nm, k.weight(1));
                    if (mode == MODE_VIDEO && e.durationMs > 0) {
                        TextView dur = k.text(Ds2MediaStore.formatDuration(e.durationMs), 9f, 2, DsGlassKit.GOLD_BRIGHT);
                        dur.setPadding(k.dp(4), k.dp(1), k.dp(4), k.dp(1));
                        dur.setBackground(k.fill(0xC0060810, 4));
                        foot.addView(dur, k.wrap());
                    }
                    tile.addView(foot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

                    k.clickable(tile, () -> {
                        close.run();
                        if (e.localFile != null) onPick.onPicked(e.localFile, e.name);
                        else resolveUriToLocal(a, e.uri, e.name, mode, onPick);
                    });

                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cellW, cellH);
                    if (i % cols != 0) lp.leftMargin = gap;
                    row.addView(tile, lp);
                }
            }

            ScrollView sv = k.wrapScrollWithShadows(list);
            bodyHost.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            DsGlassKit.lockScrollY(sv, keepScrollY);
        };

        loadSource[0] = () -> {
            if (!alive[0]) return;
            allLoaded.clear();
            folders.clear();
            folders.add("All");

            if (sourceTab[0] == 0 && !hasMediaPermission(a, mode)) {
                bodyHost.removeAllViews();
                LinearLayout permCard = k.column();
                permCard.setGravity(Gravity.CENTER);
                permCard.setPadding(k.dp(24), k.dp(28), k.dp(24), k.dp(28));
                permCard.addView(k.title("Allow Gallery Access", 16f), k.wrap());
                permCard.addView(k.note("Grant read access so Volvision Studio can show your visual Gallery thumbnails and Music directly inside this picker.", 6), k.wrap());
                LinearLayout btns = k.rowLayout();
                btns.addView(k.button("Grant Access", true, () -> {
                    LauncherActivity.requestStudioPermission(a, requiredPermissions(mode), () -> {
                        if (alive[0]) loadSource[0].run();
                    });
                }), k.wrap());
                addGap(btns, k, k.button("Use Files…", false, () -> filesBtn.performClick()), 8);
                permCard.addView(btns, k.gap(k.wrap(), 12));
                bodyHost.addView(permCard, new FrameLayout.LayoutParams(-1, -1));
                return;
            }

            bodyHost.removeAllViews();
            TextView loading = k.text("Loading media…", 13f, 1, DsGlassKit.GOLD_BRIGHT);
            loading.setGravity(Gravity.CENTER);
            bodyHost.addView(loading, new FrameLayout.LayoutParams(-1, -1));

            new Thread(() -> {
                List<Entry> loaded = sourceTab[0] == 1 ? queryStudioLibrary(a, mode) : queryMediaStore(a, mode);
                Set<String> fSet = new LinkedHashSet<>();
                fSet.add("All");
                for (Entry e : loaded) fSet.add(e.folder);
                a.runOnUiThread(() -> {
                    if (!alive[0]) return;
                    allLoaded.clear();
                    allLoaded.addAll(loaded);
                    folders.clear();
                    folders.addAll(fSet);
                    renderGrid[0].run();
                });
            }, "ds2-picker-query").start();
        };

        int mw = Math.min(k.dp(760), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.88f));
        int mh = Math.min(k.dp(460), Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.88f));
        scrim.addView(card, new FrameLayout.LayoutParams(mw, mh, Gravity.CENTER));
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        loadSource[0].run();
    }

    private static boolean hasMediaPermission(Activity a, int mode) {
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) return true;
        String[] perms = requiredPermissions(mode);
        for (String perm : perms) {
            if (a.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) return true;
        }
        return false;
    }

    private static String[] requiredPermissions(int mode) {
        if (Build.VERSION.SDK_INT >= 33) {
            if (mode == MODE_AUDIO) return new String[] {Manifest.permission.READ_MEDIA_AUDIO};
            if (mode == MODE_VIDEO) return new String[] {Manifest.permission.READ_MEDIA_VIDEO};
            return new String[] {Manifest.permission.READ_MEDIA_IMAGES};
        }
        return new String[] {Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    private static List<Entry> queryStudioLibrary(Activity a, int mode) {
        List<Entry> out = new ArrayList<>();
        if (mode == MODE_IMAGE) {
            for (Ds2MediaStore.Stack st : Ds2MediaStore.listPhotoStacks(a)) {
                Ds2MediaStore.Item it = st.latest();
                out.add(new Entry(it.file, null, it.file.getName(), "Studio Photos", "", 0L, it.bytes, MODE_IMAGE));
            }
        } else if (mode == MODE_VIDEO) {
            for (Ds2MediaStore.Stack st : Ds2MediaStore.listVideoStacks(a)) {
                Ds2MediaStore.Item it = st.latest();
                Ds2MediaStore.VideoMeta vm = Ds2MediaStore.videoMeta(it.file);
                out.add(new Entry(it.file, null, it.file.getName(), "Studio Videos", "", vm.durationMs, it.bytes, MODE_VIDEO));
            }
        } else {
            for (Ds2MediaStore.Item it : Ds2MediaStore.listAudio(a)) {
                out.add(new Entry(it.file, null, it.file.getName(), "Studio Audio", "Extracted", 0L, it.bytes, MODE_AUDIO));
            }
        }
        return out;
    }

    private static List<Entry> queryMediaStore(Activity a, int mode) {
        List<Entry> out = new ArrayList<>();
        ContentResolver cr = a.getContentResolver();
        Uri baseUri = mode == MODE_AUDIO ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                : (mode == MODE_VIDEO ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        String[] proj = mode == MODE_AUDIO
                ? new String[] {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.BUCKET_DISPLAY_NAME}
                : (mode == MODE_VIDEO
                ? new String[] {MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME}
                : new String[] {MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE, MediaStore.Images.Media.BUCKET_DISPLAY_NAME});
        String sort = MediaStore.MediaColumns.DATE_MODIFIED + " DESC";
        try (Cursor c = cr.query(baseUri, proj, null, null, sort)) {
            if (c == null) return out;
            int idCol = c.getColumnIndex(MediaStore.MediaColumns._ID);
            int nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int durCol = c.getColumnIndex(MediaStore.MediaColumns.DURATION);
            int bucketCol = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME);
            int artistCol = mode == MODE_AUDIO ? c.getColumnIndex(MediaStore.Audio.Media.ARTIST) : -1;

            int cap = 260;
            while (c.moveToNext() && out.size() < cap) {
                long id = idCol >= 0 ? c.getLong(idCol) : -1L;
                if (id < 0) continue;
                Uri uri = ContentUris.withAppendedId(baseUri, id);
                String name = nameCol >= 0 ? c.getString(nameCol) : ("Media_" + id);
                long sz = sizeCol >= 0 ? c.getLong(sizeCol) : 0L;
                long dur = durCol >= 0 ? c.getLong(durCol) : 0L;
                String folder = bucketCol >= 0 ? c.getString(bucketCol) : "Gallery";
                String artist = artistCol >= 0 ? c.getString(artistCol) : "";
                if ("<unknown>".equalsIgnoreCase(artist)) artist = "";
                out.add(new Entry(null, uri, name, folder, artist, dur, sz, mode));
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private static Bitmap loadThumb(Activity a, Entry e, int reqW, int reqH) {
        try {
            if (e.localFile != null) {
                if (e.mode == MODE_VIDEO) return Ds2MediaStore.videoThumb(e.localFile, reqW);
                return Ds2CapturesPage.decode(e.localFile, reqW);
            }
            if (e.uri != null) {
                if (Build.VERSION.SDK_INT >= 29) {
                    try {
                        Bitmap t = a.getContentResolver().loadThumbnail(e.uri, new Size(Math.max(120, reqW), Math.max(90, reqH)), null);
                        if (t != null) return t;
                    } catch (Throwable ignored) { }
                }
                if (e.mode == MODE_VIDEO) {
                    MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                    try {
                        mmr.setDataSource(a, e.uri);
                        Bitmap raw = mmr.getFrameAtTime(300_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (raw != null) {
                            Bitmap sc = Bitmap.createScaledBitmap(raw, Math.max(64, reqW), Math.max(36, reqH), true);
                            if (sc != raw) raw.recycle();
                            return sc;
                        }
                    } finally { try { mmr.release(); } catch (Throwable ignored) { } }
                } else {
                    try (InputStream in = a.getContentResolver().openInputStream(e.uri)) {
                        if (in == null) return null;
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inSampleSize = 4;
                        return BitmapFactory.decodeStream(in, null, o);
                    }
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static void resolveUriToLocal(Activity a, Uri uri, String displayName, int mode, OnPick onPick) {
        Toast.makeText(a, "Loading selected media…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File dir = new File(a.getCacheDir(), "studio_picked");
            if (!dir.isDirectory()) dir.mkdirs();
            String ext = mode == MODE_AUDIO ? ".aud" : (mode == MODE_VIDEO ? ".mp4" : ".img");
            File dst = new File(dir, "pick_" + System.currentTimeMillis() + ext);
            try (InputStream in = a.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(dst)) {
                if (in == null) throw new java.io.IOException("Cannot open selected media");
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                a.runOnUiThread(() -> onPick.onPicked(dst, displayName != null ? displayName : dst.getName()));
            } catch (Throwable t) {
                dst.delete();
                a.runOnUiThread(() -> Toast.makeText(a, "Import failed: " + t.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }, "ds2-picker-copy").start();
    }

    private static TextView miniBtn(DsGlassKit k, String l, boolean p, Runnable c) {
        TextView b = k.button(l, p, c);
        b.setTextSize(11f); b.setPadding(k.dp(9), k.dp(5), k.dp(9), k.dp(5)); b.setMinHeight(k.dp(28));
        return b;
    }
    private static void addGap(LinearLayout r, DsGlassKit k, View v, int dp) {
        LinearLayout.LayoutParams lp = k.wrap(); lp.leftMargin = k.dp(dp); r.addView(v, lp);
    }
}
