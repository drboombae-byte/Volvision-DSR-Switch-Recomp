package com.dsr.volyre.vision;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.LruCache;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Volvision Studio Media Store:
 *  - Groups Photos & Videos into non-destructive edit stacks (Original -> v1 -> v2) alongside Extracted Audio.
 *  - Supports Favorites, Safe Rename across all versions, Duplicate, 5 sort modes & detailed metadata.
 */
final class Ds2MediaStore {
    private Ds2MediaStore() { }

    static final String ALBUM = "Volvision DSR Recomp Captures";
    private static final String PREFS_META = "dsr_studio_meta";
    private static final String KEY_FAVS = "favorites";
    private static final Pattern VER_PAT = Pattern.compile("^(.+?)__v(\\d+)\\.([a-z0-9]+)$", Pattern.CASE_INSENSITIVE);

    static final class Item {
        final File file;
        final String rootId;
        final int version;
        final boolean video, audioOnly;
        final long bytes, modified;

        Item(File f, String rootId, int version, boolean video, boolean audioOnly) {
            this.file = f; this.rootId = rootId; this.version = version;
            this.video = video; this.audioOnly = audioOnly;
            this.bytes = f.length(); this.modified = f.lastModified();
        }
        boolean edited() { return version > 0; }
        String favKey() { return (video ? "v:" : (audioOnly ? "a:" : "p:")) + rootId; }
    }

    static final class Stack {
        final String rootId;
        final boolean video;
        final List<Item> versions;
        Stack(String rootId, boolean video, List<Item> versions) { this.rootId = rootId; this.video = video; this.versions = versions; }
        Item latest() { return versions.get(versions.size() - 1); }
        Item original() { return versions.get(0); }
        boolean hasEdits() { return versions.size() > 1 || latest().edited(); }
        long latestModified() { return latest().modified; }
        long latestBytes() { return latest().bytes; }
        String favKey() { return (video ? "v:" : "p:") + rootId; }
    }

    static final class VideoMeta {
        final long durationMs; final int width, height; final boolean hasAudio;
        VideoMeta(long d, int w, int h, boolean a) { durationMs = d; width = w; height = h; hasAudio = a; }
    }

    private static final Map<String, VideoMeta> META_CACHE = new HashMap<>();
    private static final LruCache<String, Bitmap> THUMB_CACHE = new LruCache<String, Bitmap>(72) {
        @Override protected int sizeOf(String k, Bitmap v) { return 1; }
    };

    static File photosDir(Context c) { return new File(Config.capturesDir(c), "photos"); }
    static File videosDir(Context c) { return new File(Config.capturesDir(c), "videos"); }
    static File audioDir(Context c) { return new File(Config.capturesDir(c), "audio"); }

    private static SharedPreferences metaPrefs(Context c) {
        return c.getSharedPreferences(PREFS_META, Context.MODE_PRIVATE);
    }

    static Set<String> getFavorites(Context c) {
        Set<String> s = metaPrefs(c).getStringSet(KEY_FAVS, null);
        return s != null ? new HashSet<>(s) : new HashSet<>();
    }

    static boolean isFavorite(Context c, String key) {
        return getFavorites(c).contains(key);
    }

    static boolean toggleFavorite(Context c, String key) {
        Set<String> set = getFavorites(c);
        boolean nowFav = set.add(key);
        if (!nowFav) set.remove(key);
        metaPrefs(c).edit().putStringSet(KEY_FAVS, set).apply();
        return nowFav;
    }

    static void setFavorite(Context c, String key, boolean fav) {
        Set<String> set = getFavorites(c);
        if (fav) set.add(key); else set.remove(key);
        metaPrefs(c).edit().putStringSet(KEY_FAVS, set).apply();
    }

    static String rootIdFor(File f) {
        String n = f.getName();
        Matcher m = VER_PAT.matcher(n);
        if (m.matches()) return m.group(1);
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    static int versionOf(File f) {
        Matcher m = VER_PAT.matcher(f.getName());
        if (m.matches()) try { return Integer.parseInt(m.group(2)); } catch (NumberFormatException ignored) { }
        return 0;
    }

    static File nextEditFile(Context c, Item src, String ext) {
        File dir = src.video ? videosDir(c) : photosDir(c);
        if (!dir.isDirectory()) dir.mkdirs();
        int maxV = src.version;
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (File f : fs) {
                Matcher m = VER_PAT.matcher(f.getName());
                if (m.matches() && src.rootId.equals(m.group(1))) {
                    try { maxV = Math.max(maxV, Integer.parseInt(m.group(2))); } catch (NumberFormatException ignored) { }
                }
            }
        }
        return new File(dir, src.rootId + "__v" + (maxV + 1) + "." + ext);
    }

    static List<Stack> listPhotoStacks(Context c) {
        Map<String, List<Item>> groups = new LinkedHashMap<>();
        File[] fs = photosDir(c).listFiles();
        if (fs != null) {
            for (File f : fs) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (f.isFile() && f.length() > 0 && (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp"))) {
                    String rid = rootIdFor(f);
                    groups.computeIfAbsent(rid, k -> new ArrayList<>()).add(new Item(f, rid, versionOf(f), false, false));
                }
            }
        }
        return buildStacks(groups, false);
    }

    static List<Stack> listVideoStacks(Context c) {
        Map<String, List<Item>> groups = new LinkedHashMap<>();
        File[] fs = videosDir(c).listFiles();
        if (fs != null) {
            for (File f : fs) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (f.isFile() && f.length() > 1024 && n.endsWith(".mp4")) {
                    String rid = rootIdFor(f);
                    groups.computeIfAbsent(rid, k -> new ArrayList<>()).add(new Item(f, rid, versionOf(f), true, false));
                }
            }
        }
        return buildStacks(groups, true);
    }

    static List<Item> listAudio(Context c) {
        List<Item> out = new ArrayList<>();
        File[] fs = audioDir(c).listFiles();
        if (fs != null) {
            for (File f : fs) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (f.isFile() && f.length() > 256 && (n.endsWith(".m4a") || n.endsWith(".aac"))) {
                    out.add(new Item(f, rootIdFor(f), 0, false, true));
                }
            }
        }
        sortItems(out, 0);
        return out;
    }

    private static List<Stack> buildStacks(Map<String, List<Item>> groups, boolean video) {
        List<Stack> out = new ArrayList<>();
        for (Map.Entry<String, List<Item>> e : groups.entrySet()) {
            List<Item> vers = e.getValue();
            vers.sort((a, b) -> a.version != b.version ? Integer.compare(a.version, b.version) : Long.compare(a.modified, b.modified));
            out.add(new Stack(e.getKey(), video, vers));
        }
        sortStacks(out, 0);
        return out;
    }

    /** 0=Newest, 1=Oldest, 2=Largest, 3=Name A-Z, 4=Duration (longest first for videos). */
    static void sortStacks(List<Stack> s, int mode) {
        s.sort((a, b) -> {
            switch (mode) {
                case 1: return Long.compare(a.latestModified(), b.latestModified());
                case 2: return Long.compare(b.latestBytes(), a.latestBytes());
                case 3: return a.rootId.compareToIgnoreCase(b.rootId);
                case 4: {
                    long da = a.video ? videoMeta(a.latest().file).durationMs : 0L;
                    long db = b.video ? videoMeta(b.latest().file).durationMs : 0L;
                    int cmp = Long.compare(db, da);
                    return cmp != 0 ? cmp : Long.compare(b.latestModified(), a.latestModified());
                }
                default: return Long.compare(b.latestModified(), a.latestModified());
            }
        });
    }

    static void sortItems(List<Item> items, int mode) {
        items.sort((a, b) -> {
            switch (mode) {
                case 1: return Long.compare(a.modified, b.modified);
                case 2: return Long.compare(b.bytes, a.bytes);
                case 3: return a.file.getName().compareToIgnoreCase(b.file.getName());
                default: return Long.compare(b.modified, a.modified);
            }
        });
    }

    /** Safely renames every version in a photo/video stack and migrates favorite status. */
    static boolean renameStack(Context c, Stack st, String rawName) {
        if (st == null || rawName == null) return false;
        String clean = rawName.trim().replaceAll("[^A-Za-z0-9._ -]", "").replace(' ', '_');
        if (clean.isEmpty() || clean.equals(st.rootId)) return false;
        boolean wasFav = isFavorite(c, st.favKey());
        boolean allOk = true;
        for (Item it : st.versions) {
            String n = it.file.getName();
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 ? n.substring(dot) : (st.video ? ".mp4" : ".png");
            String newName = it.version > 0 ? (clean + "__v" + it.version + ext) : (clean + ext);
            File dst = new File(it.file.getParentFile(), newName);
            if (dst.exists() || !it.file.renameTo(dst)) allOk = false;
        }
        evict(null);
        if (wasFav) {
            setFavorite(c, st.favKey(), false);
            setFavorite(c, (st.video ? "v:" : "p:") + clean, true);
        }
        return allOk;
    }

    static boolean renameAudio(Context c, Item it, String rawName) {
        if (it == null || rawName == null) return false;
        String clean = rawName.trim().replaceAll("[^A-Za-z0-9._ -]", "").replace(' ', '_');
        if (clean.isEmpty() || clean.equals(it.rootId)) return false;
        String n = it.file.getName();
        int dot = n.lastIndexOf('.');
        String ext = dot > 0 ? n.substring(dot) : ".m4a";
        File dst = new File(it.file.getParentFile(), clean + ext);
        if (dst.exists()) return false;
        boolean wasFav = isFavorite(c, it.favKey());
        boolean ok = it.file.renameTo(dst);
        if (ok && wasFav) {
            setFavorite(c, it.favKey(), false);
            setFavorite(c, "a:" + clean, true);
        }
        return ok;
    }

    /** Creates an independent duplicate copy of an item in its library folder. */
    static File duplicateItem(Context c, Item it) {
        if (it == null || !it.file.isFile()) return null;
        String n = it.file.getName();
        int dot = n.lastIndexOf('.');
        String ext = dot > 0 ? n.substring(dot) : "";
        String base = it.rootId + "_copy";
        File dir = it.file.getParentFile();
        File dst = new File(dir, base + ext);
        int k = 2;
        while (dst.exists() && k < 100) {
            dst = new File(dir, base + k + ext);
            k++;
        }
        try (InputStream in = new FileInputStream(it.file); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536];
            for (int r; (r = in.read(buf)) > 0; ) out.write(buf, 0, r);
            evict(dst);
            return dst;
        } catch (IOException e) {
            dst.delete();
            return null;
        }
    }

    static String describeItem(Item it, Stack st) {
        StringBuilder sb = new StringBuilder();
        sb.append("File: ").append(it.file.getName()).append('\n');
        sb.append("Type: ").append(it.video ? "Video (MP4)" : (it.audioOnly ? "Audio (M4A)" : "Photo")).append('\n');
        sb.append("Size: ").append(formatSize(it.bytes)).append('\n');
        if (it.video) {
            VideoMeta vm = videoMeta(it.file);
            if (vm.width > 0 && vm.height > 0) sb.append("Resolution: ").append(vm.width).append(" × ").append(vm.height).append('\n');
            sb.append("Duration: ").append(formatDuration(vm.durationMs)).append('\n');
            sb.append("Audio Track: ").append(vm.hasAudio ? "Internal Stereo" : "Video Only").append('\n');
        } else if (!it.audioOnly) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(it.file.getPath(), o);
            if (o.outWidth > 0 && o.outHeight > 0) sb.append("Resolution: ").append(o.outWidth).append(" × ").append(o.outHeight).append('\n');
        }
        if (st != null && st.versions.size() > 1) {
            sb.append("Versions: ").append(st.versions.size()).append(" (latest v").append(st.latest().version).append(")\n");
        }
        sb.append("Modified: ").append(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(it.modified)));
        return sb.toString();
    }

    static int revertStackToOriginal(Stack st) {
        int n = 0;
        for (int i = 1; i < st.versions.size(); i++) if (st.versions.get(i).file.delete()) { evict(st.versions.get(i).file); n++; }
        return n;
    }

    static int flattenStack(Stack st) {
        int n = 0;
        for (int i = 0; i < st.versions.size() - 1; i++) if (st.versions.get(i).file.delete()) { evict(st.versions.get(i).file); n++; }
        return n;
    }

    static int deleteStack(Stack st) {
        int n = 0;
        for (Item it : st.versions) if (it.file.delete()) { evict(it.file); n++; }
        return n;
    }

    static void evict(File f) {
        synchronized (META_CACHE) { META_CACHE.clear(); }
        THUMB_CACHE.evictAll();
    }

    static VideoMeta videoMeta(File file) {
        String key = file.getAbsolutePath() + "@" + file.lastModified();
        synchronized (META_CACHE) { VideoMeta c = META_CACHE.get(key); if (c != null) return c; }
        long dur = 0; int w = 0, h = 0; boolean aud = false;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(file.getAbsolutePath());
            String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String ws = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String hs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String ha = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
            if (d != null) dur = Long.parseLong(d);
            if (ws != null) w = Integer.parseInt(ws);
            if (hs != null) h = Integer.parseInt(hs);
            aud = "yes".equalsIgnoreCase(ha);
        } catch (Throwable ignored) {
        } finally { try { mmr.release(); } catch (Throwable ignored) { } }
        VideoMeta m = new VideoMeta(dur, w, h, aud);
        synchronized (META_CACHE) { META_CACHE.put(key, m); }
        return m;
    }

    static Bitmap videoThumb(File file, int targetW) {
        String key = file.getAbsolutePath() + "@" + file.lastModified();
        Bitmap cached = THUMB_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(file.getAbsolutePath());
            Bitmap raw = mmr.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (raw == null) raw = mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (raw == null) return null;
            Bitmap out = raw;
            if (targetW > 0 && raw.getWidth() > targetW) {
                int th = Math.max(1, Math.round(raw.getHeight() * (targetW / (float) raw.getWidth())));
                out = Bitmap.createScaledBitmap(raw, targetW, th, true);
                if (out != raw) raw.recycle();
            }
            THUMB_CACHE.put(key, out);
            return out;
        } catch (Throwable ignored) { return null; }
        finally { try { mmr.release(); } catch (Throwable ignored) { } }
    }

    static String formatDuration(long ms) {
        if (ms <= 0) return "00:00";
        long s = (ms + 500) / 1000;
        return String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.0f KB", bytes / 1024f);
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024f * 1024f));
    }

    static Uri publishToDevice(Context ctx, Item item) throws IOException {
        if (Build.VERSION.SDK_INT < 29) return null;
        ContentResolver res = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        String name = item.file.getName();
        Uri col;
        if (item.video) {
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + ALBUM);
            col = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        } else if (item.audioOnly) {
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/" + ALBUM);
            col = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        } else {
            String low = name.toLowerCase(Locale.ROOT);
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, low.endsWith(".jpg") ? "image/jpeg" : (low.endsWith(".webp") ? "image/webp" : "image/png"));
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + ALBUM);
            col = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        }
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = res.insert(col, v);
        if (uri == null) throw new IOException("MediaStore insert failed");
        try (InputStream in = new FileInputStream(item.file); OutputStream out = res.openOutputStream(uri, "w")) {
            if (out == null) throw new IOException("MediaStore stream failed");
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        } catch (IOException e) {
            try { res.delete(uri, null, null); } catch (RuntimeException ignored) { }
            throw e;
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        res.update(uri, done, null, null);
        return uri;
    }
}
