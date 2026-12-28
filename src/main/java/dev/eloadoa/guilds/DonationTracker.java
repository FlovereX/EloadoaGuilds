package dev.eloadoa.guilds;

import java.util.*;

/** Coalesces multiple donation commands before the next tick. No historical credit. */
final class DonationTracker {
    record Pending(UUID guild,long before){}
    private final Map<UUID,Pending> pending=new HashMap<>();
    Pending begin(UUID player,UUID guild,long total){
        if(total<0||pending.containsKey(player))return null;
        Pending p=new Pending(guild,total);pending.put(player,p);return p;
    }
    boolean current(UUID player,Pending p){return pending.get(player)==p;}
    long finish(UUID player,Pending p,UUID guild,long total){
        if(!current(player,p))return 0;
        pending.remove(player);
        return !p.guild().equals(guild)||total<p.before()?0:total-p.before();
    }
    void reset(UUID player){pending.remove(player);}
    void clear(){pending.clear();}
}
