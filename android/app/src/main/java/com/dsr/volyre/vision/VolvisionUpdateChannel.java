package com.dsr.volyre.vision;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Volvision in-app update channel. Asks the Volvision update API for the newest version once per app start (in the
 * background) and, when it is newer than this build, shows a Dark Souls styled dialog that can only be closed with
 * its own buttons (UPDATE NOW opens the store page, LATER closes it). The launcher also has an UPDATE button that
 * shows the same dialog (or checks again). Being offline, a slow server or a bad answer never blocks anything.
 */
final class VolvisionUpdateChannel {
    private VolvisionUpdateChannel() {}

    private static final String APP_ID = "HDDGBq3Hg1hI8iFY99NN";
    private static final String STORE_URL = "https://volvisionmods.com/game/" + APP_ID;
    private static final String API_URL = "https://volvision-api.syprusseal2.workers.dev/api/update-check?appId=" + APP_ID;
    private static final int MAX_RESPONSE = 64 * 1024;
    private static final int BONE = 0xFFD9D0BC, DIM = 0xFF8C8574, GOLD = 0xFFC9A55C;

    private static boolean sChecked = false;  // automatic check: once per app start
    private static boolean sPopupShown = false;  // automatic popup: once per app start
    private static volatile boolean sAvailable = false;
    private static volatile String sVersion = "", sNotes = "", sUrl = STORE_URL;

    /** Told (on the main thread) whether a newer version exists. */
    interface Listener {
        void onResult(boolean available, String version);
    }

    private interface Done {
        void run(int state);  // 0 = up to date, 1 = update available, -1 = could not check
    }

    static boolean isUpdateAvailable() {
        return sAvailable;
    }

    private static String currentVersion(Activity activity) {
        try {
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            return "";
        }
    }

    /** Automatic check at start: updates the launcher's UPDATE button through `l` and shows the dialog once. */
    static void checkForUpdates(Activity activity) {
        checkForUpdates(activity, null);
    }

    static void checkForUpdates(final Activity activity, final Listener l) {
        synchronized (VolvisionUpdateChannel.class) {
            if (sChecked) {
                if (l != null) l.onResult(sAvailable, sVersion);
                return;
            }
            sChecked = true;
        }
        fetch(activity, state -> {
            if (l != null) l.onResult(sAvailable, sVersion);
            if (state == 1 && !sPopupShown) {
                sPopupShown = true;
                showUpdateDialog(activity);
            }
        });
    }

    /** The launcher's UPDATE button: shows the update dialog, or checks again and says what it found. */
    static void onUpdateButton(final Activity activity, final Listener l) {
        if (sAvailable) {
            showUpdateDialog(activity);
            return;
        }
        fetch(activity, state -> {
            if (l != null) l.onResult(sAvailable, sVersion);
            if (state == 1) showUpdateDialog(activity);
            else android.widget.Toast.makeText(activity, Strings.tr(state == 0 ? "UP TO DATE" : "NO CONNECTION"),
                    android.widget.Toast.LENGTH_SHORT).show();  // no window to close, just a short note
        });
    }

    private static void fetch(final Activity activity, final Done done) {
        final String current = currentVersion(activity);
        final Thread t = new Thread(() -> {
            HttpURLConnection conn = null;
            int state = -1;
            try {
                conn = (HttpURLConnection) new URL(API_URL).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(7000);
                conn.setReadTimeout(7000);
                conn.setRequestProperty("Accept", "application/json");
                if (conn.getResponseCode() == 200) {
                    JSONObject json = new JSONObject(readLimited(conn.getInputStream()));
                    String latest = json.optString("latestVersion", "1.0.12");
                    sNotes = json.optString("whatsNew", "Updating soon");
                    sUrl = safeStoreUrl(json.optString("storeUrl", STORE_URL));
                    sVersion = latest;
                    sAvailable = isNewerVersion(latest, current);
                    state = sAvailable ? 1 : 0;
                }
            } catch (Exception ignored) {
                // offline, timeout, bad JSON
            } finally {
                if (conn != null) conn.disconnect();
            }
            final int st = state;
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    done.run(st);
                } catch (RuntimeException ignored) {
                }
            });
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

    // ---- Dark Souls styled dialogs ------------------------------------------------------------------------

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    private static TextView text(Activity a, String s, float sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        t.setLetterSpacing(0.08f);
        t.setIncludeFontPadding(false);
        return t;
    }

    private static TextView button(Activity a, String s, int color, final Runnable action) {
        final TextView b = text(a, s, 18, color);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 12));
        b.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) v.setAlpha(0.45f);
            else if (act == MotionEvent.ACTION_UP) {
                v.setAlpha(1f);
                Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
                if (r.contains((int) ev.getX(), (int) ev.getY())) action.run();
            } else if (act == MotionEvent.ACTION_CANCEL) v.setAlpha(1f);
            return true;
        });
        return b;
    }

    private static View rule(Activity a) {
        View v = new View(a);
        v.setBackgroundColor(0x66C9A55C);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(a, 1))));
        return v;
    }

    /** Black panel with a thin gold edge; cannot be cancelled by back or by tapping outside. */
    private static Dialog frame(final Activity a, String title, String subtitle, View body, View[] buttons) {
        final Dialog d = new Dialog(a, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(false);
        d.setCanceledOnTouchOutside(false);

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(a, 24), dp(a, 22), dp(a, 24), dp(a, 14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2070605);
        bg.setStroke(Math.max(1, dp(a, 2)), GOLD);
        col.setBackground(bg);

        TextView t = text(a, title, 24, BONE);
        t.setGravity(Gravity.CENTER);
        col.addView(t, new LinearLayout.LayoutParams(-1, -2));
        if (subtitle != null) {
            TextView s = text(a, subtitle, 14, GOLD);
            s.setGravity(Gravity.CENTER);
            s.setPadding(0, dp(a, 6), 0, 0);
            col.addView(s, new LinearLayout.LayoutParams(-1, -2));
        }
        View r1 = rule(a);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, dp(a, 14), 0, dp(a, 14));
        col.addView(r1, rp);
        col.addView(body, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams rp2 = new LinearLayout.LayoutParams(-1, -2);
        rp2.setMargins(0, dp(a, 14), 0, dp(a, 4));
        col.addView(rule(a), rp2);
        for (View b : buttons) col.addView(b, new LinearLayout.LayoutParams(-1, -2));

        d.setContentView(col);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.82f);
            int width = Math.min(a.getResources().getDisplayMetrics().widthPixels - dp(a, 32), dp(a, 420));
            w.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            try {  // keep the launcher's immersive mode: no system bars popping up over the dialog
                w.getDecorView().setSystemUiVisibility(a.getWindow().getDecorView().getSystemUiVisibility());
            } catch (RuntimeException ignored) {
            }
        }
        return d;
    }

    private static Dialog sOpen;

    private static void showUpdateDialog(final Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            if (sOpen != null && sOpen.isShowing()) return;
            ScrollView sv = new ScrollView(activity);
            sv.setVerticalScrollBarEnabled(false);
            TextView notes = text(activity, sNotes, 14, BONE);
            notes.setLineSpacing(0, 1.2f);
            sv.addView(notes);
            TextView hint = text(activity, "Tap UPDATE NOW to open the game page.", 12, DIM);
            hint.setPadding(0, dp(activity, 10), 0, 0);
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            body.addView(sv, new LinearLayout.LayoutParams(-1, Math.min(dp(activity, 200),
                    activity.getResources().getDisplayMetrics().heightPixels / 3)));
            body.addView(hint, new LinearLayout.LayoutParams(-1, -2));
            final Dialog[] ref = new Dialog[1];
            View update = button(activity, Strings.tr("UPDATE NOW"), GOLD, () -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(sUrl));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(i);
                } catch (ActivityNotFoundException ignored) {
                }
            });
            View later = button(activity, Strings.tr("LATER"), BONE, () -> ref[0].dismiss());
            ref[0] = frame(activity, Strings.tr("UPDATE AVAILABLE"), Strings.tr("VERSION") + " " + sVersion, body, new View[] {update, later});
            sOpen = ref[0];
            ref[0].show();
        } catch (RuntimeException ignored) {  // window already gone
        }
    }

    private static void showInfoDialog(final Activity activity, String title, String message) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            if (sOpen != null && sOpen.isShowing()) return;
            TextView m = text(activity, message, 14, BONE);
            m.setGravity(Gravity.CENTER);
            m.setLineSpacing(0, 1.2f);
            final Dialog[] ref = new Dialog[1];
            View ok = button(activity, "OK", GOLD, () -> ref[0].dismiss());
            ref[0] = frame(activity, title, null, m, new View[] {ok});
            sOpen = ref[0];
            ref[0].show();
        } catch (RuntimeException ignored) {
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
