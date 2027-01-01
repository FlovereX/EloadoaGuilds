package dev.eloadoa.guilds;

import java.nio.file.*;
import java.io.IOException;
import java.time.*;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static dev.eloadoa.guilds.GuildService.*;

public class GuildServiceTest {
    static int checks=0;
    static void yes(boolean b,String label){checks++;if(!b)throw new AssertionError(label);}
    static void deny(Runnable action,String label){try{action.run();throw new AssertionError("Expected rejection: "+label);}catch(Denied e){checks++;}}
    static class TestClock extends Clock {
        Instant time=Instant.parse("2026-12-28T00:00:00Z");
        @Override public ZoneId getZone(){return ZoneOffset.UTC;}
        @Override public Clock withZone(ZoneId zone){return this;}
        @Override public Instant instant(){return time;}
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("eloadoa-guild-test");
        Path file=root.resolve("guilds.properties");
        TestClock clock=new TestClock();AtomicInteger errors=new AtomicInteger();
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID(),d=UUID.randomUUID(),e=UUID.randomUUID();
        GuildService s=new GuildService(file,3,2,60,5000,5000,clock,x->errors.incrementAndGet());
        yes(s.all().isEmpty(),"empty initial state");
        deny(()->s.create(a,"Alice","a"),"short name");
        deny(()->s.create(a,"Alice","&4bad"),"format injection");
        Guild g=s.create(a,"Alice","Night  Grove");
        yes(g.name().equals("Night Grove"),"normalized guild name");
        yes(s.requireGuild(a).members().get(a).role()==Role.LEADER,"leader assigned");
        deny(()->s.create(a,"Alice","Second"),"one guild per player");
        deny(()->s.create(b,"Bob","night grove"),"case insensitive duplicate");
        Guild h=s.create(e,"Evan","Daylight");
        deny(()->s.create(d,"Dan","Third Guild"),"global guild limit");
        deny(()->s.tag(a,"NG"),"tag locked below level 5");
        s.awardActiveBatch(java.util.Map.of(a,g.id(),e,h.id()));
        yes(s.tag(a,"NG").tag().equals("NG"),"tag saved");
        deny(()->s.tag(e,"ng"),"tag collision");
        deny(()->s.tag(a,"bad tag"),"bad tag");
        s.description(a,"Through the forest");
        deny(()->s.accept(b,"Bob",g.id()),"uninvited player");
        deny(()->s.invite(a,e),"target already member");
        deny(()->s.invite(a,a),"self invite");
        s.invite(a,b);
        yes(s.invitations(b).size()==1,"invite visible");
        deny(()->s.invite(a,b),"duplicate invitation");
        s.decline(b,g.id());
        yes(s.invitations(b).isEmpty(),"declined invite");
        s.invite(a,b);
        clock.time=clock.time.plusSeconds(61);
        deny(()->s.accept(b,"Bob",g.id()),"expired invitation");
        s.invite(a,b);s.invite(e,b);
        yes(s.invitations(b).size()==2,"multiple invitations");
        s.accept(b,"Bob",g.id());
        yes(s.invitations(b).isEmpty(),"accept clears pending invitations");
        yes(s.requireGuild(b).members().get(b).role()==Role.MEMBER,"member role");
        deny(()->s.invite(b,c),"member cannot invite");
        deny(()->s.tag(b,"BL"),"member cannot tag");
        deny(()->s.description(b,"no"),"member cannot edit description");
        deny(()->s.changeRole(b,a,Role.MEMBER),"member cannot change role");
        deny(()->s.kick(b,a),"member cannot kick");
        deny(()->s.disband(b),"member cannot disband");
        s.changeRole(a,b,Role.OFFICER);
        yes(s.requireGuild(b).members().get(b).role()==Role.OFFICER,"promoted");
        deny(()->s.kick(b,a),"officer cannot kick leader");
        deny(()->s.changeRole(b,a,Role.MEMBER),"officer cannot change roles");
        s.invite(b,c);s.invite(b,d);
        s.accept(c,"Cara",g.id());
        deny(()->s.accept(d,"Dan",g.id()),"capacity checked when accepting");
        deny(()->s.leave(a),"leader cannot leave");
        deny(()->s.changeRole(a,a,Role.MEMBER),"cannot demote leader");
        s.transfer(a,b);
        yes(s.requireGuild(b).members().get(b).role()==Role.LEADER,"new leader");
        yes(s.requireGuild(a).members().get(a).role()==Role.OFFICER,"old leader officer");
        deny(()->s.kick(a,b),"old leader cannot kick new leader");
        s.refreshName(c,"CaraNew");
        yes(byName(s.requireGuild(b),"caranew").id().equals(c),"UUID name refresh");
        GuildService restored=new GuildService(file,3,2,60,clock,x->errors.incrementAndGet());
        yes(restored.all().size()==2,"guilds survive restart");
        yes(restored.requireGuild(b).members().get(b).role()==Role.LEADER,"roles survive restart");
        yes(restored.requireGuild(a).tag().equals("NG"),"tag survives restart");
        yes(restored.requireGuild(a).description().equals("Through the forest"),"description survives restart");
        yes(restored.requireGuild(c).members().get(c).name().equals("CaraNew"),"name survives restart");
        yes(restored.invitations(d).isEmpty(),"invitations intentionally volatile");
        restored.changeRole(b,a,Role.MEMBER);
        restored.changeRole(b,c,Role.OFFICER);
        deny(()->restored.kick(c,b),"officer cannot remove leader");
        restored.kick(c,a);
        yes(restored.find(a).isEmpty(),"officer can kick member");
        restored.leave(c);
        yes(restored.find(c).isEmpty(),"member can leave");
        restored.disband(b);
        yes(restored.find(b).isEmpty()&&restored.all().size()==1,"disband removes memberships");
        yes(restored.requireGuild(e).id().equals(h.id()),"other guild unaffected");
        yes(restored.adminRename(h.id(),"Daybreak").name().equals("Daybreak"),"staff rename");
        restored.tag(e,"DAY");restored.description(e,"A test description");
        yes(restored.adminClear(h.id(),true).tag().isEmpty(),"staff clear tag");
        yes(restored.adminClear(h.id(),false).description().isEmpty(),"staff clear description");
        deny(()->restored.adminDisband(UUID.randomUUID()),"staff invalid guild rejected");
        byte[] before=Files.readAllBytes(file);
        Path bad=root.resolve("bad.properties");
        Files.writeString(bad,"schema=1\n");
        try {new GuildService(bad,3,2,60,clock,x->{});throw new AssertionError("Corruption accepted");}
        catch(IOException ex){checks++;}
        yes(Files.readString(bad).equals("schema=1\n"),"corrupt file left intact");
        Files.delete(file);Files.createDirectory(file);
        deny(()->restored.tag(e,"FAIL"),"failed save rejects mutation");
        yes(restored.requireGuild(e).tag().isEmpty(),"failed save leaves memory unchanged");
        yes(errors.get()==1,"save failure logged");
        Files.delete(file);Files.write(file,before);
        GuildService finalLoad=new GuildService(file,3,2,60,clock,x->{});
        yes(finalLoad.all().size()==1,"durable state after restore");
        finalLoad.adminDisband(h.id());
        yes(finalLoad.all().isEmpty(),"staff disband removes guild");
        yes(new GuildService(file,3,2,60,clock,x->{}).all().isEmpty(),"staff deletion persists");
        Path crossFile=root.resolve("cross.properties");
        GuildService cross=new GuildService(crossFile,5,3,60,clock,x->{});
        UUID javaId=UUID.randomUUID(),bedrockId=UUID.randomUUID(),other=UUID.randomUUID();
        Guild mixed=cross.create(bedrockId,".Alice","Cross Platform");
        cross.invite(bedrockId,javaId);mixed=cross.accept(javaId,"Alice",mixed.id());
        cross.invite(bedrockId,other);
        final UUID mixedId=mixed.id();
        deny(()->cross.accept(other,".bad name",mixedId),"invalid invite acceptance refused");
        mixed=cross.accept(other,".한글_Name",mixedId);
        yes(byName(mixed,".ALICE").id().equals(bedrockId)&&byName(mixed,"Alice").id().equals(javaId),"separate Java and Floodgate member labels");
        cross.awardActiveBatch(java.util.Map.of(bedrockId,mixedId));
        cross.refreshName(bedrockId,".New_Name#1234");
        deny(()->cross.refreshName(bedrockId,".Bad\nName"),"invalid name update refused");
        var reloaded=new GuildService(crossFile,5,3,60,clock,x->{});
        Guild saved=reloaded.requireGuild(bedrockId);
        yes(saved.members().get(bedrockId).name().equals(".New_Name#1234")&&saved.members().get(bedrockId).xp()>0&&saved.members().get(bedrockId).role()==Role.LEADER,"Bedrock leader rename XP and role persist");
        yes(saved.members().get(javaId).name().equals("Alice")&&saved.members().get(other).name().equals(".한글_Name"),"Java and Unicode membership survives restart");
        for(String invalid:java.util.List.of(".","..Name",".Bad Name",".Bad§Name",".Bad&Name","A".repeat(17),"."+"A".repeat(33))) {
            deny(()->reloaded.create(UUID.randomUUID(),invalid,"Invalid User"),"invalid creation rejected");
        }
        reloaded.refreshName(other,".New_Name#1234");
        final Guild ambiguous=reloaded.requireGuild(bedrockId);
        deny(()->byName(ambiguous,".New_Name#1234"),"ambiguous name rejected");
        yes(byName(ambiguous,other.toString()).id().equals(other),"UUID resolves ambiguous member");
        System.out.println("PASS: "+checks+" guild service checks.");
        ProgressionTest.run();
        ExtrasTest.run();
        HeadCacheTest.run();
        PluginTest.run();
    }
}
