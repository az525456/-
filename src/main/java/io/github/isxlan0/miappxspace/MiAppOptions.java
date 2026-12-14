package io.github.isxlan0.miappxspace;

import android.os.Bundle;
import android.os.SystemClock;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

/** Small shared options file readable by the root CLI, system_server and launcher. */
final class MiAppOptions {
    // system_server writes this file, so it must live in system_data_file (SELinux).
    // /data/local/tmp is shell_data_file and rejects system_server writes (EACCES).
    static final File DIR = new File("/data/system/miapp_xspace");
    static final File LEGACY_DIR = new File("/data/local/tmp/miapp_xspace");
    static final File FILE = new File(DIR, "options.properties");
    static final File LEGACY_FILE = new File(LEGACY_DIR, "options.properties");
    /** Monotonic clear request consumed by the SecurityCore resolver hook. */
    private static final String CLEAR_LOGIN_DEFAULTS = "clearLoginDefaults";
    /** 1.0.64: general source-pin mode vs 1.0.63-compatible WeChat/Alipay-only mode. */
    private static final String RESOLVER_MODE = "resolverMode";
    /** Comma-separated package names that keep direct-launch semantics. */
    private static final String RESOLVER_EXCEPTIONS = "resolverExceptions";
    /** Monotonic request to clear every remembered resolver selection. */
    private static final String CLEAR_ALL_RESOLVER_DEFAULTS = "clearAllResolverDefaults";
    private static final AtomicLong LAST_CLEAR_TOKEN = new AtomicLong();
    private static volatile Properties cached;
    private static volatile long checked;

    private static Properties defaults() {
        Properties p = new Properties();
        p.setProperty("autoBoot", "true");
        return p;
    }

    static synchronized Properties read() {
        long now = SystemClock.elapsedRealtime();
        Properties current = cached;
        if (current != null && now - checked < 1000) return current;
        Properties p = defaults();
        File source = FILE.isFile() ? FILE : (LEGACY_FILE.isFile() ? LEGACY_FILE : null);
        if (source != null) try (FileInputStream in = new FileInputStream(source)) { p.load(in); }
        catch (IOException ignored) { }
        cached = p;
        checked = now;
        return p;
    }

    static boolean autoBoot() {
        return !"false".equalsIgnoreCase(read().getProperty("autoBoot", "true"));
    }

    /** Effective auto-boot for one space. Explicit per-space override wins; legacy global is default. */
    static boolean autoBootSpace(int id) {
        String v = read().getProperty("autoBoot." + id);
        return v == null ? autoBoot() : !"false".equalsIgnoreCase(v);
    }

    /** Encrypted stored unlock PIN (obfuscated via PinCipher), or null if not set. */
    static String unlockPin() {
        return read().getProperty("unlockPin");
    }
    static String unlockPinPlain() {
        return PinCipher.decode(unlockPin());
    }
    static boolean hasUnlockPin() {
        String p = unlockPin();
        return p != null && p.length() > 0;
    }

    /** Last clear-login-defaults request published by the module UI. */
    static long clearLoginDefaultsToken() {
        String value = read().getProperty(CLEAR_LOGIN_DEFAULTS);
        if (value == null || value.length() == 0) return 0L;
        try { return Long.parseLong(value); }
        catch (NumberFormatException ignored) { return 0L; }
    }

    /** Publish a strictly increasing token so SecurityCore only consumes each click once. */
    static synchronized long requestClearLoginDefaults() throws IOException {
        long token = Math.max(System.currentTimeMillis(), LAST_CLEAR_TOKEN.get() + 1L);
        long previous = clearLoginDefaultsToken();
        if (token <= previous) token = previous + 1L;
        LAST_CLEAR_TOKEN.set(token);
        setRaw(CLEAR_LOGIN_DEFAULTS, Long.toString(token));
        return token;
    }

    /** General mode records the source user for every cloned resolver target. */
    static boolean generalResolverMode() {
        return !"compat".equalsIgnoreCase(read().getProperty(RESOLVER_MODE, "general"));
    }

    static String resolverExceptions() {
        String value = read().getProperty(RESOLVER_EXCEPTIONS, "");
        return value == null ? "" : value;
    }

    /** Exact package match; separators tolerate commas, spaces and semicolons. */
    static boolean isResolverException(String pkg) {
        if (pkg == null || pkg.length() == 0) return false;
        for (String item : resolverExceptions().split("[,\\s;]+"))
            if (pkg.equals(item)) return true;
        return false;
    }

    static synchronized void setResolverMode(boolean general) throws IOException {
        setRaw(RESOLVER_MODE, general ? "general" : "compat");
    }

    static synchronized void setResolverExceptions(String packages) throws IOException {
        setRaw(RESOLVER_EXCEPTIONS, packages == null ? "" : packages.trim());
    }

    /** Last clear-all-resolver-defaults request published by the module UI. */
    static long clearAllResolverDefaultsToken() {
        String value = read().getProperty(CLEAR_ALL_RESOLVER_DEFAULTS);
        if (value == null || value.length() == 0) return 0L;
        try { return Long.parseLong(value); }
        catch (NumberFormatException ignored) { return 0L; }
    }

    static synchronized long requestClearAllResolverDefaults() throws IOException {
        long token = Math.max(System.currentTimeMillis(), LAST_CLEAR_TOKEN.get() + 1L);
        long previous = clearAllResolverDefaultsToken();
        if (token <= previous) token = previous + 1L;
        LAST_CLEAR_TOKEN.set(token);
        setRaw(CLEAR_ALL_RESOLVER_DEFAULTS, Long.toString(token));
        return token;
    }

    static void bundle(Bundle out) {
        Properties p = read();
        out.putBoolean("autoBoot", !"false".equalsIgnoreCase(p.getProperty("autoBoot", "true")));
        out.putBoolean("hasUnlockPin", hasUnlockPin());
        long clearLoginDefaults = clearLoginDefaultsToken();
        if (clearLoginDefaults > 0) out.putLong("clearLoginDefaults", clearLoginDefaults);
        out.putBoolean("generalResolverMode", generalResolverMode());
        out.putString("resolverExceptions", resolverExceptions());
        long clearAll = clearAllResolverDefaultsToken();
        if (clearAll > 0) out.putLong("clearAllResolverDefaults", clearAll);
        Bundle per = new Bundle();
        for (String key : p.stringPropertyNames()) {
            if (!key.startsWith("autoBoot.")) continue;
            String id = key.substring("autoBoot.".length());
            if (id.matches("\\d+")) per.putBoolean(id, !"false".equalsIgnoreCase(p.getProperty(key)));
        }
        out.putBundle("autoBootSpaces", per);
    }

    static synchronized void set(String key, boolean value) throws IOException {
        setRaw(key, Boolean.toString(value));
    }

    /** Per-space boot override, stored as autoBoot.<userId>. */
    static synchronized void setAutoBootSpace(int id, boolean on) throws IOException {
        if (id <= 0) throw new IllegalArgumentException("Invalid space id");
        setRaw("autoBoot." + id, Boolean.toString(on));
    }

    /** Persisted user intent: this space was explicitly disabled by the user. The ROM
     *  may start CLONE profiles on its own at boot, so service.sh must actively stop
     *  spaces carrying this flag. Enabling the space clears it. */
    static boolean isSpaceDisabled(int id) {
        return "disabled".equalsIgnoreCase(read().getProperty("spaceState." + id));
    }

    static synchronized void setSpaceDisabled(int id, boolean disabled) throws IOException {
        if (id <= 0) throw new IllegalArgumentException("Invalid space id");
        setRaw("spaceState." + id, disabled ? "disabled" : "");
    }

    /** Custom full display name (主名（副标）) stored per space, independent of the
     *  Android user name. listSpaces() prefers this over its synthesized name. */
    static String spaceDisplayName(int id) {
        String v = read().getProperty("spaceName." + id);
        return v == null || v.isEmpty() ? null : v;
    }
    static synchronized void setSpaceDisplayName(int id, String name) throws IOException {
        if (id <= 0) throw new IllegalArgumentException("Invalid space id");
        setRaw("spaceName." + id, name == null ? "" : name.trim());
    }

    /** Store the unlock PIN obfuscated; never keep plaintext on disk. */
    static synchronized void setUnlockPin(String plainPin) throws IOException {
        if (plainPin == null || plainPin.length() == 0) setRaw("unlockPin", "");
        else setRaw("unlockPin", PinCipher.encode(plainPin));
    }

    private static synchronized void setRaw(String key, String value) throws IOException {
        if (!"autoBoot".equals(key) && !"unlockPin".equals(key)
                && !CLEAR_LOGIN_DEFAULTS.equals(key) && !CLEAR_ALL_RESOLVER_DEFAULTS.equals(key)
                && !RESOLVER_MODE.equals(key) && !RESOLVER_EXCEPTIONS.equals(key)
                && !key.startsWith("autoBoot.") && !key.startsWith("spaceName.")
                && !key.startsWith("spaceState."))
            throw new IllegalArgumentException("Unknown option: " + key);
        Properties p = defaults();
        File source = FILE.isFile() ? FILE : (LEGACY_FILE.isFile() ? LEGACY_FILE : null);
        if (source != null) try (FileInputStream in = new FileInputStream(source)) { p.load(in); }
        catch (IOException ignored) { }
        p.setProperty(key, value);
        if (!DIR.isDirectory() && !DIR.mkdirs() && !DIR.isDirectory())
            throw new IOException("Cannot create options directory " + DIR);
        File temp = new File(DIR, "options.properties.tmp");
        try (FileOutputStream out = new FileOutputStream(temp, false)) {
            p.store(out, "MiApp XSpace options");
            out.getFD().sync();
        }
        // 0600: owner (system) read/write only; other apps cannot read the file.
        temp.setReadable(false, false); temp.setWritable(false, false);
        temp.setReadable(true, true); temp.setWritable(true, true);
        if (!temp.renameTo(FILE)) throw new IOException("Cannot publish options file");
        cached = p;
        checked = SystemClock.elapsedRealtime();
    }
}
