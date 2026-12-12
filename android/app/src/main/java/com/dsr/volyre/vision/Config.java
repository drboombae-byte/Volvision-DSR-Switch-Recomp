package com.dsr.volyre.vision;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** settings.txt in Download/DSRNative: "key = value" lines, shared with the native runtime and Volvision Studio. */
final class Config {
    static final String[] REC_RES_SHORT = {"Match Game", "480p", "720p", "1080p", "Native"};
    static final String[] REC_RES_LABELS = {
            "Match Game Resolution (Real aspect · Recommended)",
            "480p Real Aspect (~1-2% FPS impact)",
            "720p Real Aspect (~2-4% FPS impact)",
            "1080p Real Aspect (~6-9% FPS impact)",
            "Native Display Resolution (Full screen size)"
    };
    static final int[] REC_H_TARGET = {-1, 480, 720, 1080, 0};

    static final String[] REC_FPS_SHORT = {"24 fps", "30 fps", "60 fps"};
    static final String[] REC_FPS_LABELS = {
            "24 fps (Cinema · lightest)",
            "30 fps (Balanced · recommended)",
            "60 fps (Ultra smooth · +3% encoder load)"
    };
    static final int[] REC_FPS_VAL = {24, 30, 60};

    static final String[] REC_CODEC_SHORT = {"H.264", "H.265"};
    static final String[] REC_CODEC_LABELS = {"H.264 (AVC · fastest & universal)", "H.265 (HEVC · smaller files)"};

    static final String[] REC_BITRATE_SHORT = {"Auto", "4 Mbps", "8 Mbps", "14 Mbps", "20 Mbps"};
    static final int[] REC_BITRATE_VAL = {0, 4_000_000, 8_000_000, 14_000_000, 20_000_000};
    static final String[] REC_BITRATE_LABELS = {"Auto (Matches preset)", "4 Mbps (Small)", "8 Mbps (Balanced)", "14 Mbps (Sharp)", "20 Mbps (Master)"};

    static final String[] REC_AUD_SHORT = {"128 kbps", "160 kbps", "192 kbps", "256 kbps"};
    static final int[] REC_AUD_VAL = {128_000, 160_000, 192_000, 256_000};

    static final String[] REC_TIMER_SHORT = {"Instant", "3 sec", "5 sec"};
    static final int[] REC_TIMER_VAL = {0, 3, 5};

    static final String[] REC_BADGE_SHORT = {"Top-Right", "Top-Left", "Red Dot", "Hidden"};

    private static final String[][] KNOWN = {
        {"resolution", "720", "resolution: always 720 (handheld mode)"},
        {"fps", "30", "fps: frame rate lock, 30 to 60 (changes at once from the in-game menu)"},
        {"gamma", "1.00", "gamma: extra display gamma (1.0 = as the game draws it; 1.2 - 1.6 lifts dark areas)"},
        {"exposure", "1.37", "exposure: scene exposure before tone mapping (1.0 = as the game draws it)"},
        {"present_mode", "mailbox", "present_mode: mailbox, fifo, fifo_relaxed or immediate (Mali auto-uses fifo)"},
        {"async_pipelines", "1", "async_pipelines: 1 = compile GPU pipelines in the background, 0 = on the spot"},
        {"record_thread", "1", "record_thread: 1 = record GPU commands on a second CPU thread"},
        {"fast_cores", "1", "fast_cores: 1 = keep the game's main threads on the performance cores"},
        {"pin_render_thread", "0", "pin_render_thread: 1 = keep the render thread on the fastest core"},
        {"audio_smooth", "0", "audio_smooth: 1 = release audio buffers at a smoothed pace"},
        {"face_buttons", "label", "face_buttons: label = A is A; position = by position (Xbox style pads)"},
        {"driver", "system", "driver: system, or the name of a custom Vulkan driver folder (Adreno GPUs only)"},
        {"game_dir", "default", "game_dir: default, or the full path of the folder that contains exefs/"},
        {"touch_controls", "1", "touch_controls: 1 = on-screen controls"},
        {"touch_opacity", "74", "touch_opacity: on-screen controls opacity in percent"},
        {"touch_scale", "100", "touch_scale: on-screen controls size in percent"},
        {"touch_auto", "1", "touch_auto: 1 = hide on-screen controls while a physical controller is connected"},
        {"touch_layout", "", "touch_layout: legacy on-screen layout"},
        {"ctrl_style", "0", "ctrl_style: 0 = Android Souls Icons, 1 = Xbox Series, 2 = PlayStation DualSense, 3 = Nintendo Switch"},
        {"ctrl_action_labels", "1", "ctrl_action_labels: 1 = show full action labels below buttons"},
        {"ctrl_colored", "1", "ctrl_colored: 1 = colored Xbox/PlayStation/Switch button accents"},
        {"ctrl_btn_badges", "1", "ctrl_btn_badges: 1 = show small button badges on Android action icons"},
        {"floating_stick", "1", "floating_stick: 1 = left joystick centers under your thumb"},
        {"touch_haptics", "0", "touch_haptics: 1 = subtle vibration on touch button tap"},
        {"touch_layout_android", "", "touch_layout_android: custom grouped touch layout for Android Icons style"},
        {"touch_layout_pad", "", "touch_layout_pad: custom grouped touch layout for Xbox/PlayStation/Switch styles"},
        {"fullscreen", "1", "fullscreen: 1 = immersive full screen under display cut-out"},
        {"quality", "custom", "quality: graphics preset (verylow, low, medium, high, ultra, custom)"},
        {"display_mode", "stretch", "display_mode: fit = original 16:9, ultrawide = 21:9, stretch = fill screen"},
        {"present_filter", "linear", "present_filter: linear or nearest scaling filter"},
        {"aniso", "0", "aniso: anisotropic filtering (0 = game, 1 = off, 2/4/8/16 = forced)"},
        {"tex_bias", "0.00", "tex_bias: texture mip LOD bias (1.50 very low ... 0.00 high, -0.25 ultra)"},
        {"cam_sens", "140", "cam_sens: touch camera sensitivity in percent (50-400)"},
        {"cam_sens_x", "100", "cam_sens_x: horizontal sensitivity multiplier in percent"},
        {"cam_sens_y", "90", "cam_sens_y: vertical sensitivity multiplier in percent"},
        {"cam_deadzone", "22", "cam_deadzone: camera deadzone compensation in percent (10-35)"},
        {"cam_curve", "1", "cam_curve: 0 = Linear, 1 = Precision (recommended), 2 = Dynamic"},
        {"cam_filter", "1", "cam_filter: 1 = 1-Euro adaptive anti-spike velocity filter (fixes random high/low speed)"},
        {"cam_smooth", "1", "cam_smooth: 1 = frame-interpolated smooth camera glide"},
        {"cam_smooth_strength", "45", "cam_smooth_strength: camera glide smoothing strength (10-85)"},
        {"cam_invert_x", "0", "cam_invert_x: 1 = invert horizontal touch camera"},
        {"cam_invert_y", "0", "cam_invert_y: 1 = invert vertical touch camera"},
        {"gyro_mode", "0", "gyro_mode: 0 = Off, 1 = Always On, 2 = While Guarding/Aiming (L/ZL)"},
        {"gyro_sens_x", "100", "gyro_sens_x: gyroscope horizontal sensitivity in percent"},
        {"gyro_sens_y", "85", "gyro_sens_y: gyroscope vertical sensitivity in percent"},
        {"gyro_invert_x", "0", "gyro_invert_x: 1 = invert gyroscope horizontal axis"},
        {"gyro_invert_y", "0", "gyro_invert_y: 1 = invert gyroscope vertical axis"},
        {"music", "1", "music: 1 = play launcher background music (never during gameplay)"},
        {"music_vol", "25", "music_vol: launcher background music volume (0-100, default low 25%)"},
        {"brand_intro", "1", "brand_intro: 1 = show Volvision brand intro on cold start"},
        {"rec_res", "0", "rec_res: Studio recorder resolution (0=Match Game, 1=480p, 2=720p, 3=1080p, 4=Native)"},
        {"rec_fps", "1", "rec_fps: Studio recorder fps index (0=24, 1=30, 2=60)"},
        {"rec_codec", "0", "rec_codec: Studio recorder codec (0=H.264, 1=H.265)"},
        {"rec_bitrate", "0", "rec_bitrate: Studio recorder bitrate preset index"},
        {"rec_audio", "1", "rec_audio: 1 = capture pure internal game audio via native tap"},
        {"rec_audio_kbps", "1", "rec_audio_kbps: Studio audio bitrate index (0=128k, 1=160k, 2=192k, 3=256k)"},
        {"rec_audio_gain", "100", "rec_audio_gain: Studio internal audio gain in percent (50-150)"},
        {"rec_timer", "0", "rec_timer: Studio recording countdown (0=Instant, 1=3s, 2=5s)"},
        {"rec_badge", "0", "rec_badge: Studio REC indicator position (0=Top-Right, 1=Top-Left, 2=Dot, 3=Hidden)"},
        {"fps_counter", "1", "fps_counter: 1 = show the frame rate counter during play"},
        {"fps_pos", "tr", "fps_pos: tl, tc, tr, bl, bc, br"},
        {"fps_size", "16", "fps_size: counter text size in sp"},
        {"fps_color", "gold", "fps_color: bone, white, gold, green, red, cyan"},
        {"fps_alpha", "90", "fps_alpha: counter opacity in percent"},
        {"fps_style", "bold", "fps_style: normal, bold, mono, shadow"},
        {"fps_bg", "0", "fps_bg: 1 = dark box behind the counter"},
        {"fps_interval", "500", "fps_interval: counter refresh in milliseconds"},
        {"ui_language", "auto", "ui_language: launcher / menu language"},
        {"game_language", "en-US", "game_language: language the game asks for"},
        {"defaults_v", "0", "defaults_v: settings version (internal)"},
        {"auto_capture", "0", "auto_capture: 1 = save frame captures during play (diagnostics)"},
        {"profile", "0", "profile: 1 = log where the CPU time goes (diagnostics)"},
    };

    private final LinkedHashMap<String, String> values = new LinkedHashMap<>();
    private final File file;

    Config(File file) {
        this.file = file;
        for (String[] k : KNOWN) values.put(k[0], k[1]);
        load();
        int dv = getInt("defaults_v", 0);
        if (dv < 10) {
            if (dv < 9) {
                values.put("display_mode", "stretch");
                values.put("fps", "30");
                values.put("fps_counter", "1");
                values.put("fullscreen", "1");
            }
            values.put("cam_filter", "1");
            values.put("cam_smooth", "1");
            values.put("cam_curve", "1");
            values.put("music_vol", "25");
            values.put("defaults_v", "10");
            save();
        }
    }

    static boolean hasAccess(Context c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return Environment.isExternalStorageManager();
        return c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    static File baseDir(Context c) {
        if (hasAccess(c)) {
            File d = new File(Environment.getExternalStorageDirectory(), "Download/DSRNative");
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
            if (d.isDirectory() && d.canWrite()) return d;
        }
        File d = c.getExternalFilesDir(null);
        return d != null ? d : c.getFilesDir();
    }

    static File capturesDir(Context c) {
        File d = new File(baseDir(c), "captures");
        if (!d.isDirectory()) //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        return d;
    }

    static File logsDir(Context c) {
        File d = new File(baseDir(c), "logs");
        if (!d.isDirectory()) //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        return d;
    }

    static Config open(Context c) {
        return new Config(new File(baseDir(c), "settings.txt"));
    }

    static int clamp(int v, int n) {
        return n <= 0 ? 0 : Math.max(0, Math.min(n - 1, v));
    }

    static int[] computeRealCaptureSize(int surfaceW, int surfaceH, Config cfg, boolean forVideoEncoder) {
        int sw = Math.max(320, surfaceW);
        int sh = Math.max(240, surfaceH);
        float aspect = sw / (float) sh;
        int targetH;
        if (forVideoEncoder) {
            int rIdx = clamp(cfg.getInt("rec_res", 0), REC_H_TARGET.length);
            int modeH = REC_H_TARGET[rIdx];
            if (modeH < 0) targetH = Math.min(sh, 720);
            else if (modeH == 0) targetH = sh;
            else targetH = Math.min(sh, modeH);
        } else {
            targetH = sh;
        }
        int align = forVideoEncoder ? 16 : 2;
        int outH = Math.max(240, (targetH / align) * align);
        int outW = Math.max(320, (Math.round(outH * aspect) / align) * align);
        if (outW > sw) outW = Math.max(320, (sw / align) * align);
        if (outH > sh) outH = Math.max(240, (sh / align) * align);
        return new int[] {outW, outH};
    }

    String get(String key) {
        String v = values.get(key);
        return v == null ? "" : v;
    }

    String getStr(String key, String def) {
        String v = values.get(key);
        return (v == null || v.isEmpty()) ? def : v;
    }

    int getInt(String key, int def) {
        try {
            return Integer.parseInt(get(key).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    boolean getBool(String key) {
        return getInt(key, 0) != 0;
    }

    boolean getBool(String key, boolean def) {
        String v = values.get(key);
        if (v == null || v.trim().isEmpty()) return def;
        return getInt(key, def ? 1 : 0) != 0;
    }

    void set(String key, String value) {
        values.put(key, value == null ? "" : value);
    }

    void setStr(String key, String value) {
        set(key, value);
        save();
    }

    void setInt(String key, int value) {
        set(key, Integer.toString(value));
        save();
    }

    void setBool(String key, boolean value) {
        set(key, value ? "1" : "0");
        save();
    }

    String recSummary() {
        int r = clamp(getInt("rec_res", 0), REC_RES_SHORT.length);
        int f = clamp(getInt("rec_fps", 1), REC_FPS_SHORT.length);
        return REC_RES_SHORT[r] + " · " + REC_FPS_SHORT[f] + (getBool("rec_audio", true) ? " · Audio" : " · Mute");
    }

    private void load() {
        if (!file.isFile()) return;
        try (BufferedReader r = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                values.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        } catch (IOException ignored) {
        }
    }

    boolean save() {
        File dir = file.getParentFile();
        if (dir != null) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        try (FileWriter w = new FileWriter(file, false)) {
            w.write("# DARK SOULS REMASTERED (Volvision Edition) settings. Edited by the launcher; read at start-up.\n");
            for (String[] k : KNOWN) {
                w.write("# " + k[2] + "\n");
                w.write(k[0] + " = " + get(k[0]) + "\n");
            }
            for (Map.Entry<String, String> e : values.entrySet()) {
                boolean known = false;
                for (String[] k : KNOWN) if (k[0].equals(e.getKey())) known = true;
                if (!known) w.write(e.getKey() + " = " + e.getValue() + "\n");
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
