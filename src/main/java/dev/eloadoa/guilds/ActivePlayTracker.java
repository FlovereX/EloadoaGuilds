package dev.eloadoa.guilds;

import java.util.*;

/** Session-only sampled activity. No offline credit or missed-tick catch-up. */
final class ActivePlayTracker {
    private static final long MIN_INTERVAL=55_000L,MAX_INTERVAL=90_000L;
    private record Session(UUID guild,String world,long sample,int minutes) {}
    private final Map<UUID,Session> sessions=new HashMap<>();
    private final Map<UUID,Long> lastActivity=new HashMap<>();
    private final int minutesPerAward;
    ActivePlayTracker(int minutesPerAward){if(minutesPerAward<1||minutesPerAward>60)throw new IllegalArgumentException();this.minutesPerAward=minutesPerAward;}
    void activity(UUID player,long now){lastActivity.put(player,now);}
    void reset(UUID player){sessions.remove(player);lastActivity.remove(player);}
    void clear(){sessions.clear();lastActivity.clear();}
    boolean sample(UUID player,UUID guild,String world,long now){
        if(guild==null||world==null){reset(player);return false;}
        Session prior=sessions.get(player);
        if(prior==null||!prior.guild().equals(guild)||!prior.world().equals(world)){
            sessions.put(player,new Session(guild,world,now,0));return false;
        }
        long elapsed=now-prior.sample();Long active=lastActivity.get(player);
        boolean valid=elapsed>=MIN_INTERVAL&&elapsed<=MAX_INTERVAL&&active!=null&&active>prior.sample()&&active<=now;
        int minutes=valid?prior.minutes()+1:0;
        boolean award=minutes>=minutesPerAward;
        sessions.put(player,new Session(guild,world,now,award?0:minutes));return award;
    }
}
