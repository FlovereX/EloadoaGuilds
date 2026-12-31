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
        crashes(root);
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
    /** Follows /donate in the Foreman script: the report is sent last, and only for what was taken. */
    private static final class Foreman {
        final FakePaper paper;final FakePaper.Client player;final Path file;
        int held,remaining=100_000;Object total=0;String lastId;
        Foreman(Path folder,FakePaper.Client existing)throws Exception{
            paper=new FakePaper(folder).essentials().skript();file=folder.resolve("guilds.properties");
            player=existing==null?paper.join("Leader"):existing;if(existing!=null)paper.online.put(existing.id,existing.player);
            ch.njol.skript.variables.Variables.source=name->total;
            if(existing==null)start(paper,player,paper.join("Member"));else paper.enable();
            paper.fire(new org.bukkit.event.player.PlayerJoinEvent(player.player,(String)null));
        }
        void donate()throws Exception{
            paper.fire(new org.bukkit.event.player.PlayerCommandPreprocessEvent(player.player,"/donate",new HashSet<>()));
            int take=Math.min(held,remaining);if(take<=0)return;
            held-=take;remaining-=take;if(total instanceof Integer n)total=n+take;
            report(take,lastId=UUID.randomUUID().toString());
        }
        boolean report(Object amount,String id){return paper.console("guilddonation "+player.id+" "+amount+" "+id);}
        void give(int amount)throws Exception{held=amount;donate();}
        long credited()throws Exception{return new GuildService(file,10,500,600,java.time.Clock.systemUTC(),e->{}).requireGuild(player.id).members().get(player.id).donations();}
        Foreman restart()throws Exception{paper.disable();return new Foreman(file.getParent(),player);}
    }
    private static void donations(Path root)throws Exception{
        Foreman f=new Foreman(root.resolve("f-normal"),null);
        f.give(64);yes(f.credited()==64,"accepted donation is credited exactly: "+f.credited());
        yes(f.player.saw("+64"),"player is told about guild credit");
        f.give(0);f.donate();f.paper.tick(400);yes(f.credited()==64,"empty hand earns nothing");
        f.remaining=0;f.give(64);f.paper.tick(400);yes(f.credited()==64&&f.held==64,"a refused material earns nothing");
        f.remaining=10;f.give(64);yes(f.credited()==74&&f.held==54,"a partly accepted stack credits only the accepted part: "+f.credited());
        f.remaining=100_000;for(int i=1;i<=20;i++)f.give(i);
        yes(f.credited()==74+210,"twenty donations in one tick all count: "+f.credited());
        // The same donation again, straight away and after a restart.
        long before=f.credited();f.report(20,f.lastId);f.report(64,f.lastId.toUpperCase(Locale.ROOT));
        yes(f.credited()==before,"repeated donation ID is refused");
        String used=f.lastId;Foreman g=f.restart();
        yes(g.credited()==before,"credit survives a restart");
        g.report(20,used);yes(g.credited()==before,"repeated donation ID is refused after a restart");
        g.give(5);yes(g.credited()==before+5,"new donations count after a restart");
        // The Foreman counter no longer matters, whatever it says.
        for(Object broken:new Object[]{null,0,12,5000,1_000_000,"not a number",-5}){
            long now=g.credited();g.total=broken;for(int i=0;i<80;i++)g.donate();
            g.total=5000;g.donate();g.paper.tick(1300);g.donate();g.paper.tick(1300);
            yes(g.credited()==now,"counter "+broken+" then recovery credits nothing");
            g.total=broken;g.give(3);yes(g.credited()==now+3,"real donation still counts while the counter reads "+broken);
        }
        forged(g);
        broken(g);
        // Not eligible, no guild, or integration switched off.
        long kept=g.credited();g.player.denied.add("eloadoa.guilds.use");g.give(9);g.player.denied.clear();
        yes(g.credited()==kept,"player without guild access earns nothing");
        var stranger=g.paper.join("Stranger");
        yes(g.paper.console("guilddonation "+stranger.id+" 7 "+UUID.randomUUID())&&g.credited()==kept,"player without a guild is ignored");
        g.paper.quit(g.player);g.report(7,UUID.randomUUID().toString());yes(g.credited()==kept,"offline player is ignored");
        g.player.online=true;g.paper.disable();
        yes(!g.report(7,UUID.randomUUID().toString())&&g.credited()==kept,"disabled plugin accepts nothing and changes nothing");
        Path config=g.file.getParent().resolve("config.yml");
        Files.writeString(config,Files.readString(config).replace("foreman:\n  enabled: true","foreman:\n  enabled: false"));
        Foreman off=new Foreman(g.file.getParent(),g.player);off.give(8);
        yes(off.paper.plugin.isEnabled()&&off.credited()==kept,"foreman.enabled: false gives no credit");
        // Skript missing entirely.
        FakePaper alone=new FakePaper(root.resolve("f-alone")).essentials();start(alone,alone.join("Leader"),alone.join("Member"));
        yes(alone.plugin.isEnabled(),"plugin runs without Skript");
        Foreman capped=new Foreman(root.resolve("f-many"),null);
        for(int i=0;i<1100;i++)capped.give(1);
        yes(capped.credited()==1100,"many donations all count");
        capped.report(1,capped.lastId);yes(capped.credited()==1100,"newest IDs are always remembered");
        yes(Files.size(capped.file)<100_000,"remembered IDs stay bounded: "+Files.size(capped.file));
    }
    /** Only the server console may report, whatever permissions a sender holds. */
    private static void forged(Foreman g)throws Exception{
        long before=g.credited();String line="guilddonation "+g.player.id+" 64 ";
        g.paper.as(g.player.player,line+UUID.randomUUID());
        for(Class<? extends org.bukkit.command.CommandSender> type:List.of(org.bukkit.command.RemoteConsoleCommandSender.class,org.bukkit.command.BlockCommandSender.class,
                org.bukkit.command.ProxiedCommandSender.class,org.bukkit.entity.minecart.CommandMinecart.class,org.bukkit.command.ConsoleCommandSender.class))
            g.paper.as(FakePaper.stub(type,Map.of("getName",a->"Forger","hasPermission",a->true,"isOp",a->true)),line+UUID.randomUUID());
        yes(g.credited()==before,"players with every permission, RCON, command blocks and console look-alikes are refused");
        yes(g.paper.commands.containsKey("guilddonation"),"report command exists");
        yes(g.paper.plugin.getDescription().getPermissions().stream().anyMatch(p->p.getName().equals("eloadoa.guilds.donation-report")&&p.getDefault()==org.bukkit.permissions.PermissionDefault.OP),"command is hidden from ordinary players");
    }
    private static void broken(Foreman g)throws Exception{
        long before=g.credited();
        for(String amount:List.of("0","-1","-64","100","4988","1.5","64.0","1e2","+5","05","NaN","<none>","","99999999999999999999"))g.report(amount,UUID.randomUUID().toString());
        for(String id:List.of("","<none>","1-1-1-1-1","not-a-uuid","{_donation}"))g.report(5,id);
        g.paper.console("guilddonation");g.paper.console("guilddonation "+g.player.id);g.paper.console("guilddonation nobody 5 "+UUID.randomUUID());
        g.paper.console("guilddonation "+g.player.id+" 5 "+UUID.randomUUID()+" extra");
        yes(g.credited()==before,"malformed reports are refused: "+g.credited());
        yes(g.paper.log.stream().anyMatch(l->l.startsWith("WARNING")&&l.contains("donation report")),"malformed reports are logged");
        g.report(99,UUID.randomUUID().toString());yes(g.credited()==before+99,"largest possible stack is accepted");
        // Disk failure: neither credit nor ID is kept, and the command does not throw into the script.
        Path aside=g.file.resolveSibling("aside");Files.move(g.file,aside);Files.createDirectories(g.file.resolve("blocked"));
        long shown=before+99;String id=UUID.randomUUID().toString();g.player.seen.clear();
        yes(g.report(5,id),"failed save does not break the script");
        yes(!g.player.saw("+5")&&g.player.saw("guild credit"),"player is told the guild credit was not saved "+g.player.seen);
        Files.delete(g.file.resolve("blocked"));Files.delete(g.file);Files.move(aside,g.file);
        yes(g.credited()==shown,"failed save leaves the previous data");
        g.report(5,id);yes(g.credited()==shown+5,"an uncredited donation did not use up its ID");
        try(var files=Files.list(g.file.getParent())){yes(files.noneMatch(x->x.toString().endsWith(".tmp")),"no temporary files after a failed save");}
    }
    /** Kills a separate process while it saves donations. Credit and IDs must always match. */
    private static void crashes(Path root)throws Exception{
        String path=Path.of(PluginTest.class.getProtectionDomain().getCodeSource().getLocation().toURI())+java.io.File.pathSeparator+Path.of(FakePaper.build().toURI());
        for(int round=0;round<6;round++){
            Path file=root.resolve("crash-"+round+".properties");
            Path ids=root.resolve("crash-"+round+".ids");Process child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-cp",path,CrashWriter.class.getName(),file.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(ids.toFile()).start();
            for(int i=0;i<2000&&Files.size(ids)<37L*(20+round*7);i++)Thread.sleep(5);
            Thread.sleep(round);child.destroyForcibly().waitFor();
            List<String> done=Files.readAllLines(ids).stream().filter(x->x.length()==36).toList();
            GuildService after=new GuildService(file,10,500,600,java.time.Clock.systemUTC(),e->{});
            long total=after.requireGuild(CrashWriter.PLAYER).extras().donations();
            yes(done.size()>=20&&(total==done.size()*3L||total==done.size()*3L+3),"killed while saving: every confirmed donation kept, at most one unconfirmed: "+total+" for "+done.size());
            Properties saved=new Properties();try(var in=Files.newInputStream(file)){saved.load(in);}
            yes(saved.getProperty("donations.recent").split(",").length*3L==total,"stored IDs match stored credit exactly");
            for(String id:done)after.donate(CrashWriter.PLAYER,3,UUID.fromString(id));
            yes(after.requireGuild(CrashWriter.PLAYER).extras().donations()==total,"replaying everything after the crash credits nothing");
        }
    }
    public static final class CrashWriter {
        static final UUID PLAYER=new UUID(7,7);
        public static void main(String[] args)throws Exception{
            GuildService s=new GuildService(Path.of(args[0]),10,500,600,java.time.Clock.systemUTC(),e->{});s.create(PLAYER,"Crasher","Crash Test");
            while(true){UUID id=UUID.randomUUID();s.donate(PLAYER,3,id);System.out.println(id);System.out.flush();}
        }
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
        String id=UUID.randomUUID().toString();now.console("guilddonation "+leader.id+" 40 "+id);
        Thread.sleep(1050);now.run(leader,"guild description New words");now.disable();
        FakePaper back=new FakePaper(folder).essentials();back.online.put(leader.id,leader.player);back.enable(FakePaper.released("EloadoaGuilds-0.6.2.jar"));
        yes(back.run(leader,"guild info").toString().contains("New words"),"guilds load after rolling back to 0.6.2");
        yes(new GuildService(folder.resolve("guilds.properties"),10,500,600,java.time.Clock.systemUTC(),e->{}).requireGuild(leader.id).extras().donations()==40,"donation credit survives a rollback");back.disable();
    }
}
