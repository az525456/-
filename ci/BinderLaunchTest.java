package io.github.isxlan0.miappxspace;

import java.lang.reflect.Proxy;

/** Host regressions for the Binder-only app launch path. system_server cannot exec
 *  /system/bin/am (SELinux EACCES error=13), so launch now resolves via IPackageManager
 *  and starts via IActivityManager.startActivityAsUser. Verifies the dual-signature
 *  fallback (11-arg without callingFeatureId vs 12-arg with it) and that the target
 *  userId is forwarded unchanged. The Intent is passed as null on the host because the
 *  SDK android.jar is a stub; Reflect.call skips type checks for null args. */
public final class BinderLaunchTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}

    /** 11-arg IActivityManager.startActivityAsUser (no callingFeatureId). */
    public interface Am11 {
        int startActivityAsUser(Object caller,String callingPackage,Object intent,String resolvedType,
                Object resultTo,String resultWho,int requestCode,int flags,Object profilerInfo,
                Object options,int userId);
    }
    /** 12-arg variant (modern ROM, with callingFeatureId). */
    public interface Am12 {
        int startActivityAsUser(Object caller,String callingPackage,String callingFeatureId,Object intent,
                String resolvedType,Object resultTo,String resultWho,int requestCode,int flags,
                Object profilerInfo,Object options,int userId);
    }
    static final class Recorder {
        int argCount; int userId = -1;
        Object proxy(boolean modern){
            Class<?> iface = modern ? Am12.class : Am11.class;
            return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{iface}, (p,m,a)->{
                if("startActivityAsUser".equals(m.getName())){
                    argCount = a.length;
                    userId = (Integer)a[a.length-1];
                    return 0;
                }
                if("hashCode".equals(m.getName()))return System.identityHashCode(p);
                if("equals".equals(m.getName()))return p==a[0];
                return null;
            });
        }
    }

    public static void main(String[] args)throws Exception {
        // 11-arg ROM: first attempt succeeds, no fallback needed.
        Recorder old=new Recorder();
        ProfileBackend.startActivityAsUser(old.proxy(false),null,997);
        check(old.argCount==11,"11-arg signature must be attempted first");
        check(old.userId==997,"userId must be forwarded in 11-arg form");

        // 12-arg ROM: first attempt throws NoSuchMethodException, fallback succeeds.
        Recorder modern=new Recorder();
        ProfileBackend.startActivityAsUser(modern.proxy(true),null,996);
        check(modern.argCount==12,"12-arg fallback must be used on modern ROM");
        check(modern.userId==996,"userId must be forwarded in 12-arg fallback");

        // Launch must unfreeze only genuinely disabled apps; DEFAULT must not be misfrozen.
        check(ProfileBackend.frozenSetting(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)==false,
                "DEFAULT must count as enabled");
        check(ProfileBackend.frozenSetting(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED)==false,
                "ENABLED must count as enabled");
        check(ProfileBackend.frozenSetting(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED)==true,
                "DISABLED must count as frozen");
        check(ProfileBackend.frozenSetting(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER)==true,
                "DISABLED_USER must count as frozen");

        System.out.println("PASS: Binder launch dual-signature fallback, userId forwarding and frozen-state guard");
    }
}
