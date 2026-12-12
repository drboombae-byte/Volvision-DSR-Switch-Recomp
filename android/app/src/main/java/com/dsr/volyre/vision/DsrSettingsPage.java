package com.dsr.volyre.vision;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * Volvision DSR Settings Page (MW3 4-Tab Aurora Glass Layout):
 *   0. Graphics & Display — Presets, FPS Lock, Present Mode, Display Aspect, Filter, Aniso, Mip Bias, Gamma/Exposure, Threading
 *   1. Audio & Studio     — Audio Smooth, Launcher BGM + Volume, Studio Recorder Quality/FPS/Codec/Bitrate/Audio Tap/Timer/Badge, FPS Counter
 *   2. GPU Drivers        — System Vulkan vs Custom Adreno Turnip Drivers, Import Driver ZIP, Delete Driver
 *   3. Files, Saves & Logs — Game Folder Picker (exefs/main), Import Save (DRAKS0005.sl2 / ZIP), Export Logs ZIP, UI & Game Languages
 */
final class DsrSettingsPage {
    interface Host {
        Activity activity();
        DsGlassKit kit();
        Config cfg();
        FrameLayout overlayHost();
        void refresh();
        void rebuildAll();
        void musicChanged();
        File gameDir();
        boolean gameFilesFound();
        List<String> installedDrivers();
        void pickGameFolder();
        void resetGameFolder();
        void pickSaveFile();
        void pickDriverZip();
        void deleteDriver(String name);
        void exportLogsZip();
        void applyPerfAdvisor();
    }

    private static final String[] SUB_TABS = {"Graphics & Display", "Audio & Studio", "GPU Drivers", "Files & Languages"};
    private static final String[] PRESENT_VALS = {"mailbox", "fifo", "fifo_relaxed", "immediate"};
    private static final String[] PRESENT_SHORT = {"Mailbox", "FIFO", "Relaxed", "Immediate"};
    private static final String[] PRESENT_LABELS = {
            "Mailbox (Triple-buffered · Adreno/Turnip · Mali auto-uses FIFO)",
            "FIFO (VSync · Coolest & zero-starvation on Mali)",
            "FIFO Relaxed (Lower stutter on late frames)",
            "Immediate (No VSync · Lowest latency)"
    };

    private final Host host;
    private int subTab = 0;

    DsrSettingsPage(Host host) {
        this.host = host;
    }

    void openSubTab(int idx) {
        subTab = Config.clamp(idx, SUB_TABS.length);
    }

    View build() {
        DsGlassKit k = host.kit();
        LinearLayout wrap = k.column();
        wrap.addView(k.subTabs(SUB_TABS, subTab, idx -> {
            subTab = idx;
            host.refresh();
        }), k.match());

        View body;
        if (subTab == 1) body = buildAudioStudioTab();
        else if (subTab == 2) body = buildDriversTab();
        else if (subTab == 3) body = buildFilesLangTab();
        else body = buildGraphicsTab();

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = k.dp(8);
        wrap.addView(body, lp);
        return wrap;
    }

    private static int indexOf(String[] arr, String val, int def) {
        if (val != null) {
            for (int i = 0; i < arr.length; i++) if (arr[i].equals(val)) return i;
        }
        return def;
    }

    private View buildGraphicsTab() {
        DsGlassKit k = host.kit();
        Config cfg = host.cfg();
        FrameLayout ov = host.overlayHost();

        DsGlassKit.Panel left = k.scrollPanel("Graphics & Quality");
        String match = Options.matchingPreset(cfg);
        int qIdx = match != null ? indexOf(Options.QUALITY, match, 2) : -1;
        String qShort = qIdx >= 0 ? Options.QUALITY_SHOWN[qIdx] : "CUSTOM";
        left.body.addView(k.chooserRow("Quality preset", "Applies texture detail, anisotropic filtering & scale filter",
                qShort, Options.QUALITY_SHOWN, Math.max(0, qIdx),
                () -> k.showPicker(ov, "Quality Preset", Options.QUALITY_SHOWN, Math.max(0, qIdx), i -> {
                    cfg.set("quality", Options.QUALITY[i]);
                    cfg.set("tex_bias", Options.QUALITY_BIAS[i]);
                    cfg.set("aniso", Options.QUALITY_ANISO[i]);
                    cfg.set("present_filter", i == 0 ? "nearest" : "linear");
                    cfg.save();
                    host.refresh();
                })));

        int fpsIdx = indexOf(Options.FPS, cfg.get("fps"), 0);
        left.body.addView(k.chooserRow("Frame rate lock", "30 / 45 / 60 FPS (also adjustable live in pause menu)",
                Options.FPS_SHOWN[fpsIdx], Options.FPS_SHOWN, fpsIdx,
                () -> k.showPicker(ov, "Frame Rate Lock", Options.FPS_SHOWN, fpsIdx, i -> {
                    cfg.setStr("fps", Options.FPS[i]);
                    host.refresh();
                })));

        int pmIdx = indexOf(PRESENT_VALS, cfg.get("present_mode"), 0);
        left.body.addView(k.chooserRow("Frame presentation", "Mali GPUs automatically use FIFO to prevent buffer starvation",
                PRESENT_SHORT[pmIdx], PRESENT_LABELS, pmIdx,
                () -> k.showPicker(ov, "Frame Presentation", PRESENT_LABELS, pmIdx, i -> {
                    cfg.setStr("present_mode", PRESENT_VALS[i]);
                    host.refresh();
                })));

        int dispIdx = indexOf(Options.DISPLAY, cfg.get("display_mode"), 2);
        left.body.addView(k.chooserRow("Display aspect", "Fit 16:9, 21:9 box, or Stretch to fill screen",
                Options.DISPLAY_SHOWN[dispIdx], Options.DISPLAY_SHOWN, dispIdx,
                () -> k.showPicker(ov, "Display Mode", Options.DISPLAY_SHOWN, dispIdx, i -> {
                    cfg.setStr("display_mode", Options.DISPLAY[i]);
                    host.refresh();
                })));

        int sfIdx = indexOf(Options.SCALE_FILTER, cfg.get("present_filter"), 0);
        left.body.addView(k.chooserRow("Scaling filter", "Smooth bilinear or crisp nearest-neighbor scaling",
                Options.SCALE_FILTER_SHOWN[sfIdx], Options.SCALE_FILTER_SHOWN, sfIdx,
                () -> k.showPicker(ov, "Scaling Filter", Options.SCALE_FILTER_SHOWN, sfIdx, i -> {
                    cfg.setStr("present_filter", Options.SCALE_FILTER[i]);
                    host.refresh();
                })));

        int tbIdx = indexOf(Options.TEX_BIAS, cfg.get("tex_bias"), 3);
        left.body.addView(k.chooserRow("Texture detail", "Mip LOD bias (lower uses sharper mipmaps)",
                Options.TEX_BIAS_SHOWN[tbIdx], Options.TEX_BIAS_SHOWN, tbIdx,
                () -> k.showPicker(ov, "Texture Detail", Options.TEX_BIAS_SHOWN, tbIdx, i -> {
                    cfg.setStr("tex_bias", Options.TEX_BIAS[i]);
                    host.refresh();
                })));

        int anIdx = indexOf(Options.ANISO, cfg.get("aniso"), 0);
        left.body.addView(k.chooserRow("Anisotropic filtering", "Sharper ground and wall textures at grazing angles",
                Options.ANISO_SHOWN[anIdx], Options.ANISO_SHOWN, anIdx,
                () -> k.showPicker(ov, "Anisotropic Filtering", Options.ANISO_SHOWN, anIdx, i -> {
                    cfg.setStr("aniso", Options.ANISO[i]);
                    host.refresh();
                })));

        DsGlassKit.Panel right = k.scrollPanel("Lighting & Engine Tuning");
        int expPct = Math.round(parseFloat(cfg.get("exposure"), 1.37f) * 100f);
        right.body.addView(k.stacked("Scene exposure", "100% = original Switch brightness · 137% = balanced dark areas",
                k.slider(60, 220, Math.max(60, Math.min(220, expPct)), DsGlassKit.PERCENT,
                        v -> cfg.setStr("exposure", String.format(Locale.US, "%.2f", v / 100f)))));
        int gamPct = Math.round(parseFloat(cfg.get("gamma"), 1.00f) * 100f);
        right.body.addView(k.stacked("Display gamma", "Lifts deep shadows in Tomb of the Giants / New Londo",
                k.slider(80, 180, Math.max(80, Math.min(180, gamPct)), DsGlassKit.PERCENT,
                        v -> cfg.setStr("gamma", String.format(Locale.US, "%.2f", v / 100f)))));

        right.body.addView(k.section("Performance & Threading"));
        right.body.addView(k.row("Immersive fullscreen", "Draw edge-to-edge under camera cutout",
                k.toggle(cfg.getBool("fullscreen", true), on -> cfg.setBool("fullscreen", on == 1))));
        right.body.addView(k.row("Async GPU pipelines", "Compile shaders in background (blended ghosts wait up to 120 ms)",
                k.toggle(cfg.getBool("async_pipelines", true), on -> cfg.setBool("async_pipelines", on == 1))));
        right.body.addView(k.row("Threaded GPU recording", "Record Vulkan command buffers on a dedicated thread",
                k.toggle(cfg.getBool("record_thread", true), on -> cfg.setBool("record_thread", on == 1))));
        right.body.addView(k.row("Prefer performance cores", "Keep main game threads on big CPU cores",
                k.toggle(cfg.getBool("fast_cores", true), on -> cfg.setBool("fast_cores", on == 1))));
        right.body.addView(k.row("Pin render thread", "Pin Vulkan thread to highest-clock prime core",
                k.toggle(cfg.getBool("pin_render_thread", false), on -> cfg.setBool("pin_render_thread", on == 1))));
        right.body.addView(k.button("Auto-Tune for This Device", true, host::applyPerfAdvisor), k.gap(k.match(), 8));

        return k.twoScrollCols(left, right);
    }

    private View buildAudioStudioTab() {
        DsGlassKit k = host.kit();
        Config cfg = host.cfg();
        FrameLayout ov = host.overlayHost();

        DsGlassKit.Panel left = k.scrollPanel("Audio & FPS Counter");
        left.body.addView(k.row("Launcher background music", "Plays Firelink theme in launcher (auto-ducks in Studio)",
                k.toggle(cfg.getBool("music", true), on -> {
                    cfg.setBool("music", on == 1);
                    host.musicChanged();
                })));
        left.body.addView(k.stacked("Launcher music volume", "Default low 25% so BGM stays subtle",
                k.slider(0, 100, cfg.getInt("music_vol", 25), DsGlassKit.PERCENT, v -> {
                    cfg.setInt("music_vol", v);
                    host.musicChanged();
                })));
        left.body.addView(k.row("Smoothed audio pacing", "Release FMOD audio buffers at a smoothed rate",
                k.toggle(cfg.getBool("audio_smooth", false), on -> cfg.setBool("audio_smooth", on == 1))));
        left.body.addView(k.row("Volvision cold-start intro", "Show 3-second Volvision brand splash on launch",
                k.toggle(cfg.getBool("brand_intro", true), on -> cfg.setBool("brand_intro", on == 1))));

        left.body.addView(k.section("In-Game FPS Counter"));
        left.body.addView(k.row("Show FPS counter", "Real native rendered frame counter during gameplay",
                k.toggle(cfg.getBool("fps_counter", true), on -> cfg.setBool("fps_counter", on == 1))));
        int posIdx = indexOf(Options.FPS_POS, cfg.get("fps_pos"), 2);
        left.body.addView(k.chooserRow("Counter position", null, Options.FPS_POS_SHOWN[posIdx], Options.FPS_POS_SHOWN, posIdx,
                () -> k.showPicker(ov, "FPS Counter Position", Options.FPS_POS_SHOWN, posIdx, i -> {
                    cfg.setStr("fps_pos", Options.FPS_POS[i]);
                    host.refresh();
                })));
        int colIdx = indexOf(Options.FPS_COLOR, cfg.get("fps_color"), 2);
        left.body.addView(k.chooserRow("Counter color", null, Options.FPS_COLOR_SHOWN[colIdx], Options.FPS_COLOR_SHOWN, colIdx,
                () -> k.showPicker(ov, "FPS Counter Color", Options.FPS_COLOR_SHOWN, colIdx, i -> {
                    cfg.setStr("fps_color", Options.FPS_COLOR[i]);
                    host.refresh();
                })));
        int szIdx = indexOf(Options.FPS_SIZE, cfg.get("fps_size"), 1);
        left.body.addView(k.chooserRow("Counter size", null, Options.FPS_SIZE_SHOWN[szIdx], Options.FPS_SIZE_SHOWN, szIdx,
                () -> k.showPicker(ov, "FPS Counter Size", Options.FPS_SIZE_SHOWN, szIdx, i -> {
                    cfg.setStr("fps_size", Options.FPS_SIZE[i]);
                    host.refresh();
                })));

        DsGlassKit.Panel right = k.scrollPanel("Volvision Studio Recorder");
        int rr = Config.clamp(cfg.getInt("rec_res", 0), Config.REC_RES_SHORT.length);
        right.body.addView(k.chooserRow("Recording resolution", "Preserves real aspect ratio · zero HUD in video",
                Config.REC_RES_SHORT[rr], Config.REC_RES_LABELS, rr,
                () -> k.showPicker(ov, "Recording Resolution", Config.REC_RES_LABELS, rr, i -> {
                    cfg.setInt("rec_res", i);
                    host.refresh();
                })));
        int rf = Config.clamp(cfg.getInt("rec_fps", 1), Config.REC_FPS_SHORT.length);
        right.body.addView(k.chooserRow("Recording frame rate", null,
                Config.REC_FPS_SHORT[rf], Config.REC_FPS_LABELS, rf,
                () -> k.showPicker(ov, "Recording Frame Rate", Config.REC_FPS_LABELS, rf, i -> {
                    cfg.setInt("rec_fps", i);
                    host.refresh();
                })));
        int rc = Config.clamp(cfg.getInt("rec_codec", 0), Config.REC_CODEC_SHORT.length);
        right.body.addView(k.chooserRow("Video codec", null,
                Config.REC_CODEC_SHORT[rc], Config.REC_CODEC_LABELS, rc,
                () -> k.showPicker(ov, "Video Codec", Config.REC_CODEC_LABELS, rc, i -> {
                    cfg.setInt("rec_codec", i);
                    host.refresh();
                })));
        int rb = Config.clamp(cfg.getInt("rec_bitrate", 0), Config.REC_BITRATE_SHORT.length);
        right.body.addView(k.chooserRow("Video bitrate", null,
                Config.REC_BITRATE_SHORT[rb], Config.REC_BITRATE_LABELS, rb,
                () -> k.showPicker(ov, "Video Bitrate", Config.REC_BITRATE_LABELS, rb, i -> {
                    cfg.setInt("rec_bitrate", i);
                    host.refresh();
                })));
        right.body.addView(k.row("Record internal game audio", "Direct 48 kHz native PCM tap (zero mic / zero dialog)",
                k.toggle(cfg.getBool("rec_audio", true), on -> cfg.setBool("rec_audio", on == 1))));
        int ra = Config.clamp(cfg.getInt("rec_audio_kbps", 1), Config.REC_AUD_SHORT.length);
        right.body.addView(k.chooserRow("Audio bitrate", null,
                Config.REC_AUD_SHORT[ra], Config.REC_AUD_SHORT, ra,
                () -> k.showPicker(ov, "Audio Bitrate", Config.REC_AUD_SHORT, ra, i -> {
                    cfg.setInt("rec_audio_kbps", i);
                    host.refresh();
                })));
        right.body.addView(k.stacked("Internal audio gain", null,
                k.slider(50, 150, cfg.getInt("rec_audio_gain", 100), DsGlassKit.PERCENT, v -> cfg.setInt("rec_audio_gain", v))));
        int rbg = Config.clamp(cfg.getInt("rec_badge", 0), Config.REC_BADGE_SHORT.length);
        right.body.addView(k.chooserRow("REC indicator badge", "Overlay badge during recording (never appears in saved video)",
                Config.REC_BADGE_SHORT[rbg], Config.REC_BADGE_SHORT, rbg,
                () -> k.showPicker(ov, "REC Indicator", Config.REC_BADGE_SHORT, rbg, i -> {
                    cfg.setInt("rec_badge", i);
                    host.refresh();
                })));

        return k.twoScrollCols(left, right);
    }

    private View buildDriversTab() {
        DsGlassKit k = host.kit();
        Config cfg = host.cfg();
        String active = cfg.getStr("driver", "system");

        DsGlassKit.Panel left = k.scrollPanel("Active Vulkan Driver");
        left.body.addView(driverRow(k, cfg, "System Vulkan Driver", "system", "system".equals(active), false));
        List<String> installed = host.installedDrivers();
        for (String name : installed) {
            left.body.addView(driverRow(k, cfg, name, name, name.equals(active), true));
        }
        if (installed.isEmpty()) {
            left.body.addView(k.note("No custom Vulkan drivers imported yet. System Vulkan works on all GPUs (Mali, Adreno, Xclipse).", 8));
        }

        DsGlassKit.Panel right = k.scrollPanel("Import Adreno / Turnip Driver");
        right.body.addView(k.note(
                "Custom Vulkan drivers (Mesa Turnip) apply to Qualcomm Adreno GPUs via libadrenotools. "
                + "You can import a Turnip .zip directly here, or drop driver .zip files into Download/DSRNative/drivers/.", 2));
        right.body.addView(k.button("Import Driver (.zip)", true, host::pickDriverZip), k.gap(k.match(), 12));
        right.body.addView(k.section("Mali / MediaTek Guidance"));
        right.body.addView(k.note(
                "On MediaTek / Mali GPUs, keep System Vulkan selected. Patch 1 automatically uses FIFO presentation "
                + "and 3 swapchain images to prevent Android 16 BLASTBufferQueue buffer starvation.", 4));

        return k.twoScrollCols(left, right);
    }

    private View driverRow(DsGlassKit k, Config cfg, String title, String value, boolean active, boolean removable) {
        LinearLayout r = k.rowLayout();
        r.setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(8));
        r.setBackground(active ? k.fill(0x28DFC07A, 12) : k.fill(0x12FFFFFF, 12));
        LinearLayout.LayoutParams rlp = k.match();
        rlp.topMargin = k.dp(6);
        r.setLayoutParams(rlp);

        TextView lbl = k.text(title, 13f, active ? 2 : 1, active ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.BONE);
        lbl.setSingleLine(true);
        r.addView(lbl, k.weight(1));

        if (active) {
            r.addView(k.chip("ACTIVE", DsGlassKit.OK), k.wrap());
        } else {
            TextView useBtn = k.text("Select", 12f, 2, DsGlassKit.GOLD_BRIGHT);
            useBtn.setPadding(k.dp(10), k.dp(4), k.dp(10), k.dp(4));
            k.clickable(useBtn, () -> {
                cfg.setStr("driver", value);
                host.refresh();
            });
            r.addView(useBtn, k.wrap());
        }
        if (removable) {
            TextView delBtn = k.text("Remove", 11.5f, 1, DsGlassKit.EMBER);
            delBtn.setPadding(k.dp(8), k.dp(4), k.dp(4), k.dp(4));
            k.clickable(delBtn, () -> host.deleteDriver(value));
            r.addView(delBtn, k.wrap());
        }
        k.clickable(r, () -> {
            cfg.setStr("driver", value);
            host.refresh();
        });
        return r;
    }

    private View buildFilesLangTab() {
        DsGlassKit k = host.kit();
        Config cfg = host.cfg();
        FrameLayout ov = host.overlayHost();

        DsGlassKit.Panel left = k.scrollPanel("Game Files, Saves & Logs");
        boolean ok = host.gameFilesFound();
        left.body.addView(k.chip(ok ? "READY · exefs/main detected" : "MISSING · Pick folder containing exefs/main",
                ok ? DsGlassKit.OK : DsGlassKit.EMBER), k.wrap());
        left.body.addView(k.note("Current path: " + host.gameDir().getAbsolutePath(), 6));
        left.body.addView(k.button("Select Game Folder", !ok, host::pickGameFolder), k.gap(k.match(), 10));
        if (!"default".equals(cfg.getStr("game_dir", "default"))) {
            left.body.addView(k.button("Reset to Default Folder", false, host::resetGameFolder), k.gap(k.match(), 6));
        }

        left.body.addView(k.section("Saves & Diagnostics"));
        left.body.addView(k.button("Import Save File (DRAKS0005.sl2 / .zip)", false, host::pickSaveFile), k.gap(k.match(), 6));
        left.body.addView(k.button("Export Logs (.zip)", false, host::exportLogsZip), k.gap(k.match(), 6));
        left.body.addView(k.row("Auto frame captures", "Diagnostics: capture Vulkan frames during play",
                k.toggle(cfg.getBool("auto_capture", false), on -> cfg.setBool("auto_capture", on == 1))));
        left.body.addView(k.row("CPU profiler log", "Diagnostics: log per-thread CPU hotspots",
                k.toggle(cfg.getBool("profile", false), on -> cfg.setBool("profile", on == 1))));

        DsGlassKit.Panel right = k.scrollPanel("Language & Region");
        int uiIdx = indexOf(Strings.UI, cfg.get("ui_language"), 0);
        right.body.addView(k.chooserRow("Launcher language", "Applies immediately across menus",
                Strings.UI_SHOWN[uiIdx], Strings.UI_SHOWN, uiIdx,
                () -> k.showPicker(ov, "Launcher Language", Strings.UI_SHOWN, uiIdx, i -> {
                    cfg.setStr("ui_language", Strings.UI[i]);
                    Strings.setLanguage(Strings.UI[i]);
                    host.rebuildAll();
                })));

        int gIdx = indexOf(Strings.GAME, cfg.get("game_language"), 0);
        right.body.addView(k.chooserRow("Game language", "Language requested by Dark Souls Remastered on launch",
                Strings.GAME_SHOWN[gIdx], Strings.GAME_SHOWN, gIdx,
                () -> k.showPicker(ov, "Game Language", Strings.GAME_SHOWN, gIdx, i -> {
                    cfg.setStr("game_language", Strings.GAME[i]);
                    host.refresh();
                })));

        right.body.addView(k.section("Storage Folders"));
        right.body.addView(k.note(
                "Game:   Download/DSRNative/game/\n"
                + "Saves:  Download/DSRNative/save/save/DRAKS0005.sl2\n"
                + "Studio: Download/DSRNative/captures/\n"
                + "Logs:   Download/DSRNative/logs/", 6));

        return k.twoScrollCols(left, right);
    }

    private static float parseFloat(String s, float def) {
        try { return Float.parseFloat(s.trim()); }
        catch (Throwable ignored) { return def; }
    }
}
