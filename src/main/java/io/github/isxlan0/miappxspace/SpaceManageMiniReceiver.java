package io.github.isxlan0.miappxspace;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Shell entry for gesture managers / cebian. Explicit component is required on Android 8+:
 *
 *  # 1. Toggle/show/dismiss the mini overlay (unchanged, backward compatible)
 *  am broadcast -n io.github.isxlan0.miappxspace/.SpaceManageMiniReceiver \
 *      -a io.github.isxlan0.miappxspace.action.SPACE_MANAGE_MINI --es mode toggle
 *
 *  # 2. Space-level action (no --es pkg): enable / disable / toggle
 *  am broadcast -n io.github.isxlan0.miappxspace/.SpaceManageMiniReceiver \
 *      -a io.github.isxlan0.miappxspace.action.SPACE_MANAGE_MINI \
 *      --es mode space --es action enable --ei user 997
 *
 *  # 3. App-level action (with --es pkg): launch / freeze / unfreeze / uninstall
 *  am broadcast -n io.github.isxlan0.miappxspace/.SpaceManageMiniReceiver \
 *      -a io.github.isxlan0.miappxspace.action.SPACE_MANAGE_MINI \
 *      --es mode app --es action launch --ei user 997 --es pkg com.tencent.mm
 *
 * Space/app actions run on a worker thread with goAsync() because they are synchronous
 * Binder calls and an uninstall can block for seconds (onReceive has a ~10s budget).
 * The result is written back via setResultData for adb debugging.
 */
public final class SpaceManageMiniReceiver extends BroadcastReceiver {
    static final String TAG = "MiApp-shell";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !SpaceManageMiniOverlay.ACTION.equals(intent.getAction())) return;
        String mode = intent.getStringExtra("mode");
        if (mode == null) mode = intent.getStringExtra("action"); // legacy: --es action toggle
        if (mode == null) mode = "toggle";

        // Overlay control stays on the main thread (touches window/UI).
        if ("show".equals(mode)) { SpaceManageMiniOverlay.show(context); return; }
        if ("dismiss".equals(mode)) { SpaceManageMiniOverlay.dismiss(); return; }
        if ("space".equals(mode) || "app".equals(mode)) {
            final PendingResult pending = goAsync();
            final String finalMode = mode;
            final Context app = context.getApplicationContext();
            new Thread(() -> {
                String result;
                try { result = execute(app, finalMode, intent); }
                catch (Throwable e) {
                    Log.e(TAG, "shell action failed", e);
                    result = "ERROR: " + (e.getMessage() == null ? e.toString() : e.getMessage());
                }
                try { pending.setResultData(result); } catch (Throwable ignored) { }
                pending.finish();
            }, "MiApp-shell-action").start();
            return;
        }
        // Any other value keeps the original default: toggle the overlay.
        SpaceManageMiniOverlay.toggle(context);
    }

    private static String execute(Context context, String mode, Intent intent) throws Exception {
        String action = intent.getStringExtra("action");
        int user = intent.getIntExtra("user", -1);
        String pkg = intent.getStringExtra("pkg");
        Bundle result;
        if ("space".equals(mode)) {
            if (user < 0) throw new IllegalArgumentException("missing --ei user");
            if (action == null || action.isEmpty()) action = "toggle";
            result = ProfileRpc.call("set-space-state", action, user);
            String msg = "space " + action + " user=" + user + " ok";
            Log.i(TAG, msg);
            return msg;
        }
        if (user < 0 || pkg == null || pkg.isEmpty()) throw new IllegalArgumentException("missing --ei user or --es pkg");
        if (action == null || action.isEmpty()) action = "launch";
        result = ProfileRpc.call("space-package-action", action + "|" + pkg, user);
        String msg = "app " + action + " user=" + user + " pkg=" + pkg + " ok";
        Log.i(TAG, msg);
        return msg;
    }
}
