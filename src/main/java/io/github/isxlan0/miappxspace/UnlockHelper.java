package io.github.isxlan0.miappxspace;

import android.os.Bundle;

/** Unlock a CLONE profile's credential-encrypted storage with a user-supplied password.
 *  Runs inside system_server (ProfileBackend RPC). Uses the AOSP credential-verification
 *  chain: LockscreenCredential -> LockSettingsService.verifyCredential -> GateKeeper HAT
 *  -> ActivityManagerService.unlockUser. No password is persisted. */
final class UnlockHelper {
    private UnlockHelper() {}

    /** Credential factories to try, ordered by likelihood for this secret. */
    private static Object[] buildCredentials(Class<?> credCls, String password, boolean numeric) {
        java.util.List<Object> list = new java.util.ArrayList<Object>();
        if (numeric) {
            try { list.add(HookReflect.callStaticMethod(credCls, "createPin", password)); }
            catch (Throwable ignored) { }
        }
        try { list.add(HookReflect.callStaticMethod(credCls, "createPassword", password)); }
        catch (Throwable ignored) { }
        return list.toArray();
    }

    static void unlock(int id, String password, Bundle out) throws Exception {
        if (password == null || password.isEmpty())
            throw new IllegalArgumentException("Missing password");
        Object am = ProfileBackend.am;
        Object ums = ProfileBackend.ums;
        if (am == null || ums == null) throw new IllegalStateException("System services not ready");

        // Use the system_server classloader (via a system class instance) to find hidden APIs.
        ClassLoader sysLoader = ums.getClass().getClassLoader();
        Class<?> credCls = Class.forName("com.android.internal.widget.LockscreenCredential", false, sysLoader);

        // Acquire LockSettingsService through LocalServices (system_server only).
        Class<?> localServices = Class.forName("com.android.server.LocalServices", false, sysLoader);
        Class<?> lockInternal = Class.forName("com.android.server.locksettings.LockSettingsInternal", false, sysLoader);
        Object local = localServices.getMethod("getService", Class.class).invoke(null, lockInternal);
        if (local == null) throw new IllegalStateException("LockSettingsInternal unavailable");
        // LocalService is an inner class; its outer LockSettingsService owns verifyCredential.
        Object lockSettings;
        try { lockSettings = HookReflect.getObjectField(local, "this$0"); }
        catch (Throwable t) { lockSettings = local; }
        if (lockSettings == null) lockSettings = local;

        // Numeric secret: try createPin first (correct credential type for a PIN lock),
        // then fall back to createPassword. Non-numeric: password only.
        boolean numeric = password.matches("\\d+");
        Object[] candidates = buildCredentials(credCls, password, numeric);
        Object response = null;
        String lastErr = null;
        for (Object credential : candidates) {
            if (credential == null) continue;
            try {
                // flags=1 requests the GateKeeper password handle needed for unlockUser.
                try { response = Reflect.call(lockSettings, "verifyCredential", credential, id, 1); }
                catch (NoSuchMethodException missing) { response = Reflect.call(lockSettings, "verifyCredential", credential, id); }
            } catch (Throwable t) { lastErr = t.getMessage(); response = null; }
            if (response == null) continue;
            Boolean matched = (Boolean) Reflect.optional(response, "isMatched");
            if (Boolean.TRUE.equals(matched)) break; // matched with this credential type
            response = null;
        }
        if (response == null)
            throw new IllegalStateException("Password incorrect or verification failed" + (lastErr != null ? "：" + lastErr : ""));

        // Android 17 VerifyCredentialResponse: token for unlockUser is the GateKeeper
        // password handle (getGatekeeperPasswordHandle), NOT the HAT.
        byte[] handle = (byte[]) Reflect.optional(response, "getGatekeeperPasswordHandle");
        if (handle == null) handle = (byte[]) Reflect.optional(response, "getGatekeeperHAT");
        // unlockUser(int userId, byte[] token, byte[] secret, IProgressListener listener)
        // token = GateKeeper password handle from verification; secret/listener may be null.
        Object result;
        try { result = Reflect.call(am, "unlockUser", id, handle, null, null); }
        catch (NoSuchMethodException alt) { result = Reflect.call(am, "unlockUser", id, handle, null); }

        boolean running = Boolean.TRUE.equals(Reflect.call(ums, "isUserRunning", id));
        boolean unlocked = Boolean.TRUE.equals(Reflect.call(ums, "isUserUnlocked", id));
        out.putBoolean("complete", unlocked);
        out.putBoolean("running", running);
        out.putBoolean("unlocked", unlocked);
        out.putBoolean("accepted", !Boolean.FALSE.equals(result));
    }
}
