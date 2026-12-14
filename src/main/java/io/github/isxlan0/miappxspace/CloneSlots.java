package io.github.isxlan0.miappxspace;

/** Fixed identities; gaps never renumber another application's data. */
final class CloneSlots {
    static final int STOCK=999;
    // Module-owned native CLONE slots. 998..991 give eight extra spaces in
    // addition to the stock 999; display numbers are 1001-id (2..10).
    static final int EXTRA_MAX=998, EXTRA_MIN=991;
    static final int MAX_CLONES=1+(EXTRA_MAX-EXTRA_MIN+1);
    static final int[] USERS=buildUsers();

    private static int[] buildUsers(){
        int[] users=new int[MAX_CLONES];
        users[0]=STOCK;
        int i=1;
        for(int id=EXTRA_MAX;id>=EXTRA_MIN;id--,i++)users[i]=id;
        return users;
    }

    static boolean contains(int[] ids,int target){for(int id:ids)if(id==target)return true;return false;}
    static int count(int[] ids){int count=0;for(int id:ids)if(id!=0)count++;return count;}
    static boolean allowed(int id){return id==STOCK||(id>=EXTRA_MIN&&id<=EXTRA_MAX);}
    static int next(int[] ids){
        if(count(ids)>=MAX_CLONES)throw new IllegalStateException("每个应用最多 "+MAX_CLONES+" 个分身，连同主应用共 "+(MAX_CLONES+1)+" 个；请先删除不需要的分身。");
        for(int id:USERS)if(!contains(ids,id))return id;
        throw new IllegalStateException("没有可用的分身位置。");
    }
    static void requireCreate(int[] ids,int id){
        if(!allowed(id))throw new IllegalArgumentException("只能创建系统 "+STOCK+" 和模块 "+EXTRA_MAX+"～"+EXTRA_MIN+" 这些分身。");
        if(contains(ids,id))throw new IllegalStateException("这个分身已经存在。");
        int next=next(ids);
        if(id!=next)throw new IllegalStateException("请先创建应用"+(1001-next)+"（空间 "+next+"）。");
    }
    static String label(CharSequence base,int id){return base.toString()+(id==0?"":Integer.toString(1001-id));}
    static String description(int id){return id==0?"主应用":id==STOCK?"系统分身":"分身 "+(1000-id);}
}
