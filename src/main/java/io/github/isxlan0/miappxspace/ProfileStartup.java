package io.github.isxlan0.miappxspace;

import android.os.SystemClock;

/** A background CLONE must also be visible on the owner's display to show activities. */
final class ProfileStartup {
    /** Start the profile (running + visible) but do not wait for CE unlock.
     *  Returns true if the user is running after the call. */
    static boolean startOnly(Object activityManager,int id)throws Exception{
        if(id<CloneRegistry.MIN||id>999)throw new IllegalArgumentException("Invalid XSpace profile: "+id);
        boolean started=Boolean.TRUE.equals(Reflect.call(activityManager,"startProfile",id));
        if(!started)throw new IllegalStateException("Cannot start XSpace "+id);
        return true;
    }

    static void boot(Object activityManager,Object userManager,int id)throws Exception{
        startOnly(activityManager,id);
        // Short wait: visible+running is enough; CE storage may stay locked until a
        // credential is supplied. Do not block the caller for a full 10s here.
        for(int i=0;i<20;i++){
            if(Boolean.TRUE.equals(Reflect.call(userManager,"isUserUnlocked",id))&&
               Boolean.TRUE.equals(Reflect.call(userManager,"isUserVisible",id)))return;
            SystemClock.sleep(100);
        }
        if(Boolean.TRUE.equals(Reflect.call(userManager,"isUserRunning",id)))return;
        throw new IllegalStateException("分身空间未解锁或不可显示："+id);
    }
}
