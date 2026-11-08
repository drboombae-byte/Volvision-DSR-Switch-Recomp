package com.dsr.volyre.vision;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Boot screen: shows the title, all settings, the driver manager and the credits. The game only starts when
 * PLAY is pressed (GameActivity, in its own process).
 */
public class LauncherActivity extends Activity {
    private static final int REQ_DRIVER = 11, REQ_FOLDER = 12;
    private static final int BONE = 0xFFD9D0BC, DIM = 0xFF8C8574, GOLD = 0xFFC9A55C, WARN = 0xFFB0604A;

    private static final String URL_SITE = "https://www.volvisionmods.com";
    private static final String URL_TELEGRAM = "https://t.me/drboombae";
    private static final String URL_YOUTUBE = "https://youtube.com/@volyre?si=Y1oPEF4IrYY1SX5z";

    private Config cfg;
    private FrameLayout root;
    private View scrim;
    private FrameLayout content;
    private Typeface serif;
    private SharedPreferences prefs;
    private int screen = 0;  // 0 = main menu
    private TextView message;
    private Bitmap logoBitmap;

    // ---------------------------------------------------------------------------------------------
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        serif = Typeface.create("serif", Typeface.NORMAL);
        cfg = Config.open(this);

        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        ImageView banner = new ImageView(this);
        banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap bg = loadAsset("dsrbanner.png", 1920, 1080);
        if (bg != null) banner.setImageBitmap(bg);
        root.addView(banner, new FrameLayout.LayoutParams(-1, -1));

        scrim = new View(this);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        content = new FrameLayout(this);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        logoBitmap = loadAsset("dsrlogo.png", 768, 768);
        hideSystemBars();
        showMain();

        // First launch: ask for file access right away (game files, settings and drivers live in Download/DSRNative).
        if (!Config.hasAccess(this) && !prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply();
            root.postDelayed(this::requestAccess, 700);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        cfg = Config.open(this);  // the storage answer may have changed where settings.txt lives
        if (screen == 0) showMain();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    public void onBackPressed() {
        if (screen != 0) showMain();
        else super.onBackPressed();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // building blocks

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView label(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(serif);
        t.setLetterSpacing(0.08f);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** Dims the view while it is pressed and runs `action` on tap. No ripple, outline or glow. */
    private void pressable(View v, Runnable action) {
        v.setOnTouchListener((view, ev) -> {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) view.setAlpha(0.55f);
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) view.setAlpha(1f);
            return false;
        });
        v.setOnClickListener(x -> action.run());
    }

    private TextView menuItem(String s, Runnable action) {
        TextView t = label(s, 22, BONE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(24), dp(9), dp(24), dp(9));
        pressable(t, action);
        return t;
    }

    private void setScreen(View v, boolean panel) {
        scrim.setBackgroundColor(panel ? 0xE0000000 : 0x66000000);
        content.removeAllViews();
        content.addView(v, new FrameLayout.LayoutParams(-1, -1));
    }

    /** A settings screen: title, rows, BACK. */
    private LinearLayout panel(String title) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(20), dp(24), dp(20), dp(24));
        TextView t = label(title, 26, BONE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(18));
        col.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return col;
    }

    private void showPanel(LinearLayout col) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(col, new ViewGroup.LayoutParams(-1, -2));
        FrameLayout wrap = new FrameLayout(this);
        wrap.addView(sv, new FrameLayout.LayoutParams(Math.min(dp(560), getResources().getDisplayMetrics().widthPixels),
                -1, Gravity.CENTER_HORIZONTAL));
        TextView back = menuItem("BACK", this::showMain);  // stays in the corner while the list scrolls
        wrap.addView(back, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
        setScreen(wrap, true);
    }

    private LinearLayout row(String name, String value, int valueColor, Runnable action) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(8), dp(11), dp(8), dp(11));
        TextView l = label(name, 15, BONE);
        r.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView v = label(value, 15, valueColor);
        v.setGravity(Gravity.END);
        v.setTag("value");
        r.addView(v, new LinearLayout.LayoutParams(-2, -2));
        if (action != null) pressable(r, action);
        return r;
    }

    private void note(LinearLayout col, String s) {
        TextView t = label(s, 12, DIM);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        col.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Tap to step through the values of one setting. */
    private void option(LinearLayout col, String name, String key, String[] vals, String[] shown) {
        final LinearLayout[] holder = new LinearLayout[1];
        holder[0] = row(name, shownValue(key, vals, shown), GOLD, () -> {
            String cur = cfg.get(key);
            int i = Arrays.asList(vals).indexOf(cur);
            i = (i + 1) % vals.length;
            cfg.set(key, vals[i]);
            cfg.save();
            ((TextView) holder[0].findViewWithTag("value")).setText(shown[i]);
        });
        col.addView(holder[0], new LinearLayout.LayoutParams(-1, -2));
    }

    private String shownValue(String key, String[] vals, String[] shown) {
        int i = Arrays.asList(vals).indexOf(cfg.get(key));
        return i >= 0 ? shown[i] : cfg.get(key).toUpperCase();
    }

    private static final String[] ONOFF = {"1", "0"}, ONOFF_SHOWN = {"ON", "OFF"};

    // ---------------------------------------------------------------------------------------------
    // screens

    private void showMain() {
        screen = 0;
        cfg = Config.open(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int side = (int) Math.min(dm.heightPixels * 0.78f, dm.widthPixels * 0.42f);
        FrameLayout left = new FrameLayout(this);
        if (logoBitmap != null) {
            ImageView logo = new ImageView(this);
            logo.setImageBitmap(logoBitmap);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            left.addView(logo, new FrameLayout.LayoutParams(side, side, Gravity.CENTER));
        } else {
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER);
            t.addView(label("DARK SOULS", 34, BONE));
            TextView sub = label("REMASTERED", 18, DIM);
            sub.setPadding(0, dp(6), 0, 0);
            t.addView(sub);
            left.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        }
        row.addView(left, new LinearLayout.LayoutParams(0, -1, 1f));

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setGravity(Gravity.CENTER);
        menu.addView(menuItem("PLAY", this::play));
        menu.addView(menuItem("GRAPHICS", this::showGraphics));
        menu.addView(menuItem("CONTROLS", this::showControls));
        menu.addView(menuItem("DRIVER", this::showDriver));
        menu.addView(menuItem("GAME FILES", this::showFiles));
        menu.addView(menuItem("CREDITS", this::showCredits));
        message = label("", 12, WARN);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dp(12), dp(10), dp(12), 0);
        menu.addView(message);
        row.addView(menu, new LinearLayout.LayoutParams(0, -1, 1f));
        setScreen(row, false);
    }

    private void showGraphics() {
        screen = 1;
        LinearLayout c = panel("GRAPHICS");
        option(c, "RESOLUTION", "resolution", new String[] {"720", "1080"}, new String[] {"720P HANDHELD", "1080P DOCKED"});
        option(c, "FRAME RATE", "fps", new String[] {"30", "45", "60"}, new String[] {"30", "45", "60"});
        option(c, "GAMMA", "gamma", new String[] {"1.00", "1.20", "1.40", "1.60"}, new String[] {"1.0", "1.2", "1.4", "1.6"});
        option(c, "EXPOSURE", "exposure", new String[] {"1.00", "1.20", "1.37", "1.60", "2.00"},
                new String[] {"1.00", "1.20", "1.37", "1.60", "2.00"});
        option(c, "FRAME PRESENTATION", "present_mode", new String[] {"mailbox", "fifo", "fifo_relaxed", "immediate"},
                new String[] {"MAILBOX", "FIFO", "FIFO RELAXED", "IMMEDIATE"});
        option(c, "ASYNC SHADER COMPILING", "async_pipelines", ONOFF, ONOFF_SHOWN);
        option(c, "THREADED RENDERING", "record_thread", ONOFF, ONOFF_SHOWN);
        option(c, "PERFORMANCE CORES", "fast_cores", ONOFF, ONOFF_SHOWN);
        option(c, "PIN RENDER THREAD", "pin_render_thread", ONOFF, ONOFF_SHOWN);
        option(c, "AUDIO SMOOTHING", "audio_smooth", ONOFF, ONOFF_SHOWN);
        note(c, "1080P runs the game in its docked mode and is much heavier. Lower the frame rate cap for a steadier "
                + "image in heavy areas. Texture flicker and stutter in new areas is normal on the first run.");
        showPanel(c);
    }

    private void showControls() {
        screen = 2;
        LinearLayout c = panel("CONTROLS");
        option(c, "TOUCH CONTROLS", "touch_controls", ONOFF, ONOFF_SHOWN);
        option(c, "OPACITY", "touch_opacity", new String[] {"30", "45", "60", "80", "100"},
                new String[] {"30%", "45%", "60%", "80%", "100%"});
        option(c, "SIZE", "touch_scale", new String[] {"80", "100", "115", "130"}, new String[] {"80%", "100%", "115%", "130%"});
        option(c, "CONTROLLER A / B", "face_buttons", new String[] {"label", "position"}, new String[] {"BY LABEL", "BY POSITION"});
        note(c, "Drag on empty screen space to move the camera. A physical controller works at the same time. "
                + "If A and B feel swapped on your controller, switch CONTROLLER A / B to BY POSITION.");
        showPanel(c);
    }

    // ---- drivers ---------------------------------------------------------------------------------

    private File driversDir() {
        File d = new File(getFilesDir(), "drivers");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    private List<String> installedDrivers() {
        List<String> out = new ArrayList<>();
        File[] fs = driversDir().listFiles();
        if (fs != null)
            for (File f : fs)
                if (f.isDirectory() && !f.getName().startsWith("_") && new File(f, "meta.json").isFile()) out.add(f.getName());
        java.util.Collections.sort(out);
        return out;
    }

    private void showDriver() {
        screen = 3;
        importDroppedZips();
        LinearLayout c = panel("DRIVER");
        final String active = cfg.get("driver");
        c.addView(driverRow("SYSTEM DEFAULT", "system", active.equals("system") || active.isEmpty()),
                new LinearLayout.LayoutParams(-1, -2));
        for (String d : installedDrivers())
            c.addView(driverRow(d.toUpperCase(), d, d.equals(active)), new LinearLayout.LayoutParams(-1, -2));
        LinearLayout imp = row("IMPORT DRIVER (.ZIP)", "", GOLD, this::pickDriverZip);
        c.addView(imp, new LinearLayout.LayoutParams(-1, -2));
        note(c, "Custom Vulkan drivers (for example Turnip builds) work on Qualcomm Adreno GPUs only. Import a driver "
                + "zip here, or drop the zip into Download/DSRNative/drivers and open this screen. Hold a driver to delete "
                + "it. If a driver fails to load, the game falls back to the system driver.");
        showPanel(c);
    }

    private View driverRow(String shown, String name, boolean isActive) {
        LinearLayout r = row(shown, isActive ? "SELECTED" : "", GOLD, () -> {
            cfg.set("driver", name);
            cfg.save();
            showDriver();
        });
        ((TextView) r.getChildAt(0)).setTextColor(isActive ? GOLD : BONE);
        if (!name.equals("system"))
            r.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                        .setMessage("Delete driver " + name + "?")
                        .setPositiveButton("DELETE", (d, i) -> {
                            deleteRecursive(new File(driversDir(), name));
                            if (name.equals(cfg.get("driver"))) {
                                cfg.set("driver", "system");
                                cfg.save();
                            }
                            showDriver();
                        })
                        .setNegativeButton("CANCEL", null)
                        .show();
                return true;
            });
        return r;
    }

    private void pickDriverZip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_DRIVER);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show();
        }
    }

    /** Zips dropped into Download/DSRNative/drivers are installed once. */
    private volatile boolean importing = false;

    private void importDroppedZips() {
        if (importing || !Config.hasAccess(this)) return;
        File drop = new File(Config.baseDir(this), "drivers");
        //noinspection ResultOfMethodCallIgnored
        drop.mkdirs();
        File[] zips = drop.listFiles((d, n) -> n.toLowerCase().endsWith(".zip"));
        if (zips == null || zips.length == 0) return;
        Set<String> done = new HashSet<>(prefs.getStringSet("imported", new HashSet<>()));
        final List<File> todo = new ArrayList<>();
        for (File z : zips) if (!done.contains(z.getName() + ":" + z.length() + ":" + z.lastModified())) todo.add(z);
        if (todo.isEmpty()) return;
        importing = true;
        new Thread(() -> {
            for (File z : todo) {
                String name = null;
                try (InputStream in = new FileInputStream(z)) {
                    name = installDriver(in, z.getName());
                } catch (IOException ignored) {
                }
                done.add(z.getName() + ":" + z.length() + ":" + z.lastModified());
                final String shown = name;
                runOnUiThread(() -> Toast.makeText(this, shown != null ? "Driver installed: " + shown
                        : "Not a valid driver zip", Toast.LENGTH_SHORT).show());
            }
            prefs.edit().putStringSet("imported", done).apply();
            importing = false;
            runOnUiThread(() -> {
                if (screen == 3) showDriver();
            });
        }).start();
    }

    /** Unpacks a driver zip (meta.json + the driver .so) into <files>/drivers/<name>. Returns the name or null. */
    private String installDriver(InputStream raw, String displayName) {
        File base = driversDir();
        File tmp = new File(base, "_tmp");
        deleteRecursive(tmp);
        if (!tmp.mkdirs()) return null;
        try {
            String tmpPath = tmp.getCanonicalPath() + File.separator;
            try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(raw))) {
                ZipEntry e;
                byte[] buf = new byte[1 << 16];
                while ((e = z.getNextEntry()) != null) {
                    if (e.isDirectory()) continue;
                    File out = new File(tmp, e.getName());
                    if (!out.getCanonicalPath().startsWith(tmpPath)) continue;  // no path tricks
                    //noinspection ResultOfMethodCallIgnored
                    out.getParentFile().mkdirs();
                    try (FileOutputStream fo = new FileOutputStream(out)) {
                        int n;
                        while ((n = z.read(buf)) > 0) fo.write(buf, 0, n);
                    }
                }
            }
            File meta = find(tmp, f -> f.getName().equals("meta.json"));
            File rootDir;
            String name = null;
            if (meta != null) {
                String json = new String(readAll(new FileInputStream(meta)), "UTF-8");
                if (jsonString(json, "libraryName") == null) {
                    deleteRecursive(tmp);
                    return null;
                }
                name = jsonString(json, "name");
                rootDir = meta.getParentFile();
            } else {
                File so = find(tmp, f -> f.getName().endsWith(".so") && f.getName().toLowerCase().contains("vulkan"));
                if (so == null) {
                    deleteRecursive(tmp);
                    return null;
                }
                rootDir = so.getParentFile();
                try (FileOutputStream fo = new FileOutputStream(new File(rootDir, "meta.json"))) {
                    fo.write(("{\"libraryName\":\"" + so.getName() + "\"}").getBytes("UTF-8"));
                }
            }
            if (name == null || name.trim().isEmpty()) {
                name = displayName == null ? "driver" : displayName.replaceAll("(?i)\\.zip$", "");
            }
            name = name.replaceAll("[^A-Za-z0-9._-]", "_");
            if (name.startsWith("_") || name.startsWith(".")) name = "d" + name;
            File dest = new File(base, name);
            deleteRecursive(dest);
            if (!rootDir.renameTo(dest)) {
                deleteRecursive(tmp);
                return null;
            }
            deleteRecursive(tmp);
            return name;
        } catch (IOException ex) {
            deleteRecursive(tmp);
            return null;
        }
    }

    private interface FileTest { boolean ok(File f); }

    private File find(File dir, FileTest t) {
        File[] fs = dir.listFiles();
        if (fs == null) return null;
        for (File f : fs) {
            if (f.isFile() && t.ok(f)) return f;
        }
        for (File f : fs) {
            if (f.isDirectory()) {
                File r = find(f, t);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static String jsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 14];
            int n;
            while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        }
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    // ---- game files --------------------------------------------------------------------------------

    private File gameDir() {
        String g = cfg.get("game_dir");
        if (!g.isEmpty() && !g.equals("default")) return new File(g);
        return new File(Config.baseDir(this), "game");
    }

    private boolean gameFilesFound() {
        return new File(gameDir(), "exefs/main").isFile();
    }

    private void showFiles() {
        screen = 4;
        LinearLayout c = panel("GAME FILES");
        boolean ok = gameFilesFound();
        c.addView(row("STATUS", ok ? "FOUND" : "NOT FOUND", ok ? GOLD : WARN, null), new LinearLayout.LayoutParams(-1, -2));
        note(c, gameDir().getPath());
        c.addView(row("SELECT GAME FOLDER", "", GOLD, () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            try {
                startActivityForResult(i, REQ_FOLDER);
            } catch (Exception e) {
                Toast.makeText(this, "No folder picker available", Toast.LENGTH_SHORT).show();
            }
        }), new LinearLayout.LayoutParams(-1, -2));
        c.addView(row("USE DEFAULT FOLDER", "", GOLD, () -> {
            cfg.set("game_dir", "default");
            cfg.save();
            showFiles();
        }), new LinearLayout.LayoutParams(-1, -2));
        if (!Config.hasAccess(this))
            c.addView(row("ALLOW FILE ACCESS", "", WARN, this::requestAccess), new LinearLayout.LayoutParams(-1, -2));
        note(c, "Dark Souls: Remastered for Nintendo Switch, version 1.0.0, extracted from your own copy. The folder must "
                + "contain exefs/main together with the romfs files (dvdbnd0.bdt and the others) and the movww / movjp "
                + "folders. Saves, settings and logs are kept in Download/DSRNative.");
        showPanel(c);
    }

    private static String treeUriToPath(Uri uri) {
        try {
            String id = DocumentsContract.getTreeDocumentId(uri);  // "primary:Games/DSR" or "1A2B-3C4D:Games"
            int colon = id.indexOf(':');
            String vol = colon < 0 ? id : id.substring(0, colon);
            String rest = colon < 0 ? "" : id.substring(colon + 1);
            String basePath = vol.equals("primary") ? "/storage/emulated/0" : "/storage/" + vol;
            return rest.isEmpty() ? basePath : basePath + "/" + rest;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_FOLDER) {
            String p = treeUriToPath(uri);
            if (p == null) {
                Toast.makeText(this, "Could not read that folder", Toast.LENGTH_SHORT).show();
                return;
            }
            cfg.set("game_dir", p);
            cfg.save();
            if (screen == 4) showFiles();
        } else if (req == REQ_DRIVER) {
            String disp = null;
            try (Cursor cur = getContentResolver().query(uri, null, null, null, null)) {
                if (cur != null && cur.moveToFirst()) {
                    int ix = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (ix >= 0) disp = cur.getString(ix);
                }
            } catch (Exception ignored) {
            }
            final String displayName = disp;
            Toast.makeText(this, "Installing driver...", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String name = null;
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in != null) name = installDriver(in, displayName);
                } catch (IOException ignored) {
                }
                final String shown = name;
                runOnUiThread(() -> {
                    Toast.makeText(this, shown != null ? "Driver installed: " + shown : "Not a valid driver zip",
                            Toast.LENGTH_SHORT).show();
                    if (shown != null) {
                        cfg.set("driver", shown);
                        cfg.save();
                    }
                    if (screen == 3) showDriver();
                });
            }).start();
        }
    }

    // ---- credits ----------------------------------------------------------------------------------

    private void showCredits() {
        screen = 5;
        LinearLayout c = panel("DARK SOULS REMASTERED");
        TextView a = label("ANDROID PORT", 12, DIM);
        a.setGravity(Gravity.CENTER);
        c.addView(a, new LinearLayout.LayoutParams(-1, -2));
        TextView b = label("VLADMIRMAKAROV", 20, BONE);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(8), 0, 0);
        c.addView(b, new LinearLayout.LayoutParams(-1, -2));
        TextView d = label("VOLYRE TECHNOLOGIES", 20, BONE);
        d.setGravity(Gravity.CENTER);
        d.setPadding(0, dp(6), 0, dp(14));
        c.addView(d, new LinearLayout.LayoutParams(-1, -2));
        c.addView(row("WEBSITE", "www.volvisionmods.com", GOLD, () -> open(URL_SITE)), new LinearLayout.LayoutParams(-1, -2));
        c.addView(row("TELEGRAM", "t.me/drboombae", GOLD, () -> open(URL_TELEGRAM)), new LinearLayout.LayoutParams(-1, -2));
        c.addView(row("YOUTUBE", "youtube.com/@volyre", GOLD, () -> open(URL_YOUTUBE)), new LinearLayout.LayoutParams(-1, -2));
        note(c, "No game files are included. You need your own legal copy of Dark Souls: Remastered for Nintendo Switch. "
                + "Dark Souls is a trademark of FromSoftware and Bandai Namco Entertainment. This project is not affiliated "
                + "with or endorsed by them.");
        showPanel(c);
    }

    private void open(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show();
        }
    }

    // ---- play -------------------------------------------------------------------------------------

    private void requestAccess() {
        if (Config.hasAccess(this)) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (Exception ignored) {
                }
            }
        } else {
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        cfg = Config.open(this);
        if (screen == 0) showMain();
    }

    private void play() {
        if (!Config.hasAccess(this)) {
            message.setText("FILE ACCESS IS NEEDED TO READ THE GAME");
            requestAccess();
            return;
        }
        cfg = Config.open(this);
        if (!gameFilesFound()) {
            message.setText("GAME FILES NOT FOUND");
            showFiles();
            return;
        }
        cfg.save();
        Intent i = new Intent(this, GameActivity.class);
        i.putExtra("touch", cfg.getBool("touch_controls"));
        i.putExtra("opacity", cfg.getInt("touch_opacity", 60));
        i.putExtra("scale", cfg.getInt("touch_scale", 100));
        startActivity(i);
    }

    // ---- images -----------------------------------------------------------------------------------

    private Bitmap loadAsset(String name, int maxW, int maxH) {
        try {
            byte[] data = readAll(getAssets().open(name));
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= maxW && o.outHeight / (sample * 2) >= maxH) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (IOException e) {
            return null;
        }
    }
}
