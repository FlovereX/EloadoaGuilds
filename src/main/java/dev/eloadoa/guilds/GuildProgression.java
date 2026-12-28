package dev.eloadoa.guilds;

/** A deterministic, non-economic level curve (total XP at each level). */
final class GuildProgression {
    static final int MAX_LEVEL=50;
    static long threshold(int level) {
        if(level<1||level>MAX_LEVEL)throw new IllegalArgumentException("Invalid guild level");
        return 250L*(level-1)*level;
    }
    static long maxXp(){return threshold(MAX_LEVEL);}
    static int level(long xp) {
        int lo=1,hi=MAX_LEVEL;
        while(lo<hi){int mid=(lo+hi+1)/2;if(threshold(mid)<=xp)lo=mid;else hi=mid-1;}
        return lo;
    }
    static int capacity(int base,long xp) {
        return Math.min(40,base+10*Math.min(3,level(xp)/10));
    }
    static int progressPercent(long xp) {
        int level=level(xp);
        if(level==MAX_LEVEL)return 100;
        return (int)((xp-threshold(level))*100/(threshold(level+1)-threshold(level)));
    }
    static long withinLevel(long xp){return xp-threshold(level(xp));}
    static long levelSize(long xp){int l=level(xp);return l==MAX_LEVEL?0:threshold(l+1)-threshold(l);}
}
