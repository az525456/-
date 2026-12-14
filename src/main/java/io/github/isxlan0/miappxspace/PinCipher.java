package io.github.isxlan0.miappxspace;

import android.os.Build;

/** Lightweight obfuscation for the stored unlock PIN. Not hardware-backed crypto:
 *  it keeps the PIN from being plaintext in a world-readable file and stops casual
 *  inspection by other apps. Key is derived from device serial + a module salt, so
 *  both the launcher app and system_server can derive the same key without sharing
 *  a secret channel. */
final class PinCipher {
    private static final byte[] SALT = "MiAppXSpace.unlockPin.v1".getBytes();

    private PinCipher() {}

    private static byte[] key() {
        String serial = Build.SERIAL;
        if (serial == null || serial.length() == 0 || "unknown".equals(serial)) serial = Build.FINGERPRINT;
        if (serial == null) serial = "miapp-default";
        byte[] s = serial.getBytes();
        byte[] k = new byte[Math.max(s.length, SALT.length)];
        for (int i = 0; i < k.length; i++) {
            byte sb = i < s.length ? s[i] : 0;
            byte rb = i < SALT.length ? SALT[i] : 0;
            k[i] = (byte) ((sb ^ rb) & 0xff);
        }
        return k;
    }

    /** XOR + Base64. Returns null for null input. */
    static String encode(String pin) {
        if (pin == null) return null;
        byte[] k = key();
        byte[] p = pin.getBytes();
        byte[] out = new byte[p.length];
        for (int i = 0; i < p.length; i++) out[i] = (byte) ((p[i] ^ k[i % k.length]) & 0xff);
        return android.util.Base64.encodeToString(out, android.util.Base64.NO_WRAP);
    }

    /** Reverse of encode. Returns null on invalid input. */
    static String decode(String stored) {
        if (stored == null || stored.length() == 0) return null;
        try {
            byte[] p = android.util.Base64.decode(stored, android.util.Base64.DEFAULT);
            byte[] k = key();
            byte[] out = new byte[p.length];
            for (int i = 0; i < p.length; i++) out[i] = (byte) ((p[i] ^ k[i % k.length]) & 0xff);
            return new String(out);
        } catch (Throwable t) { return null; }
    }
}
