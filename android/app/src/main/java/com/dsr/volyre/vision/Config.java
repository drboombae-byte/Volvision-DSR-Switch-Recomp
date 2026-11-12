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

/** settings.txt in Download/DSRNative: "key = value" lines, shared with the native runtime. */
final class Config {
    // key, default value, explanation written into the file
    private static final String[][] KNOWN = {
        {"resolution", "720", "resolution: always 720 (handheld mode); 1080p was removed"},
        {"fps", "30", "fps: frame rate lock, 30 to 60 (changes at once from the in-game menu)"},
        {"gamma", "1.00", "gamma: extra display gamma (1.0 = as the game draws it; 1.2 - 1.6 lifts dark areas)"},
        {"exposure", "1.37", "exposure: scene exposure before tone mapping (1.0 = as the game draws it)"},
        {"present_mode", "mailbox", "present_mode: mailbox, fifo, fifo_relaxed or immediate (falls back to fifo)"},
        {"async_pipelines", "1", "async_pipelines: 1 = compile GPU pipelines in the background, 0 = on the spot"},
        {"record_thread", "1", "record_thread: 1 = record GPU commands on a second CPU thread"},
        {"fast_cores", "1", "fast_cores: 1 = keep the game's main threads on the performance cores"},
        {"pin_render_thread", "0", "pin_render_thread: 1 = keep the render thread on the fastest core"},
        {"audio_smooth", "0", "audio_smooth: 1 = release audio buffers at a smoothed pace (experimental)"},
        {"face_buttons", "label", "face_buttons: label = A is A; position = by position (Xbox style pads)"},
        {"driver", "system", "driver: system, or the name of a custom Vulkan driver folder (Adreno GPUs only)"},
        {"game_dir", "default", "game_dir: default, or the full path of the folder that contains exefs/"},
        {"touch_controls", "1", "touch_controls: 1 = on-screen controls"},
        {"touch_opacity", "60", "touch_opacity: on-screen controls opacity in percent"},
        {"touch_scale", "100", "touch_scale: on-screen controls size in percent"},
        {"touch_auto", "1", "touch_auto: 1 = hide the on-screen controls while a physical controller is connected (touching the screen shows them again)"},
        {"touch_layout", "", "touch_layout: custom on-screen layout written by the in-game editor (empty = default); delete the value to reset"},
        {"fullscreen", "1", "fullscreen: 1 = immersive full screen, drawn under the camera cut-out; 0 = keep the system bars and the cut-out free"},
        {"quality", "custom", "quality: last graphics preset chosen in the launcher (verylow, low, medium, high, ultra, custom)"},
        {"display_mode", "stretch", "display_mode: fit = original 16:9 (never stretched), ultrawide = picture stretched into a 21:9 box, stretch = fill the screen"},
        {"present_filter", "linear", "present_filter: linear or nearest, used when the picture is scaled to the screen"},
        {"aniso", "0", "aniso: anisotropic filtering, 0 = as the game asks, 1 = off, 2 / 4 / 8 / 16 = forced"},
        {"tex_bias", "0.00", "tex_bias: texture detail, added to the mip LOD bias (1.50 very low ... 0.00 high, -0.25 ultra)"},
        {"cam_sens", "100", "cam_sens: touch camera sensitivity in percent"},
        {"cam_sens_x", "100", "cam_sens_x: touch camera horizontal sensitivity in percent (multiplies cam_sens)"},
        {"cam_sens_y", "100", "cam_sens_y: touch camera vertical sensitivity in percent (multiplies cam_sens)"},
        {"cam_smooth", "0", "cam_smooth: 1 = smooth the touch camera"},
        {"cam_invert_x", "0", "cam_invert_x: 1 = invert the horizontal touch camera"},
        {"cam_invert_y", "0", "cam_invert_y: 1 = invert the vertical touch camera"},
        {"music", "1", "music: 1 = play the launcher background music (never during the game)"},
        {"fps_counter", "1", "fps_counter: 1 = show the frame rate counter during play"},
        {"fps_pos", "tr", "fps_pos: tl, tc, tr, bl, bc, br (corner or edge of the screen)"},
        {"fps_size", "16", "fps_size: counter text size in sp"},
        {"fps_color", "bone", "fps_color: bone, white, gold, green, red, cyan"},
        {"fps_alpha", "90", "fps_alpha: counter opacity in percent"},
        {"fps_style", "bold", "fps_style: normal, bold, mono, shadow"},
        {"fps_bg", "0", "fps_bg: 1 = dark box behind the counter"},
        {"fps_interval", "500", "fps_interval: counter refresh in milliseconds"},
        {"ui_language", "auto", "ui_language: launcher / menu language: auto, en, es, fr, de, it, pt, ru, ja, ko, zh"},
        {"game_language", "en-US", "game_language: language the game asks for: en-US, ja, fr, de, it, es, es-419, ko, pt, ru, zh-CN, zh-TW (applies on the next PLAY)"},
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
        if (getInt("defaults_v", 0) < 9) {  // new defaults, applied once: full screen, stretched picture, 30 fps lock, counter on
            values.put("display_mode", "stretch");
            values.put("fps", "30");
            values.put("fps_counter", "1");
            values.put("fullscreen", "1");
            values.put("defaults_v", "9");
            save();
        }
    }

    static boolean hasAccess(Context c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return Environment.isExternalStorageManager();
        return c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    /** Same folder the native runtime uses: Download/DSRNative, or the app's own folder without file access. */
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

    static Config open(Context c) {
        return new Config(new File(baseDir(c), "settings.txt"));
    }

    String get(String key) {
        String v = values.get(key);
        return v == null ? "" : v;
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

    void set(String key, String value) {
        values.put(key, value);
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
            w.write("# DARK SOULS REMASTERED (Volyre Technologies) settings. Edited by the launcher; read at start-up.\n");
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
