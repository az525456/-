package io.github.isxlan0.miappxspace;

import java.util.Properties;
import java.util.Set;

/** Host regression: "只看多开" must mean manual clones owned by THIS space, not any app
 *  that merely appears in another user (system auto-clones included). */
public final class ManualMultiTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        Properties p = new Properties();
        p.setProperty("space.997", "serial-997");
        p.setProperty("app.997.com.example.manual", "serial-997");
        p.setProperty("app.998.com.example.other", "serial-998");
        Set<String> manual = ProfileBackend.manualMultiPackages(p, 997);
        check(manual.size() == 1 && manual.contains("com.example.manual"), "only current-space keys");
        check(ProfileBackend.manualMultiFlag(manual, false, "com.example.manual"), "manual app included");
        check(!ProfileBackend.manualMultiFlag(manual, true, "com.example.manual"), "system app excluded");
        check(!ProfileBackend.manualMultiFlag(manual, false, "com.example.other"), "other space excluded");
        check(!ProfileBackend.manualMultiFlag(manual, false, "com.android.systemui"), "unknown app excluded");
        System.out.println("PASS: manual multi-open filter uses ownership keys and excludes system apps");
    }
}
