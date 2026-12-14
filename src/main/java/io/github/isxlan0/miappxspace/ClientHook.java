package io.github.isxlan0.miappxspace;


final class ClientHook {
    static void install(PackageContext p)throws Throwable{
        Class<?> xspace=HookReflect.findClass("miui.securityspace.XSpaceUserHandle",p.classLoader);
        HookReflect.findAndHookMethod(xspace,"isXSpaceUserId",int.class,new HookCallback(){
            @Override protected void afterHookedMethod(Param m){if(ProfileRpc.extra((Integer)m.args[0]))m.setResult(true);}
        });
        // Let MIUI's normal user-badged icon path paint the native XSpace badge
        // for 999 and module-owned clone users. Numbering stays in the title.
        Class<?> pm=HookReflect.findClass("android.app.ApplicationPackageManager",p.classLoader);
        Hooks.hookAllMethods(pm,"getUserBadgedLabel",new HookCallback(){
            @Override protected void beforeHookedMethod(Param m)throws Throwable{
                int id=(Integer)Reflect.call(m.args[1],"getIdentifier");
                if(id==999||ProfileRpc.extra(id))m.setResult(m.args[0]);
            }
        });
        Hooks.log(ProfileHook.TAG+": client hooks ready "+p.packageName+"/"+p.processName);
    }
}
