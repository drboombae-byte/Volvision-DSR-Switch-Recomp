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
        {"resolution", "720", "resolution: 720 = handheld mode (720p), 1080 = docked mode (1080p, heavier)"},
        {"fps", "60", "fps: frame rate cap, 30 to 60"},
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
        {"auto_capture", "0", "auto_capture: 1 = save frame captures during play (diagnostics)"},
        {"profile", "0", "profile: 1 = log where the CPU time goes (diagnostics)"},
    };

    private final LinkedHashMap<String, String> values = new LinkedHashMap<>();
    private final File file;

    Config(File file) {
        this.file = file;
        for (String[] k : KNOWN) values.put(k[0], k[1]);
        load();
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
