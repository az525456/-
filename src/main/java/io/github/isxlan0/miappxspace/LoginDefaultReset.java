package io.github.isxlan0.miappxspace;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/** Clears remembered resolver selections for the login apps (WeChat / QQ). */
final class LoginDefaultReset {
    static final String ACTION = "io.github.isxlan0.miappxspace.action.CLEAR_LOGIN_DEFAULTS";
    /** 1.0.64: wipes every remembered instance choice, not only WeChat/QQ. */
    static final String ACTION_CLEAR_ALL = "io.github.isxlan0.miappxspace.action.CLEAR_ALL_RESOLVER_DEFAULTS";
    private static volatile boolean receiverInstalled;
    private static final String PREFS = "miapp_xspace_defaults";
    private static final String APPLIED_TOKEN = "miapp.clearLoginDefaultsApplied";
    private static final String APPLIED_ALL_TOKEN = "miapp.clearAllResolverDefaultsApplied";
    private static final String[] PACKAGES = {
        "com.tencent.mm", "com.tencent.mobileqq"
    };
    private static final String[] RESOLVER_KEYS = {
        "*",
        "com.tencent.mm.plugin.base.stub.WXEntryActivity",
        "com.tencent.mm.plugin.base.stub.UIEntryStub",
        "com.tencent.mm.ui.LauncherUI",
        "com.tencent.mobileqq.activity.LoginActivity",
        "com.tencent.mobileqq.activity.SplashActivity"
    };

    private LoginDefaultReset() { }

    /** Register in SecurityCore so the home-page button clears immediately. */
    static synchronized void install(Context context) {
        if (receiverInstalled) return;
        try {
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) {
                    String action = intent.getAction();
                    if (ACTION.equals(action)) apply(c, intent.getLongExtra("token", 0L));
                    else if (ACTION_CLEAR_ALL.equals(action)) applyAll(c, intent.getLongExtra("token", 0L));
                }
            };
            IntentFilter filter = new IntentFilter(ACTION);
            filter.addAction(ACTION_CLEAR_ALL);
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            else context.registerReceiver(receiver, filter);
            receiverInstalled = true;
            Log.i(ProfileHook.TAG, "Login-defaults clear receiver installed");
        } catch (Throwable e) {
            Log.w(ProfileHook.TAG, "Could not install login-defaults clear receiver", e);
        }
    }

    /** Fallback: consume a pending token when a resolver eventually opens. */
    static void consumePending(Context context) {
        try {
            Bundle options = ProfileRpc.call("get-options", null, -1);
            apply(context, options.getLong("clearLoginDefaults", 0L));
            applyAll(context, options.getLong("clearAllResolverDefaults", 0L));
        } catch (Throwable e) {
            Log.w(ProfileHook.TAG, "Could not clear resolver defaults", e);
        }
    }

    private static void apply(Context context, long requested) {
        if (requested <= 0L) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        if (prefs.getLong(APPLIED_TOKEN, 0L) >= requested) return;
        clear(context, prefs);
        prefs.edit().putLong(APPLIED_TOKEN, requested).apply();
        Log.i(ProfileHook.TAG, "Cleared WeChat/QQ resolver defaults, token=" + requested);
    }

    private static void applyAll(Context context, long requested) {
        if (requested <= 0L) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        if (prefs.getLong(APPLIED_ALL_TOKEN, 0L) >= requested) return;
        clearAll(context, prefs);
        prefs.edit().putLong(APPLIED_ALL_TOKEN, requested).apply();
        Log.i(ProfileHook.TAG, "Cleared all resolver defaults, token=" + requested);
    }

    private static void clear(Context context, SharedPreferences prefs) {
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : new ArrayList<>(prefs.getAll().keySet())) {
            for (String pkg : PACKAGES) {
                if (key.startsWith(pkg + "|")) { editor.remove(key); break; }
            }
        }
        editor.apply();

        Set<String> keys = new LinkedHashSet<>();
        for (String key : RESOLVER_KEYS) keys.add(key);
        resetAskTypes(context, keys);
    }

    /** Wipes every "pkg|activity" choice; no app-specific assumptions. */
    private static void clearAll(Context context, SharedPreferences prefs) {
        Set<String> activityKeys = new LinkedHashSet<>();
        for (String key : new ArrayList<>(prefs.getAll().keySet())) {
            int bar = key.indexOf('|');
            if (bar > 0) activityKeys.add(key.substring(bar + 1));
        }
        prefs.edit().clear().apply();
        resetAskTypes(context, activityKeys);
    }

    private static void resetAskTypes(Context context, Set<String> keys) {
        try {
            Class<?> settings = HookReflect.findClass("android.provider.MiuiSettings$XSpace", context.getClassLoader());
            for (String nativeKey : new String[] { "login", "send", "open", "share" }) {
                String mapped = (String) HookReflect.callStaticMethod(settings, "getSettingAppType", nativeKey);
                if (mapped != null && mapped.length() > 0) keys.add(mapped);
            }
            for (String key : keys) {
                try { HookReflect.callStaticMethod(settings, "setAskType", context, key, 0); }
                catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { }
    }
}
