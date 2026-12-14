package io.github.isxlan0.miappxspace;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.util.Log;

import java.util.Properties;

/** Normalize management launches before resolving an activity in a clone with no settings APK. */
final class ManagementRouting {
    static final String CLONE_RESOLVER_SOURCE="io.github.isxlan0.miappxspace.source_user";

    static boolean isXSpaceResolveIntent(Intent intent){
        if(intent==null)return false;
        ComponentName component=intent.getComponent();
        return component!=null
            && "com.miui.securitycore".equals(component.getPackageName())
            && "com.miui.xspace.ui.activity.XSpaceResolveActivity".equals(component.getClassName());
    }

    static boolean cloneResolver(Intent intent){
        // Kept for the management settings route; it intentionally requires the
        // module source extra because that path starts before checkXSpaceControl.
        return isXSpaceResolveIntent(intent)&&ProfileHook.extra(intent.getIntExtra(CLONE_RESOLVER_SOURCE,0));
    }

    private static boolean cloneSource(Object request,Intent resolver){
        if(!isXSpaceResolveIntent(resolver))return false;
        int source=resolver.getIntExtra(CLONE_RESOLVER_SOURCE,0);
        if(ProfileHook.extra(source))return true;
        try{
            int realUid=HookReflect.getIntField(request,"realCallingUid");
            // Android encodes uid as userId * 100000 + appUid; avoid hidden UserHandle API.
            return ProfileHook.extra(realUid/100000);
        }catch(Throwable ignored){return false;}
    }

    private static void pinResolverRequest(Object request,String stage){
        try{
            int before=HookReflect.getIntField(request,"userId");
            if(before==0)return;
            HookReflect.setIntField(request,"userId",0);
            Log.i(ProfileHook.TAG,"Clone resolver pinned to u0 after "+stage+" userId="+before+" (1.0.10)");
        }catch(Throwable error){
            Log.e(ProfileHook.TAG,"Clone resolver Request pin failed at "+stage+": "+error);
        }
    }

    static Intent normalize(Intent intent,int launchUser)throws Exception{
        if(!ManagementIntent.supported(intent))return null;
        if(launchUser!=0&&!DisplayHooks.isClone(launchUser))return null;
        int user=ManagementIntent.user(intent,launchUser);
        if(!DisplayHooks.isClone(user))return null;
        String pkg=ManagementIntent.packageName(intent);
        if(pkg==null||!Registry.PACKAGE.matcher(pkg).matches())throw new IllegalArgumentException("Missing managed package");
        if(ProfileBackend.pm==null)ProfileBackend.pm=ProfileBackend.service("package","android.content.pm.IPackageManager");
        if(ProfileBackend.ums==null)ProfileBackend.ums=ProfileBackend.service("user","android.os.IUserManager");
        Properties registry=CloneRegistry.read();ProfileBackend.verify(user,registry);
        ApplicationInfo app=(ApplicationInfo)Reflect.call(ProfileBackend.pm,"getApplicationInfo",pkg,0L,user);
        if(app==null||(app.flags&ApplicationInfo.FLAG_INSTALLED)==0)
            throw new IllegalStateException("Application is not installed for user "+user);
        return ManagementIntent.withIdentity(intent,user,app.uid);
    }

    static void install(ClassLoader loader)throws Exception{
        Class<?> supervisor=HookReflect.findClass("com.android.server.wm.ActivityTaskSupervisor",loader);
        HookReflect.findAndHookMethod("com.android.server.wm.ActivityStarter$Request",loader,
            "resolveActivity",supervisor,new HookCallback(){
                @Override protected void beforeHookedMethod(Param m)throws Throwable{
                    Intent intent=(Intent)HookReflect.getObjectField(m.thisObject,"intent");
                    String caller=(String)HookReflect.getObjectField(m.thisObject,"callingPackage");
                    if(!ManagementIntent.caller(caller)||!ManagementIntent.supported(intent))return;
                    int launchUser=HookReflect.getIntField(m.thisObject,"userId");
                    long token=Binder.clearCallingIdentity();
                    try{
                        Intent corrected=normalize(intent,launchUser);if(corrected==null)return;
                        HookReflect.setObjectField(m.thisObject,"intent",corrected);
                        HookReflect.setIntField(m.thisObject,"userId",0);
                    }catch(Exception error){
                        // Abort a stale clone request; falling back would edit the owner application.
                        Log.e(ProfileHook.TAG,"Clone settings launch refused",error);
                        m.setThrowable(new IllegalStateException("Cannot resolve clone settings identity",error));
                    }finally{Binder.restoreCallingIdentity(token);}
                }
                @Override protected void afterHookedMethod(Param m)throws Throwable{
                    // checkXSpaceControl replaces request.intent with the resolver only
                    // inside resolveActivity. The userId must be pinned after that return.
                    Intent intent=(Intent)HookReflect.getObjectField(m.thisObject,"intent");
                    if(!cloneSource(m.thisObject,intent))return;
                    pinResolverRequest(m.thisObject,"Request.resolveActivity");
                }
            });
        installResolveXSpaceIntent(loader);
    }

    private static void installResolveXSpaceIntent(ClassLoader loader){
        try{
            Class<?> impl=HookReflect.findClass("com.android.server.wm.ActivityStarterImpl",loader);
            if(Hooks.hookAllMethods(impl,"resolveXSpaceIntent",new HookCallback(){
                @Override protected void afterHookedMethod(Param m)throws Throwable{
                    if(m.args==null||m.args.length==0||m.thisObject==null)return;
                    // thisObject is the ActivityStarterImpl; args[0] is the Request.
                    Object request=m.args[0];
                    Intent intent=(Intent)HookReflect.getObjectField(request,"intent");
                    if(!cloneSource(request,intent))return;
                    pinResolverRequest(request,"ActivityStarterImpl.resolveXSpaceIntent");
                }
            }).isEmpty())throw new NoSuchMethodException("resolveXSpaceIntent");
            Log.i(ProfileHook.TAG,"Clone resolver post-hook installed: ActivityStarterImpl.resolveXSpaceIntent");
        }catch(Throwable error){
            Log.w(ProfileHook.TAG,"ActivityStarterImpl.resolveXSpaceIntent post-hook unavailable: "+error);
        }
    }
}
