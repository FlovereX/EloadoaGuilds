package dev.eloadoa.guilds;

import java.util.*;

/** Coalesces multiple donation commands before the next tick. No historical credit. */
final class DonationTracker {
    /** /donate hands in one held stack. More than this from an empty counter is old history reappearing. */
    static final long FIRST_LIMIT=64;
    private static final int MAX_KNOWN=10_000;
    record Pending(UUID guild,long before){}
    private final Map<UUID,Pending> pending=new HashMap<>();
    /** Highest total ever read per player. Never lowered, so a brief low reading cannot reopen old donations. */
    private final Map<UUID,Long> highest=new LinkedHashMap<>(16,0.75f,true){
        private static final long serialVersionUID=1;
        @Override protected boolean removeEldestEntry(Map.Entry<UUID,Long> eldest){return size()>MAX_KNOWN;}
    };
    void observe(UUID player,long total){if(total>0)highest.merge(player,total,Math::max);}
    boolean known(UUID player){return highest.getOrDefault(player,0L)>0;}
    Pending begin(UUID player,UUID guild,long total){
        if(total<0||pending.containsKey(player))return null;
        observe(player,total);
        Pending p=new Pending(guild,total);pending.put(player,p);return p;
    }
    boolean current(UUID player,Pending p){return pending.get(player)==p;}
    long finish(UUID player,Pending p,UUID guild,long total){
        if(!current(player,p))return 0;
        pending.remove(player);
        long seen=highest.getOrDefault(player,0L);observe(player,total);
        // Past the highest total, only the part above it is new. Below it, Foreman itself was reset.
        long base=total>=seen?seen:p.before(),amount=total-base;
        return !p.guild().equals(guild)||amount<=0||base==0&&amount>FIRST_LIMIT?0:amount;
    }
    void reset(UUID player){pending.remove(player);}
    void clear(){pending.clear();highest.clear();}
}
