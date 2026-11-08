package com.dsr.volyre.vision;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import java.security.MessageDigest;

/**
 * Soft build check: compares the APK signing certificate with the one the project's CI uses. The result is only
 * shown in the credits ("official" / "re-signed"): it never blocks, never exits and never crashes, so updates,
 * debug builds and people building their own copy keep working. No client-side check can stop a determined
 * person from modifying an APK; this only makes a modified build identifiable.
 */
final class Integrity {
    private Integrity() {}

    private static final String OFFICIAL_CERT_SHA256 = "53a1a386520c4e2bfedc703974d8864877277a9d2ff10700ef1c8284cbc4101f";

    /** 1 = the official signing key, 0 = signed with another key, -1 = could not be determined. */
    static int signatureState(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            if (pi.signingInfo == null) return -1;
            Signature[] sigs = pi.signingInfo.getApkContentsSigners();
            if (sigs == null || sigs.length == 0) return -1;
            for (Signature s : sigs) {
                byte[] d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray());
                StringBuilder sb = new StringBuilder();
                for (byte b : d) sb.append(String.format("%02x", b));
                if (sb.toString().equals(OFFICIAL_CERT_SHA256)) return 1;
            }
            return 0;
        } catch (Exception e) {
            return -1;
        }
    }
}
