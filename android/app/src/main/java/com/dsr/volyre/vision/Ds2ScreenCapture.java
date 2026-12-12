package com.dsr.volyre.vision;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.View;
import android.view.Window;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Captures clean in-game screenshots directly from NativeActivity's Window via PixelCopy
 * (excludes the separate TYPE_APPLICATION_PANEL overlay, so zero touch controls or menus appear).
 */
final class Ds2ScreenCapture {
    interface Done { void onResult(File saved, String error); }

    private static HandlerThread sIoThread;
    private static Handler sIo;

    private Ds2ScreenCapture() { }

    private static synchronized Handler io() {
        if (sIoThread == null) {
            sIoThread = new HandlerThread("dsr-capture-io");
            sIoThread.start();
            sIo = new Handler(sIoThread.getLooper());
        }
        return sIo;
    }

    static void takeScreenshot(final Activity act, final Config cfg, final Done cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        if (act == null || act.isFinishing()) {
            main.post(() -> cb.onResult(null, "Game window is not active"));
            return;
        }
        final Window win = act.getWindow();
        final View decor = win != null ? win.getDecorView() : null;
        if (win == null || decor == null || decor.getWidth() <= 0 || decor.getHeight() <= 0) {
            main.post(() -> cb.onResult(null, "Game surface is not ready yet"));
            return;
        }
        int[] dims = Config.computeRealCaptureSize(decor.getWidth(), decor.getHeight(), cfg, false);
        final int outW = dims[0], outH = dims[1];
        final Bitmap bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(win, bmp, result -> {
                if (result != PixelCopy.SUCCESS) {
                    bmp.recycle();
                    main.post(() -> cb.onResult(null, "PixelCopy failed (" + result + ")"));
                    return;
                }
                try {
                    File dir = Ds2MediaStore.photosDir(act);
                    if (!dir.isDirectory()) dir.mkdirs();
                    String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
                    File part = new File(dir, "dsr-" + stamp + ".png.part");
                    File out = new File(dir, "dsr-" + stamp + ".png");
                    try (FileOutputStream fos = new FileOutputStream(part)) {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                        fos.getFD().sync();
                    }
                    bmp.recycle();
                    if (!part.renameTo(out)) throw new java.io.IOException("Rename failed");
                    main.post(() -> cb.onResult(out, null));
                } catch (Throwable t) {
                    bmp.recycle();
                    main.post(() -> cb.onResult(null, t.getMessage()));
                }
            }, io());
        } catch (Throwable t) {
            bmp.recycle();
            main.post(() -> cb.onResult(null, t.getMessage()));
        }
    }
}
