package com.dsr.volyre.vision;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Volvision in-app update channel. Asks the Volvision update API for the newest version once per app start, in the
 * background, and offers "Update Now" (the store page opens in the browser) when it is newer than this build.
 * It never blocks the launcher: being offline, a slow server or a bad answer just means no dialog.
 */
final class VolvisionUpdateChannel {
    private VolvisionUpdateChannel() {}

    private static final String APP_ID = "nVD50RFu8qQIYU3gBhAj";
    private static final String STORE_URL = "https://volvisionmods.com/game/" + APP_ID;
    private static final String API_URL = "https://volvision-api.syprusseal2.workers.dev/api/update-check?appId=" + APP_ID;
    private static final int MAX_RESPONSE = 64 * 1024;

    private static boolean sChecked = false;  // once per app start

    /** Checks with this build's own versionName ("1.0.<build number>"). */
    static void checkForUpdates(Activity activity) {
        String v = "";
        try {
            v = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
        }
        checkForUpdates(activity, v);
    }

    static void checkForUpdates(final Activity activity, final String currentVersion) {
        synchronized (VolvisionUpdateChannel.class) {
            if (sChecked) return;
            sChecked = true;
        }
        final Thread t = new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(API_URL).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(7000);
                conn.setReadTimeout(7000);
                if (conn.getResponseCode() != 200) return;
                final String body = readLimited(conn.getInputStream());
                JSONObject json = new JSONObject(body);
                final String latest = json.optString("latestVersion", "");  // no version in the answer = no dialog
                final String whatsNew = json.optString("whatsNew", "New features, performance enhancements, and bug fixes.");
                final String url = safeStoreUrl(json.optString("storeUrl", STORE_URL));
                if (isNewerVersion(latest, currentVersion)) {
                    new Handler(Looper.getMainLooper()).post(() -> showUpdateDialog(activity, latest, whatsNew, url));
                }
            } catch (Exception ignored) {
                // offline, timeout, bad JSON: stay silent
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "volvision-update");
        t.setDaemon(true);
        t.start();
    }

    private static String readLimited(InputStream in) throws java.io.IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_RESPONSE) throw new java.io.IOException("answer too large");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** The link comes from the network: only https links to volvisionmods.com are opened, anything else falls back. */
    private static String safeStoreUrl(String candidate) {
        try {
            Uri u = Uri.parse(candidate);
            String host = u.getHost();
            if ("https".equals(u.getScheme()) && host != null
                    && (host.equals("volvisionmods.com") || host.endsWith(".volvisionmods.com"))) return candidate;
        } catch (RuntimeException ignored) {
        }
        return STORE_URL;
    }

    private static void showUpdateDialog(final Activity activity, String newVersion, String whatsNew, final String url) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            new AlertDialog.Builder(activity, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                    .setTitle("Update Available (v" + newVersion + ")")
                    .setMessage(whatsNew + "\n\nTap Update Now to download the new version from Volvision.")
                    .setCancelable(true)
                    .setPositiveButton("Update Now", (d, w) -> {
                        try {
                            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            activity.startActivity(i);
                        } catch (ActivityNotFoundException ignored) {
                        }
                    })
                    .setNegativeButton("Later", (d, w) -> d.dismiss())
                    .show();
        } catch (RuntimeException ignored) {  // window already gone
        }
    }

    /** True when `remote` is a higher version than `local` ("1.0.12" > "1.0.9"; missing parts count as 0). */
    static boolean isNewerVersion(String remote, String local) {
        if (remote == null || remote.trim().isEmpty()) return false;
        if (local == null || local.trim().isEmpty()) return true;
        String[] r = remote.trim().split("[.-]");
        String[] l = local.trim().split("[.-]");
        int len = Math.max(r.length, l.length);
        for (int i = 0; i < len; i++) {
            int rv = i < r.length ? part(r[i]) : 0;
            int lv = i < l.length ? part(l[i]) : 0;
            if (rv > lv) return true;
            if (rv < lv) return false;
        }
        return false;
    }

    private static int part(String s) {
        String digits = s.replaceAll("\\D+", "");
        if (digits.isEmpty() || digits.length() > 9) return 0;
        return Integer.parseInt(digits);
    }
}
