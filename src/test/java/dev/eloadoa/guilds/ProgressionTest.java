package dev.eloadoa.guilds;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static dev.eloadoa.guilds.GuildService.*;

final class ProgressionTest {
    private static int checks;
    private static void yes(boolean b,String description){checks++;if(!b)throw new AssertionError(description);}
    private static void deny(Runnable r,String d){try{r.run();throw new AssertionError("Expected denial: "+d);}catch(Denied e){checks++;}}
    static void run() throws Exception {
        for(int l=1;l<=50;l++){
            long t=GuildProgression.threshold(l);
            yes(GuildProgression.level(t)==l,"threshold "+l);
            if(l>1)yes(GuildProgression.level(t-1)==l-1,"before threshold "+l);
        }
        yes(GuildProgression.capacity(10,0)==10,"starting capacity");
        yes(GuildProgression.capacity(10,22500)==20,"level 10 cap");
        yes(GuildProgression.capacity(10,95000)==30,"level 20 cap");
        yes(GuildProgression.capacity(10,217500)==40,"level 30 cap");
        yes(GuildProgression.capacity(39,GuildProgression.maxXp())==40,"global cap");
        yes(GuildProgression.progressPercent(250)==50,"progress within level");
        yes(GuildProgression.progressPercent(500)==0,"new level resets progress");
        yes(GuildProgression.progressPercent(GuildProgression.maxXp())==100,"max level progress");

        Path root=Files.createTempDirectory("guild-v02-tests");Path file=root.resolve("guilds.properties");
        GuildServiceTest.TestClock clock=new GuildServiceTest.TestClock();clock.time=Instant.parse("2026-12-28T04:58:00Z");
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID(),d=UUID.randomUUID(),g=UUID.randomUUID();
        // Explicit schema-1 fixture: the same keys and value format as v0.1.0.
        Properties p=new Properties();String k="guild."+g+".";
        p.setProperty("schema","1");p.setProperty("guilds",g.toString());
        p.setProperty(k+"name","Legacy");p.setProperty(k+"tag","OLD");p.setProperty(k+"description","Keep me");
        p.setProperty(k+"created","1700000000000");p.setProperty(k+"members",a+","+b);
        p.setProperty(k+"member."+a+".name","Alice");p.setProperty(k+"member."+a+".role","LEADER");
        p.setProperty(k+"member."+b+".name","Bob");p.setProperty(k+"member."+b+".role","OFFICER");
        try(OutputStream out=Files.newOutputStream(file)){p.store(out,"legacy");}
        AtomicInteger errors=new AtomicInteger();
        GuildService s=new GuildService(file,10,500,600,25,60,clock,e->errors.incrementAndGet());
        yes(s.requireGuild(a).id().equals(g),"migration retains guild UUID");
        yes(s.requireGuild(b).members().get(b).role()==Role.OFFICER,"migration retains role");
        yes(s.requireGuild(a).tag().equals("OLD")&&s.requireGuild(a).description().equals("Keep me"),"migration retains tag and description");
        yes(s.requireGuild(a).xp()==0&&s.requireGuild(b).members().get(b).xp()==0,"migration starts XP at zero");
        deny(()->s.tag(a,"NEW"),"v0.1 existing tags not changed below level 5");
        yes(s.tag(a,"OLD").tag().equals("OLD"),"existing tag preserved");
        var award=s.awardActiveBatch(Map.of(a,g,b,g));
        yes(award.size()==2&&s.requireGuild(a).xp()==50,"batch accumulates both contributions");
        yes(s.requireGuild(a).members().get(a).xp()==25,"personal XP");
        yes(s.earnedToday(a)==25&&s.earnedToday(b)==25,"separate daily limits");
        yes(s.awardActiveBatch(Map.of(c,g)).isEmpty(),"nonmember denied XP");
        Guild other=s.create(c,"Cara","Another");
        s.awardActiveBatch(Map.of(b,other.id()));
        yes(s.earnedToday(b)==25,"stale guild award ignored");
        s.awardActiveBatch(Map.of(b,g));s.awardActiveBatch(Map.of(b,g));
        yes(s.earnedToday(b)==60,"partial award at cap");
        yes(s.awardActiveBatch(Map.of(b,g)).isEmpty(),"daily cap");
        long total=s.requireGuild(a).xp();
        s.leave(b);s.invite(c,b);s.accept(b,"Bob",other.id());
        yes(s.awardActiveBatch(Map.of(b,other.id())).isEmpty(),"guild hopping does not reset cap");
        yes(s.requireGuild(a).xp()==total,"departed contribution remains in guild total");
        GuildService reload=new GuildService(file,10,500,600,25,60,clock,e->errors.incrementAndGet());
        yes(reload.earnedToday(b)==60,"daily ledger survives restart");
        yes(reload.requireGuild(a).xp()==total,"guild XP survives restart");
        yes(reload.requireGuild(a).members().get(a).xp()==25,"personal XP survives restart");
        yes(reload.requireGuild(b).members().get(b).xp()==0,"new membership is independent of old contribution");
        clock.time=clock.time.plusSeconds(180);
        yes(reload.earnedToday(b)==0,"Eastern midnight resets daily cap");
        reload.awardActiveBatch(Map.of(b,other.id()));
        yes(reload.earnedToday(b)==25&&reload.requireGuild(b).xp()==25,"day two XP");
        yes(reload.leaderboard().getFirst().id().equals(g),"rank by descending total XP");
        reload.refreshName(b,"BobNew");
        reload.changeRole(c,b,Role.OFFICER);
        reload.transfer(c,b);
        yes(reload.requireGuild(b).members().get(b).xp()==25&&reload.requireGuild(b).members().get(b).role()==Role.LEADER,"name/role/transfer preserve contribution");
        reload.description(b,"new description");
        reload.adminRename(other.id(),"New name");
        reload.adminClear(other.id(),false);
        yes(reload.requireGuild(b).xp()==25,"metadata commands preserve XP");
        Files.delete(file);Files.createDirectory(file);
        deny(()->reload.awardActiveBatch(Map.of(b,other.id())),"XP write failure denied");
        yes(reload.earnedToday(b)==25&&reload.requireGuild(b).xp()==25&&errors.get()==1,"failed batch changes neither ledger nor XP");
        Files.delete(file);

        // High configured test-only award values exercise thresholds and the XP ceiling.
        Path capFile=root.resolve("max.properties");
        GuildService high=new GuildService(capFile,10,500,600,25000,1000000,clock,e->{});
        Guild max=high.create(d,"Dan","Maximum");
        var first=high.awardActiveBatch(Map.of(d,max.id())).getFirst();
        yes(first.oldLevel()==1&&first.newLevel()==10,"level change notified");
        yes(high.capacity(high.requireGuild(d))==20,"capacity changes at threshold");
        yes(high.tag(d,"MAX").tag().equals("MAX"),"tag unlocks");
        for(int i=0;i<30;i++)high.awardActiveBatch(Map.of(d,max.id()));
        yes(high.requireGuild(d).xp()==GuildProgression.maxXp(),"XP capped at prestige");
        yes(high.earnedToday(d)==GuildProgression.maxXp(),"daily ledger only counts actual XP");
        yes(high.awardActiveBatch(Map.of(d,max.id())).isEmpty(),"no awards after max level");

        // Validate the sampler without dependencies on Bukkit or wall-clock time.
        ActivePlayTracker t=new ActivePlayTracker(5);
        long now=0;t.activity(a,0);
        yes(!t.sample(a,g,"world",now),"first sample is baseline");
        for(int i=1;i<=5;i++){t.activity(a,now+30000);now+=60000;yes(t.sample(a,g,"world",now)==(i==5),"active sample "+i);}
        now+=60000;yes(!t.sample(a,g,"world",now),"AFK sample no credit");
        for(int i=1;i<=4;i++){t.activity(a,now+10000);now+=60000;yes(!t.sample(a,g,"world",now),"rebuild streak "+i);}
        now+=60000;yes(!t.sample(a,g,"world",now),"AFK resets partial progress");
        t.activity(a,now+1);now+=240000;yes(!t.sample(a,g,"world",now),"lag does not catch up");
        t.activity(a,now+1000);now+=60000;yes(!t.sample(a,other.id(),"world",now),"guild change resets streak");
        t.activity(a,now+1000);now+=60000;yes(!t.sample(a,other.id(),"world_nether",now),"world change resets streak");
        yes(!t.sample(a,null,null,now+60000),"ineligible sample clears state");
        ActivePlayTracker quick=new ActivePlayTracker(1);quick.sample(a,g,"world",0);quick.activity(a,10000);
        yes(!quick.sample(a,g,"world",20000),"rapid repeated sample does not award");
        quick.activity(a,50000);yes(quick.sample(a,g,"world",80000),"full new interval can award");
        quick.reset(a);quick.activity(a,100000);yes(!quick.sample(a,g,"world",140000),"quit or restart loses uncommitted session credit");
        System.out.println("PASS: "+checks+" progression and migration checks.");
    }
}
