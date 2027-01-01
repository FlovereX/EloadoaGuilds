package dev.eloadoa.guilds;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import static dev.eloadoa.guilds.GuildService.*;

final class ExtrasTest {
    private static int checks;
    private static void yes(boolean condition,String label){checks++;if(!condition)throw new AssertionError(label);}
    private static void deny(Runnable r,String label){try{r.run();throw new AssertionError(label);}catch(Denied e){checks++;}}
    static void run()throws Exception{
        var clock=new GuildServiceTest.TestClock();clock.time=Instant.parse("2026-12-27T19:00:00Z"); // Sunday Eastern
        Path root=Files.createTempDirectory("guild-v06-tests"),file=root.resolve("guilds.properties");
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID(),g=UUID.randomUUID();
        Properties old=new Properties();String k="guild."+g+".";
        old.setProperty("schema","2");old.setProperty("guilds",g.toString());old.setProperty("daily.date","2026-12-27");
        old.setProperty("daily.players",a.toString());old.setProperty("daily."+a,"50");
        old.setProperty(k+"name","Original");old.setProperty(k+"tag","OG");old.setProperty(k+"description","legacy");
        old.setProperty(k+"created","1234");old.setProperty(k+"xp","5000");old.setProperty(k+"members",a+","+b);
        for(UUID id:List.of(a,b)){
            old.setProperty(k+"member."+id+".name",id.equals(a)?"Alice":"Bob");
            old.setProperty(k+"member."+id+".role",id.equals(a)?"LEADER":"MEMBER");
            old.setProperty(k+"member."+id+".xp",id.equals(a)?"50":"0");
        }
        try(var out=Files.newOutputStream(file)){old.store(out,"v2 fixture");}
        GuildService s=new GuildService(file,10,500,600,25,600,clock,e->{});
        yes(s.requireGuild(a).xp()==5000&&s.requireGuild(a).tag().equals("OG"),"schema 2 preserved");
        yes(s.creditsToday(a)==2&&s.earnedToday(a)==50,"migration retains cap consumption");
        yes(s.challenges(s.requireGuild(a)).daily()==0,"no backdated challenge credits");
        deny(()->s.color(a,GuildExtras.TagColor.RED),"low level color denied");
        deny(()->s.emblem(a,GuildExtras.Emblem.CROWN),"low level emblem denied");
        int dailyNotices=0;
        for(int i=0;i<12;i++){
            var batch=s.recordActivity(Map.of(a,g));
            dailyNotices+=(int)batch.completions().stream().filter(Completion::daily).count();
        }
        yes(dailyNotices==1&&s.requireGuild(a).extras().dailyWins()==1,"daily completion exactly once");
        yes(s.requireGuild(a).extras().daily()==10&&s.requireGuild(a).extras().weekly()==12,"daily goal capped");
        for(int i=0;i<20;i++)s.recordActivity(Map.of(a,g));
        yes(s.creditsToday(a)==24&&s.earnedToday(a)==600,"separate credit cap");
        yes(s.requireGuild(a).extras().weekly()==22,"no credit above cap");
        // Donation credit is actual delta, persists and cannot be applied to another guild.
        yes(s.donate(a,g,64)&&s.donate(b,g,15),"valid donation");
        yes(!s.donate(a,UUID.randomUUID(),99)&&!s.donate(c,g,1)&&!s.donate(a,g,0),"invalid donations rejected");
        yes(s.requireGuild(a).extras().donations()==79&&s.requireGuild(a).members().get(a).donations()==64,"guild and member totals");
        s.description(a,"changed");s.adminRename(g,"New Original");s.refreshName(a,"AliceNew");
        s.changeRole(a,b,Role.OFFICER);s.transfer(a,b);
        yes(s.requireGuild(b).extras().donations()==79&&s.requireGuild(a).members().get(a).donations()==64,"metadata retains extras");
        s.leave(a);Guild other=s.create(a,"AliceNew","Other");
        yes(s.recordActivity(Map.of(a,other.id())).awards().isEmpty()&&s.requireGuild(a).extras().daily()==0,"guild hopping blocked");
        GuildService restored=new GuildService(file,10,500,600,25,600,clock,e->{});
        yes(restored.requireGuild(b).extras().donations()==79&&restored.requireGuild(b).members().get(b).donations()==15,"donations survive restart");
        yes(restored.requireGuild(b).extras().dailyWins()==1&&restored.creditsToday(a)==24,"achievement and ledger survive restart");
        clock.time=Instant.parse("2026-12-28T05:01:00Z");
        yes(restored.challenges(restored.requireGuild(b)).weekly()==0&&restored.challenges(restored.requireGuild(b)).daily()==0,"Monday Eastern reset");
        yes(restored.challenges(restored.requireGuild(b)).dailyWins()==1&&restored.creditsToday(a)==0,"wins retained");
        int weeklyNotices=0;
        for(int day=0;day<3;day++){
            for(int i=0;i<24;i++){
                var batch=restored.recordActivity(Map.of(b,g));
                weeklyNotices+=(int)batch.completions().stream().filter(Completion::weekly).count();
            }
            clock.time=clock.time.plusSeconds(86400);
        }
        yes(weeklyNotices==1&&restored.requireGuild(b).extras().weeklyWins()==1,"weekly completion exactly once");
        // High test XP: cosmetics, level cap, challenges continue at prestige.
        Path highFile=root.resolve("high.properties");
        GuildService high=new GuildService(highFile,10,500,600,25000,2000000,clock,e->{});
        Guild highGuild=high.create(c,"Cara","Prestige Test");
        for(int i=0;i<25;i++)high.recordActivity(Map.of(c,highGuild.id()));
        yes(high.requireGuild(c).xp()==GuildProgression.maxXp(),"prestige reached");
        high.tag(c,"MAX");high.color(c,GuildExtras.TagColor.AQUA);high.emblem(c,GuildExtras.Emblem.CROWN);
        yes(GuildIdentity.tag(high.requireGuild(c)).equals("[MAX ★]"),"prestige tag");
        yes(GuildIdentity.colored(high.requireGuild(c)).equals("&b[MAX ★]&r"),"colored tag");
        yes(GuildIdentity.placeholder(null,"tag").equals("")&&GuildIdentity.placeholder(null,"unknown")==null,"no-guild placeholders");
        yes(GuildIdentity.placeholder(high.requireGuild(c),"level").equals("50"),"level placeholder");
        clock.time=clock.time.plusSeconds(86400);
        yes(high.recordActivity(Map.of(c,highGuild.id())).awards().isEmpty()&&high.challenges(high.requireGuild(c)).daily()==1,"max level earns challenge credit only");
        high.invite(c,b);high.accept(b,"Bob",highGuild.id());
        deny(()->high.color(b,GuildExtras.TagColor.RED),"nonleader color denied");
        GuildService highReload=new GuildService(highFile,10,500,600,25000,2000000,clock,e->{});
        yes(highReload.requireGuild(c).extras().color()==GuildExtras.TagColor.AQUA&&highReload.requireGuild(c).extras().emblem()==GuildExtras.Emblem.CROWN,"cosmetics persisted");
        Files.delete(highFile);Files.createDirectory(highFile);
        deny(()->highReload.donate(c,highGuild.id(),100),"failed donation persistence");
        yes(highReload.requireGuild(c).extras().donations()==0,"failed write changes no contribution");
        // Actual-command delta and stale scheduled bookkeeping.
        DonationTracker t=new DonationTracker();
        var pending=t.begin(a,g,1000);yes(pending!=null&&t.begin(a,g,1020)==null,"multiple commands share baseline");
        yes(t.finish(a,pending,g,1064)==64,"only new materials credited");
        yes(t.finish(a,pending,g,1064)==0,"no duplicate credit");
        var reset=t.begin(a,g,1064);t.reset(a);var next=t.begin(a,g,1100);
        yes(t.finish(a,reset,g,1164)==0&&t.finish(a,next,g,1164)==64,"stale task cannot steal a new pending donation");
        var wrong=t.begin(a,g,1164);yes(t.finish(a,wrong,other.id(),1200)==0,"guild change blocks delta");
        var decreased=t.begin(a,g,1200);yes(t.finish(a,decreased,g,10)==0,"counter reset not awarded");
        var noChange=t.begin(a,g,10);yes(t.finish(a,noChange,g,10)==0,"failed donation not awarded");
        // Independent review of the pull request: a low baseline followed by a partial or full recovery.
        DonationTracker partial=new DonationTracker();partial.observe(a,5000);
        var good=partial.begin(a,g,5000);yes(partial.finish(a,good,g,5064)==64,"donation from a correct baseline");
        var low=partial.begin(a,g,12);long wrongCredit=partial.finish(a,low,g,5000);
        yes(wrongCredit==0,"partly recovered total is not new credit: "+wrongCredit);
        DonationTracker restarted=new DonationTracker();restarted.observe(a,64);
        var stale=restarted.begin(a,g,12);wrongCredit=restarted.finish(a,stale,g,5128);
        yes(wrongCredit==0,"history beyond the persisted guild credit is not new credit: "+wrongCredit);
        accounting();
        System.out.println("PASS: "+checks+" challenge, cosmetic, migration and Foreman checks.");
    }
    /** Random donations against a real counter, with and without bad readings and restarts. */
    private static void accounting(){
        UUID spammer=UUID.randomUUID(),home=UUID.randomUUID();DonationTracker fast=new DonationTracker();
        var one=fast.begin(spammer,home,12);for(int i=0;i<100;i++)fast.begin(spammer,home,12);
        long raised=fast.finish(spammer,one,home,5000);yes(raised==0,"repeating the command does not make room for old history: "+raised);
        UUID player=UUID.randomUUID(),guild=UUID.randomUUID();long clean=0,noisy=0,lost=0;
        for(int seed=0;seed<400;seed++){
            boolean bad=seed%2==1;var random=new java.util.Random(seed);var tick=new java.util.concurrent.atomic.AtomicLong();
            DonationTracker t=new DonationTracker(tick::get);long total=random.nextInt(3)==0?0:random.nextInt(9000),stored=0;
            t.observe(player,total);
            for(int i=0;i<60;i++){
                tick.addAndGet(random.nextInt(400));
                if(bad&&random.nextInt(12)==0){t=new DonationTracker(tick::get);t.history(player,stored);t.observe(player,reading(random,total));}
                if(random.nextInt(20)==0)total+=random.nextInt(500); // donated without a guild, never observed
                int commands=0,wanted=1+random.nextInt(3);long given=0;DonationTracker.Pending p=null;
                for(int c=0;c<wanted;c++){
                    var started=t.begin(player,guild,bad?reading(random,total):total);if(p==null){p=started;given=0;commands=0;}
                    long stack=random.nextInt(65);total+=stack;given+=stack;commands++;
                }
                long after=bad?reading(random,total):total,credit=p==null?0:t.finish(player,p,guild,after);
                if(credit>given||credit>commands*DonationTracker.STACK||credit<0)throw new AssertionError("seed "+seed+" credited "+credit+" for "+given);
                if(!bad&&credit!=given)throw new AssertionError("seed "+seed+" lost a valid donation: "+credit+" of "+given);
                stored+=credit;if(bad){noisy+=credit;lost+=given-credit;}else clean+=credit;
            }
        }
        yes(clean>0,"valid readings always credit the exact amount");
        yes(noisy>lost,"most donations still count while some readings are bad: "+noisy+" credited, "+lost+" refused");
    }
    /** One in ten readings is empty, tiny, partly recovered or far too high. */
    private static long reading(java.util.Random random,long total){
        if(random.nextInt(10)!=0)return total;
        return switch(random.nextInt(4)){case 0->0;case 1->Math.min(total,12);case 2->Math.max(0,total-300-random.nextInt(4000));default->total+5000+random.nextInt(9000);};
    }
}
