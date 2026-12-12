package com.dsr.volyre.vision;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Volvision Studio v5 CapCut-Style Project Drafts & Export History Engine:
 *  - Persists complete, non-destructive Video, Photo & Audio project drafts under captures/drafts/<id>.json
 *    (segments, trims, speeds, transitions, FX clips, text layers, image/video PIP overlays, extracted/music
 *    audio tracks, custom .cube LUTs, fonts, animations & playhead position).
 *  - Records every exported MP4, Photo & M4A into captures/drafts/export_history.json linked to its Draft ID
 *    so users can re-open and re-edit any past export just like CapCut!
 */
final class Ds2StudioDrafts {
    private Ds2StudioDrafts() { }

    static final String KIND_VIDEO = "video";
    static final String KIND_PHOTO = "photo";
    static final String KIND_AUDIO = "audio";

    static final class DraftEntry {
        final String id;
        final String kind;
        final String title;
        final String sourcePath;
        final String summary;
        final long durationMs;
        final long playheadMs;
        final long updatedAt;
        final boolean exported;
        final String lastExportPath;
        final JSONObject paramsJson;

        DraftEntry(String id, String kind, String title, String sourcePath, String summary,
                   long durationMs, long playheadMs, long updatedAt, boolean exported,
                   String lastExportPath, JSONObject paramsJson) {
            this.id = id;
            this.kind = kind;
            this.title = title;
            this.sourcePath = sourcePath;
            this.summary = summary;
            this.durationMs = durationMs;
            this.playheadMs = playheadMs;
            this.updatedAt = updatedAt;
            this.exported = exported;
            this.lastExportPath = lastExportPath;
            this.paramsJson = paramsJson;
        }
    }

    static final class ExportRecord {
        final String id;
        final String kind;
        final String outputPath;
        final String sourcePath;
        final String draftId;
        final String fileName;
        final String specs;
        final long bytes;
        final long durationMs;
        final long exportedAt;

        ExportRecord(String id, String kind, String outputPath, String sourcePath, String draftId,
                     String fileName, String specs, long bytes, long durationMs, long exportedAt) {
            this.id = id;
            this.kind = kind;
            this.outputPath = outputPath;
            this.sourcePath = sourcePath;
            this.draftId = draftId;
            this.fileName = fileName;
            this.specs = specs;
            this.bytes = bytes;
            this.durationMs = durationMs;
            this.exportedAt = exportedAt;
        }
    }

    static File draftsDir(Context c) {
        File d = new File(Config.capturesDir(c), "drafts");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    private static File historyFile(Context c) {
        return new File(draftsDir(c), "export_history.json");
    }

    static String newDraftId(String kind) {
        String pfx = KIND_VIDEO.equals(kind) ? "vid" : (KIND_PHOTO.equals(kind) ? "pho" : "aud");
        return pfx + "_" + System.currentTimeMillis() + "_" + (int) (Math.abs(System.nanoTime()) % 10000);
    }

    // =========================================================================
    // SAVE / LOAD / MANAGE DRAFTS
    // =========================================================================
    static String saveVideoDraft(Context c, String draftId, File srcFile, String title,
                                 Ds2MediaProcessor.VideoParams p, long playheadMs,
                                 boolean exported, String lastExportPath) {
        if (srcFile == null || p == null) return draftId;
        String id = (draftId != null && !draftId.isEmpty()) ? draftId : newDraftId(KIND_VIDEO);
        long totMs = Ds2VideoProject.totalTimelineMs(p);
        String name = (title != null && !title.trim().isEmpty()) ? title.trim() : stripExt(srcFile.getName());
        String sum = Ds2VideoProject.fmtTimecode(totMs) + " · " + p.segments.size() + " clip(s)"
                + (p.textLayers.isEmpty() ? "" : " · " + p.textLayers.size() + " txt")
                + (p.overlayLayers.isEmpty() ? "" : " · " + p.overlayLayers.size() + " ov")
                + (p.audioClips.isEmpty() ? "" : " · " + p.audioClips.size() + " aud");
        writeDraftFile(c, id, KIND_VIDEO, name, srcFile.getAbsolutePath(), sum, totMs,
                playheadMs, exported, lastExportPath, serializeVideoParams(p));
        return id;
    }

    static String savePhotoDraft(Context c, String draftId, File srcFile, String title,
                                 Ds2MediaProcessor.PhotoParams p, boolean exported, String lastExportPath) {
        if (srcFile == null || p == null) return draftId;
        String id = (draftId != null && !draftId.isEmpty()) ? draftId : newDraftId(KIND_PHOTO);
        String name = (title != null && !title.trim().isEmpty()) ? title.trim() : stripExt(srcFile.getName());
        String look = (p.customLutPath != null && !p.customLutPath.isEmpty())
                ? ("LUT: " + Ds2CustomLibrary.niceName(new File(p.customLutPath)))
                : (p.look > 0 && p.look < Ds2PhotoEngine.PHOTO_LOOKS.length ? Ds2PhotoEngine.PHOTO_LOOKS[p.look] : "Photo Edit");
        String sum = look
                + (p.textLayers.isEmpty() ? "" : " · " + p.textLayers.size() + " txt")
                + (p.overlayLayers.isEmpty() ? "" : " · " + p.overlayLayers.size() + " ov");
        writeDraftFile(c, id, KIND_PHOTO, name, srcFile.getAbsolutePath(), sum, 0L,
                0L, exported, lastExportPath, serializePhotoParams(p));
        return id;
    }

    static String saveAudioDraft(Context c, String draftId, File srcFile, String title,
                                 Ds2AudioStudioUI.AudioEditParams p, boolean exported, String lastExportPath) {
        if (srcFile == null || p == null) return draftId;
        String id = (draftId != null && !draftId.isEmpty()) ? draftId : newDraftId(KIND_AUDIO);
        String name = (title != null && !title.trim().isEmpty()) ? title.trim() : stripExt(srcFile.getName());
        long span = Math.max(0L, p.endMs - p.startMs);
        String sum = Ds2MediaStore.formatDuration(span) + " · "
                + String.format(Locale.ROOT, "%.2fx", p.speed) + " · " + p.volume + "%";
        writeDraftFile(c, id, KIND_AUDIO, name, srcFile.getAbsolutePath(), sum, span,
                p.startMs, exported, lastExportPath, serializeAudioParams(p));
        return id;
    }

    private static void writeDraftFile(Context c, String id, String kind, String title, String srcPath,
                                       String summary, long durMs, long playheadMs, boolean exported,
                                       String lastExportPath, JSONObject paramsJson) {
        try {
            File f = new File(draftsDir(c), id + ".json");
            // Preserve previous exported flag/path if re-saving an already-exported draft
            boolean effExported = exported;
            String effExpPath = lastExportPath;
            if (!effExported && f.isFile()) {
                DraftEntry prev = readDraftFile(f);
                if (prev != null && prev.exported) {
                    effExported = true;
                    if (effExpPath == null || effExpPath.isEmpty()) effExpPath = prev.lastExportPath;
                }
            }
            JSONObject root = new JSONObject();
            root.put("id", id);
            root.put("kind", kind);
            root.put("title", title);
            root.put("sourcePath", srcPath != null ? srcPath : "");
            root.put("summary", summary != null ? summary : "");
            root.put("durationMs", durMs);
            root.put("playheadMs", Math.max(0L, playheadMs));
            root.put("updatedAt", System.currentTimeMillis());
            root.put("exported", effExported);
            root.put("lastExportPath", effExpPath != null ? effExpPath : "");
            root.put("params", paramsJson != null ? paramsJson : new JSONObject());
            writeUtf8Atomic(f, root.toString(2));
        } catch (Throwable ignored) { }
    }

    static List<DraftEntry> listDrafts(Context c, String kindFilter) {
        List<DraftEntry> out = new ArrayList<>();
        File[] fs = draftsDir(c).listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            if (!f.isFile()) continue;
            String n = f.getName();
            if (!n.endsWith(".json") || "export_history.json".equals(n)) continue;
            DraftEntry de = readDraftFile(f);
            if (de == null) continue;
            if (kindFilter != null && !kindFilter.isEmpty() && !kindFilter.equals(de.kind)) continue;
            out.add(de);
        }
        out.sort((a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        return out;
    }

    static DraftEntry loadDraft(Context c, String draftId) {
        if (draftId == null || draftId.isEmpty()) return null;
        File f = new File(draftsDir(c), draftId + ".json");
        return f.isFile() ? readDraftFile(f) : null;
    }

    static DraftEntry duplicateDraft(Context c, String draftId) {
        DraftEntry src = loadDraft(c, draftId);
        if (src == null) return null;
        String newId = newDraftId(src.kind);
        writeDraftFile(c, newId, src.kind, src.title + " (Copy)", src.sourcePath, src.summary,
                src.durationMs, src.playheadMs, false, "", src.paramsJson);
        return loadDraft(c, newId);
    }

    static boolean renameDraft(Context c, String draftId, String newTitle) {
        if (draftId == null || draftId.isEmpty() || newTitle == null || newTitle.trim().isEmpty()) return false;
        DraftEntry src = loadDraft(c, draftId);
        if (src == null) return false;
        writeDraftFile(c, src.id, src.kind, newTitle.trim(), src.sourcePath, src.summary,
                src.durationMs, src.playheadMs, src.exported, src.lastExportPath, src.paramsJson);
        return true;
    }

    static void deleteDraft(Context c, String draftId) {
        if (draftId == null || draftId.isEmpty()) return;
        File f = new File(draftsDir(c), draftId + ".json");
        if (f.exists()) f.delete();
    }

    private static DraftEntry readDraftFile(File f) {
        try {
            String raw = readUtf8(f);
            if (raw == null || raw.isEmpty()) return null;
            JSONObject j = new JSONObject(raw);
            return new DraftEntry(
                    j.optString("id", stripExt(f.getName())),
                    j.optString("kind", KIND_VIDEO),
                    j.optString("title", "Untitled Draft"),
                    j.optString("sourcePath", ""),
                    j.optString("summary", ""),
                    j.optLong("durationMs", 0L),
                    j.optLong("playheadMs", 0L),
                    j.optLong("updatedAt", f.lastModified()),
                    j.optBoolean("exported", false),
                    j.optString("lastExportPath", ""),
                    j.optJSONObject("params")
            );
        } catch (Throwable ignored) {
            return null;
        }
    }

    // =========================================================================
    // EXPORT HISTORY LOG
    // =========================================================================
    static void recordExport(Context c, String kind, File outputFile, File sourceFile,
                             String draftId, String specs, long durationMs) {
        if (outputFile == null || !outputFile.isFile()) return;
        try {
            List<ExportRecord> all = listExports(c, null);
            String id = "exp_" + System.currentTimeMillis() + "_" + (int) (Math.abs(System.nanoTime()) % 10000);
            ExportRecord rec = new ExportRecord(
                    id, kind, outputFile.getAbsolutePath(),
                    sourceFile != null ? sourceFile.getAbsolutePath() : "",
                    draftId != null ? draftId : "",
                    outputFile.getName(),
                    specs != null ? specs : "",
                    outputFile.length(),
                    Math.max(0L, durationMs),
                    System.currentTimeMillis()
            );
            all.add(0, rec);
            while (all.size() > 150) all.remove(all.size() - 1);
            saveExportRecords(c, all);
        } catch (Throwable ignored) { }
    }

    static List<ExportRecord> listExports(Context c, String kindFilter) {
        List<ExportRecord> out = new ArrayList<>();
        File f = historyFile(c);
        if (!f.isFile()) return out;
        try {
            String raw = readUtf8(f);
            if (raw == null || raw.isEmpty()) return out;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String k = o.optString("kind", KIND_VIDEO);
                if (kindFilter != null && !kindFilter.isEmpty() && !kindFilter.equals(k)) continue;
                out.add(new ExportRecord(
                        o.optString("id", ""),
                        k,
                        o.optString("outputPath", ""),
                        o.optString("sourcePath", ""),
                        o.optString("draftId", ""),
                        o.optString("fileName", ""),
                        o.optString("specs", ""),
                        o.optLong("bytes", 0L),
                        o.optLong("durationMs", 0L),
                        o.optLong("exportedAt", 0L)
                ));
            }
        } catch (Throwable ignored) { }
        return out;
    }

    static int pruneMissingExports(Context c) {
        List<ExportRecord> all = listExports(c, null);
        int removed = 0;
        for (int i = all.size() - 1; i >= 0; i--) {
            ExportRecord r = all.get(i);
            if (r.outputPath == null || r.outputPath.isEmpty() || !new File(r.outputPath).isFile()) {
                all.remove(i);
                removed++;
            }
        }
        if (removed > 0) saveExportRecords(c, all);
        return removed;
    }

    static void deleteExportRecord(Context c, String exportId) {
        if (exportId == null || exportId.isEmpty()) return;
        List<ExportRecord> all = listExports(c, null);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (exportId.equals(all.get(i).id)) all.remove(i);
        }
        saveExportRecords(c, all);
    }

    private static void saveExportRecords(Context c, List<ExportRecord> list) {
        try {
            JSONArray arr = new JSONArray();
            for (ExportRecord r : list) {
                JSONObject o = new JSONObject();
                o.put("id", r.id);
                o.put("kind", r.kind);
                o.put("outputPath", r.outputPath);
                o.put("sourcePath", r.sourcePath);
                o.put("draftId", r.draftId);
                o.put("fileName", r.fileName);
                o.put("specs", r.specs);
                o.put("bytes", r.bytes);
                o.put("durationMs", r.durationMs);
                o.put("exportedAt", r.exportedAt);
                arr.put(o);
            }
            writeUtf8Atomic(historyFile(c), arr.toString(2));
        } catch (Throwable ignored) { }
    }

    // =========================================================================
    // RESUME DRAFT INTO VIDEO / PHOTO / AUDIO STUDIO
    // =========================================================================
    static void openDraft(Activity a, DsGlassKit k, FrameLayout overlayHost, DraftEntry draft, Runnable onRefresh) {
        if (draft == null) return;
        File src = new File(draft.sourcePath);
        if (!src.isFile()) {
            Toast.makeText(a, "Original media file was moved or deleted", Toast.LENGTH_LONG).show();
            return;
        }
        if (KIND_VIDEO.equals(draft.kind)) {
            Ds2MediaProcessor.VideoParams vp = deserializeVideoParams(draft.paramsJson);
            Ds2MediaStore.Item it = new Ds2MediaStore.Item(src, stripExt(src.getName()), 0, true, false);
            Ds2VideoStudioUI.openDraft(a, k, overlayHost, it, draft.id, vp, draft.playheadMs, onRefresh);
        } else if (KIND_PHOTO.equals(draft.kind)) {
            Ds2MediaProcessor.PhotoParams pp = deserializePhotoParams(draft.paramsJson);
            Ds2MediaStore.Item it = new Ds2MediaStore.Item(src, stripExt(src.getName()), 0, false, false);
            Ds2PhotoStudioUI.openDraft(a, k, overlayHost, it, draft.id, pp, onRefresh);
        } else if (KIND_AUDIO.equals(draft.kind)) {
            Ds2AudioStudioUI.AudioEditParams ap = deserializeAudioParams(draft.paramsJson);
            Ds2AudioStudioUI.openDraft(a, k, overlayHost, src, draft.id, ap, onRefresh, null);
        }
    }

    // =========================================================================
    // FROSTED-GLASS DRAFTS & EXPORT HISTORY MODAL
    // =========================================================================
    static void openModal(final Activity a, final DsGlassKit k, final FrameLayout overlayHost,
                          int initialTab, final Runnable onRefresh) {
        final int[] curTab = {initialTab == 1 ? 1 : 0};
        final FrameLayout scrim = new FrameLayout(a);
        scrim.setBackgroundColor(0xC804060D);
        scrim.setClickable(true);
        final Runnable close = () -> overlayHost.removeView(scrim);
        scrim.setOnClickListener(v -> close.run());

        LinearLayout card = k.column();
        card.setBackground(k.fill(DsGlassKit.PANEL_SOLID, 20));
        card.setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(12));
        card.setClickable(true);

        LinearLayout hdr = k.rowLayout();
        hdr.addView(k.title("Drafts & Export History", 16.5f), k.weight(1));
        hdr.addView(miniBtn(k, "Close", false, close), k.wrap());
        card.addView(hdr, k.match());

        final FrameLayout tabHost = new FrameLayout(a);
        card.addView(tabHost, k.gap(k.match(), 8));

        final FrameLayout bodyHost = new FrameLayout(a);
        int bodyH = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.56f);
        card.addView(bodyHost, k.gap(new LinearLayout.LayoutParams(-1, bodyH), 8));

        final DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            final int keepY = DsGlassKit.captureHostScrollY(bodyHost);
            List<DraftEntry> drafts = listDrafts(a, null);
            List<ExportRecord> exports = listExports(a, null);

            tabHost.removeAllViews();
            String[] tabs = {"Drafts (" + drafts.size() + ")", "Export History (" + exports.size() + ")"};
            tabHost.addView(k.subTabs(tabs, curTab[0], idx -> { curTab[0] = idx; rebuild[0].run(); }), k.match());

            bodyHost.removeAllViews();
            LinearLayout col = k.column();
            col.setPadding(0, k.dp(2), k.dp(4), k.dp(8));

            if (curTab[0] == 0) {
                if (drafts.isEmpty()) {
                    col.addView(k.note("No project drafts saved yet. Choose 'Save Draft & Exit' or export from Video, Photo, or Audio Studio to keep editable drafts here.", 10));
                } else {
                    for (DraftEntry de : drafts) {
                        String ic = KIND_VIDEO.equals(de.kind) ? "video" : (KIND_PHOTO.equals(de.kind) ? "camera" : "music");
                        String badge = de.exported ? "Exported · " : "Draft · ";
                        String sub = badge + de.summary + " · " + df.format(new Date(de.updatedAt));
                        col.addView(draftRow(k, ic, de.title, sub, de.exported,
                                () -> { close.run(); openDraft(a, k, overlayHost, de, onRefresh); },
                                () -> { duplicateDraft(a, de.id); rebuild[0].run(); Toast.makeText(a, "Duplicated draft", Toast.LENGTH_SHORT).show(); },
                                () -> { deleteDraft(a, de.id); rebuild[0].run(); }), k.gap(k.match(), 5));
                    }
                }
            } else {
                if (exports.isEmpty()) {
                    col.addView(k.note("No exports recorded yet. Every exported MP4, Photo & M4A appears here with specs and 1-tap Re-Edit.", 10));
                } else {
                    for (ExportRecord er : exports) {
                        String ic = KIND_VIDEO.equals(er.kind) ? "video" : (KIND_PHOTO.equals(er.kind) ? "camera" : "music");
                        File outF = new File(er.outputPath);
                        boolean exists = outF.isFile();
                        String sub = (er.specs.isEmpty() ? er.kind.toUpperCase(Locale.ROOT) : er.specs)
                                + " · " + Ds2MediaStore.formatSize(exists ? outF.length() : er.bytes)
                                + " · " + df.format(new Date(er.exportedAt))
                                + (exists ? "" : " (Missing)");
                        final DraftEntry linked = loadDraft(a, er.draftId);
                        col.addView(exportRow(k, ic, er.fileName, sub, linked != null,
                                linked != null ? () -> { close.run(); openDraft(a, k, overlayHost, linked, onRefresh); }
                                        : (exists ? () -> {
                                            close.run();
                                            if (KIND_VIDEO.equals(er.kind)) {
                                                Ds2VideoStudioUI.open(a, k, overlayHost, new Ds2MediaStore.Item(outF, stripExt(outF.getName()), 1, true, false), onRefresh);
                                            } else if (KIND_PHOTO.equals(er.kind)) {
                                                Ds2PhotoStudioUI.open(a, k, overlayHost, new Ds2MediaStore.Item(outF, stripExt(outF.getName()), 1, false, false), onRefresh);
                                            } else {
                                                Ds2AudioStudioUI.open(a, k, overlayHost, outF, onRefresh);
                                            }
                                        } : null),
                                () -> { deleteExportRecord(a, er.id); rebuild[0].run(); }), k.gap(k.match(), 5));
                    }
                }
            }

            ScrollView sv = k.wrapScrollWithShadows(col);
            bodyHost.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            DsGlassKit.lockScrollY(sv, keepY);
        };
        rebuild[0].run();

        int w = Math.min(k.dp(540), Math.round(a.getResources().getDisplayMetrics().widthPixels * 0.76f));
        scrim.addView(card, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        overlayHost.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
    }

    private static View draftRow(DsGlassKit k, String icon, String title, String sub, boolean exported,
                                 Runnable onOpen, Runnable onDup, Runnable onDel) {
        LinearLayout row = k.rowLayout();
        row.setPadding(k.dp(9), k.dp(7), k.dp(9), k.dp(7));
        row.setBackground(k.fill(exported ? 0x204ED4C6 : 0x18FFFFFF, 10));
        FrameLayout ic = new FrameLayout(k.ctx);
        ic.setBackground(k.fill(exported ? 0x384ED4C6 : 0x2ADFC07A, 8));
        ic.addView(Ds2StudioIcons.view(k.ctx, icon, exported ? DsGlassKit.ACCENT2 : DsGlassKit.GOLD_BRIGHT, 14),
                new FrameLayout.LayoutParams(k.dp(14), k.dp(14), Gravity.CENTER));
        row.addView(ic, new LinearLayout.LayoutParams(k.dp(28), k.dp(26)));

        LinearLayout txt = k.column();
        TextView nm = k.text(title, 12f, 1, DsGlassKit.BONE);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(nm, k.match());
        TextView sb = k.text(sub, 10f, 0, DsGlassKit.DIM);
        sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(sb, k.match());
        LinearLayout.LayoutParams tlp = k.weight(1); tlp.leftMargin = k.dp(8);
        row.addView(txt, tlp);

        row.addView(miniBtn(k, "Resume", true, onOpen), k.wrap());
        View cp = Ds2StudioIcons.iconBtn(k, "copy", DsGlassKit.BONE, 13, 28, 26, 0x1AFFFFFF, 8, onDup);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(k.dp(28), k.dp(26)); clp.leftMargin = k.dp(4);
        row.addView(cp, clp);
        View del = Ds2StudioIcons.iconBtn(k, "trash", DsGlassKit.EMBER, 13, 28, 26, 0x1AFFFFFF, 8, onDel);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(k.dp(28), k.dp(26)); dlp.leftMargin = k.dp(4);
        row.addView(del, dlp);
        k.clickable(row, onOpen);
        return row;
    }

    private static View exportRow(DsGlassKit k, String icon, String title, String sub, boolean hasDraft,
                                  Runnable onReEdit, Runnable onDel) {
        LinearLayout row = k.rowLayout();
        row.setPadding(k.dp(9), k.dp(7), k.dp(9), k.dp(7));
        row.setBackground(k.fill(0x18FFFFFF, 10));
        FrameLayout ic = new FrameLayout(k.ctx);
        ic.setBackground(k.fill(0x305EE3A4, 8));
        ic.addView(Ds2StudioIcons.view(k.ctx, icon, DsGlassKit.OK, 14),
                new FrameLayout.LayoutParams(k.dp(14), k.dp(14), Gravity.CENTER));
        row.addView(ic, new LinearLayout.LayoutParams(k.dp(28), k.dp(26)));

        LinearLayout txt = k.column();
        TextView nm = k.text(title, 12f, 1, DsGlassKit.BONE);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(nm, k.match());
        TextView sb = k.text(sub, 10f, 0, DsGlassKit.DIM);
        sb.setSingleLine(true); sb.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(sb, k.match());
        LinearLayout.LayoutParams tlp = k.weight(1); tlp.leftMargin = k.dp(8);
        row.addView(txt, tlp);

        if (onReEdit != null) {
            row.addView(miniBtn(k, hasDraft ? "Re-Edit Draft" : "Edit", hasDraft, onReEdit), k.wrap());
            k.clickable(row, onReEdit);
        }
        View del = Ds2StudioIcons.iconBtn(k, "trash", DsGlassKit.EMBER, 13, 28, 26, 0x1AFFFFFF, 8, onDel);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(k.dp(28), k.dp(26)); dlp.leftMargin = k.dp(4);
        row.addView(del, dlp);
        return row;
    }

    private static TextView miniBtn(DsGlassKit k, String l, boolean primary, Runnable c) {
        TextView b = k.button(l, primary, c);
        b.setTextSize(10.5f);
        b.setPadding(k.dp(9), k.dp(4), k.dp(9), k.dp(4));
        b.setMinHeight(k.dp(26));
        return b;
    }

    // =========================================================================
    // FULL LOSSLESS JSON SERIALIZATION: VIDEO, PHOTO, AUDIO & LAYERS
    // =========================================================================
    static JSONObject serializeVideoParams(Ds2MediaProcessor.VideoParams p) {
        JSONObject j = new JSONObject();
        try {
            j.put("startMs", p.startMs); j.put("endMs", p.endMs);
            j.put("speedIdx", p.speedIdx); j.put("resIdx", p.resIdx); j.put("bitrateIdx", p.bitrateIdx); j.put("fpsIdx", p.fpsIdx);
            j.put("useHevc", p.useHevc);
            j.put("lookIdx", p.lookIdx); j.put("exposure", p.exposure); j.put("brightness", p.brightness);
            j.put("contrast", p.contrast); j.put("saturation", p.saturation); j.put("warmth", p.warmth); j.put("tint", p.tint); j.put("fade", p.fade);
            j.put("vignette", p.vignette); j.put("sharpen", p.sharpen); j.put("blur", p.blur); j.put("grain", p.grain);
            j.put("chromaAb", p.chromaAb); j.put("scanlines", p.scanlines); j.put("glitch", p.glitch); j.put("pixelate", p.pixelate);
            j.put("beatShake", p.beatShake); j.put("zoomPulse", p.zoomPulse); j.put("flashPulse", p.flashPulse); j.put("prism", p.prism);
            j.put("filmBurn", p.filmBurn); j.put("dreamyGlow", p.dreamyGlow); j.put("radialBlur", p.radialBlur);
            j.put("customLutPath", p.customLutPath != null ? p.customLutPath : "");
            j.put("customLutIntensity", p.customLutIntensity);
            j.put("invert", p.invert); j.put("letterbox", p.letterbox);
            j.put("cropPreset", p.cropPreset); j.put("cropL", p.cropL); j.put("cropT", p.cropT); j.put("cropR", p.cropR); j.put("cropB", p.cropB);
            j.put("canvasAspectIdx", p.canvasAspectIdx); j.put("canvasBgMode", p.canvasBgMode);
            JSONArray bms = new JSONArray(); for (Long bm : p.beatMarkersMs) if (bm != null) bms.put(bm.longValue());
            j.put("beatMarkersMs", bms);
            j.put("rotateDeg", p.rotateDeg); j.put("flipH", p.flipH); j.put("flipV", p.flipV);
            j.put("audioMode", p.audioMode); j.put("audioVolume", p.audioVolume);
            j.put("eq60", p.eq60); j.put("eq230", p.eq230); j.put("eq910", p.eq910); j.put("eq3600", p.eq3600); j.put("eq12000", p.eq12000); j.put("eqPresetIdx", p.eqPresetIdx);
            j.put("compressor", p.compressor); j.put("noiseGate", p.noiseGate); j.put("stereoWidth", p.stereoWidth); j.put("reverb", p.reverb);
            j.put("fadeInDs", p.fadeInDs); j.put("fadeOutDs", p.fadeOutDs); j.put("normalize", p.normalize);
            j.put("bgmReplaceOriginal", p.bgmReplaceOriginal);

            JSONArray segs = new JSONArray();
            for (Ds2VideoProject.Segment sg : p.segments) {
                JSONObject o = new JSONObject();
                o.put("kind", sg.kind); o.put("mediaPath", sg.mediaPath != null ? sg.mediaPath : "");
                o.put("label", sg.label != null ? sg.label : ""); o.put("gapColor", sg.gapColor);
                o.put("startMs", sg.startMs); o.put("endMs", sg.endMs); o.put("mediaDurationMs", sg.mediaDurationMs);
                o.put("speed", sg.speed); o.put("transitionIn", sg.transitionIn); o.put("transitionMs", sg.transitionMs);
                o.put("volume", sg.volume); o.put("muted", sg.muted);
                segs.put(o);
            }
            j.put("segments", segs);

            JSONArray fxs = new JSONArray();
            for (Ds2VideoProject.EffectClip fx : p.fxClips) {
                JSONObject o = new JSONObject();
                o.put("name", fx.name); o.put("startMs", fx.startMs); o.put("endMs", fx.endMs);
                o.put("fadeMs", fx.fadeMs); o.put("intensity", fx.intensity); o.put("lookIdx", fx.lookIdx);
                o.put("exposure", fx.exposure); o.put("brightness", fx.brightness); o.put("contrast", fx.contrast);
                o.put("saturation", fx.saturation); o.put("warmth", fx.warmth); o.put("tint", fx.tint); o.put("fade", fx.fade);
                o.put("vignette", fx.vignette); o.put("sharpen", fx.sharpen); o.put("blur", fx.blur); o.put("grain", fx.grain);
                o.put("chromaAb", fx.chromaAb); o.put("scanlines", fx.scanlines); o.put("glitch", fx.glitch); o.put("pixelate", fx.pixelate);
                o.put("beatShake", fx.beatShake); o.put("zoomPulse", fx.zoomPulse); o.put("flashPulse", fx.flashPulse);
                o.put("prism", fx.prism); o.put("filmBurn", fx.filmBurn); o.put("dreamyGlow", fx.dreamyGlow); o.put("radialBlur", fx.radialBlur);
                o.put("invert", fx.invert);
                fxs.put(o);
            }
            j.put("fxClips", fxs);

            JSONArray auds = new JSONArray();
            for (Ds2VideoProject.AudioClip ac : p.audioClips) {
                JSONObject o = new JSONObject();
                o.put("path", ac.path != null ? ac.path : ""); o.put("name", ac.name != null ? ac.name : "Audio");
                o.put("timelineStartMs", ac.timelineStartMs); o.put("durationMs", ac.durationMs);
                o.put("sourceDurationMs", ac.sourceDurationMs); o.put("trimInMs", ac.trimInMs);
                o.put("volume", ac.volume); o.put("fadeInMs", ac.fadeInMs); o.put("fadeOutMs", ac.fadeOutMs);
                o.put("loop", ac.loop); o.put("muted", ac.muted); o.put("extracted", ac.extracted);
                auds.put(o);
            }
            j.put("audioClips", auds);

            j.put("textLayers", serializeTextLayers(p.textLayers));
            j.put("overlayLayers", serializeOverlayLayers(p.overlayLayers));
        } catch (Throwable ignored) { }
        return j;
    }

    static Ds2MediaProcessor.VideoParams deserializeVideoParams(JSONObject j) {
        Ds2MediaProcessor.VideoParams p = new Ds2MediaProcessor.VideoParams();
        if (j == null) return p;
        p.startMs = j.optLong("startMs", 0L); p.endMs = j.optLong("endMs", 0L);
        p.speedIdx = j.optInt("speedIdx", 3); p.resIdx = j.optInt("resIdx", 0); p.bitrateIdx = j.optInt("bitrateIdx", 0); p.fpsIdx = j.optInt("fpsIdx", 0);
        p.useHevc = j.optBoolean("useHevc", false);
        p.lookIdx = j.optInt("lookIdx", 0); p.exposure = j.optInt("exposure", 0); p.brightness = j.optInt("brightness", 0);
        p.contrast = j.optInt("contrast", 100); p.saturation = j.optInt("saturation", 100); p.warmth = j.optInt("warmth", 0); p.tint = j.optInt("tint", 0); p.fade = j.optInt("fade", 0);
        p.vignette = j.optInt("vignette", 0); p.sharpen = j.optInt("sharpen", 0); p.blur = j.optInt("blur", 0); p.grain = j.optInt("grain", 0);
        p.chromaAb = j.optInt("chromaAb", 0); p.scanlines = j.optInt("scanlines", 0); p.glitch = j.optInt("glitch", 0); p.pixelate = j.optInt("pixelate", 0);
        p.beatShake = j.optInt("beatShake", 0); p.zoomPulse = j.optInt("zoomPulse", 0); p.flashPulse = j.optInt("flashPulse", 0); p.prism = j.optInt("prism", 0);
        p.filmBurn = j.optInt("filmBurn", 0); p.dreamyGlow = j.optInt("dreamyGlow", 0); p.radialBlur = j.optInt("radialBlur", 0);
        String lp = j.optString("customLutPath", "");
        p.customLutPath = (!lp.isEmpty() && new File(lp).isFile()) ? lp : null;
        p.customLutIntensity = j.optInt("customLutIntensity", 100);
        p.invert = j.optBoolean("invert", false); p.letterbox = j.optBoolean("letterbox", false);
        p.cropPreset = j.optInt("cropPreset", 0);
        p.cropL = (float) j.optDouble("cropL", 0.0); p.cropT = (float) j.optDouble("cropT", 0.0);
        p.cropR = (float) j.optDouble("cropR", 1.0); p.cropB = (float) j.optDouble("cropB", 1.0);
        p.rotateDeg = j.optInt("rotateDeg", 0); p.flipH = j.optBoolean("flipH", false); p.flipV = j.optBoolean("flipV", false);
        p.canvasAspectIdx = j.optInt("canvasAspectIdx", 0); p.canvasBgMode = j.optInt("canvasBgMode", 0);
        JSONArray bms = j.optJSONArray("beatMarkersMs");
        if (bms != null) for (int i = 0; i < bms.length(); i++) p.beatMarkersMs.add(bms.optLong(i, 0L));
        p.audioMode = j.optInt("audioMode", 0); p.audioVolume = j.optInt("audioVolume", 100);
        p.eq60 = j.optInt("eq60", 0); p.eq230 = j.optInt("eq230", 0); p.eq910 = j.optInt("eq910", 0); p.eq3600 = j.optInt("eq3600", 0); p.eq12000 = j.optInt("eq12000", 0); p.eqPresetIdx = j.optInt("eqPresetIdx", 0);
        p.compressor = j.optInt("compressor", 0); p.noiseGate = j.optInt("noiseGate", 0); p.stereoWidth = j.optInt("stereoWidth", 100); p.reverb = j.optInt("reverb", 0);
        p.fadeInDs = j.optInt("fadeInDs", 0); p.fadeOutDs = j.optInt("fadeOutDs", 0); p.normalize = j.optBoolean("normalize", false);
        p.bgmReplaceOriginal = j.optBoolean("bgmReplaceOriginal", false);

        JSONArray segs = j.optJSONArray("segments");
        if (segs != null) {
            for (int i = 0; i < segs.length(); i++) {
                JSONObject o = segs.optJSONObject(i);
                if (o == null) continue;
                Ds2VideoProject.Segment sg = new Ds2VideoProject.Segment(o.optLong("startMs", 0L), o.optLong("endMs", 1000L));
                sg.kind = o.optInt("kind", Ds2VideoProject.SEG_VIDEO);
                String mp = o.optString("mediaPath", "");
                sg.mediaPath = mp.isEmpty() ? null : mp;
                sg.label = o.optString("label", "");
                sg.gapColor = o.optInt("gapColor", 0xFF000000);
                sg.mediaDurationMs = o.optLong("mediaDurationMs", 0L);
                sg.speed = (float) o.optDouble("speed", 1.0);
                sg.transitionIn = o.optInt("transitionIn", 0);
                sg.transitionMs = o.optInt("transitionMs", 400);
                sg.volume = o.optInt("volume", 100);
                sg.muted = o.optBoolean("muted", false);
                p.segments.add(sg);
            }
        }

        JSONArray fxs = j.optJSONArray("fxClips");
        if (fxs != null) {
            for (int i = 0; i < fxs.length(); i++) {
                JSONObject o = fxs.optJSONObject(i);
                if (o == null) continue;
                Ds2VideoProject.EffectClip fx = new Ds2VideoProject.EffectClip(
                        o.optString("name", "FX"), o.optLong("startMs", 0L), o.optLong("endMs", 1000L));
                fx.fadeMs = o.optInt("fadeMs", 250); fx.intensity = o.optInt("intensity", 100); fx.lookIdx = o.optInt("lookIdx", 0);
                fx.exposure = o.optInt("exposure", 0); fx.brightness = o.optInt("brightness", 0); fx.contrast = o.optInt("contrast", 100);
                fx.saturation = o.optInt("saturation", 100); fx.warmth = o.optInt("warmth", 0); fx.tint = o.optInt("tint", 0); fx.fade = o.optInt("fade", 0);
                fx.vignette = o.optInt("vignette", 0); fx.sharpen = o.optInt("sharpen", 0); fx.blur = o.optInt("blur", 0); fx.grain = o.optInt("grain", 0);
                fx.chromaAb = o.optInt("chromaAb", 0); fx.scanlines = o.optInt("scanlines", 0); fx.glitch = o.optInt("glitch", 0); fx.pixelate = o.optInt("pixelate", 0);
                fx.beatShake = o.optInt("beatShake", 0); fx.zoomPulse = o.optInt("zoomPulse", 0); fx.flashPulse = o.optInt("flashPulse", 0);
                fx.prism = o.optInt("prism", 0); fx.filmBurn = o.optInt("filmBurn", 0); fx.dreamyGlow = o.optInt("dreamyGlow", 0); fx.radialBlur = o.optInt("radialBlur", 0);
                fx.invert = o.optBoolean("invert", false);
                p.fxClips.add(fx);
            }
        }

        JSONArray auds = j.optJSONArray("audioClips");
        if (auds != null) {
            for (int i = 0; i < auds.length(); i++) {
                JSONObject o = auds.optJSONObject(i);
                if (o == null) continue;
                String ap = o.optString("path", "");
                if (ap.isEmpty() || !new File(ap).isFile()) continue;
                Ds2VideoProject.AudioClip ac = new Ds2VideoProject.AudioClip(
                        ap, o.optString("name", "Audio"),
                        o.optLong("timelineStartMs", 0L),
                        o.optLong("sourceDurationMs", 5000L),
                        o.optLong("durationMs", 5000L));
                ac.trimInMs = o.optLong("trimInMs", 0L);
                ac.volume = o.optInt("volume", 85);
                ac.fadeInMs = o.optInt("fadeInMs", 200);
                ac.fadeOutMs = o.optInt("fadeOutMs", 300);
                ac.loop = o.optBoolean("loop", false);
                ac.muted = o.optBoolean("muted", false);
                ac.extracted = o.optBoolean("extracted", false);
                p.audioClips.add(ac);
            }
        }

        deserializeTextLayers(j.optJSONArray("textLayers"), p.textLayers);
        deserializeOverlayLayers(j.optJSONArray("overlayLayers"), p.overlayLayers);
        Ds2VideoProject.syncBoundsFromSegments(p);
        return p;
    }

    static JSONObject serializePhotoParams(Ds2MediaProcessor.PhotoParams p) {
        JSONObject j = new JSONObject();
        try {
            j.put("exposure", p.exposure); j.put("brightness", p.brightness); j.put("contrast", p.contrast);
            j.put("highlights", p.highlights); j.put("shadows", p.shadows); j.put("whites", p.whites); j.put("blacks", p.blacks);
            j.put("gamma", p.gamma); j.put("fade", p.fade);
            j.put("levelBlack", p.levelBlack); j.put("levelMid", p.levelMid); j.put("levelWhite", p.levelWhite);
            j.put("outBlack", p.outBlack); j.put("outWhite", p.outWhite);
            j.put("sCurve", p.sCurve); j.put("highlightRolloff", p.highlightRolloff); j.put("shadowLift", p.shadowLift);
            j.put("clarity", p.clarity); j.put("structure", p.structure); j.put("hdrTone", p.hdrTone);
            j.put("dehaze", p.dehaze); j.put("localContrast", p.localContrast); j.put("ambientGlow", p.ambientGlow);
            j.put("saturation", p.saturation); j.put("vibrance", p.vibrance); j.put("warmth", p.warmth); j.put("tint", p.tint); j.put("hue", p.hue);
            j.put("colorBoost", p.colorBoost); j.put("warmProtect", p.warmProtect); j.put("sepia", p.sepia);
            JSONArray hh = new JSONArray(), hs = new JSONArray(), hl = new JSONArray();
            for (int i = 0; i < 8; i++) { hh.put(p.hslHue[i]); hs.put(p.hslSat[i]); hl.put(p.hslLum[i]); }
            j.put("hslHue", hh); j.put("hslSat", hs); j.put("hslLum", hl);
            j.put("redGain", p.redGain); j.put("greenGain", p.greenGain); j.put("blueGain", p.blueGain);
            j.put("splitHiHue", p.splitHiHue); j.put("splitHiStr", p.splitHiStr); j.put("splitShHue", p.splitShHue); j.put("splitShStr", p.splitShStr); j.put("splitBalance", p.splitBalance);
            j.put("bwMode", p.bwMode); j.put("invertColors", p.invertColors);
            j.put("bwRed", p.bwRed); j.put("bwYellow", p.bwYellow); j.put("bwGreen", p.bwGreen); j.put("bwCyan", p.bwCyan); j.put("bwBlue", p.bwBlue);
            j.put("bleachBypass", p.bleachBypass); j.put("crossProcess", p.crossProcess); j.put("solarize", p.solarize);
            j.put("duotoneMode", p.duotoneMode); j.put("duotoneStrength", p.duotoneStrength);
            j.put("look", p.look); j.put("lookIntensity", p.lookIntensity); j.put("lookFade", p.lookFade);
            j.put("customLutPath", p.customLutPath != null ? p.customLutPath : "");
            j.put("customLutIntensity", p.customLutIntensity);
            j.put("sharpen", p.sharpen); j.put("sharpenRadius", p.sharpenRadius); j.put("blur", p.blur);
            j.put("motionBlur", p.motionBlur); j.put("motionAngle", p.motionAngle); j.put("radialBlur", p.radialBlur);
            j.put("tiltShift", p.tiltShift); j.put("tiltShiftY", p.tiltShiftY);
            j.put("vignette", p.vignette); j.put("vignetteFeather", p.vignetteFeather); j.put("vignetteRoundness", p.vignetteRoundness);
            j.put("chromaAb", p.chromaAb); j.put("rgbSplit", p.rgbSplit); j.put("rgbSplitAngle", p.rgbSplitAngle);
            j.put("scanlines", p.scanlines); j.put("vhsGlitch", p.vhsGlitch); j.put("pixelate", p.pixelate);
            j.put("halftone", p.halftone); j.put("sketchEdge", p.sketchEdge); j.put("posterize", p.posterize); j.put("oilSmooth", p.oilSmooth);
            j.put("grain", p.grain); j.put("grainSize", p.grainSize);
            j.put("bloom", p.bloom); j.put("bloomThreshold", p.bloomThreshold); j.put("ortonGlow", p.ortonGlow); j.put("halation", p.halation);
            j.put("lightLeakPreset", p.lightLeakPreset); j.put("lightLeakOpacity", p.lightLeakOpacity);
            j.put("letterbox", p.letterbox); j.put("canvasFitIdx", p.canvasFitIdx); j.put("canvasBlur", p.canvasBlur);
            j.put("frameStyle", p.frameStyle); j.put("frameWidth", p.frameWidth); j.put("frameRadius", p.frameRadius);
            j.put("frameColor", p.frameColor); j.put("frameCustomColor", p.frameCustomColor);
            j.put("cropPreset", p.cropPreset); j.put("mirrorMode", p.mirrorMode);
            j.put("cropL", p.cropL); j.put("cropT", p.cropT); j.put("cropR", p.cropR); j.put("cropB", p.cropB);
            j.put("rotateDeg", p.rotateDeg); j.put("straightenDeg", p.straightenDeg); j.put("tiltH", p.tiltH); j.put("tiltV", p.tiltV);
            j.put("canvasZoom", p.canvasZoom); j.put("flipH", p.flipH); j.put("flipV", p.flipV);
            j.put("showWatermark", p.showWatermark); j.put("formatIdx", p.formatIdx); j.put("exportQuality", p.exportQuality); j.put("exportResIdx", p.exportResIdx);
            JSONArray tcy = new JSONArray();
            for (int i = 0; i < 5; i++) tcy.put(p.toneCurveY[i]);
            j.put("toneCurveY", tcy);
            JSONArray dst = new JSONArray();
            for (Ds2MediaProcessor.DrawStroke ds : p.drawStrokes) {
                JSONObject dso = new JSONObject();
                dso.put("mode", ds.mode); dso.put("color", ds.color); dso.put("sizeNorm", ds.sizeNorm); dso.put("opacity", ds.opacity);
                JSONArray pts = new JSONArray();
                for (Float pt : ds.pts) pts.put(pt);
                dso.put("pts", pts);
                dst.put(dso);
            }
            j.put("drawStrokes", dst);
            j.put("textLayers", serializeTextLayers(p.textLayers));
            j.put("overlayLayers", serializeOverlayLayers(p.overlayLayers));
        } catch (Throwable ignored) { }
        return j;
    }

    static Ds2MediaProcessor.PhotoParams deserializePhotoParams(JSONObject j) {
        Ds2MediaProcessor.PhotoParams p = new Ds2MediaProcessor.PhotoParams();
        if (j == null) return p;
        p.exposure = j.optInt("exposure", 0); p.brightness = j.optInt("brightness", 0); p.contrast = j.optInt("contrast", 100);
        p.highlights = j.optInt("highlights", 0); p.shadows = j.optInt("shadows", 0); p.whites = j.optInt("whites", 0); p.blacks = j.optInt("blacks", 0);
        p.gamma = j.optInt("gamma", 100); p.fade = j.optInt("fade", 0);
        p.levelBlack = j.optInt("levelBlack", 0); p.levelMid = j.optInt("levelMid", 0); p.levelWhite = j.optInt("levelWhite", 255);
        p.outBlack = j.optInt("outBlack", 0); p.outWhite = j.optInt("outWhite", 255);
        p.sCurve = j.optInt("sCurve", 0); p.highlightRolloff = j.optInt("highlightRolloff", 0); p.shadowLift = j.optInt("shadowLift", 0);
        p.clarity = j.optInt("clarity", 0); p.structure = j.optInt("structure", 0); p.hdrTone = j.optInt("hdrTone", 0);
        p.dehaze = j.optInt("dehaze", 0); p.localContrast = j.optInt("localContrast", 0); p.ambientGlow = j.optInt("ambientGlow", 0);
        p.saturation = j.optInt("saturation", 100); p.vibrance = j.optInt("vibrance", 0); p.warmth = j.optInt("warmth", 0); p.tint = j.optInt("tint", 0); p.hue = j.optInt("hue", 0);
        p.colorBoost = j.optInt("colorBoost", 0); p.warmProtect = j.optInt("warmProtect", 0); p.sepia = j.optInt("sepia", 0);
        JSONArray hh = j.optJSONArray("hslHue"), hs = j.optJSONArray("hslSat"), hl = j.optJSONArray("hslLum");
        for (int i = 0; i < 8; i++) {
            if (hh != null) p.hslHue[i] = hh.optInt(i, 0);
            if (hs != null) p.hslSat[i] = hs.optInt(i, 0);
            if (hl != null) p.hslLum[i] = hl.optInt(i, 0);
        }
        p.redGain = j.optInt("redGain", 100); p.greenGain = j.optInt("greenGain", 100); p.blueGain = j.optInt("blueGain", 100);
        p.splitHiHue = j.optInt("splitHiHue", 40); p.splitHiStr = j.optInt("splitHiStr", 0); p.splitShHue = j.optInt("splitShHue", 215); p.splitShStr = j.optInt("splitShStr", 0); p.splitBalance = j.optInt("splitBalance", 0);
        p.bwMode = j.optBoolean("bwMode", false); p.invertColors = j.optBoolean("invertColors", false);
        p.bwRed = j.optInt("bwRed", 100); p.bwYellow = j.optInt("bwYellow", 100); p.bwGreen = j.optInt("bwGreen", 100); p.bwCyan = j.optInt("bwCyan", 100); p.bwBlue = j.optInt("bwBlue", 100);
        p.bleachBypass = j.optInt("bleachBypass", 0); p.crossProcess = j.optInt("crossProcess", 0); p.solarize = j.optInt("solarize", 0);
        p.duotoneMode = j.optInt("duotoneMode", 0); p.duotoneStrength = j.optInt("duotoneStrength", 85);
        p.look = j.optInt("look", 0); p.lookIntensity = j.optInt("lookIntensity", 100); p.lookFade = j.optInt("lookFade", 0);
        String lp = j.optString("customLutPath", "");
        p.customLutPath = (!lp.isEmpty() && new File(lp).isFile()) ? lp : null;
        p.customLutIntensity = j.optInt("customLutIntensity", 100);
        p.sharpen = j.optInt("sharpen", 0); p.sharpenRadius = j.optInt("sharpenRadius", 1); p.blur = j.optInt("blur", 0);
        p.motionBlur = j.optInt("motionBlur", 0); p.motionAngle = j.optInt("motionAngle", 0); p.radialBlur = j.optInt("radialBlur", 0);
        p.tiltShift = j.optInt("tiltShift", 0); p.tiltShiftY = j.optInt("tiltShiftY", 50);
        p.vignette = j.optInt("vignette", 0); p.vignetteFeather = j.optInt("vignetteFeather", 55); p.vignetteRoundness = j.optInt("vignetteRoundness", 50);
        p.chromaAb = j.optInt("chromaAb", 0); p.rgbSplit = j.optInt("rgbSplit", 0); p.rgbSplitAngle = j.optInt("rgbSplitAngle", 0);
        p.scanlines = j.optInt("scanlines", 0); p.vhsGlitch = j.optInt("vhsGlitch", 0); p.pixelate = j.optInt("pixelate", 0);
        p.halftone = j.optInt("halftone", 0); p.sketchEdge = j.optInt("sketchEdge", 0); p.posterize = j.optInt("posterize", 0); p.oilSmooth = j.optInt("oilSmooth", 0);
        p.grain = j.optInt("grain", 0); p.grainSize = j.optInt("grainSize", 1);
        p.bloom = j.optInt("bloom", 0); p.bloomThreshold = j.optInt("bloomThreshold", 68); p.ortonGlow = j.optInt("ortonGlow", 0); p.halation = j.optInt("halation", 0);
        p.lightLeakPreset = j.optInt("lightLeakPreset", 0); p.lightLeakOpacity = j.optInt("lightLeakOpacity", 70);
        p.letterbox = j.optBoolean("letterbox", false); p.canvasFitIdx = j.optInt("canvasFitIdx", 0); p.canvasBlur = j.optInt("canvasBlur", 12);
        p.frameStyle = j.optInt("frameStyle", 0); p.frameWidth = j.optInt("frameWidth", 4); p.frameRadius = j.optInt("frameRadius", 0);
        p.frameColor = j.optInt("frameColor", 0xFFF6F6F6); p.frameCustomColor = j.optBoolean("frameCustomColor", false);
        p.cropPreset = j.optInt("cropPreset", 0); p.mirrorMode = j.optInt("mirrorMode", 0);
        p.cropL = (float) j.optDouble("cropL", 0.0); p.cropT = (float) j.optDouble("cropT", 0.0);
        p.cropR = (float) j.optDouble("cropR", 1.0); p.cropB = (float) j.optDouble("cropB", 1.0);
        p.rotateDeg = j.optInt("rotateDeg", 0); p.straightenDeg = j.optInt("straightenDeg", 0); p.tiltH = j.optInt("tiltH", 0); p.tiltV = j.optInt("tiltV", 0);
        p.canvasZoom = j.optInt("canvasZoom", 100); p.flipH = j.optBoolean("flipH", false); p.flipV = j.optBoolean("flipV", false);
        p.showWatermark = j.optBoolean("showWatermark", false); p.formatIdx = j.optInt("formatIdx", 0);
        p.exportQuality = j.optInt("exportQuality", 100); p.exportResIdx = j.optInt("exportResIdx", 0);
        JSONArray tcy = j.optJSONArray("toneCurveY");
        if (tcy != null && tcy.length() >= 5) {
            for (int i = 0; i < 5; i++) p.toneCurveY[i] = Math.max(0, Math.min(255, tcy.optInt(i, i * 64)));
        }
        JSONArray dst = j.optJSONArray("drawStrokes");
        if (dst != null) {
            for (int i = 0; i < dst.length(); i++) {
                JSONObject dso = dst.optJSONObject(i);
                if (dso == null) continue;
                Ds2MediaProcessor.DrawStroke ds = new Ds2MediaProcessor.DrawStroke(
                        dso.optInt("mode", 0), dso.optInt("color", 0xFFF3D99B),
                        (float) dso.optDouble("sizeNorm", 0.028), dso.optInt("opacity", 100));
                JSONArray pts = dso.optJSONArray("pts");
                if (pts != null) for (int ptIdx = 0; ptIdx < pts.length(); ptIdx++) ds.pts.add((float) pts.optDouble(ptIdx, 0.0));
                p.drawStrokes.add(ds);
            }
        }
        deserializeTextLayers(j.optJSONArray("textLayers"), p.textLayers);
        deserializeOverlayLayers(j.optJSONArray("overlayLayers"), p.overlayLayers);
        return p;
    }

    static JSONObject serializeAudioParams(Ds2AudioStudioUI.AudioEditParams p) {
        JSONObject j = new JSONObject();
        try {
            j.put("startMs", p.startMs); j.put("endMs", p.endMs); j.put("speed", p.speed); j.put("volume", p.volume);
            j.put("eqPresetIdx", p.eqPresetIdx);
            j.put("eq60", p.eq60); j.put("eq230", p.eq230); j.put("eq910", p.eq910); j.put("eq3600", p.eq3600); j.put("eq12000", p.eq12000);
            j.put("compressor", p.compressor); j.put("noiseGate", p.noiseGate); j.put("stereoWidth", p.stereoWidth); j.put("reverb", p.reverb);
            j.put("fadeInMs", p.fadeInMs); j.put("fadeOutMs", p.fadeOutMs);
            j.put("normalize", p.normalize); j.put("reverse", p.reverse); j.put("bitrateIdx", p.bitrateIdx);
        } catch (Throwable ignored) { }
        return j;
    }

    static Ds2AudioStudioUI.AudioEditParams deserializeAudioParams(JSONObject j) {
        Ds2AudioStudioUI.AudioEditParams p = new Ds2AudioStudioUI.AudioEditParams();
        if (j == null) return p;
        p.startMs = j.optLong("startMs", 0L); p.endMs = j.optLong("endMs", 0L);
        p.speed = (float) j.optDouble("speed", 1.0); p.volume = j.optInt("volume", 100);
        p.eqPresetIdx = j.optInt("eqPresetIdx", 0);
        p.eq60 = j.optInt("eq60", 0); p.eq230 = j.optInt("eq230", 0); p.eq910 = j.optInt("eq910", 0); p.eq3600 = j.optInt("eq3600", 0); p.eq12000 = j.optInt("eq12000", 0);
        p.compressor = j.optInt("compressor", 0); p.noiseGate = j.optInt("noiseGate", 0); p.stereoWidth = j.optInt("stereoWidth", 100); p.reverb = j.optInt("reverb", 0);
        p.fadeInMs = j.optInt("fadeInMs", 0); p.fadeOutMs = j.optInt("fadeOutMs", 0);
        p.normalize = j.optBoolean("normalize", false); p.reverse = j.optBoolean("reverse", false); p.bitrateIdx = j.optInt("bitrateIdx", 0);
        return p;
    }

    private static JSONArray serializeTextLayers(List<Ds2StudioLayers.TextLayer> list) throws Exception {
        JSONArray arr = new JSONArray();
        for (Ds2StudioLayers.TextLayer t : list) {
            JSONObject o = new JSONObject();
            o.put("text", t.text); o.put("x", t.x); o.put("y", t.y); o.put("scale", t.scale); o.put("rotation", t.rotation);
            o.put("opacity", t.opacity); o.put("visible", t.visible); o.put("locked", t.locked);
            o.put("fontIdx", t.fontIdx); o.put("customFontPath", t.customFontPath != null ? t.customFontPath : "");
            o.put("align", t.align); o.put("fontSize", t.fontSize); o.put("letterSpacing", t.letterSpacing); o.put("lineSpacing", t.lineSpacing);
            o.put("curve", t.curve); o.put("skewX", t.skewX); o.put("allCaps", t.allCaps); o.put("underline", t.underline); o.put("strike", t.strike);
            o.put("color", t.color); o.put("gradMode", t.gradMode); o.put("color2", t.color2); o.put("gradAngle", t.gradAngle); o.put("blendMode", t.blendMode);
            o.put("strokeWidth", t.strokeWidth); o.put("strokeColor", t.strokeColor); o.put("glowRadius", t.glowRadius); o.put("glowColor", t.glowColor);
            o.put("shadowBlur", t.shadowBlur); o.put("shadowDx", t.shadowDx); o.put("shadowDy", t.shadowDy); o.put("shadowColor", t.shadowColor);
            o.put("bgStyle", t.bgStyle); o.put("bgColor", t.bgColor); o.put("bgOpacity", t.bgOpacity); o.put("bgPad", t.bgPad); o.put("bgRadius", t.bgRadius);
            o.put("startMs", t.startMs); o.put("endMs", t.endMs); o.put("animIn", t.animIn); o.put("animOut", t.animOut);
            arr.put(o);
        }
        return arr;
    }

    private static void deserializeTextLayers(JSONArray arr, List<Ds2StudioLayers.TextLayer> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Ds2StudioLayers.TextLayer t = new Ds2StudioLayers.TextLayer();
            t.text = o.optString("text", "VOLVISION");
            t.x = (float) o.optDouble("x", 0.5); t.y = (float) o.optDouble("y", 0.5);
            t.scale = (float) o.optDouble("scale", 1.0); t.rotation = (float) o.optDouble("rotation", 0.0);
            t.opacity = o.optInt("opacity", 100); t.visible = o.optBoolean("visible", true); t.locked = o.optBoolean("locked", false);
            t.fontIdx = o.optInt("fontIdx", 15);
            String fp = o.optString("customFontPath", "");
            t.customFontPath = (!fp.isEmpty() && new File(fp).isFile()) ? fp : null;
            t.align = o.optInt("align", 1); t.fontSize = o.optInt("fontSize", 48); t.letterSpacing = o.optInt("letterSpacing", 8); t.lineSpacing = o.optInt("lineSpacing", 115);
            t.curve = o.optInt("curve", 0); t.skewX = o.optInt("skewX", 0); t.allCaps = o.optBoolean("allCaps", false); t.underline = o.optBoolean("underline", false); t.strike = o.optBoolean("strike", false);
            t.color = o.optInt("color", 0xFFF3D99B); t.gradMode = o.optInt("gradMode", 0); t.color2 = o.optInt("color2", 0xFFFF7A3D); t.gradAngle = o.optInt("gradAngle", 0); t.blendMode = o.optInt("blendMode", 0);
            t.strokeWidth = o.optInt("strokeWidth", 4); t.strokeColor = o.optInt("strokeColor", 0xFF080A12); t.glowRadius = o.optInt("glowRadius", 0); t.glowColor = o.optInt("glowColor", 0xFFF3D99B);
            t.shadowBlur = o.optInt("shadowBlur", 8); t.shadowDx = o.optInt("shadowDx", 0); t.shadowDy = o.optInt("shadowDy", 4); t.shadowColor = o.optInt("shadowColor", 0xCC000000);
            t.bgStyle = o.optInt("bgStyle", 0); t.bgColor = o.optInt("bgColor", 0xFF0A0D16); t.bgOpacity = o.optInt("bgOpacity", 72); t.bgPad = o.optInt("bgPad", 14); t.bgRadius = o.optInt("bgRadius", 14);
            t.startMs = o.optLong("startMs", 0L); t.endMs = o.optLong("endMs", Long.MAX_VALUE); t.animIn = o.optInt("animIn", 0); t.animOut = o.optInt("animOut", 0);
            out.add(t);
        }
    }

    private static JSONArray serializeOverlayLayers(List<Ds2StudioLayers.OverlayLayer> list) throws Exception {
        JSONArray arr = new JSONArray();
        for (Ds2StudioLayers.OverlayLayer v : list) {
            JSONObject o = new JSONObject();
            o.put("isSticker", v.isSticker); o.put("stickerIdx", v.stickerIdx); o.put("name", v.name);
            o.put("imagePath", v.imagePath != null ? v.imagePath : "");
            o.put("x", v.x); o.put("y", v.y); o.put("scale", v.scale); o.put("rotation", v.rotation);
            o.put("opacity", v.opacity); o.put("flipH", v.flipH); o.put("flipV", v.flipV); o.put("visible", v.visible); o.put("locked", v.locked);
            o.put("blendMode", v.blendMode); o.put("maskShape", v.maskShape); o.put("cornerRadius", v.cornerRadius);
            o.put("tintColor", v.tintColor); o.put("tintAmount", v.tintAmount); o.put("borderWidth", v.borderWidth); o.put("borderColor", v.borderColor);
            o.put("shadowRadius", v.shadowRadius); o.put("shadowDx", v.shadowDx); o.put("shadowDy", v.shadowDy); o.put("shadowColor", v.shadowColor);
            o.put("cropL", v.cropL); o.put("cropT", v.cropT); o.put("cropR", v.cropR); o.put("cropB", v.cropB); o.put("autoTrimBounds", v.autoTrimBounds);
            o.put("brightness", v.brightness); o.put("contrast", v.contrast); o.put("saturation", v.saturation); o.put("warmth", v.warmth); o.put("hue", v.hue); o.put("blur", v.blur);
            o.put("cutoutOutlineWidth", v.cutoutOutlineWidth); o.put("cutoutOutlineColor", v.cutoutOutlineColor);
            o.put("bgMode", v.bgMode); o.put("bgTolerance", v.bgTolerance); o.put("bgFeather", v.bgFeather); o.put("bgChoke", v.bgChoke);
            o.put("bgKeyColor", v.bgKeyColor); o.put("bgSpill", v.bgSpill); o.put("bgInvert", v.bgInvert);
            o.put("stickerColor", v.stickerColor); o.put("stickerStrokeColor", v.stickerStrokeColor); o.put("stickerStrokeWidth", v.stickerStrokeWidth);
            o.put("isVideo", v.isVideo); o.put("videoPath", v.videoPath != null ? v.videoPath : "");
            o.put("videoTrimInMs", v.videoTrimInMs); o.put("videoDurationMs", v.videoDurationMs);
            o.put("videoLoop", v.videoLoop); o.put("videoMuted", v.videoMuted); o.put("videoVolume", v.videoVolume);
            o.put("startMs", v.startMs); o.put("endMs", v.endMs); o.put("animIn", v.animIn); o.put("animOut", v.animOut);
            JSONArray strokes = new JSONArray();
            for (Ds2StudioLayers.BrushStroke bs : v.brushStrokes) {
                JSONObject bso = new JSONObject();
                bso.put("erase", bs.erase); bso.put("radiusNorm", bs.radiusNorm);
                JSONArray pts = new JSONArray();
                for (Float pt : bs.pts) pts.put(pt);
                bso.put("pts", pts);
                strokes.put(bso);
            }
            o.put("brushStrokes", strokes);
            arr.put(o);
        }
        return arr;
    }

    private static void deserializeOverlayLayers(JSONArray arr, List<Ds2StudioLayers.OverlayLayer> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Ds2StudioLayers.OverlayLayer v = new Ds2StudioLayers.OverlayLayer();
            v.isSticker = o.optBoolean("isSticker", false); v.stickerIdx = o.optInt("stickerIdx", 0); v.name = o.optString("name", "Overlay");
            String ip = o.optString("imagePath", ""); v.imagePath = ip.isEmpty() ? null : ip;
            v.isVideo = o.optBoolean("isVideo", false);
            String vp = o.optString("videoPath", ""); v.videoPath = vp.isEmpty() ? null : vp;
            if (!v.isSticker && !v.isVideo && (v.imagePath == null || !new File(v.imagePath).isFile())) continue;
            if (v.isVideo && (v.videoPath == null || !new File(v.videoPath).isFile())) continue;
            v.x = (float) o.optDouble("x", 0.5); v.y = (float) o.optDouble("y", 0.5);
            v.scale = (float) o.optDouble("scale", 1.0); v.rotation = (float) o.optDouble("rotation", 0.0);
            v.opacity = o.optInt("opacity", 100); v.flipH = o.optBoolean("flipH", false); v.flipV = o.optBoolean("flipV", false);
            v.visible = o.optBoolean("visible", true); v.locked = o.optBoolean("locked", false);
            v.blendMode = o.optInt("blendMode", 0); v.maskShape = o.optInt("maskShape", 0); v.cornerRadius = o.optInt("cornerRadius", 0);
            v.tintColor = o.optInt("tintColor", 0xFFF3D99B); v.tintAmount = o.optInt("tintAmount", 0);
            v.borderWidth = o.optInt("borderWidth", 0); v.borderColor = o.optInt("borderColor", 0xFFF3D99B);
            v.shadowRadius = o.optInt("shadowRadius", 0); v.shadowDx = o.optInt("shadowDx", 0); v.shadowDy = o.optInt("shadowDy", 4); v.shadowColor = o.optInt("shadowColor", 0xBB000000);
            v.cropL = (float) o.optDouble("cropL", 0.0); v.cropT = (float) o.optDouble("cropT", 0.0);
            v.cropR = (float) o.optDouble("cropR", 1.0); v.cropB = (float) o.optDouble("cropB", 1.0);
            v.autoTrimBounds = o.optBoolean("autoTrimBounds", true);
            v.brightness = o.optInt("brightness", 0); v.contrast = o.optInt("contrast", 100); v.saturation = o.optInt("saturation", 100);
            v.warmth = o.optInt("warmth", 0); v.hue = o.optInt("hue", 0); v.blur = o.optInt("blur", 0);
            v.cutoutOutlineWidth = o.optInt("cutoutOutlineWidth", 0); v.cutoutOutlineColor = o.optInt("cutoutOutlineColor", 0xFFFFFFFF);
            v.bgMode = o.optInt("bgMode", 0); v.bgTolerance = o.optInt("bgTolerance", 32); v.bgFeather = o.optInt("bgFeather", 2); v.bgChoke = o.optInt("bgChoke", 0);
            v.bgKeyColor = o.optInt("bgKeyColor", 0xFF00FF00); v.bgSpill = o.optInt("bgSpill", 35); v.bgInvert = o.optBoolean("bgInvert", false);
            v.stickerColor = o.optInt("stickerColor", 0xFFF3D99B); v.stickerStrokeColor = o.optInt("stickerStrokeColor", 0xFF080A12); v.stickerStrokeWidth = o.optInt("stickerStrokeWidth", 3);
            v.videoTrimInMs = o.optLong("videoTrimInMs", 0L); v.videoDurationMs = o.optLong("videoDurationMs", 5000L);
            v.videoLoop = o.optBoolean("videoLoop", true); v.videoMuted = o.optBoolean("videoMuted", false); v.videoVolume = o.optInt("videoVolume", 100);
            v.startMs = o.optLong("startMs", 0L); v.endMs = o.optLong("endMs", Long.MAX_VALUE); v.animIn = o.optInt("animIn", 0); v.animOut = o.optInt("animOut", 0);
            JSONArray strokes = o.optJSONArray("brushStrokes");
            if (strokes != null) {
                for (int s = 0; s < strokes.length(); s++) {
                    JSONObject bso = strokes.optJSONObject(s);
                    if (bso == null) continue;
                    Ds2StudioLayers.BrushStroke bs = new Ds2StudioLayers.BrushStroke(bso.optBoolean("erase", true), (float) bso.optDouble("radiusNorm", 0.06));
                    JSONArray pts = bso.optJSONArray("pts");
                    if (pts != null) for (int k = 0; k < pts.length(); k++) bs.pts.add((float) pts.optDouble(k, 0.0));
                    v.brushStrokes.add(bs);
                }
            }
            out.add(v);
        }
    }

    private static String stripExt(String n) {
        return n != null ? n.replaceFirst("\\.[^.]+$", "") : "Untitled";
    }

    private static String readUtf8(File f) throws Exception {
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), 4 * 1024 * 1024)];
            int n = fis.read(b);
            return n > 0 ? new String(b, 0, n, StandardCharsets.UTF_8) : "";
        }
    }

    private static void writeUtf8Atomic(File dst, String content) throws Exception {
        File tmp = new File(dst.getAbsolutePath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.getFD().sync();
        }
        if (dst.exists()) dst.delete();
        tmp.renameTo(dst);
    }
}
