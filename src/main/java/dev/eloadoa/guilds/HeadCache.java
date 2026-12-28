package dev.eloadoa.guilds;

import java.util.*;

/** Main-thread-only, bounded cache for resolved skins and failed lookup cooldowns. */
final class HeadCache<T> {
    private record Entry<T>(T value,long expires) {}
    private final int capacity,maxPending;
    private final long successTtl,failureTtl;
    private final Map<UUID,Entry<T>> entries=new LinkedHashMap<>(16,0.75f,true);
    private final Map<UUID,Long> pending=new HashMap<>();
    private long sequence;

    HeadCache(int capacity,int maxPending,long successTtl,long failureTtl){
        this.capacity=capacity;this.maxPending=maxPending;
        this.successTtl=successTtl;this.failureTtl=failureTtl;
    }
    private Entry<T> current(UUID id,long now){
        Entry<T> entry=entries.get(id);
        if(entry!=null&&now>=entry.expires()){entries.remove(id);return null;}
        return entry;
    }
    T get(UUID id,long now){
        Entry<T> entry=current(id,now);
        return entry==null?null:entry.value();
    }
    long begin(UUID id,long now){
        if(current(id,now)!=null||pending.containsKey(id)||pending.size()>=maxPending)return 0;
        long token=++sequence;pending.put(id,token);return token;
    }
    void remember(UUID id,T value,long now){
        pending.remove(id);
        entries.put(id,new Entry<>(value,now+(value==null?failureTtl:successTtl)));
        while(entries.size()>capacity)entries.remove(entries.keySet().iterator().next());
    }
    boolean finish(UUID id,long token,T value,long now){
        if(!Objects.equals(pending.get(id),token))return false;
        remember(id,value,now);return true;
    }
    void clear(){entries.clear();pending.clear();}
}
