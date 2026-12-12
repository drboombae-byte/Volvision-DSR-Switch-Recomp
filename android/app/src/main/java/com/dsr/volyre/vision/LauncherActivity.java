package com.dsr.volyre.vision;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Volvision DSR Switch Recomp — MW3-Style 5-Tab Borderless Aurora Glass Launcher:
 *  - Left 74dp borderless glass navigation rail: Home, Settings, Controls, Studio, About.
 *  - Full Volvision Studio (Photo Studio, Video Studio, Audio Studio, Media Hub, Drafts & Export).
 *  - DS2-Style Multi-Theme Touch Controls + Fixed-Timebase 1-Euro Aim & Gyroscope Studio.
 *  - Performance Advisor, Save Importer (DRAKS0005.sl2 / .zip), Custom Vulkan Driver Installer,
 *    Diagnostics Log Exporter (.zip), and Volvision Update Channel.
 */
public class LauncherActivity extends Activity {
    private static final int TAB_HOME = 0, TAB_SETTINGS = 1, TAB_CONTROLS = 2, TAB_STUDIO = 3, TAB_ABOUT = 4;
    private static final int REQ_DRIVER = 201, REQ_GAME_DIR = 202, REQ_SAVE = 203, REQ_EXPORT_LOGS = 204;

    // Studio media picker & back-handler bridge (consumed by Volvision Studio classes)
    static final int REQ_STUDIO_PICK_IMAGE = 406, REQ_STUDIO_PICK_AUDIO = 407,
            REQ_STUDIO_PICK_VIDEO = 410, REQ_STUDIO_PICK_FILE = 412;
    private static final int REQ_STUDIO_MEDIA_PERM = 411;

    interface StudioBackHandler { boolean onBackPressed(); }
    private static final ArrayList<StudioBackHandler> sBackHandlers = new ArrayList<>();
    static void pushBackHandler(StudioBackHandler h) { if (h != null) { sBackHandlers.remove(h); sBackHandlers.add(h); } }
    static void popBackHandler(StudioBackHandler h) { sBackHandlers.remove(h); }

    private static Runnable sStudioPermCallback;
    private static Consumer<Uri> sStudioUriCallback;
    private static int sStudioUriReq = 0;

    static void pickStudioUri(Activity a, String mime, int reqCode, Consumer<Uri> cb) {
        sStudioUriCallback = cb;
        sStudioUriReq = reqCode;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        try { a.startActivityForResult(i, reqCode); }
        catch (Throwable t) { Toast.makeText(a, "No picker available", Toast.LENGTH_SHORT).show(); }
    }

    static void requestStudioPermission(Activity a, String[] perms, Runnable onDone) {
        sStudioPermCallback = onDone;
        try { a.requestPermissions(perms, REQ_STUDIO_MEDIA_PERM); }
        catch (Throwable t) { if (onDone != null) onDone.run(); }
    }

    private static boolean sColdIntroShown = false;

    private DsGlassKit k;
    private Config cfg;
    private SharedPreferences prefs;
    private LauncherMusic music;
    private DsrSettingsPage settingsPage;
    private DsrControlsPage controlsPage;

    private FrameLayout root, pageHost, overlayHost;
    private DsGlassKit.Aurora aurora;
    private LinearLayout rail;
    private Ds2BrandIntroView brandIntro;
    private Bitmap bannerBmp, logoBmp;

    private int tab = TAB_HOME;
    private boolean updateBadge = false;
    private String updateVer = "";
    private volatile boolean importingDrivers = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        DsGlassKit.immersiveLandscape(this);
        LauncherMusic.resetDuck();

        prefs = getSharedPreferences("dsr_launcher", MODE_PRIVATE);
        cfg = Config.open(this);
        Strings.setLanguage(cfg.get("ui_language"));

        k = new DsGlassKit(this);
        music = new LauncherMusic(this);
        music.setVolume(cfg.getInt("music_vol", 25));

        bannerBmp = loadAssetBitmap("dsrbanner.png");
        logoBmp = loadAssetBitmap("dsrlogo.png");

        controlsPage = new DsrControlsPage();
        settingsPage = new DsrSettingsPage(new DsrSettingsPage.Host() {
            @Override public Activity activity() { return LauncherActivity.this; }
            @Override public DsGlassKit kit() { return k; }
            @Override public Config cfg() { return cfg; }
            @Override public FrameLayout overlayHost() { return overlayHost; }
            @Override public void refresh() { showPage(); }
            @Override public void rebuildAll() { buildRail(); showPage(); }
            @Override public void musicChanged() { applyMusic(); }
            @Override public File gameDir() { return LauncherActivity.this.gameDir(); }
            @Override public boolean gameFilesFound() { return LauncherActivity.this.gameFilesFound(); }
            @Override public List<String> installedDrivers() { return LauncherActivity.this.installedDrivers(); }
            @Override public void pickGameFolder() { LauncherActivity.this.pickGameFolder(); }
            @Override public void resetGameFolder() {
                cfg.setStr("game_dir", "default");
                showPage();
            }
            @Override public void pickSaveFile() { LauncherActivity.this.pickSave(); }
            @Override public void pickDriverZip() { LauncherActivity.this.pickDriverZip(); }
            @Override public void deleteDriver(String name) {
                deleteRecursive(new File(driversDir(), name));
                if (name.equals(cfg.get("driver"))) cfg.setStr("driver", "system");
                showPage();
            }
            @Override public void exportLogsZip() { LauncherActivity.this.pickExportLogsZip(); }
            @Override public void applyPerfAdvisor() { LauncherActivity.this.runPerfAdvisor(); }
        });

        root = new FrameLayout(this);
        root.setBackgroundColor(DsGlassKit.BG);

        aurora = new DsGlassKit.Aurora(this);
        root.addView(aurora, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout shell = k.rowLayout();
        shell.setGravity(Gravity.TOP);

        rail = k.column();
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setPadding(k.dp(8), k.dp(12), k.dp(8), k.dp(12));
        rail.setBackground(k.fill(0x22080E1B, 0));
        shell.addView(rail, new LinearLayout.LayoutParams(k.dp(74), ViewGroup.LayoutParams.MATCH_PARENT));

        pageHost = new FrameLayout(this);
        pageHost.setPadding(k.dp(14), k.dp(12), k.dp(14), k.dp(12));
        shell.addView(pageHost, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));

        overlayHost = new FrameLayout(this);
        root.addView(overlayHost, new FrameLayout.LayoutParams(-1, -1));

        setContentView(root);
        buildRail();
        showPage();

        if (!sColdIntroShown && cfg.getBool("brand_intro", true)) {
            sColdIntroShown = true;
            brandIntro = new Ds2BrandIntroView(this, cfg.getBool("music", true), () -> {
                brandIntro = null;
                applyMusic();
                checkUpdates();
            });
            overlayHost.addView(brandIntro, new FrameLayout.LayoutParams(-1, -1));
        } else {
            applyMusic();
            checkUpdates();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        DsGlassKit.immersiveLandscape(this);
        cfg = Config.open(this);
        if (aurora != null) aurora.setRunning(true);
        importDroppedZips();
        if (brandIntro == null) applyMusic();
        showPage();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (aurora != null) aurora.setRunning(false);
        if (music != null) music.pause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (music != null) music.release();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) DsGlassKit.immersiveLandscape(this);
    }

    @Override
    public void onBackPressed() {
        if (!sBackHandlers.isEmpty()) {
            StudioBackHandler top = sBackHandlers.get(sBackHandlers.size() - 1);
            if (top.onBackPressed()) return;
        }
        if (overlayHost != null && overlayHost.getChildCount() > 0) {
            if (brandIntro != null && brandIntro.isShowing()) return;
            overlayHost.removeViewAt(overlayHost.getChildCount() - 1);
            return;
        }
        if (tab != TAB_HOME) {
            tab = TAB_HOME;
            buildRail();
            showPage();
            return;
        }
        super.onBackPressed();
    }

    private void applyMusic() {
        if (music == null || cfg == null) return;
        music.setVolume(cfg.getInt("music_vol", 25));
        music.setPlaying(cfg.getBool("music", true));
    }

    private void checkUpdates() {
        VolvisionUpdateChannel.checkForUpdates(this, (available, version) -> {
            updateBadge = available;
            updateVer = version != null ? version : "";
            buildRail();
            if (tab == TAB_HOME || tab == TAB_ABOUT) showPage();
        });
    }

    private Bitmap loadAssetBitmap(String name) {
        try (InputStream in = getAssets().open(name)) {
            return BitmapFactory.decodeStream(in);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void buildRail() {
        rail.removeAllViews();
        if (logoBmp != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(logoBmp);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(k.dp(40), k.dp(40));
            lp.bottomMargin = k.dp(10);
            rail.addView(iv, lp);
        }

        String[] names = {"Home", "Settings", "Controls", "Studio", "About"};
        int[] icons = {
                DsGlassKit.ICON_HOME, DsGlassKit.ICON_SETTINGS, DsGlassKit.ICON_CONTROLS,
                DsGlassKit.ICON_CAPTURES, DsGlassKit.ICON_ABOUT
        };
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            boolean active = (tab == i);
            LinearLayout item = k.column();
            item.setGravity(Gravity.CENTER);
            item.setPadding(k.dp(4), k.dp(8), k.dp(4), k.dp(8));
            item.setBackground(active ? k.fill(0x28DFC07A, 14) : k.clearState());

            DsGlassKit.Icon ic = new DsGlassKit.Icon(this, icons[i],
                    active ? DsGlassKit.GOLD_BRIGHT : DsGlassKit.DIM);
            item.addView(ic, new LinearLayout.LayoutParams(k.dp(22), k.dp(22)));

            String lblText = (i == TAB_ABOUT && updateBadge) ? "Update" : names[i];
            TextView lbl = k.text(lblText, 10f, active ? 2 : 1,
                    active ? DsGlassKit.GOLD_BRIGHT : (i == TAB_ABOUT && updateBadge ? DsGlassKit.OK : DsGlassKit.DIM));
            lbl.setGravity(Gravity.CENTER);
            lbl.setSingleLine(true);
            item.addView(lbl, k.gap(k.wrap(), 3));

            k.clickable(item, () -> {
                if (tab != idx) {
                    tab = idx;
                    buildRail();
                    showPage();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            lp.topMargin = k.dp(3);
            rail.addView(item, lp);
        }
    }

    private void showPage() {
        pageHost.removeAllViews();
        View view;
        switch (tab) {
            case TAB_SETTINGS:
                view = settingsPage.build();
                break;
            case TAB_CONTROLS:
                view = controlsPage.build(this, k, cfg, overlayHost, this::showPage);
                break;
            case TAB_STUDIO:
                view = Ds2CapturesPage.build(this, k, overlayHost, this::showPage);
                break;
            case TAB_ABOUT:
                view = buildAboutPage();
                break;
            default:
                view = buildHomePage();
                break;
        }
        pageHost.addView(view, new FrameLayout.LayoutParams(-1, -1));
    }

    // ---- HOME TAB (MW3 Aurora Glass Hero + Device Advisor) ----
    private View buildHomePage() {
        DsGlassKit.Panel hero = k.scrollPanel("Dark Souls Remastered · Volvision Edition");

        if (bannerBmp != null) {
            ImageView bv = new ImageView(this);
            bv.setImageBitmap(bannerBmp);
            bv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, k.dp(116));
            blp.bottomMargin = k.dp(10);
            hero.body.addView(bv, blp);
        }

        boolean hasAccess = Config.hasAccess(this);
        boolean ready = gameFilesFound();

        LinearLayout chips = k.rowLayout();
        chips.addView(k.chip(ready ? "GAME READY" : "GAME FILES NEEDED",
                ready ? DsGlassKit.OK : DsGlassKit.EMBER), k.wrap());
        LinearLayout.LayoutParams c2 = k.wrap();
        c2.leftMargin = k.dp(6);
        chips.addView(k.chip(cfg.getStr("fps", "30") + " FPS", DsGlassKit.GOLD_BRIGHT), c2);
        LinearLayout.LayoutParams c3 = k.wrap();
        c3.leftMargin = k.dp(6);
        String drv = cfg.getStr("driver", "system");
        chips.addView(k.chip("system".equals(drv) ? "System Vulkan" : drv, DsGlassKit.CYAN), c3);
        hero.body.addView(chips, k.match());

        if (!hasAccess) {
            hero.body.addView(k.note("Storage permission is needed to read Download/DSRNative/game/exefs/main and save captures.", 8));
            hero.body.addView(k.button("Grant Storage Access", true, this::requestAccess), k.gap(k.match(), 8));
        }

        hero.body.addView(k.button(ready ? "PLAY DARK SOULS REMASTERED" : "SELECT GAME FOLDER (exefs/main)",
                true, () -> {
                    if (ready) launchGame();
                    else pickGameFolder();
                }), k.gap(k.match(), 12));

        LinearLayout quick = k.rowLayout();
        quick.addView(k.button("Controls Studio", false, () -> {
            tab = TAB_CONTROLS; buildRail(); showPage();
        }), k.weight(1));
        LinearLayout.LayoutParams q2 = k.weight(1);
        q2.leftMargin = k.dp(8);
        quick.addView(k.button("Volvision Studio", false, () -> {
            tab = TAB_STUDIO; buildRail(); showPage();
        }), q2);
        hero.body.addView(quick, k.gap(k.match(), 8));

        if (updateBadge) {
            hero.body.addView(k.button("Update Available (" + updateVer + ") — Tap to Update", false,
                    () -> VolvisionUpdateChannel.onUpdateButton(this, (a, v) -> {
                        updateBadge = a; updateVer = v != null ? v : ""; buildRail(); showPage();
                    })), k.gap(k.match(), 8));
        }

        // Right column: Device Advisor + Quick Actions
        DsGlassKit.Panel side = k.scrollPanel("Performance Advisor & Quick Tools");
        side.body.addView(k.note(deviceProfileSummary(), 2));
        side.body.addView(k.button("One-Tap Auto-Tune for Device", true, this::runPerfAdvisor), k.gap(k.match(), 10));

        side.body.addView(k.section("Quick Setup"));
        side.body.addView(k.button("Select Game Folder", false, this::pickGameFolder), k.gap(k.match(), 6));
        side.body.addView(k.button("Import Save (DRAKS0005.sl2 / .zip)", false, this::pickSave), k.gap(k.match(), 6));
        side.body.addView(k.button("Import Custom GPU Driver (.zip)", false, this::pickDriverZip), k.gap(k.match(), 6));
        side.body.addView(k.button("Export Diagnostics Logs (.zip)", false, this::pickExportLogsZip), k.gap(k.match(), 6));

        side.body.addView(k.section("Active Profile"));
        int stIdx = Config.clamp(cfg.getInt("ctrl_style", 0), 4);
        String[] stNames = {"Android Souls Icons", "Xbox Series", "PlayStation DualSense", "Nintendo Switch"};
        side.body.addView(k.note(
                "Touch Style: " + stNames[stIdx]
                + "\nStudio Recorder: " + cfg.recSummary()
                + "\nGame Folder: " + gameDir().getAbsolutePath(), 4));

        return k.twoScrollCols(hero, side);
    }

    private String deviceProfileSummary() {
        int cores = Runtime.getRuntime().availableProcessors();
        long ramMb = 0;
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                ramMb = mi.totalMem / (1024L * 1024L);
            }
        } catch (Throwable ignored) { }
        String hw = (Build.HARDWARE + " " + Build.BOARD + " " + Build.MODEL).trim();
        boolean isMali = hw.toLowerCase(Locale.ROOT).contains("mt") || hw.toLowerCase(Locale.ROOT).contains("exynos")
                || hw.toLowerCase(Locale.ROOT).contains("tensor");
        return "Device: " + Build.MANUFACTURER + " " + Build.MODEL
                + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "Hardware: " + cores + " CPU cores · " + (ramMb > 0 ? (ramMb + " MB RAM") : "RAM n/a")
                + (isMali ? " · Mali/FIFO Guard Active" : " · Adreno/Vulkan Ready");
    }

    private void runPerfAdvisor() {
        long ramMb = 6144;
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                ramMb = mi.totalMem / (1024L * 1024L);
            }
        } catch (Throwable ignored) { }
        String soc = Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : "";
        String hw = (Build.HARDWARE + " " + Build.BOARD + " " + soc).toLowerCase(Locale.ROOT);
        boolean isQualcomm = hw.contains("qcom") || hw.contains("sm8") || hw.contains("sm7") || hw.contains("kona")
                || hw.contains("kalama") || hw.contains("pineapple") || hw.contains("cliffs");

        if (isQualcomm && ramMb >= 7500) {
            cfg.set("fps", "60");
            cfg.set("present_mode", "mailbox");
            cfg.set("tex_bias", "0.00");
            cfg.set("aniso", "4");
            cfg.set("async_pipelines", "1");
            cfg.set("record_thread", "1");
            cfg.set("fast_cores", "1");
            cfg.save();
            Toast.makeText(this, "Auto-Tuned: Flagship Adreno (60 FPS · Mailbox · 4x Aniso)", Toast.LENGTH_LONG).show();
        } else {
            cfg.set("fps", ramMb >= 6000 ? "45" : "30");
            cfg.set("present_mode", "fifo");
            cfg.set("tex_bias", "0.50");
            cfg.set("aniso", "2");
            cfg.set("async_pipelines", "1");
            cfg.set("record_thread", "1");
            cfg.set("fast_cores", "1");
            cfg.save();
            Toast.makeText(this, "Auto-Tuned: Balanced Mali/Midrange (" + cfg.get("fps") + " FPS · FIFO · Cool & Smooth)", Toast.LENGTH_LONG).show();
        }
        showPage();
    }

    // ---- ABOUT TAB (Update Channel + Clean Credits) ----
    private View buildAboutPage() {
        DsGlassKit.Panel left = k.scrollPanel("Volvision DSR Switch Recomp");
        String ver = "";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable ignored) { }
        left.body.addView(k.chip("Version " + (ver.isEmpty() ? "1.0" : ver), DsGlassKit.GOLD_BRIGHT), k.wrap());
        left.body.addView(k.note(
                "Dark Souls Remastered (Nintendo Switch) native ARM64 static recompilation runtime for Android "
                + "with Volvision Aurora Glass UI, Volvision Studio, DS2-style Touch Controls, Fixed-Timebase Aim, "
                + "and 1-Euro Hardware Gyroscope.", 8));
        left.body.addView(k.button(updateBadge ? ("Update Available (" + updateVer + ")") : "Check for Updates",
                true, () -> VolvisionUpdateChannel.onUpdateButton(this, (a, v) -> {
                    updateBadge = a; updateVer = v != null ? v : ""; buildRail(); showPage();
                })), k.gap(k.match(), 12));
        left.body.addView(k.button("Open Volvision Mods", false, () -> openUrl("https://volvisionmods.com")), k.gap(k.match(), 6));
        left.body.addView(k.button("Export Diagnostics Logs (.zip)", false, this::pickExportLogsZip), k.gap(k.match(), 6));

        DsGlassKit.Panel right = k.scrollPanel("Credits & Open Source");
        right.body.addView(k.section("Volvision Team"));
        right.body.addView(k.note(
                "Makarov jr  —  Project Lead, Native Fixes & Volvision Edition\n"
                + "Drboombae  —  UI, Controls Engineering & Optimization\n"
                + "jr.makarov  —  Volvision Studio, Packaging & Integration", 4));
        right.body.addView(k.section("Open-Source Foundations"));
        right.body.addView(k.note(
                "• DSR Native ARM64 Recompilation Runtime & NVN-to-Vulkan Backend\n"
                + "• libadrenotools (bylaws) — Custom Vulkan Driver Loading\n"
                + "• AndroidX Media3 ExoPlayer — Studio Video & Audio Timeline Preview\n"
                + "• Khronos Vulkan & SPIR-V Headers", 4));

        return k.twoScrollCols(left, right);
    }

    private void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Throwable t) { Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show(); }
    }

    // ---- LAUNCH GAME ----
    private void launchGame() {
        if (!Config.hasAccess(this)) {
            requestAccess();
            return;
        }
        if (!gameFilesFound()) {
            Toast.makeText(this, "Place exefs/main in Download/DSRNative/game or select your game folder.", Toast.LENGTH_LONG).show();
            return;
        }
        cfg.save();
        if (music != null) music.pause();
        startActivity(new Intent(this, GameActivity.class));
    }

    // ---- FILES / DRIVERS / SAVES / LOGS ----
    private File gameDir() {
        String g = cfg.get("game_dir");
        if (g.isEmpty() || g.equals("default")) return new File(Config.baseDir(this), "game");
        return new File(g);
    }

    private boolean gameFilesFound() {
        return new File(gameDir(), "exefs/main").isFile();
    }

    private File driversDir() {
        File d = new File(getFilesDir(), "drivers");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    private List<String> installedDrivers() {
        List<String> out = new ArrayList<>();
        File[] fs = driversDir().listFiles();
        if (fs != null) {
            for (File f : fs) if (f.isDirectory() && !f.getName().startsWith("_")) out.add(f.getName());
        }
        Collections.sort(out);
        return out;
    }

    private void pickGameFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        try { startActivityForResult(i, REQ_GAME_DIR); }
        catch (Throwable t) { Toast.makeText(this, "No folder picker available", Toast.LENGTH_SHORT).show(); }
    }

    private void pickSave() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, REQ_SAVE); }
        catch (Throwable t) { Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show(); }
    }

    private void pickDriverZip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, REQ_DRIVER); }
        catch (Throwable t) { Toast.makeText(this, "No file picker available", Toast.LENGTH_SHORT).show(); }
    }

    private void pickExportLogsZip() {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, "Volvision-DSR-Logs-" + stamp + ".zip");
        try { startActivityForResult(i, REQ_EXPORT_LOGS); }
        catch (Throwable t) { Toast.makeText(this, "No file saver available", Toast.LENGTH_SHORT).show(); }
    }

    private void exportLogsToUri(final Uri uri) {
        Toast.makeText(this, "Exporting logs...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            int count = 0;
            String err = null;
            try (OutputStream os = getContentResolver().openOutputStream(uri);
                 ZipOutputStream zos = new ZipOutputStream(os)) {
                File base = Config.baseDir(this);
                File settings = new File(base, "settings.txt");
                if (settings.isFile()) {
                    addFileToZip(zos, settings, "settings.txt");
                    count++;
                }
                File logsDir = new File(base, "logs");
                File[] files = logsDir.listFiles();
                if (files != null) {
                    Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    for (File f : files) {
                        if (!f.isFile()) continue;
                        // Skip massive 23MB shader dumps if > 4MB so log zips stay quick & uploadable
                        if (f.getName().endsWith(".bin") && f.length() > 4 * 1024 * 1024) continue;
                        addFileToZip(zos, f, "logs/" + f.getName());
                        count++;
                        if (count >= 14) break;
                    }
                }
            } catch (Throwable t) {
                err = t.getMessage();
            }
            final int n = count;
            final String e = err;
            runOnUiThread(() -> Toast.makeText(this,
                    e != null ? ("Log export failed: " + e) : ("Exported " + n + " log file(s)"),
                    Toast.LENGTH_LONG).show());
        }, "dsr-export-logs").start();
    }

    private static void addFileToZip(ZipOutputStream zos, File f, String entryName) throws IOException {
        zos.putNextEntry(new ZipEntry(entryName));
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = fis.read(buf)) > 0) zos.write(buf, 0, n);
        }
        zos.closeEntry();
    }

    private void importSave(final Uri uri) {
        String disp = null;
        try (Cursor cur = getContentResolver().query(uri, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int ix = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (ix >= 0) disp = cur.getString(ix);
            }
        } catch (Exception ignored) { }
        final String name = disp == null ? "" : disp.toLowerCase(Locale.ROOT);
        Toast.makeText(this, "Importing save...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String result;
            try {
                byte[] data = null;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in != null) {
                        if (name.endsWith(".zip")) {
                            ZipInputStream zin = new ZipInputStream(new BufferedInputStream(in));
                            ZipEntry e;
                            while ((e = zin.getNextEntry()) != null) {
                                if (!e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).endsWith("draks0005.sl2")) {
                                    data = readAllLimited(zin);
                                    break;
                                }
                            }
                        } else {
                            data = readAllLimited(in);
                        }
                    }
                }
                if (data == null || data.length < 1024) {
                    result = "DRAKS0005.sl2 not found or file too small";
                } else {
                    File dir = new File(Config.baseDir(this), "save/save");
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                    File dst = new File(dir, "DRAKS0005.sl2");
                    if (dst.exists()) {
                        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                        File bak = new File(dir, "DRAKS0005.sl2.bak_" + stamp);
                        try (InputStream bi = new FileInputStream(dst); FileOutputStream bo = new FileOutputStream(bak)) {
                            byte[] buf = new byte[65536];
                            int n;
                            while ((n = bi.read(buf)) > 0) bo.write(buf, 0, n);
                        }
                    }
                    File tmp = new File(dir, "DRAKS0005.sl2.tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(data); }
                    if (dst.exists() && !dst.delete()) throw new IOException("cannot replace old save");
                    if (!tmp.renameTo(dst)) throw new IOException("cannot write save");
                    result = "Save imported (" + (data.length / 1024) + " KB)";
                }
            } catch (IOException | RuntimeException e) {
                result = "Save import failed: " + e.getMessage();
            }
            final String msg = result;
            runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
        }, "import-save").start();
    }

    private void importDroppedZips() {
        if (importingDrivers || !Config.hasAccess(this)) return;
        File drop = new File(Config.baseDir(this), "drivers");
        //noinspection ResultOfMethodCallIgnored
        drop.mkdirs();
        File[] zips = drop.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".zip"));
        if (zips == null || zips.length == 0) return;
        Set<String> done = new HashSet<>(prefs.getStringSet("imported", new HashSet<>()));
        final List<File> todo = new ArrayList<>();
        for (File z : zips) if (!done.contains(z.getName() + ":" + z.length() + ":" + z.lastModified())) todo.add(z);
        if (todo.isEmpty()) return;
        importingDrivers = true;
        new Thread(() -> {
            for (File z : todo) {
                String name = null;
                try (InputStream in = new FileInputStream(z)) { name = installDriver(in, z.getName()); }
                catch (IOException ignored) { }
                done.add(z.getName() + ":" + z.length() + ":" + z.lastModified());
                final String shown = name;
                runOnUiThread(() -> Toast.makeText(this,
                        shown != null ? "Driver installed: " + shown : "Not a valid driver zip", Toast.LENGTH_SHORT).show());
            }
            prefs.edit().putStringSet("imported", done).apply();
            importingDrivers = false;
            runOnUiThread(this::showPage);
        }, "import-drivers").start();
    }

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
                    if (!out.getCanonicalPath().startsWith(tmpPath)) continue;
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
                String json = new String(readAllLimited(new FileInputStream(meta)), "UTF-8");
                if (jsonString(json, "libraryName") == null) { deleteRecursive(tmp); return null; }
                name = jsonString(json, "name");
                rootDir = meta.getParentFile();
            } else {
                File so = find(tmp, f -> f.getName().endsWith(".so") && f.getName().toLowerCase(Locale.ROOT).contains("vulkan"));
                if (so == null) { deleteRecursive(tmp); return null; }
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
            if (!rootDir.renameTo(dest)) { deleteRecursive(tmp); return null; }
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
        for (File f : fs) if (f.isFile() && t.ok(f)) return f;
        for (File f : fs) {
            if (f.isDirectory()) {
                File r = find(f, t);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static byte[] readAllLimited(InputStream in) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = is.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 64 * 1024 * 1024) throw new IOException("file too large");
            }
            return out.toByteArray();
        }
    }

    private static String jsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    @SuppressWarnings("deprecation")
    private static String treeUriToPath(Uri uri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(uri);
            int colon = docId.indexOf(':');
            if (colon < 0) return null;
            String vol = docId.substring(0, colon), rel = docId.substring(colon + 1);
            File root = "primary".equalsIgnoreCase(vol)
                    ? Environment.getExternalStorageDirectory()
                    : new File("/storage/" + vol);
            return rel.isEmpty() ? root.getPath() : new File(root, rel).getPath();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void requestAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
                catch (Exception ignored) { }
            }
        } else {
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_STUDIO_MEDIA_PERM) {
            Runnable cb = sStudioPermCallback;
            sStudioPermCallback = null;
            if (cb != null) cb.run();
            return;
        }
        cfg = Config.open(this);
        showPage();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == sStudioUriReq && sStudioUriCallback != null) {
            Consumer<Uri> cb = sStudioUriCallback;
            sStudioUriCallback = null;
            sStudioUriReq = 0;
            cb.accept((res == RESULT_OK && data != null) ? data.getData() : null);
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_GAME_DIR) {
            String path = treeUriToPath(uri);
            if (path != null) {
                File dir = new File(path);
                if (new File(dir, "main").isFile() && "exefs".equalsIgnoreCase(dir.getName()) && dir.getParentFile() != null) {
                    dir = dir.getParentFile();
                }
                cfg.setStr("game_dir", dir.getAbsolutePath());
                Toast.makeText(this, gameFilesFound() ? "Game folder set!" : "Folder saved (exefs/main not found yet)", Toast.LENGTH_LONG).show();
                showPage();
            } else {
                Toast.makeText(this, "Could not resolve folder path", Toast.LENGTH_SHORT).show();
            }
        } else if (req == REQ_SAVE) {
            importSave(uri);
        } else if (req == REQ_EXPORT_LOGS) {
            exportLogsToUri(uri);
        } else if (req == REQ_DRIVER) {
            String disp = "driver.zip";
            try (Cursor cur = getContentResolver().query(uri, null, null, null, null)) {
                if (cur != null && cur.moveToFirst()) {
                    int ix = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (ix >= 0) disp = cur.getString(ix);
                }
            } catch (Exception ignored) { }
            final String fname = disp;
            Toast.makeText(this, "Installing driver...", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String installed = null;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in != null) installed = installDriver(in, fname);
                } catch (IOException ignored) { }
                final String name = installed;
                runOnUiThread(() -> {
                    if (name != null) {
                        cfg.setStr("driver", name);
                        Toast.makeText(this, "Driver installed & selected: " + name, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "Not a valid Vulkan driver .zip", Toast.LENGTH_LONG).show();
                    }
                    showPage();
                });
            }, "pick-driver").start();
        }
    }
}
