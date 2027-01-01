package dev.eloadoa.guilds;

import java.nio.file.*;
import java.util.*;

/** Regression checks that drive the real plugin through commands, events and startup. */
public final class PluginTest {
    private static int checks;
    private static void yes(boolean condition,String label){checks++;if(!condition)throw new AssertionError(label);}
    static void run()throws Exception{
        Path root=Files.createTempDirectory("guild-plugin-");
        mutes(root);
        muteFailures(root);
        config(root);
        donations(root);
        released(root);
        System.out.println("PASS: "+checks+" guild plugin startup, mute and donation checks.");
    }
    /** Stores a two-member guild the way the released plugin does, then starts the plugin on it. */
    private static void start(FakePaper paper,FakePaper.Client leader,FakePaper.Client member)throws Exception{
        GuildService seed=new GuildService(paper.folder.resolve("guilds.properties"),10,500,600,java.time.Clock.systemUTC(),e->{});
        var guild=seed.create(leader.id,leader.name,"Mute Testers");
        seed.invite(leader.id,member.id);seed.accept(member.id,member.name,guild.id());
        paper.enable();
        yes(paper.plugin.isEnabled(),"plugin enables: "+paper.enableFailure+" "+paper.log);
    }
    private static void mutes(Path root)throws Exception{
        for(String route:List.of("gc hello","guild chat hello","guild CHAT hello")){
            FakePaper paper=new FakePaper(root.resolve(route.replace(' ','-'))).essentials();
            var leader=paper.join("Leader");var member=paper.join("Member");
            start(paper,leader,member);
            member.seen.clear();paper.run(leader,route);
            yes(member.saw("Leader: hello"),"unmuted player can use /"+route+" "+leader.seen);
            Thread.sleep(1050);
            paper.muted.add(leader.id);member.seen.clear();paper.run(leader,route);
            yes(!member.saw("hello"),"EssentialsX mute applies to /"+route);
            yes(leader.saw("muted"),"muted player is told why for /"+route);
        }
    }
    private static void muteFailures(Path root)throws Exception{
        // EssentialsX missing, disabled or broken must never let a possibly muted player talk.
        FakePaper missing=new FakePaper(root.resolve("no-essentials"));
        var leader=missing.join("Leader");var member=missing.join("Member");start(missing,leader,member);
        missing.run(leader,"gc hello");
        yes(!member.saw("hello")&&leader.saw("could not be checked"),"no EssentialsX: guild chat refused with a reason");
        FakePaper broken=new FakePaper(root.resolve("broken-essentials")).essentials();
        leader=broken.join("Leader");member=broken.join("Member");start(broken,leader,member);
        broken.essentialsBroken=true;broken.run(leader,"gc hello");
        yes(!member.saw("hello")&&leader.saw("could not be checked"),"EssentialsX error: guild chat refused with a reason");
        broken.essentialsBroken=false;broken.run(leader,"gc hello");
        yes(member.saw("Leader: hello"),"guild chat resumes when EssentialsX recovers");
        yes(!broken.essentialsThreads.isEmpty()&&broken.essentialsThreads.stream().allMatch(t->t==broken.main),"EssentialsX is only called on the server thread");
        // Direct call from another thread is refused rather than touching EssentialsX off-thread.
        int before=broken.essentialsThreads.size();member.seen.clear();
        var sender=leader;Thread other=new Thread(()->broken.run(sender,"gc async"));other.start();other.join();
        yes(broken.essentialsThreads.size()==before&&!member.saw("async"),"off-thread guild chat never reaches EssentialsX");
        yes(broken.plugin.getDescription().getSoftDepend().contains("Essentials"),"EssentialsX loads first when installed");
    }
    private static FakePaper boot(Path folder,byte[] config)throws Exception{
        Files.createDirectories(folder);if(config!=null)Files.write(folder.resolve("config.yml"),config);
        return new FakePaper(folder).essentials().enable();
    }
    private static void config(Path root)throws Exception{
        String custom="# my notes\nmax-members: 33\nmax-guilds: 12\ninvite-expiry-seconds: 900\nprogression:\n  worlds:\n    - custom_world\n";
        var utf=java.nio.charset.StandardCharsets.UTF_8;
        Map<String,byte[]> malformed=new LinkedHashMap<>();
        malformed.put("tab",(custom+"foreman:\n\tenabled: false\n").getBytes(utf));
        malformed.put("quote",(custom+"chat:\n  append-guild-tag: \"true\nforeman: x\n").getBytes(utf));
        malformed.put("section",(custom+"foreman: false\n").getBytes(utf));
        malformed.put("list",("- a\n- b\n").getBytes(utf));
        malformed.put("encoding",(custom+"note: caf\u00e9\n").getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        for(var bad:malformed.entrySet()){
            Path folder=root.resolve("bad-"+bad.getKey());Files.createDirectories(folder);
            GuildService seed=new GuildService(folder.resolve("guilds.properties"),10,500,600,java.time.Clock.systemUTC(),e->{});
            seed.create(UUID.randomUUID(),"Keeper","Keep Me");byte[] guilds=Files.readAllBytes(folder.resolve("guilds.properties"));
            FakePaper paper=boot(folder,bad.getValue());
            yes(Arrays.equals(bad.getValue(),Files.readAllBytes(folder.resolve("config.yml"))),"malformed config kept byte for byte: "+bad.getKey());
            yes(!paper.plugin.isEnabled()&&paper.enableFailure==null,"malformed config stops the plugin cleanly: "+bad.getKey());
            yes(paper.log.stream().anyMatch(l->l.startsWith("SEVERE")&&l.contains("config.yml")),"malformed config is logged: "+bad.getKey());
            yes(Arrays.equals(guilds,Files.readAllBytes(folder.resolve("guilds.properties"))),"guild data untouched: "+bad.getKey());
        }
        FakePaper tab=boot(root.resolve("bad-tab"),null);
        yes(tab.log.stream().anyMatch(l->l.contains("line ")),"log names the problem line");
        Path fresh=root.resolve("fresh");yes(boot(fresh,null).plugin.isEnabled()&&Files.readString(fresh.resolve("config.yml")).contains("max-members: 10"),"first start writes defaults");
        byte[] complete=Files.readString(fresh.resolve("config.yml")).replace("max-members: 10","max-members:   22 # ours").getBytes(utf);
        Path same=root.resolve("complete");yes(boot(same,complete).plugin.isEnabled()&&Arrays.equals(complete,Files.readAllBytes(same.resolve("config.yml"))),"complete config is never rewritten");
        Path old=root.resolve("older");Files.createDirectories(old);Files.writeString(old.resolve("config.yml"),custom);
        Files.setPosixFilePermissions(old.resolve("config.yml"),java.nio.file.attribute.PosixFilePermissions.fromString("rw-rw-r--"));
        yes(boot(old,null).plugin.isEnabled(),"older config loads");
        String upgraded=Files.readString(old.resolve("config.yml"));
        yes(upgraded.contains("# my notes")&&upgraded.contains("max-members: 33")&&upgraded.contains("custom_world")&&upgraded.contains("append-guild-tag: true"),"older config keeps settings and gains new ones");
        yes(java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(old.resolve("config.yml"))).equals("rw-rw-r--"),"file permissions survive the upgrade");
        try(var files=Files.list(old)){yes(files.noneMatch(f->f.toString().endsWith(".tmp")),"no temporary files left behind");}
        Path link=root.resolve("linked");Files.createDirectories(link);Path real=root.resolve("real-config.yml");Files.writeString(real,custom);
        Files.createSymbolicLink(link.resolve("config.yml"),real);boot(link,null);
        yes(Files.isSymbolicLink(link.resolve("config.yml"))&&Files.readString(real).contains("append-guild-tag"),"linked config is updated in place");
        byte[] wrongType=new String(complete,utf).replace("max-guilds: 500","max-guilds: lots").getBytes(utf);
        Path typed=root.resolve("typed");FakePaper paper=boot(typed,wrongType);
        yes(paper.plugin.isEnabled()&&Arrays.equals(wrongType,Files.readAllBytes(typed.resolve("config.yml"))),"wrong value type is not rewritten");
        yes(paper.log.stream().anyMatch(l->l.startsWith("WARNING")&&l.contains("max-guilds")),"wrong value type is named in the log");
    }
    /** One player, one guild and a Foreman counter the test can break. */
    private static final class Donor {
        Object total;boolean fail;final FakePaper paper;final FakePaper.Client player;final Path file;
        Donor(Path folder,Object total,FakePaper.Client existing)throws Exception{
            this.total=total;paper=new FakePaper(folder).essentials().skript();
            player=existing==null?paper.join("Leader"):existing;if(existing!=null)paper.online.put(existing.id,existing.player);
            file=folder.resolve("guilds.properties");
            ch.njol.skript.variables.Variables.source=name->{if(fail)throw new IllegalStateException("simulated Skript failure");return this.total;};
            if(existing==null)start(paper,player,paper.join("Member"));else paper.enable();
            paper.fire(new org.bukkit.event.player.PlayerJoinEvent(player.player,(String)null));
        }
        void begin()throws Exception{paper.fire(new org.bukkit.event.player.PlayerCommandPreprocessEvent(player.player,"/donate",new HashSet<>()));}
        void donate(Object after)throws Exception{begin();total=after;paper.tick(1);}
        long credited()throws Exception{return new GuildService(file,10,500,600,java.time.Clock.systemUTC(),e->{}).requireGuild(player.id).members().get(player.id).donations();}
    }
    private static void donations(Path root)throws Exception{
        Donor d=new Donor(root.resolve("d-start"),1000,null);
        d.donate(1064);yes(d.credited()==64,"normal donation credited");
        d.total="not a number";d.begin();d.total=1128;d.paper.tick(1);
        yes(d.credited()==64,"no baseline, no guess");
        d.donate(1192);yes(d.credited()==128,"one bad reading does not switch off donation credit");
        d.total=1192;d.begin();d.fail=true;d.paper.tick(1);d.fail=false;d.total=1256;d.paper.tick(40);
        yes(d.credited()==192,"baseline survives a failed check and is credited when readings resume");
        d.paper.tick(400);yes(d.credited()==192,"resumed reading is credited once");
        d.donate(1320);yes(d.credited()==256,"next donation counts only its own materials");
        // Two commands while readings are bad share the first baseline.
        d.begin();d.fail=true;d.paper.tick(1);d.begin();d.fail=false;d.total=1448;d.paper.tick(40);
        yes(d.credited()==384,"overlapping donations are credited once in total");
        d.begin();d.fail=true;d.paper.tick(1200);d.fail=false;d.total=5000;d.paper.tick(1200);
        yes(d.credited()==384,"an unreadable donation is eventually dropped, not credited late");
        d.donate(5064);yes(d.credited()==448,"tracking continues after a long outage");
        // A counter that briefly reads empty or low must not turn history into new credit.
        for(Object glitch:new Object[]{null,0,12}){
            Donor g=new Donor(root.resolve("d-glitch-"+glitch),5000,null);
            g.donate(5064);g.total=glitch;g.donate(5128);
            yes(g.credited()<=128,"brief "+glitch+" reading never credits history: "+g.credited());
            g.donate(5192);yes(g.credited()>=128&&g.credited()<=192,"credit continues after a brief "+glitch+" reading");
        }
        Donor before=new Donor(root.resolve("d-restart"),5000,null);before.donate(5064);before.paper.disable();
        Donor after=new Donor(root.resolve("d-restart"),null,before.player);after.donate(5128);
        yes(after.credited()<=128,"empty reading after a restart never credits history: "+after.credited());
        Donor unknown=new Donor(root.resolve("d-unknown"),null,null);unknown.donate(5000);
        yes(unknown.credited()==0,"history of a player never seen before is not credited");
        Donor first=new Donor(root.resolve("d-first"),null,null);first.donate(64);
        yes(first.credited()==64,"a first ever donation still counts");
        // The two sequences found in review, through the real plugin.
        Donor partial=new Donor(root.resolve("d-partial"),5000,null);partial.donate(5064);partial.total=12;partial.donate(5000);
        yes(partial.credited()==64,"partly recovered total credits nothing: "+partial.credited());
        Donor saved=new Donor(root.resolve("d-saved"),5000,null);saved.donate(5064);saved.paper.disable();
        Donor again=new Donor(root.resolve("d-saved"),12,saved.player);again.donate(5128);
        yes(again.credited()==64,"low reading after a restart credits nothing: "+again.credited());
        again.donate(5192);yes(again.credited()==128,"credit continues once the total is right again");
        // A real reset keeps its new counter. It is accepted after a minute, then counts in full.
        Donor reset=new Donor(root.resolve("d-reset"),5000,null);reset.donate(5064);reset.total=0;
        reset.donate(64);yes(reset.credited()==64,"a sudden low total is not trusted at once");
        reset.paper.tick((int)DonationTracker.CONFIRM_TICKS);reset.donate(128);reset.donate(160);
        yes(reset.credited()==160,"donations count again after a real Foreman reset: "+reset.credited());
        Donor emptied=new Donor(root.resolve("d-emptied"),5000,null);emptied.donate(5064);emptied.paper.disable();
        Donor next=new Donor(root.resolve("d-emptied"),null,emptied.player);next.paper.tick((int)DonationTracker.CONFIRM_TICKS);next.donate(64);
        yes(next.credited()==128,"deleted Foreman totals are accepted a minute after joining");
        // A check that first reads low waits for the right total instead of losing the donation.
        Donor dip=new Donor(root.resolve("d-dip"),1000,null);dip.begin();dip.total=12;dip.paper.tick(1);dip.total=1064;dip.paper.tick(40);
        yes(dip.credited()==64,"a brief low total during the check keeps the donation");
        // Several stacks handed in before one check all count, but not more than was handed in.
        Donor several=new Donor(root.resolve("d-several"),1000,null);several.begin();several.total=1064;several.begin();several.total=1128;several.begin();several.total=1160;several.paper.tick(1);
        yes(several.credited()==160,"three quick donations all count");
        several.donate(1160+65);yes(several.credited()==160&&several.paper.log.toString().contains("more than one stack"),"a rise larger than the command explains is refused and logged");
        Donor left=new Donor(root.resolve("d-left"),1000,null);left.begin();left.fail=true;left.paper.tick(1);left.fail=false;
        left.paper.fire(new org.bukkit.event.player.PlayerQuitEvent(left.player.player,(String)null));left.total=1064;left.paper.tick(60);
        yes(left.credited()==0,"leaving drops an unverified donation");
    }
    /** Guild data and config must load both after updating and after rolling back. */
    private static void released(Path root)throws Exception{
        Path folder=root.resolve("released");FakePaper old=new FakePaper(folder).essentials();var leader=old.join("Leader");
        old.enable(FakePaper.released("EloadoaGuilds-0.6.2.jar"));
        new GuildService(folder.resolve("guilds.properties"),10,500,600,java.time.Clock.systemUTC(),e->{}).create(leader.id,"Leader","Upgrade Path");
        old.disable();old=new FakePaper(folder).essentials();old.online.put(leader.id,leader.player);old.enable(FakePaper.released("EloadoaGuilds-0.6.2.jar"));
        old.run(leader,"guild description Old words");old.disable();byte[] config=Files.readAllBytes(folder.resolve("config.yml"));
        FakePaper now=new FakePaper(folder).essentials();now.online.put(leader.id,leader.player);now.enable();
        yes(now.run(leader,"guild info").toString().contains("Old words"),"0.6.2 guilds load after updating "+leader.seen);
        yes(Arrays.equals(config,Files.readAllBytes(folder.resolve("config.yml"))),"0.6.2 config needs no rewrite");
        Thread.sleep(1050);now.run(leader,"guild description New words");now.disable();
        FakePaper back=new FakePaper(folder).essentials();back.online.put(leader.id,leader.player);back.enable(FakePaper.released("EloadoaGuilds-0.6.2.jar"));
        yes(back.run(leader,"guild info").toString().contains("New words"),"guilds load after rolling back to 0.6.2");back.disable();
    }
}
