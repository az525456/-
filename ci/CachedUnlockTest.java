package io.github.isxlan0.miappxspace;

import java.lang.reflect.Proxy;

/** Host regressions for the Android 17 unified-challenge unlock port.
 *  Verifies both the cached-challenge Binder call and the user-id guard: only
 *  module-managed CLONE profiles (900..999) may be replayed, the owner u0 and
 *  unrelated low ids must never be touched, and a missing/failed Binder call
 *  must degrade to false rather than throwing into the RPC. */
public final class CachedUnlockTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}

    /** Mirrors the ILockSettings binder method shape used by the production call. */
    public interface LockSettingsStub {
        boolean tryUnlockWithCachedUnifiedChallenge(int userId);
    }

    static final class Recorder {
        int[] calls;
        boolean result;
        boolean throwError;
        Object proxy(){
            return Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{LockSettingsStub.class},(p,m,a)->{
                        if("tryUnlockWithCachedUnifiedChallenge".equals(m.getName())){
                            calls=new int[]{(Integer)a[0]};
                            if(throwError)throw new IllegalStateException("no cache");
                            return result;
                        }
                        if("hashCode".equals(m.getName()))return System.identityHashCode(p);
                        if("equals".equals(m.getName()))return p==a[0];
                        return null;
                    });
        }
    }

    public static void main(String[] args)throws Exception {
        Recorder rec=new Recorder();rec.result=true;
        Object proxy=rec.proxy();
        check(ProfileBackend.replayCachedUnlock(proxy,997),"matched cached challenge must unlock");
        check(rec.calls!=null&&rec.calls[0]==997,"call must carry the target user id");
        rec.result=false;
        check(!ProfileBackend.replayCachedUnlock(proxy,996),"unmatched cached challenge must not report unlocked");
        rec.throwError=true;
        check(!ProfileBackend.replayCachedUnlock(proxy,997),"binder failure must degrade to false, not throw");
        rec.throwError=false;rec.result=true;
        check(!ProfileBackend.replayCachedUnlock(proxy,0),"owner u0 must never be replayed");
        check(!ProfileBackend.replayCachedUnlock(proxy,10),"unmanaged low id must never be replayed");
        check(!ProfileBackend.replayCachedUnlock(proxy,1000),"out-of-range id must never be replayed");
        check(ProfileBackend.replayCachedUnlock(proxy,900)&&ProfileBackend.replayCachedUnlock(proxy,999),"managed CLONE range must be replayed");
        System.out.println("PASS: cached unified challenge replay and CLONE id guard");
    }
}
