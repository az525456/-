package io.github.isxlan0.miappxspace;

import android.os.*;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import java.io.*;
import java.nio.channels.FileLock;
import java.util.*;
import java.util.concurrent.*;


/** Runs with system identity. Mutations are restricted to the original SecurityCore process. */
final class ProfileBackend {
    static Object ums,pm,am;
    static final String LOCK_SETTINGS="com.android.internal.widget.ILockSettings";
    static Object service(String name,String type)throws Exception{
        IBinder b=(IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,name);
        return Class.forName(type+"$Stub").getMethod("asInterface",IBinder.class).invoke(null,b);
    }
    /** Android 17 (API 102+) unified-lock CLONE: startProfile() only makes the user RUNNING.
     *  CE storage stays wrapped because isUserSecure()->getCredentialTypeInternal() reads the
     *  SyntheticPasswordManager credential, not lockscreen.password_type. The only credential
     *  that can unwrap it is the owner's cached unified challenge, which is exactly what the
     *  framework replays at boot and what stopUser() does NOT discard. Replay it here so a
     *  disable->enable cycle unlocks without a reboot, matching Xiaoyun/cebian behaviour.
     *  Returns true when the cached challenge matched and CE storage was unwrapped. */
    static boolean replayCachedUnlock(int id){
        if(id<CloneRegistry.MIN||id>999)return false;
        try{
            return replayCachedUnlock(service("lock_settings",LOCK_SETTINGS),id);
        }catch(Throwable error){
            android.util.Log.w(ProfileHook.TAG,"cached unified unlock unavailable for "+id+": "+error);
            return false;
        }
    }
    /** Pure decision helper: id guard + Binder call, safe to unit test on the host. */
    static boolean replayCachedUnlock(Object lockSettings,int id){
        if(id<CloneRegistry.MIN||id>999)return false;
        try{return Boolean.TRUE.equals(Reflect.call(lockSettings,"tryUnlockWithCachedUnifiedChallenge",id));}
        catch(Throwable ignored){return false;}
    }
    static Object user(int id)throws Exception{return Reflect.call(ums,"getUserInfo",id);}
    static Object field(Object o,String name)throws Exception{return o.getClass().getField(name).get(o);}
    static boolean installed(String pkg,int id)throws Exception{
        ApplicationInfo app=(ApplicationInfo)Reflect.call(pm,"getApplicationInfo",pkg,0L,id);
        return app!=null&&(app.flags&ApplicationInfo.FLAG_INSTALLED)!=0;
    }
    static void verify(int id,Properties p)throws Exception{
        Object u=user(id);
        if(u==null||!CloneRegistry.TYPE.equals(field(u,"userType"))||!Integer.valueOf(0).equals(field(u,"profileGroupId"))||(((Integer)field(u,"flags"))&CloneRegistry.FLAG)==0||Boolean.TRUE.equals(field(u,"partial")))throw new SecurityException("Invalid XSpace CLONE "+id);
        if(id!=999&&!field(u,"serialNumber").toString().equals(p.getProperty("space."+id)))throw new SecurityException("Unowned XSpace profile "+id);
    }
    static int[] spaces(Properties p)throws Exception{
        ArrayList<Integer> list=new ArrayList<>();
        for(int id=CloneRegistry.MAX;id>=CloneRegistry.MIN;id--)if(CloneRegistry.extra(id,p))try{verify(id,p);list.add(id);}catch(Exception ignored){}
        int[] result=new int[list.size()];for(int i=0;i<result.length;i++)result[i]=list.get(i);return result;
    }
    static int[] instances(String pkg,Properties p)throws Exception{
        ArrayList<Integer> list=new ArrayList<>();
        for(int id:new int[]{0,999})if(user(id)!=null&&installed(pkg,id))list.add(id);
        for(int id:spaces(p))if(installed(pkg,id))list.add(id);
        int[] result=new int[list.size()];for(int i=0;i<result.length;i++)result[i]=list.get(i);return result;
    }
    /** Packages the USER explicitly cloned into this space. Ownership is recorded only by
     *  our own "add"/"add-to-space" RPCs as app.<id>.<pkg>; system/MIUI auto-cloned packages
     *  have no such key, so the "只看多开" filter shows exactly the manual clones and never
     *  system apps. One Properties scan per list request, no per-app IPC. */
    static java.util.Set<String> manualMultiPackages(Properties p,int id){
        java.util.HashSet<String> result=new java.util.HashSet<String>();
        String prefix="app."+id+".";
        if(p==null)return result;
        for(String key:p.stringPropertyNames())
            if(key.startsWith(prefix)&&key.length()>prefix.length())result.add(key.substring(prefix.length()));
        return result;
    }
    static boolean manualMultiFlag(java.util.Set<String> manual,boolean system,String pkg){
        return !system&&pkg!=null&&manual!=null&&manual.contains(pkg);
    }
    static int countTrue(boolean[] values){int n=0;if(values!=null)for(boolean v:values)if(v)n++;return n;}
    static void boot(int id)throws Exception{
        ProfileStartup.boot(am,ums,id);
        // On boot the owner's unified password cache is populated before profiles start;
        // replay it so every CLONE lands UNLOCKED, not just RUNNING (Android 17 skips
        // unlockUserKeyIfUnsecured for credential-backed profiles).
        if(!Boolean.TRUE.equals(Reflect.call(ums,"isUserUnlocked",id)))replayCachedUnlock(id);
    }
    /** Force-stop a user that must stay off. AMS stopUser(int, boolean, IStopUserCallback)
     *  is async on Android 17; accepting the request (status 0) is sufficient here — the
     *  health loop re-checks state, and set-space-state disable uses the same contract. */
    static void stopUserForce(int id)throws Exception{
        Object mgr=am!=null?am:service("activity","android.app.IActivityManager");
        Object status=Reflect.call(mgr,"stopUser",id,true,null);
        if(!Integer.valueOf(0).equals(status))throw new IllegalStateException("Cannot stop user "+id+" (status "+status+")");
    }
    static boolean bool(Object target,String method,int id){
        try{return Boolean.TRUE.equals(Reflect.call(target,method,id));}catch(Exception e){return false;}
    }
    /** Only DISABLED / DISABLED_USER are genuinely frozen; DEFAULT(0) and ENABLED(1) are not. */
    static boolean frozenSetting(int setting){
        return setting==PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                || setting==PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
    }
    /** A CLONE is effectively disabled when every non-system app in it has been frozen by
     *  set-space-freeze. The user stays running/unlocked on purpose (CE key must survive),
     *  so isUserRunning alone used to keep reporting "运行中" and made the overlay disable
     *  button look like a no-op. */
    static boolean spaceFrozen(int id){
        if(id<=0)return false;
        try{
            if(pm==null)pm=service("package","android.content.pm.IPackageManager");
            Object pkgList=Reflect.call(pm,"getInstalledPackages",0L,id);
            List<PackageInfo> installed;
            if(pkgList instanceof List) installed=(List<PackageInfo>)pkgList;
            else installed=(List<PackageInfo>)Reflect.call(pkgList,"getList");
            if(installed==null)return false;
            int checked=0;
            for(PackageInfo info:installed){
                ApplicationInfo app=info.applicationInfo;if(app==null)continue;
                if((app.flags&ApplicationInfo.FLAG_INSTALLED)==0)continue;
                if((app.flags&ApplicationInfo.FLAG_SYSTEM)!=0)continue;
                checked++;
                Integer setting=null;
                try{setting=(Integer)Reflect.call(pm,"getApplicationEnabledSetting",app.packageName,id);}catch(Throwable ignored){}
                if(setting==null||!frozenSetting(setting))return false;
            }
            return checked>0;
        }catch(Throwable ignored){return false;}
    }
    static void listSpaces(Properties p,Bundle out)throws Exception{
        ArrayList<Integer> users=new ArrayList<Integer>();
        users.add(0);users.add(CloneSlots.STOCK);
        for(int id:spaces(p))if(!users.contains(id))users.add(id);
        int[] ids=new int[users.size()];String[] names=new String[users.size()];String[] states=new String[users.size()];boolean[] owned=new boolean[users.size()];
        boolean[] autoBoot=new boolean[users.size()];
        for(int i=0;i<users.size();i++){
            int id=users.get(i);Object info=user(id);ids[i]=id;
            // Authoritative per-space auto-boot: the same value boot-spaces uses. The UI
            // reads this instead of its own cached bundle, so the badge and long-press
            // menu can never drift from the real setting.
            autoBoot[i]=id!=0&&MiAppOptions.autoBootSpace(id);
            if(info==null){names[i]="未知用户 "+id;states[i]="不存在";continue;}
            String custom=MiAppOptions.spaceDisplayName(id);
            String raw=String.valueOf(field(info,"name"));
            // A renamed space keeps exactly what the user typed (主名（副标）); the
            // synthesized fallback is only for spaces that were never renamed.
            names[i]=custom!=null?custom:(id==0?"机主":id==CloneSlots.STOCK?"系统分身（应用2）":"分身 "+(1001-id)+"（"+raw+"）");
            owned[i]=id!=0&&id!=CloneSlots.STOCK&&CloneRegistry.extra(id,p);
            if(!bool(ums,"isUserRunning",id))states[i]="已禁用";
            else if(spaceFrozen(id))states[i]="已禁用（应用已冻结）";
            else if(bool(ums,"isQuietModeEnabled",id))states[i]="静默";
            else if(!bool(ums,"isUserUnlocked",id))states[i]="已启动但未解锁";
            else states[i]="运行中";
        }
        out.putIntArray("ids",ids);out.putStringArray("names",names);out.putStringArray("states",states);out.putBooleanArray("owned",owned);
        out.putBooleanArray("autoBoot",autoBoot);
    }
    static void setSpaceState(String action,int id,Properties p,Bundle out)throws Exception{
        if(id==0)throw new SecurityException("Owner space cannot be changed here");
        if(user(id)==null)throw new IllegalStateException("Profile not found: "+id);
        // toggle: derive the current state and delegate to the full enable/disable path
        // (including cached-unified-challenge unlock on enable). A running user counts as
        // enabled; everything else (stopped / quiet / frozen) counts as disabled.
        if("toggle".equals(action)){
            boolean running=Boolean.TRUE.equals(Reflect.call(ums,"isUserRunning",id));
            String next=running?"disable":"enable";
            setSpaceState(next,id,p,out);
            out.putString("result",next);
            return;
        }
        if("enable".equals(action)){
            // Start first (user becomes running), then replay the owner's cached unified
            // challenge — the same credential the framework uses at boot to unwrap CE
            // storage. This is the real fix for "已启用未解锁" on Android 17: forcing
            // isUserSecure=false would try createNone() and fail for a unified-lock profile,
            // so the credential must come from the cache instead. The stored PIN remains a
            // last-resort fallback for ROMs that populate no unified cache.
            ProfileStartup.startOnly(am,id);
            if(!Boolean.TRUE.equals(Reflect.call(ums,"isUserUnlocked",id)))replayCachedUnlock(id);
            String pin=MiAppOptions.unlockPinPlain();
            if(pin!=null&&pin.length()>0&&!Boolean.TRUE.equals(Reflect.call(ums,"isUserUnlocked",id))){
                try{UnlockHelper.unlock(id,pin,new Bundle());}catch(Throwable ignored){ }
            }
            // Enabling clears the explicit-disable flag so boot-spaces will no longer
            // force this space off at the next boot.
            MiAppOptions.setSpaceDisabled(id,false);
            out.putInt("user",id);
            out.putBoolean("unlocked",Boolean.TRUE.equals(Reflect.call(ums,"isUserUnlocked",id)));
            return;
        }
        if("disable".equals(action)){
            // Android 17: ActivityManagerService.stopUser(int userId, boolean force, IStopUserCallback) -> int (0 = success).
            // force=true required: without it a running profile with live apps is not stopped.
            Object status=Reflect.call(am,"stopUser",id,true,null);
            if(!Integer.valueOf(0).equals(status))throw new IllegalStateException("Cannot stop user "+id+" (status "+status+")");
            // Persist the intent: the ROM may auto-start CLONE profiles at boot, so
            // service.sh must actively stop this space again unless re-enabled.
            MiAppOptions.setSpaceDisabled(id,true);
            out.putInt("user",id);return;
        }
        if("remove-space".equals(action)){
            if(id==CloneSlots.STOCK||!CloneRegistry.extra(id,p))throw new SecurityException("Only module-owned spaces may be removed");
            verify(id,p);
            Object removing=HookReflect.getObjectField(ums,"mRemovingUserIds");
            if(removing instanceof android.util.SparseBooleanArray&&((android.util.SparseBooleanArray)removing).get(id))throw new IllegalStateException("这个分身空间刚被删除，需要重启后才能重新创建。");
            // ActivityManagerService has no removeUser on Android 17; UserManagerService does (int -> boolean).
            if(!Boolean.TRUE.equals(Reflect.call(ums,"removeUser",id)))throw new IllegalStateException("Cannot remove user "+id);
            p.remove("space."+id);p.remove("pending."+id);
            for(String key:new HashSet<String>(p.stringPropertyNames()))if(key.startsWith("app."+id+"."))p.remove(key);
            MiAppOptions.setSpaceDisabled(id,false);
            CloneRegistry.write(p);out.putBoolean("complete",true);out.putInt("user",id);return;
        }
        throw new IllegalArgumentException("Unknown space action: "+action);
    }
    /** Allocate the next free module-owned CLONE slot and create an empty workspace profile.
     *  Mirrors the creation half of the "add" op but installs no app, so the mini panel can
     *  create a space directly. Slots are assigned top-down (998, 997, ...) and never renumber. */
    static void createSpace(Properties p,Bundle out)throws Exception{
        int chosen=-1;
        for(int id=CloneSlots.EXTRA_MAX;id>=CloneSlots.EXTRA_MIN;id--)if(!CloneRegistry.extra(id,p)){chosen=id;break;}
        if(chosen<0)throw new IllegalStateException("没有可用的分身位置（已达上限）");
        android.util.SparseBooleanArray removing=(android.util.SparseBooleanArray)HookReflect.getObjectField(ums,"mRemovingUserIds");
        if(removing!=null&&removing.get(chosen))throw new IllegalStateException("这个分身空间刚被删除，需要重启后才能重新创建。");
        if(user(chosen)==null){
            String token=UUID.randomUUID().toString();
            p.setProperty("space."+chosen,"pending:"+token);p.setProperty("pending."+chosen,token);CloneRegistry.write(p);
            try{
                Object u=Reflect.call(ums,"createProfileForUserWithThrow",CloneRegistry.name(chosen),CloneRegistry.TYPE,0,0,null);
                if(!Integer.valueOf(chosen).equals(field(u,"id")))throw new IllegalStateException("Unexpected created profile ID");
                p.setProperty("space."+chosen,field(u,"serialNumber").toString());p.remove("pending."+chosen);CloneRegistry.write(p);
            }catch(Exception e){if(user(chosen)==null){p.remove("space."+chosen);p.remove("pending."+chosen);CloneRegistry.write(p);}throw e;}
        }else verify(chosen,p);
        verify(chosen,p);boot(chosen);
        out.putInt("user",chosen);out.putBoolean("created",true);
    }
    /** Rename a user/profile directly through UserManagerService. The display name in
     *  listSpaces() is rebuilt from the stored user name on the next refresh. */
    static void renameSpace(String name,int id,Properties p,Bundle out)throws Exception{
        if(id==0)throw new SecurityException("Owner space cannot be renamed here");
        if(user(id)==null)throw new IllegalStateException("Profile not found: "+id);
        String next=name==null?"":name.trim();
        if(next.isEmpty())throw new IllegalArgumentException("名称不能为空");
        if(next.length()>24)throw new IllegalArgumentException("名称不能超过 24 个字符");
        Reflect.call(ums,"setUserName",id,next);
        MiAppOptions.setSpaceDisplayName(id,next);
        out.putString("name",next);
    }
    /** Cached, downscaled icons for grid UIs. Keyed by userId+package so the same icon is
     *  marshalled from system_server once per process instead of being reloaded on every
     *  list refresh; 256 * 96 * 96 * 4 ~= 9 MB worst case. */
    private static final LinkedHashMap<String,Bitmap> APP_ICONS=
            new LinkedHashMap<String,Bitmap>(256,0.75f,true){
                @Override protected boolean removeEldestEntry(Map.Entry<String,Bitmap> eldest){return size()>256;}
            };
    static synchronized Bitmap appIcon(ApplicationInfo app,int id){
        if(app==null||app.packageName==null)return null;
        String key=id+":"+app.packageName;
        Bitmap cached=APP_ICONS.get(key);
        if(cached!=null&&!cached.isRecycled())return cached;
        Drawable icon=null;
        // IPackageManager's stable Binder method is getApplicationIcon(ApplicationInfo);
        // the String/uid overload only exists on some ROMs. Try the ApplicationInfo from
        // the target user first so clone-only apps get their real icon too.
        try{icon=(Drawable)Reflect.call(pm,"getApplicationIcon",app);}catch(Throwable ignored){}
        if(icon==null)try{icon=(Drawable)Reflect.call(pm,"getApplicationIcon",app.packageName,id);}catch(Throwable ignored){}
        if(icon==null)try{icon=(Drawable)Reflect.call(pm,"getApplicationIcon",app.packageName);}catch(Throwable ignored){}
        Bitmap bitmap=icon==null?null:iconBitmap(icon,96);
        if(bitmap!=null)APP_ICONS.put(key,bitmap);
        return bitmap;
    }
    /** Per-user pkg->ApplicationInfo index. Building it requires a full
     *  getInstalledPackages(MATCH_ALL,userId); doing that for every 40-package batch made
     *  large spaces slow. Cache it briefly and invalidate on install/remove. */
    private static final java.util.HashMap<Integer,java.util.Map<String,ApplicationInfo>> APP_INFOS=
            new java.util.HashMap<Integer,java.util.Map<String,ApplicationInfo>>();
    private static final java.util.HashMap<Integer,Long> APP_INFOS_AT=new java.util.HashMap<Integer,Long>();
    private static final long APP_INFOS_TTL=30000L;
    @SuppressWarnings("unchecked")
    private static synchronized java.util.Map<String,ApplicationInfo> appInfosForUser(int id){
        Long at=APP_INFOS_AT.get(id);
        if(at!=null&&System.currentTimeMillis()-at.longValue()<APP_INFOS_TTL){
            java.util.Map<String,ApplicationInfo> hit=APP_INFOS.get(id);
            if(hit!=null)return hit;
        }
        java.util.HashMap<String,ApplicationInfo> infos=new java.util.HashMap<String,ApplicationInfo>();
        try{
            Object list=Reflect.call(pm,"getInstalledPackages",(long)android.content.pm.PackageManager.MATCH_ALL,id);
            java.util.List<PackageInfo> installed;
            if(list instanceof java.util.List)installed=(java.util.List<PackageInfo>)list;
            else installed=(java.util.List<PackageInfo>)Reflect.call(list,"getList");
            if(installed!=null)for(PackageInfo info:installed)
                if(info!=null&&info.applicationInfo!=null&&info.packageName!=null)
                    infos.put(info.packageName,info.applicationInfo);
        }catch(Throwable ignored){}
        APP_INFOS.put(Integer.valueOf(id),infos);
        APP_INFOS_AT.put(Integer.valueOf(id),Long.valueOf(System.currentTimeMillis()));
        return infos;
    }
    static synchronized void invalidateAppInfos(int id){
        APP_INFOS.remove(Integer.valueOf(id));APP_INFOS_AT.remove(Integer.valueOf(id));
    }
    /** Batch icon RPC: the app process cannot see clone-only apps nor read /data/app,
     *  so icons MUST be loaded in system_server for the target user. One call carries a
     *  bounded batch (UI uses ~40 packages) to keep the Binder reply small. ApplicationInfo
     *  objects come from a short-lived per-user index (one full scan per refresh), then
     *  ApplicationInfo.loadIcon(realPackageManager) resolves the real icon.
     *  Returns parallel names[] / icons[] arrays. */
    static void appIconsBatch(String pkg,int id,Bundle out){
        String[] pkgs=pkg==null?new String[0]:pkg.split("\\|");
        // Small-cloud's proven approach: getApplicationInfo(pkg,flags,userId) returns null for
        // frozen/clone-only apps, but getInstalledPackages(MATCH_ALL,userId) lists them with a
        // non-null applicationInfo. The index is built once and reused across batches.
        java.util.Map<String,ApplicationInfo> infos=appInfosForUser(id);
        ArrayList<String> names=new ArrayList<String>();
        ArrayList<Bitmap> icons=new ArrayList<Bitmap>();
        int ok=0;
        for(String target:pkgs){
            if(target==null||target.length()==0)continue;
            names.add(target);
            ApplicationInfo app=infos.get(target);
            Bitmap b=app==null?null:appIconForUser(app,id);
            if(b!=null)ok++;
            icons.add(b);
        }
        out.putStringArray("names",names.toArray(new String[0]));
        out.putParcelableArray("icons",icons.toArray(new Bitmap[0]));
        android.util.Log.i(ProfileHook.TAG,"app-icons id="+id+" asked="+names.size()+" ok="+ok);
    }
    /** Resolve a real icon from a target-user ApplicationInfo inside system_server.
     *  Small-cloud uses the real PackageManager (systemContext.getPackageManager()) and
     *  ApplicationInfo.loadIcon(pm), not the raw IPackageManager Binder proxy. */
    static Bitmap appIconForUser(ApplicationInfo app,int id){
        Drawable icon=null;
        // Prefer the real PackageManager from system_server's ActivityThread. It can run
        // app.loadIcon() / getResourcesForApplication against the target user's APK.
        android.content.pm.PackageManager realPm=systemPackageManager();
        if(realPm!=null)try{icon=app.loadIcon(realPm);}catch(Throwable ignored){}
        if(icon==null)try{icon=(Drawable)Reflect.call(pm,"getApplicationIcon",app);}catch(Throwable ignored){}
        if(icon==null&&app.icon!=0)try{
            Object res=realPm!=null?realPm.getResourcesForApplication(app):Reflect.call(pm,"getResourcesForApplication",app);
            if(res!=null)icon=(Drawable)Reflect.call(res,"getDrawable",app.icon);
        }catch(Throwable ignored){}
        return icon==null?null:iconBitmap(icon,96);
    }
    private static android.content.pm.PackageManager systemPackageManager(){
        try{
            Class<?> at=Class.forName("android.app.ActivityThread");
            Object cur=at.getMethod("currentActivityThread").invoke(null);
            if(cur!=null){
                android.app.Application app=(android.app.Application)at.getMethod("getApplication").invoke(cur);
                if(app!=null)return app.getPackageManager();
            }
        }catch(Throwable ignored){}
        return null;
    }
    static Bitmap iconBitmap(Drawable icon,int size){
        try{
            if(icon instanceof BitmapDrawable){
                Bitmap src=((BitmapDrawable)icon).getBitmap();
                if(src!=null&&!src.isRecycled()&&src.getWidth()<=size&&src.getHeight()<=size)return src;
            }
            int w=icon.getIntrinsicWidth()>0?icon.getIntrinsicWidth():size;
            int h=icon.getIntrinsicHeight()>0?icon.getIntrinsicHeight():size;
            float scale=Math.min((float)size/w,(float)size/h);
            w=Math.max(1,Math.round(w*scale));h=Math.max(1,Math.round(h*scale));
            Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(bitmap);
            icon.setBounds(0,0,w,h);icon.draw(canvas);
            return bitmap;
        }catch(Throwable ignored){return null;}
    }
    @SuppressWarnings("unchecked")
    static void listSpacePackages(int id,Properties p,Bundle out)throws Exception{
        if(user(id)==null)throw new IllegalStateException("Profile not found: "+id);
        // IPackageManager has no getInstalledPackagesAsUser; the Binder API is getInstalledPackages(long flags, int userId),
        // which returns a PackageInfoList wrapper. Android 17 needs getList() to unwrap it.
        // MATCH_ALL keeps disabled/frozen and owner-user packages visible in application
        // management; plain 0 flags hid some entries on MIUI, which looked like an empty list.
        Object pkgList=Reflect.call(pm,"getInstalledPackages",(long)PackageManager.MATCH_ALL,id);
        List<PackageInfo> installed;
        if(pkgList instanceof List) installed=(List<PackageInfo>)pkgList;
        else installed=(List<PackageInfo>)Reflect.call(pkgList,"getList");
        java.util.Set<String> manualMulti=manualMultiPackages(p,id);
        ArrayList<String> packages=new ArrayList<String>(),labels=new ArrayList<String>();
        ArrayList<Boolean> system=new ArrayList<Boolean>(),frozen=new ArrayList<Boolean>();
        ArrayList<Boolean> multi=new ArrayList<Boolean>();
        if(installed!=null)for(PackageInfo info:installed){
            ApplicationInfo app=info.applicationInfo;if(app==null)continue;
            if((app.flags&ApplicationInfo.FLAG_INSTALLED)==0)continue;
            String label=app.packageName;
            try{String base=String.valueOf(DisplayHooks.baseLabel(app.packageName));if(!base.isEmpty())label=base;}catch(Exception ignored){}
            packages.add(app.packageName);labels.add(label+"（"+app.packageName+"）");
            boolean isSystem=(app.flags&ApplicationInfo.FLAG_SYSTEM)!=0;
            system.add(isSystem);
            Integer setting=null;try{setting=(Integer)Reflect.call(pm,"getApplicationEnabledSetting",app.packageName,id);}catch(Exception ignored){}
            // Only genuinely disabled states count as frozen. DEFAULT(0) and ENABLED(1)
            // are both enabled; treating setting!=ENABLED as frozen marked every app frozen.
            frozen.add(setting!=null&&frozenSetting(setting));
            // "multi" = user-relevant apps in a second space, never system apps.
            // Stock clone (999) has no module ownership keys, so its non-system apps are
            // the multi-open set; module-owned CLONEs use explicit ownership keys.
            if(id==CloneSlots.STOCK)multi.add(!isSystem);
            else multi.add(manualMultiFlag(manualMulti,isSystem,app.packageName));
        }
        out.putStringArray("packages",packages.toArray(new String[0]));
        out.putStringArray("labels",labels.toArray(new String[0]));
        boolean[] sys=new boolean[system.size()],frz=new boolean[frozen.size()],mlt=new boolean[multi.size()];
        for(int i=0;i<sys.length;i++){sys[i]=system.get(i);frz[i]=frozen.get(i);mlt[i]=multi.get(i);}
        out.putBooleanArray("system",sys);out.putBooleanArray("frozen",frz);out.putBooleanArray("multi",mlt);
        android.util.Log.i(ProfileHook.TAG,"list-space-packages id="+id+" apps="+packages.size()
                +" manualMulti="+countTrue(mlt));
    }
    /** Space-level freeze: disable every non-system app in the profile and force-stop its
     *  processes, but DO NOT stopUser() — stopping the user destroys the CE decryption key
     *  (unified-lock profile) so re-enabling always lands in RUNNING_LOCKED. Keeping the
     *  user running/unlocked means enable is instant and never shows "未解锁". */
    @SuppressWarnings("unchecked")
    static void freezeSpace(String action,int id,Bundle out)throws Exception{
        if(id==0||id==999)throw new SecurityException("Owner/stock profile is read-only here");
        if(user(id)==null)throw new IllegalStateException("Profile not found: "+id);
        boolean freeze="freeze".equals(action);
        if(!freeze&&!"unfreeze".equals(action))throw new IllegalArgumentException("Expected freeze|unfreeze");
        Object pkgList=Reflect.call(pm,"getInstalledPackages",0L,id);
        List<PackageInfo> installed;
        if(pkgList instanceof List) installed=(List<PackageInfo>)pkgList;
        else installed=(List<PackageInfo>)Reflect.call(pkgList,"getList");
        int changed=0;
        if(installed!=null)for(PackageInfo info:installed){
            ApplicationInfo app=info.applicationInfo;if(app==null)continue;
            if((app.flags&ApplicationInfo.FLAG_INSTALLED)==0)continue;
            if((app.flags&ApplicationInfo.FLAG_SYSTEM)!=0)continue; // never freeze system apps
            int state=freeze?PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER:PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
            try{Reflect.call(pm,"setApplicationEnabledSetting",app.packageName,state,0,id,ProfileHook.class.getPackage().getName());changed++;}
            catch(Throwable ignored){}
        }
        // Force-stop only this profile's processes via ActivityManager.forceStopPackage(pkg, userId).
        // DO NOT use `am force-stop <pkg>` — that has no --user and would kill the app in ALL profiles.
        if(freeze&&installed!=null){
            Object amgr=service("activity","android.app.IActivityManager");
            for(PackageInfo info:installed){
                ApplicationInfo app=info.applicationInfo;if(app==null)continue;
                if((app.flags&ApplicationInfo.FLAG_SYSTEM)!=0)continue;
                try{Reflect.call(amgr,"forceStopPackage",app.packageName,id);}catch(Throwable ignored){}
            }
        }
        out.putInt("changed",changed);
        out.putBoolean("running",Boolean.TRUE.equals(Reflect.call(ums,"isUserRunning",id)));
        out.putBoolean("unlocked",Boolean.TRUE.equals(Reflect.call(ums,"isUserUnlocked",id)));
    }

    /** Resolve a package's launcher Activity for the target user through IPackageManager
     *  (Binder) instead of shelling out to `cmd package resolve-activity`. Both the
     *  MAIN/LAUNCHER intent and a MAIN-only fallback are tried, mirroring the old CLI. */
    static ComponentName resolveLaunchComponent(String target,int id)throws Exception{
        return resolveLaunchComponent(target,id,0L);
    }
    static ComponentName resolveLaunchComponent(String target,int id,long flags)throws Exception{
        if(pm==null)pm=service("package","android.content.pm.IPackageManager");
        Intent query=new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        query.setPackage(target);
        ResolveInfo ri=(ResolveInfo)Reflect.call(pm,"resolveIntent",query,null,flags,id);
        if(ri==null||ri.activityInfo==null){
            query=new Intent(Intent.ACTION_MAIN);
            query.setPackage(target);
            ri=(ResolveInfo)Reflect.call(pm,"resolveIntent",query,null,flags,id);
        }
        // A just-unfrozen package may still be filtered out by PMS cache for one resolve.
        // Retry once with MATCH_DISABLED_COMPONENTS; the returned component is used as an
        // explicit setComponent(), never as a chooser query.
        if(ri==null||ri.activityInfo==null){
            if(flags==0L)return resolveLaunchComponent(target,id,(long)PackageManager.MATCH_DISABLED_COMPONENTS);
            throw new IllegalStateException("No launchable activity for "+target+" in user "+id);
        }
        return new ComponentName(ri.activityInfo.packageName,ri.activityInfo.name);
    }

    /** Start a resolved Activity in the target user through IActivityManager Binder.
     *  system_server cannot exec /system/bin/am (SELinux EACCES error=13), so the shell
     *  path is replaced by the very Binder call `am start --user` uses internally.
     *  ROMs ship either the 11-arg (no callingFeatureId) or the 12-arg signature; try
     *  the modern one first and fall back so a signature mismatch never blocks launch. */
    static void startActivityAsUser(Intent intent,int id)throws Exception{
        startActivityAsUser(service("activity","android.app.IActivityManager"),intent,id);
    }
    /** Pure Binder-call helper, callable from host regressions with a mocked IActivityManager. */
    static void startActivityAsUser(Object am,Intent intent,int id)throws Exception{
        // MIUI's XSpaceResolveActivity ("请选择要使用的应用") is triggered by bit 1 of
        // Intent.mExtendedFlags. Small-cloud clears that bit before routing an explicit
        // clone launch; do the same here so a direct 999/998 app launch never shows a
        // chooser. Harmless on ROMs without this hidden field.
        try{
            java.lang.reflect.Field f=Intent.class.getDeclaredField("mExtendedFlags");
            f.setAccessible(true);
            if(f.getType()==Integer.TYPE)f.setInt(intent,f.getInt(intent)&~2);
            else if(f.getType()==Long.TYPE)f.setLong(intent,f.getLong(intent)&~2L);
        }catch(Throwable ignored){}
        String callingPackage=ProfileHook.class.getPackage().getName();
        int flags=Intent.FLAG_ACTIVITY_NEW_TASK;
        try{
            // caller, callingPackage, intent, resolvedType, resultTo, resultWho,
            //   requestCode, flags, profilerInfo, options, userId  (11 args)
            Reflect.call(am,"startActivityAsUser",
                    null,callingPackage,intent,null,null,null,0,flags,null,null,id);
            return;
        }catch(NoSuchMethodException older){
            // caller, callingPackage, callingFeatureId, intent, resolvedType,
            //   resultTo, resultWho, requestCode, flags, profilerInfo, options, userId (12 args)
            Reflect.call(am,"startActivityAsUser",
                    null,callingPackage,null,intent,null,null,null,0,flags,null,null,id);
        }
    }

    static void spacePackageAction(String action,String target,int id,Bundle out)throws Exception{
        if(target==null)throw new IllegalArgumentException("Missing package");
        if(user(id)==null)throw new IllegalStateException("Profile not found: "+id);
        ApplicationInfo app=(ApplicationInfo)Reflect.call(pm,"getApplicationInfo",target,0L,id);
        if(app==null||(app.flags&ApplicationInfo.FLAG_INSTALLED)==0)throw new IllegalStateException("App not installed in user "+id+": "+target);
        boolean system=(app.flags&ApplicationInfo.FLAG_SYSTEM)!=0;
        if("launch".equals(action)){
            // This RPC executes inside system_server, whose SELinux domain cannot exec
            // /system/bin/cmd or /system/bin/am (ProcessBuilder -> EACCES error=13).
            // Resolve and start through the same Binder interfaces the shell tools use.
            // Frozen apps must be re-enabled first; otherwise resolveIntent may return
            // nothing and the launch silently fails. This is the "启用" path users expect:
            // one tap unfreezes and starts the app in the current space.
            boolean unfrozen=false;
            if(!system){
                Integer setting=null;
                try{setting=(Integer)Reflect.call(pm,"getApplicationEnabledSetting",target,id);}catch(Throwable ignored){}
                if(setting!=null&&frozenSetting(setting)){
                    Reflect.call(pm,"setApplicationEnabledSetting",target,
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,0,id,
                            ProfileHook.class.getPackage().getName());
                    unfrozen=true;
                }
            }
            ComponentName component=resolveLaunchComponent(target,id);
            Intent launch=new Intent(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.setComponent(component);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivityAsUser(launch,id);
            out.putBoolean("unfrozen",unfrozen);
            out.putString("component",component.flattenToString());
            out.putString("result",unfrozen?"unfrozen and started via IActivityManager":"started via IActivityManager");
            return;
        }
        if(id==0)throw new SecurityException("Owner apps are read-only here");
        if(system)throw new SecurityException("System apps cannot be changed");
        if("freeze".equals(action)||"unfreeze".equals(action)){
            int state="freeze".equals(action)?PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER:PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
            Reflect.call(pm,"setApplicationEnabledSetting",target,state,0,id,ProfileHook.class.getPackage().getName());
            out.putBoolean("complete",true);return;
        }
        if("uninstall".equals(action)){
            CountDownLatch done=new CountDownLatch(1);int[] status={Integer.MIN_VALUE};
            Binder observer=new Binder(){
                @Override protected boolean onTransact(int code,Parcel in,Parcel reply,int flags){
                    if(code==1){in.enforceInterface("android.content.pm.IPackageDeleteObserver");in.readString();status[0]=in.readInt();done.countDown();if(reply!=null)reply.writeNoException();return true;}
                    return false;
                }
            };
            Object callback=Class.forName("android.content.pm.IPackageDeleteObserver$Stub").getMethod("asInterface",IBinder.class).invoke(null,observer);
            Reflect.call(pm,"deletePackageAsUser",target,-1,callback,id,0);
            if(!done.await(25,TimeUnit.SECONDS)||status[0]!=1)throw new IllegalStateException("Uninstall failed "+status[0]);
            out.putBoolean("complete",true);return;
        }
        throw new IllegalArgumentException("Unknown package action: "+action);
    }
    static boolean trusted(int uid,int pid){
        if(uid==0)return true;
        if(uid>=10000)try{
            Object local=pm!=null?pm:service("package","android.content.pm.IPackageManager");
            String[] names=(String[])Reflect.call(local,"getPackagesForUid",uid);
            if(names!=null)for(String name:names)if(name.equals(ProfileHook.class.getPackage().getName()))return true;
        }catch(Exception ignored){ }
        if(uid!=1000)return false;
        try(FileInputStream in=new FileInputStream("/proc/"+pid+"/cmdline")){
            byte[] bytes=new byte[256];int n=in.read(bytes);int end=0;while(end<n&&bytes[end]!=0)end++;
            String process=new String(bytes,0,end,"UTF-8");
            return process.equals("com.miui.securitycore")||process.equals("com.miui.securitycore.remote")||process.startsWith("com.miui.securitycore:");
        }catch(IOException e){return false;}
    }
    static void install(ClassLoader loader)throws Exception{
        Class<?> stub=HookReflect.findClass("android.os.IUserManager$Stub",loader);
        if(Hooks.hookAllMethods(stub,"onTransact",new HookCallback(){
            @Override protected void beforeHookedMethod(Param hook)throws Throwable{
                if(Integer.valueOf(0x00584302).equals(hook.args[0])){
                    Parcel in=(Parcel)hook.args[1],reply=(Parcel)hook.args[2];
                    try{
                        in.enforceInterface("android.os.IUserManager");int id=in.readInt();in.enforceNoDataAvail();
                        long token=Binder.clearCallingIdentity();boolean owned=false;
                        try{ums=hook.thisObject;Properties p=CloneRegistry.read();if(CloneRegistry.extra(id,p)){verify(id,p);owned=true;}}finally{Binder.restoreCallingIdentity(token);}
                        reply.writeNoException();reply.writeInt(owned?1:0);
                    }catch(Throwable e){reply.writeException(new SecurityException(e.toString()));}
                    hook.setResult(true);return;
                }
                if(!Integer.valueOf(ProfileRpc.TRANSACTION).equals(hook.args[0]))return;
                Parcel data=(Parcel)hook.args[1],reply=(Parcel)hook.args[2];
                Bundle result=new Bundle();long identity=0;boolean cleared=false;
                try{
                    data.enforceInterface(ProfileRpc.TOKEN);
                    String op=data.readString(),pkg=data.readString();int id=data.readInt();data.enforceNoDataAvail();
                    boolean readonly="spaces".equals(op)||"get-options".equals(op)||"list-spaces".equals(op)||"list-space-packages".equals(op)||"app-icons".equals(op);
                    if(!readonly&&!trusted(Binder.getCallingUid(),Binder.getCallingPid()))throw new SecurityException("Only owner SecurityCore may manage XSpace");
                    if(!readonly)RuntimeHealth.requireReady();
                    ums=hook.thisObject;
                    identity=Binder.clearCallingIdentity();cleared=true;
                    if(pm==null)pm=service("package","android.content.pm.IPackageManager");
                    if(am==null)am=service("activity","android.app.IActivityManager");
                    synchronized(ProfileBackend.class){
                        if(readonly){
                            if("list-spaces".equals(op)||"list-space-packages".equals(op)||"app-icons".equals(op))execute(op,pkg,id,CloneRegistry.read(),result);
                            else result.putIntArray("ids",spaces(CloneRegistry.read()));
                            result.putString("version",BuildConfig.VERSION_NAME);
                        }
                        else if("instances".equals(op))execute(op,pkg,id,CloneRegistry.read(),result);
                        else try(FileOutputStream out=new FileOutputStream(new File(Registry.DIR,"profile-control.lock"),true);FileLock lock=out.getChannel().lock()){
                            execute(op,pkg,id,CloneRegistry.read(),result);
                        }
                    }
                }catch(Throwable e){
                    Throwable cause=e;while(cause.getCause()!=null)cause=cause.getCause();
                    result.putString("error",cause.toString());android.util.Log.e(ProfileHook.TAG,"System RPC refused/failed",e);
                }finally{if(cleared)Binder.restoreCallingIdentity(identity);}
                reply.writeNoException();reply.writeBundle(result);hook.setResult(true);
            }
        }).isEmpty())throw new IllegalStateException("XSpace system endpoint missing");
    }
    static void execute(String op,String pkg,int id,Properties p,Bundle out)throws Exception{
        if("reset-plan".equals(op)){out.putIntArray("ids",ProfileReset.plan(p));return;}
        if("reset".equals(op)){ProfileReset.remove(p);out.putBoolean("complete",true);return;}
        if("get-options".equals(op)){MiAppOptions.bundle(out);return;}
        if("clear-login-defaults".equals(op)){
            long token=MiAppOptions.requestClearLoginDefaults();
            out.putLong("clearLoginDefaults",token);out.putBoolean("complete",true);return;
        }
        if("clear-all-resolver-defaults".equals(op)){
            long token=MiAppOptions.requestClearAllResolverDefaults();
            out.putLong("clearAllResolverDefaults",token);out.putBoolean("complete",true);return;
        }
        if("list-spaces".equals(op)){listSpaces(p,out);return;}
        if("unlock-space".equals(op)){UnlockHelper.unlock(id,pkg,out);return;}
        if("unlock-space-stored".equals(op)){
            String pin=MiAppOptions.unlockPinPlain();
            if(pin==null||pin.length()==0)throw new IllegalStateException("未设置解锁 PIN");
            UnlockHelper.unlock(id,pin,out);return;
        }
        if("set-space-state".equals(op)){setSpaceState(pkg,id,p,out);return;}
        if("create-space".equals(op)){createSpace(p,out);return;}
        if("rename-space".equals(op)){renameSpace(pkg,id,p,out);return;}
        if("set-space-freeze".equals(op)){freezeSpace(pkg,id,out);return;}
        if("list-space-packages".equals(op)){listSpacePackages(id,p,out);return;}
        if("app-icons".equals(op)){appIconsBatch(pkg,id,out);return;}
        if("space-package-action".equals(op)){
            String[] parts=pkg==null?new String[0]:pkg.split("\\|",2);
            if(parts.length!=2)throw new IllegalArgumentException("Expected action|package");
            spacePackageAction(parts[0],parts[1],id,out);return;
        }
        if("set-option".equals(op)){
            MiAppOptions.set(pkg,id!=0);out.putBoolean(pkg,id!=0);return;
        }
        if("set-resolver-mode".equals(op)){
            MiAppOptions.setResolverMode(id!=0);out.putBoolean("generalResolverMode",id!=0);return;
        }
        if("set-resolver-exceptions".equals(op)){
            MiAppOptions.setResolverExceptions(pkg);out.putString("resolverExceptions",pkg);return;
        }
        if("set-unlock-pin".equals(op)){
            MiAppOptions.setUnlockPin(pkg);out.putBoolean("complete",true);return;
        }
        if("set-space-auto-boot".equals(op)){
            if(id<=0)throw new IllegalArgumentException("Invalid space");
            MiAppOptions.setAutoBootSpace(id,"1".equals(pkg));out.putBoolean("autoBootSpace","1".equals(pkg));return;
        }
        if("boot-spaces".equals(op)){
            ArrayList<Integer> booted=new ArrayList<Integer>();ArrayList<Integer> keptOff=new ArrayList<Integer>();StringBuilder errors=new StringBuilder();
            for(int space:spaces(p))try{
                int decision=BootPolicy.decide(MiAppOptions.autoBootSpace(space),MiAppOptions.isSpaceDisabled(space));
                if(decision==BootPolicy.BOOT)boot(space);
                else if(decision==BootPolicy.KEEP_OFF){stopUserForce(space);keptOff.add(space);}
            }catch(Exception e){if(errors.length()>0)errors.append('\n');errors.append(space).append(": ").append(e);}
            int[] result=new int[booted.size()];for(int i=0;i<result.length;i++)result[i]=booted.get(i);
            int[] off=new int[keptOff.size()];for(int i=0;i<off.length;i++)off[i]=keptOff.get(i);
            out.putIntArray("booted",result);out.putIntArray("keptOff",off);out.putString("errors",errors.toString());return;
        }
        if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())throw new IllegalArgumentException("Invalid package");
        if("instances".equals(op)){out.putIntArray("ids",instances(pkg,p));return;}
        if("add".equals(op)){
            if(!installed(pkg,0))throw new IllegalStateException("Original application missing");
            ApplicationInfo original=(ApplicationInfo)Reflect.call(pm,"getApplicationInfo",pkg,0L,0);
            if((original.flags&ApplicationInfo.FLAG_SYSTEM)!=0)throw new SecurityException("System applications cannot be cloned here");
            id=CloneSlots.next(instances(pkg,p));
            if(id==CloneSlots.STOCK){out.putBoolean("stock",true);out.putInt("user",id);return;}
            android.util.SparseBooleanArray removing=(android.util.SparseBooleanArray)HookReflect.getObjectField(ums,"mRemovingUserIds");
            if(removing.get(id))throw new IllegalStateException("这个分身空间刚被删除，需要重启后才能重新创建。");
            if(user(id)!=null)verify(id,p);
            if(user(id)==null){
                String token=UUID.randomUUID().toString();p.setProperty("space."+id,"pending:"+token);p.setProperty("pending."+id,token);CloneRegistry.write(p);
                try{
                    Object u=Reflect.call(ums,"createProfileForUserWithThrow",CloneRegistry.name(id),CloneRegistry.TYPE,0,0,null);
                    if(!Integer.valueOf(id).equals(field(u,"id")))throw new IllegalStateException("Unexpected created profile ID");
                    p.setProperty("space."+id,field(u,"serialNumber").toString());p.remove("pending."+id);CloneRegistry.write(p);
                }catch(Exception e){if(user(id)==null){p.remove("space."+id);p.remove("pending."+id);CloneRegistry.write(p);}throw e;}
            }
            verify(id,p);boot(id);
            if(!Integer.valueOf(1).equals(Reflect.call(pm,"installExistingPackageAsUser",pkg,id,4210688,4,null))||!installed(pkg,id))throw new IllegalStateException("Native package install failed");
            p.setProperty("app."+id+"."+pkg,field(user(id),"serialNumber").toString());CloneRegistry.write(p);
            invalidateAppInfos(id);
            out.putInt("user",id);out.putIntArray("ids",instances(pkg,p));return;
        }
        if("add-to-space".equals(op)){
            // Explicit target variant of "add": the app-management menu already knows which
            // CLONE the user picked, so do not fall through to CloneSlots.next().
            if(!installed(pkg,0))throw new IllegalStateException("Original application missing");
            ApplicationInfo original=(ApplicationInfo)Reflect.call(pm,"getApplicationInfo",pkg,0L,0);
            if((original.flags&ApplicationInfo.FLAG_SYSTEM)!=0)throw new SecurityException("System applications cannot be cloned here");
            if(id<CloneRegistry.MIN||id>CloneRegistry.MAX||id==CloneSlots.STOCK)throw new SecurityException("Invalid clone target");
            verify(id,p);
            android.util.SparseBooleanArray removing=(android.util.SparseBooleanArray)HookReflect.getObjectField(ums,"mRemovingUserIds");
            if(removing!=null&&removing.get(id))throw new IllegalStateException("这个分身空间刚被删除，需要重启后才能重新创建。");
            if(user(id)==null)throw new IllegalStateException("Profile not found: "+id);
            boot(id);
            if(installed(pkg,id)){
                out.putBoolean("already",true);out.putInt("user",id);out.putIntArray("ids",instances(pkg,p));return;
            }
            if(!Integer.valueOf(1).equals(Reflect.call(pm,"installExistingPackageAsUser",pkg,id,4210688,4,null))||!installed(pkg,id))
                throw new IllegalStateException("Install to space failed");
            p.setProperty("app."+id+"."+pkg,field(user(id),"serialNumber").toString());CloneRegistry.write(p);
            invalidateAppInfos(id);
            out.putBoolean("added",true);out.putInt("user",id);out.putIntArray("ids",instances(pkg,p));return;
        }
        if(id==999){
            verify(id,p);
            if("start".equals(op)){if(!installed(pkg,id))throw new IllegalStateException("Instance missing");boot(id);out.putInt("user",id);return;}
            if("remove".equals(op)){
                for(int other:instances(pkg,p))if(other!=0&&other!=999)throw new IllegalStateException("请先删除其余分身，再删除系统分身。");
                out.putBoolean("stock",true);out.putInt("user",999);return;
            }
        }
        if(id<CloneRegistry.MIN||id>CloneRegistry.MAX)throw new SecurityException("Invalid clone target");
        verify(id,p);
        if("start".equals(op)){if(!installed(pkg,id))throw new IllegalStateException("Instance missing");boot(id);out.putInt("user",id);return;}
        if("remove".equals(op)){
            String key="app."+id+"."+pkg;
            if(!field(user(id),"serialNumber").toString().equals(p.getProperty(key)))throw new SecurityException("Instance installation not owned");
            if(installed(pkg,id)){
                CountDownLatch done=new CountDownLatch(1);int[] status={Integer.MIN_VALUE};
                Binder callback=new Binder(){
                    @Override protected boolean onTransact(int code,Parcel in,Parcel reply,int flags){
                        if(code==1){in.enforceInterface("android.content.pm.IPackageDeleteObserver");in.readString();status[0]=in.readInt();done.countDown();if(reply!=null)reply.writeNoException();return true;}return false;
                    }
                };
                Object observer=Class.forName("android.content.pm.IPackageDeleteObserver$Stub").getMethod("asInterface",IBinder.class).invoke(null,callback);
                Reflect.call(pm,"deletePackageAsUser",pkg,-1,observer,id,0);
                if(!done.await(25,TimeUnit.SECONDS)||status[0]!=1||installed(pkg,id))throw new IllegalStateException("Instance removal failed "+status[0]);
            }
            p.remove(key);CloneRegistry.write(p);invalidateAppInfos(id);out.putIntArray("ids",instances(pkg,p));return;
        }
        throw new IllegalArgumentException("Unknown operation "+op);
    }
}
