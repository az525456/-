package io.github.isxlan0.miappxspace;

import android.content.*;
import android.content.pm.ActivityInfo;
import android.os.Binder;

import java.util.*;

final class ProfileRouting {
    // MIUI records a selected-instance callback route as
    // "aimPkg@callingPackage -> callingUserId". After the u0
    // XSpaceResolveActivity re-launches the chosen instance, that callingUserId
    // is always 0 regardless of which space started the login, so MIUI caches 0
    // for every non-owner space. SDKs that call back with a brand-new Intent
    // (no resultTo) then resolve and start in u0; QQ uses resultTo and is fine.
    // 1.0.65: source pinning is intentionally limited to the WeChat/Alipay set.
    // 1.0.64 generalised it to every resolver and broke QQ (which relies on
    // resultTo) and digital-identity (IdentityCredentialStore) callbacks.
    // Only non-owner callers are corrected: stock 999 and module-owned
    // 998..991, never owner space 0. The chooser itself stays fully general.
    private static final Set<String> LEGACY_SSO_AIMS=new HashSet<String>(Arrays.asList(
        "com.tencent.mm", "com.eg.android.AlipayGphone"));
    private static final Map<String,long[]> PENDING_CLONE_RESOLVERS=new HashMap<>();
    private static final long RESOLVER_WINDOW_MS=120000L;
    static void noteCloneResolver(String aim,String calling,int source){
        if(aim==null||calling==null)return;
        if(MiAppOptions.isResolverException(aim))return;
        // Compat mode disables source pinning entirely (pre-1.0.63 behaviour).
        if(!MiAppOptions.generalResolverMode())return;
        // General mode pins only SDKs that call back with a brand-new Intent
        // (no resultTo). QQ and identity-auth rely on resultTo / HAL routing;
        // pinning them rewrites MIUI's cached relation and breaks callbacks.
        if(!LEGACY_SSO_AIMS.contains(aim))return;
        if(source!=CloneSlots.STOCK&&!ProfileHook.extra(source))return;
        synchronized(PENDING_CLONE_RESOLVERS){
            PENDING_CLONE_RESOLVERS.put(aim+"@"+calling,new long[]{source,android.os.SystemClock.elapsedRealtime()});
        }
    }
    static int consumeCloneResolver(String aim,String calling){
        if(aim==null||calling==null)return -1;
        synchronized(PENDING_CLONE_RESOLVERS){
            long[] record=PENDING_CLONE_RESOLVERS.remove(aim+"@"+calling);
            if(record==null||android.os.SystemClock.elapsedRealtime()-record[1]>RESOLVER_WINDOW_MS)return -1;
            return (int)record[0];
        }
    }
    static boolean listed(Class<?> c,String field,String value)throws Exception{
        Object set=HookReflect.getStaticObjectField(c,field);return set instanceof Collection&&((Collection<?>)set).contains(value);
    }
    private static boolean directAllowed(HookCallback.Param m,Intent intent,String pkg,String calling,String action)throws Throwable{
        return intent.hasExtra("android.intent.extra.auth_to_call_xspace")&&Boolean.TRUE.equals(Reflect.call(m.thisObject,"checkCallXSpacePermission",calling))
            ||"com.xiaomi.gamecenter.sdk.service".equals(pkg)
            ||"com.xiaomi.xmsf".equals(calling)
            ||"com.sina.weibo.sdk.action.ACTION_SDK_REQ_ACTIVITY".equals(action)
            ||(pkg+".wxapi.WXEntryActivity").equals(intent.getComponent()==null?"":intent.getComponent().getClassName())
            ||Boolean.TRUE.equals(Reflect.call(m.thisObject,"isHideApp",pkg));
    }
    /** 1.0.64: user-managed exceptions keep direct-launch semantics in both modes. */
    static boolean chooserExempt(String pkg){
        return MiAppOptions.isResolverException(pkg);
    }
    private static void showResolver(HookCallback.Param m,Intent intent,String pkg,String calling,int caller,int[] ids)throws Throwable{
        Intent resolver=(Intent)Reflect.call(m.thisObject,"getResolverActivity",intent,pkg,(Integer)m.args[4],calling);
        resolver.putExtra("io.github.isxlan0.miappxspace.source_user",caller);
        resolver.putExtra("android.intent.extra.xspace_cached_uid",0);
        noteCloneResolver(pkg,calling,caller);
        android.util.Log.i(ProfileHook.TAG,"Native resolver for "+pkg+" instances="+Arrays.toString(ids)+" from="+caller);
        m.setResult(resolver);
    }
    static void check(HookCallback.Param m)throws Throwable{
        Intent intent=(Intent)m.args[2];ActivityInfo info=(ActivityInfo)m.args[1];
        int target=(Integer)m.args[5],caller=(Integer)m.args[7];String calling=(String)m.args[6];
        boolean targetExtra=ProfileHook.extra(target),callerExtra=ProfileHook.extra(caller);
        if(caller!=0&&caller!=999&&!callerExtra)return;
        if(intent==null)return;
        String pkg=info!=null?info.packageName:intent.getComponent()!=null?intent.getComponent().getPackageName():intent.getPackage();
        if(pkg==null||pkg.equals(calling)||!Boolean.TRUE.equals(Reflect.call(m.thisObject,"isPublicIntent",intent,calling,info))){if(targetExtra||callerExtra)m.setResult(intent);return;}
        long token=Binder.clearCallingIdentity();int[] ids;
        try{
            if(ProfileBackend.pm==null)ProfileBackend.pm=ProfileBackend.service("package","android.content.pm.IPackageManager");
            if(ProfileBackend.ums==null)ProfileBackend.ums=ProfileBackend.service("user","android.os.IUserManager");
            ids=ProfileBackend.instances(pkg,CloneRegistry.read());
        }finally{Binder.restoreCallingIdentity(token);}
        boolean hasExtra=false;for(int id:ids)if(ProfileHook.extra(id))hasExtra=true;
        if(!hasExtra&&!callerExtra&&!targetExtra)return;
        if(intent.hasExtra("android.intent.extra.xspace_userid_selected")){
            if(targetExtra||callerExtra){
                intent.removeExtra("android.intent.extra.xspace_resolve_intent_again");
                Class<?> compat=HookReflect.findClass("miui.securityspace.XSpaceIntentCompat",m.thisObject.getClass().getClassLoader());
                HookReflect.callStaticMethod(compat,"prepareToLeaveUser",intent,caller);
                Reflect.call(m.thisObject,"putCachedCallingRelation",pkg,calling,caller);m.setResult(intent);
            }
            return;
        }
        if((intent.getFlags()&1048576)!=0||Intent.ACTION_MAIN.equals(intent.getAction())&&intent.hasCategory(Intent.CATEGORY_LAUNCHER)){
            if(targetExtra||callerExtra)m.setResult(intent);return;
        }
        Class<?> manager=m.thisObject.getClass();String action=intent.getAction();
        if((listed(manager,"sCrossUserCallingPackagesWhiteList",calling)&&!listed(manager,"sPublicActionList",action))||listed(manager,"sCrossUserAimPackagesWhiteList",pkg)){
            if(targetExtra||callerExtra)m.setResult(intent);return;
        }
        // Module-owned clone callers (998..991) are the only case that must not
        // fall into the cached-relation shortcut. Main space and stock 999 keep
        // the original order exactly: cached first, resolver only for hasExtra.
        if(callerExtra&&ids.length>=1){
            if(chooserExempt(pkg)||directAllowed(m,intent,pkg,calling,action)){m.setResult(intent);return;}
            showResolver(m,intent,pkg,calling,caller,ids);return;
        }
        int cached=(Integer)Reflect.call(m.thisObject,"getToUserIdFromCachedCallingRelation",pkg,calling);
        if(cached!=-10000){intent.putExtra("android.intent.extra.xspace_cached_uid",cached);m.setResult(intent);return;}
        if(ids.length>1&&hasExtra){
            if(chooserExempt(pkg)||directAllowed(m,intent,pkg,calling,action)){m.setResult(intent);return;}
            showResolver(m,intent,pkg,calling,caller,ids);return;
        }
        if(callerExtra&&ids.length==1&&ids[0]==0){
            Class<?> compat=HookReflect.findClass("miui.securityspace.XSpaceIntentCompat",manager.getClassLoader());
            HookReflect.callStaticMethod(compat,"prepareToLeaveUser",intent,caller);
            intent.putExtra("android.intent.extra.xspace_cached_uid",0);intent.putExtra("calling_relation",true);m.setResult(intent);
        }else if(targetExtra||callerExtra)m.setResult(intent);
    }
}
