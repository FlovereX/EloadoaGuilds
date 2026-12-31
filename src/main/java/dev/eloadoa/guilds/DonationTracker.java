package dev.eloadoa.guilds;

import java.util.*;
import java.util.function.LongSupplier;

/**
 * Turns Foreman's lifetime totals into credit for observed /donate commands only. No historical credit.
 *
 * A total below the highest one known is either a real Foreman reset or a bad reading. It is not used as
 * a baseline until it has stayed consistent for a minute. Credit is never more than one held stack per
 * observed command; a larger rise means a reading was wrong, so nothing is credited.
 */
final class DonationTracker {
    /** /donate hands in the held stack. */
    static final long STACK=64;
    static final long CONFIRM_TICKS=1200;
    private static final int MAX_KNOWN=10_000;
    /** Commands are counted from the last good reading, so each step of the total is checked on its own. */
    static final class Pending {
        private final UUID guild;private final long before;private long last;private int commands=1;private boolean wrong;
        private Pending(UUID guild,long before){this.guild=guild;this.before=last=before;}
    }
    /** What is known about one player's total, plus a lower counter that is still being confirmed. */
    private static final class Known {long total,lower,since;int commands;boolean doubt;}
    private final LongSupplier ticks;
    private final Map<UUID,Pending> pending=new HashMap<>();
    private final Map<UUID,Known> known=new LinkedHashMap<>(16,0.75f,true){
        private static final long serialVersionUID=1;
        @Override protected boolean removeEldestEntry(Map.Entry<UUID,Known> eldest){return size()>MAX_KNOWN;}
    };
    DonationTracker(){this(()->System.nanoTime()/50_000_000L);}
    DonationTracker(LongSupplier ticks){this.ticks=ticks;}
    /** Credit already stored for the guild was once part of the total. Used only until a total is known. */
    void history(UUID player,long credited){if(credited>0&&!known.containsKey(player))observe(player,credited);}
    /** Records a reading. True if it can be trusted as the player's current total. */
    boolean observe(UUID player,long total){
        if(total<0)return false;
        Known k=known.computeIfAbsent(player,id->new Known());long now=ticks.getAsLong();
        if(total>=k.total){k.total=total;k.doubt=false;return true;}
        // The lower counter may only grow by what observed commands explain; otherwise start over.
        boolean consistent=k.doubt&&total>=k.lower&&total-k.lower<=STACK*k.commands;
        if(!consistent){k.doubt=true;k.since=now;}
        k.lower=total;k.commands=0;
        if(now-k.since<CONFIRM_TICKS)return false;
        k.total=total;k.doubt=false;return true;
    }
    /** Counts another command, whose total could not be read, towards a running check. */
    boolean repeated(UUID player){
        Pending p=pending.get(player);if(p==null)return false;
        p.commands++;return true;
    }
    /** Null when a check is already running or the total cannot be trusted yet. */
    Pending begin(UUID player,UUID guild,long total){
        if(total<0)return null;
        Pending running=pending.get(player);
        if(running!=null){
            if(total<running.last)running.commands++;
            else{running.wrong|=excessive(running,total);running.last=total;running.commands=1;}
            return null;
        }
        if(!observe(player,total)){known.get(player).commands++;return null;}
        Pending p=new Pending(guild,total);pending.put(player,p);return p;
    }
    boolean current(UUID player,Pending p){return p!=null&&pending.get(player)==p;}
    /** Totals only rise while a donation is checked, so a lower one is a bad reading. */
    boolean readable(Pending p,long total){return total>=p.last;}
    /** True when the rise is more than the observed commands can hand in. */
    boolean excessive(Pending p,long total){return p.wrong||total-p.last>STACK*p.commands;}
    long finish(UUID player,Pending p,UUID guild,long total){
        if(!current(player,p))return 0;
        pending.remove(player);
        if(!readable(p,total)||excessive(p,total))return 0;
        observe(player,total);
        return p.guild.equals(guild)?total-p.before:0;
    }
    void reset(UUID player){pending.remove(player);}
    void clear(){pending.clear();known.clear();}
}
