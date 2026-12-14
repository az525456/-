package io.github.isxlan0.miappxspace;

import java.lang.reflect.Method;

/**
 * Compatibility layer for the Xiaoyun/cebian CLONE unlock metadata hooks.
 *
 * NOTE (1.0.37): on API 102+ (Android 17) these metadata hooks are a no-op for
 * CE-unlock decisions: isUserSecure() derives the credential from the
 * SyntheticPasswordManager via getCredentialTypeInternal(), not from
 * lockscreen.password_type/getLong(), and the MIUI guard class is often absent.
 * The real unlock is ProfileBackend.replayCachedUnlock() -> ILockSettings
 * .tryUnlockWithCachedUnifiedChallenge(). These hooks are retained only so older
 * MIUI ROMs that still read the metadata keep the "no separate password" view.
 * Every target is optional: on a ROM without these classes the hook still
 * installs harmlessly and the rest of the module is unaffected.
 */
final class CloneUnlockHook {
    private static final String TAG = "MiAppXSpace";
    private static final String[] CLONE_MANAGERS = {
            "com.android.server.pm.MiuiCloneProfileManagerService",
            "com.miui.server.CloneProfileManagerService"
    };
    private static final String[] LOCK_SETTINGS = {
            "com.android.server.locksettings.LockSettingsService",
            "com.android.server.locksettings.LockSettingsStorage"
    };

    static void install(ClassLoader loader) {
        hookShouldUnlockProfile(loader);
        hookLockscreenMetadata(loader);
    }

    private static void hookShouldUnlockProfile(ClassLoader loader) {
        for (String name : CLONE_MANAGERS) {
            Class<?> type;
            try {
                type = HookReflect.findClass(name, loader);
            } catch (Throwable missing) {
                continue;
            }
            int count = 0;
            for (Method method : type.getDeclaredMethods()) {
                if (!"handleHookShouldUnlockProfile".equals(method.getName())) continue;
                method.setAccessible(true);
                Hooks.hookMethod(method, shouldUnlockCallback());
                count++;
            }
            if (count > 0) {
                Hooks.log(TAG + ": CLONE unlock guard ready via " + name
                        + ".handleHookShouldUnlockProfile (" + count + ")");
                return;
            }
        }
        Hooks.log(TAG + ": MIUI clone unlock guard class absent; using lock metadata only");
    }

    private static void hookLockscreenMetadata(ClassLoader loader) {
        for (String name : LOCK_SETTINGS) {
            Class<?> type;
            try {
                type = HookReflect.findClass(name, loader);
            } catch (Throwable missing) {
                continue;
            }
            if (Hooks.hookAllMethods(type, "getLong", lockMetadataCallback()).isEmpty()) continue;
            Hooks.log(TAG + ": CLONE lock metadata neutralized via " + name + ".getLong");
            return;
        }
        Hooks.log(TAG + ": LockSettings getLong not found; CLONE lock metadata unchanged");
    }

    static HookCallback shouldUnlockCallback() {
        return new HookCallback() {
            @Override protected void beforeHookedMethod(Param m) {
                if (m.args == null || m.args.length == 0 || !(m.args[0] instanceof Integer)) return;
                int userId = (Integer) m.args[0];
                if (userId >= 10) m.setResult(false);
            }
        };
    }

    static HookCallback lockMetadataCallback() {
        return new HookCallback() {
            @Override protected void beforeHookedMethod(Param m) {
                if (m.args == null || m.args.length < 3) return;
                if (!(m.args[0] instanceof String) || !(m.args[2] instanceof Integer)) return;
                String key = (String) m.args[0];
                if (!"lockscreen.password_type".equals(key)
                        && !"lockscreen.pattern_ever_chosen".equals(key)) return;
                int userId = (Integer) m.args[2];
                if (userId >= 10) m.setResult(0L);
            }
        };
    }
}
