package dev.eloadoa.guilds;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

final class GuildService {
    enum Role { LEADER, OFFICER, MEMBER }
    record Member(UUID id, String name, Role role, long xp, long donations) {
        Member(UUID id,String name,Role role){this(id,name,role,0,0);}
        Member withRole(Role role){return new Member(id,name,role,xp,donations);}
        Member withName(String name){return new Member(id,name,role,xp,donations);}
        Member withXp(long xp){return new Member(id,name,role,xp,donations);}
        Member withDonation(long amount){return new Member(id,name,role,xp,Math.addExact(donations,amount));}
    }
    record Guild(UUID id, String name, String tag, String description, long created, Map<UUID, Member> members, long xp, GuildExtras extras) {
        
        Guild { members = Collections.unmodifiableMap(new LinkedHashMap<>(members)); }
        Guild withExtras(GuildExtras e){return new Guild(id,name,tag,description,created,members,xp,e);}
        Guild withMembers(Map<UUID, Member> updated) { return new Guild(id, name, tag, description, created, updated,xp,extras); }
    }
    record Invite(UUID guild, UUID player, long expires) {}
    record Award(UUID player, UUID guild, int xp, int oldLevel, int newLevel) {}
    private record Loaded(Map<UUID,Guild> guilds, LocalDate day, Map<UUID,Integer> daily, Map<UUID,Integer> credits, Set<UUID> donated) {}
    enum Donation { CREDITED, DUPLICATE, NO_GUILD }
    /** Newest donation IDs kept across the server. The Foreman script never sends an old one again. */
    static final int REMEMBERED=1000;
    private static final String DONATED="donations.recent";
    private static final ZoneId XP_ZONE=ZoneId.of("America/New_York");
    static final class Denied extends RuntimeException { private static final long serialVersionUID = 1L; Denied(String message) { super(message); } }
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9 _-]{2,23}");
    private static final Pattern TAG = Pattern.compile("[A-Z0-9]{2,6}");
    // Match default Floodgate names while keeping the original Java namespace.
    // UUIDs, not these labels, identify every stored guild member.
    private static final Pattern USER = Pattern.compile("[A-Za-z0-9_]{1,16}|\\.[\\p{L}\\p{M}\\p{N}_]+(?:#[0-9]{1,14})?");
    private static boolean validUsername(String name){return name!=null&&name.length()<=33&&USER.matcher(name).matches();}
    private static void requireUsername(String name){require(validUsername(name),"Unsupported player name. Contact staff.");}
    private final Path file;
    private final int maxMembers, maxGuilds, inviteSeconds;
    private final Clock clock;
    private final Consumer<IOException> onSaveError;
    private Map<UUID, Guild> guilds;
    private volatile Map<UUID,Guild> membership=Map.of();
    private LocalDate dailyDate;
    private Map<UUID,Integer> daily, credits;
    private Set<UUID> donated;
    private final int awardXp,dailyCap;
    private final Map<UUID, Map<UUID, Invite>> invites = new HashMap<>();
    GuildService(Path file, int maxMembers, int maxGuilds, int inviteSeconds, Clock clock, Consumer<IOException> onSaveError) throws IOException {
        this(file,maxMembers,maxGuilds,inviteSeconds,25,600,clock,onSaveError);
    }
    GuildService(Path file,int maxMembers,int maxGuilds,int inviteSeconds,int awardXp,int dailyCap,Clock clock,Consumer<IOException> onSaveError)throws IOException{
        if(awardXp<1||dailyCap<1)throw new IllegalArgumentException("XP limits must be positive");
        this.awardXp=awardXp;this.dailyCap=dailyCap;
        this.file = file; this.maxMembers = maxMembers; this.maxGuilds = maxGuilds;
        this.inviteSeconds = inviteSeconds; this.clock = clock; this.onSaveError = onSaveError;
        Loaded loaded=load();
        this.guilds=loaded.guilds();this.dailyDate=loaded.day();this.daily=loaded.daily();this.credits=loaded.credits();this.donated=loaded.donated();
        rebuildMembership();
    }
    private static void require(boolean ok, String message) { if (!ok) throw new Denied(message); }
    int maxMembers() { return maxMembers; }
    int capacity(Guild guild){return GuildProgression.capacity(maxMembers,guild.xp());}
    int awardXp(){return awardXp;}
    int dailyCap(){return dailyCap;}
    LocalDate today(){return clock.instant().atZone(XP_ZONE).toLocalDate();}
    int earnedToday(UUID player){return dailyDate.equals(today())?daily.getOrDefault(player,0):0;}
    private void rebuildMembership(){
        Map<UUID,Guild> index=new HashMap<>();
        guilds.values().forEach(g->g.members().keySet().forEach(p->index.put(p,g)));
        membership=Map.copyOf(index);
    }
    List<Guild> leaderboard(){
        return guilds.values().stream().sorted(Comparator.comparingLong(Guild::xp).reversed()
            .thenComparing(Guild::name,String.CASE_INSENSITIVE_ORDER).thenComparing(Guild::id)).toList();
    }
    Collection<Guild> all() { return List.copyOf(guilds.values()); }
    Optional<Guild> find(UUID player) { return Optional.ofNullable(membership.get(player)); }
    Guild requireGuild(UUID player) { return find(player).orElseThrow(() -> new Denied("You are not in a guild.")); }
    Guild lookup(String name) { return guilds.values().stream().filter(g -> g.name().equalsIgnoreCase(name.strip().replaceAll(" +"," "))).findFirst().orElseThrow(() -> new Denied("Guild not found.")); }
    static Member byName(Guild g, String name) {
        var matches=g.members().values().stream().filter(m -> m.name().equalsIgnoreCase(name)||m.id().toString().equalsIgnoreCase(name)).limit(2).toList();
        require(!matches.isEmpty(),"That player is not in your guild.");
        require(matches.size()==1,"That name is ambiguous. Use the member UUID.");
        return matches.getFirst();
    }
    private static Role role(Guild g, UUID actor) { return g.members().get(actor).role(); }
    private static void officer(Guild g, UUID actor) { require(role(g, actor) != Role.MEMBER, "Only guild leaders and officers can do that."); }
    private static void leader(Guild g, UUID actor) { require(role(g, actor) == Role.LEADER, "Only the guild leader can do that."); }
    private void commit(Map<UUID, Guild> candidate) {
        commit(candidate,donated);
    }
    private void commit(Map<UUID,Guild> candidate,Set<UUID> donations){
        LocalDate now=today();commit(candidate,now,dailyDate.equals(now)?daily:Map.of(),dailyDate.equals(now)?credits:Map.of(),donations);
    }
    private void commit(Map<UUID,Guild> candidate,LocalDate day,Map<UUID,Integer> ledger,Map<UUID,Integer> activityLedger,Set<UUID> donations){
        try { save(candidate,day,ledger,activityLedger,donations); }
        catch (IOException e) { onSaveError.accept(e); throw new Denied("Could not save guild data. No changes were made. Contact staff."); }
        guilds=candidate; dailyDate=day; daily=new HashMap<>(ledger);credits=new HashMap<>(activityLedger);donated=donations;rebuildMembership();
    }
    int activityCap(){return Math.max(1,(dailyCap+awardXp-1)/awardXp);}
    int creditsToday(UUID player){return dailyDate.equals(today())?credits.getOrDefault(player,0):0;}
    GuildExtras challenges(Guild g){return g.extras().normalized(today());}
    record Completion(UUID guild,boolean daily,boolean weekly){}
    record ActivityResult(List<Award> awards,List<Completion> completions){}
    // A single atomic save for each scheduler batch, including the cross-guild daily ledger.
    List<Award> awardActiveBatch(Map<UUID,UUID> eligible){return recordActivity(eligible).awards();}
    ActivityResult recordActivity(Map<UUID,UUID> eligible){
        var next=new LinkedHashMap<>(guilds);LocalDate date=today();
        var ledger=new HashMap<UUID,Integer>(dailyDate.equals(date)?daily:Map.of());
        var awards=new ArrayList<Award>();
        var completions=new ArrayList<Completion>();
        var activityLedger=new HashMap<UUID,Integer>(dailyDate.equals(date)?credits:Map.of());
        boolean changed=false;
        for(var entry:eligible.entrySet()){
            UUID player=entry.getKey();Guild g=next.get(entry.getValue());
            if(g==null||!g.members().containsKey(player))continue;
            if(activityLedger.getOrDefault(player,0)<activityCap()){
                var old=g.extras();var updated=old.activity(date);
                boolean dailyWin=updated.dailyWins()>old.dailyWins(),weeklyWin=updated.weeklyWins()>old.weeklyWins();
                if(dailyWin||weeklyWin)completions.add(new Completion(g.id(),dailyWin,weeklyWin));
                g=g.withExtras(updated);next.put(g.id(),g);
                activityLedger.merge(player,1,Integer::sum);changed=true;
            }
            long remaining=GuildProgression.maxXp()-g.xp();
            int amount=(int)Math.min(remaining,Math.min(awardXp,Math.max(0,dailyCap-ledger.getOrDefault(player,0))));
            if(amount<=0)continue;
            Member m=g.members().get(player);var members=new LinkedHashMap<>(g.members());
            members.put(player,m.withXp(m.xp()+amount));
            long newXp=g.xp()+amount;
            next.put(g.id(),new Guild(g.id(),g.name(),g.tag(),g.description(),g.created(),members,newXp,g.extras()));
            ledger.merge(player,amount,Integer::sum);
            awards.add(new Award(player,g.id(),amount,GuildProgression.level(g.xp()),GuildProgression.level(newXp)));
        }
        if(changed||!awards.isEmpty())commit(next,date,ledger,activityLedger,donated);
        return new ActivityResult(List.copyOf(awards),List.copyOf(completions));
    }
    private void replace(Guild g) {
        var next = new LinkedHashMap<>(guilds); next.put(g.id(), g); commit(next);
    }
    private static String validName(String name) {
        String n = name.strip().replaceAll(" +"," ");
        require(NAME.matcher(n).matches(), "Use 3-24 characters: letters, numbers, spaces, _ or -.");
        return n;
    }
    Guild create(UUID actor, String username, String name) {
        requireUsername(username);
        require(find(actor).isEmpty(), "Leave your current guild first.");
        require(guilds.size() < maxGuilds, "The server guild limit has been reached.");
        String n = validName(name);
        require(guilds.values().stream().noneMatch(g -> g.name().equalsIgnoreCase(n)), "That guild name is already taken.");
        Guild g = new Guild(UUID.randomUUID(), n, "", "", clock.millis(), Map.of(actor, new Member(actor, username, Role.LEADER)),0,GuildExtras.initial(today()));
        replace(g); invites.remove(actor); return g;
    }
    Guild tag(UUID actor, String input) {
        Guild g = requireGuild(actor); leader(g, actor);
        String t = input.toUpperCase(Locale.ROOT);
        if (t.equals("CLEAR")) t = "";
        require(t.isEmpty() || TAG.matcher(t).matches(), "Tags must be 2-6 letters/numbers. Use /guild tag clear to remove.");
        final String tag = t;
        // Existing v0.1 tags remain visible; new tag changes unlock at level 5.
        require(tag.isEmpty()||tag.equals(g.tag())||GuildProgression.level(g.xp())>=5,"Guild tags unlock at level 5.");
        require(tag.isEmpty() || guilds.values().stream().noneMatch(o -> !o.id().equals(g.id()) && o.tag().equalsIgnoreCase(tag)), "That guild tag is already taken.");
        Guild changed = new Guild(g.id(),g.name(),tag,g.description(),g.created(),g.members(),g.xp(),g.extras()); replace(changed); return changed;
    }
    Guild description(UUID actor, String text) {
        Guild g = requireGuild(actor); leader(g, actor);
        String d = text.strip();
        require(d.length() <= 100 && d.codePoints().noneMatch(Character::isISOControl), "Descriptions must be at most 100 characters.");
        Guild changed = new Guild(g.id(),g.name(),g.tag(),d,g.created(),g.members(),g.xp(),g.extras()); replace(changed); return changed;
    }
    Guild color(UUID actor,GuildExtras.TagColor value){
        Guild g=requireGuild(actor);leader(g,actor);
        require(GuildProgression.level(g.xp())>=GuildExtras.COLOR_LEVEL,"Tag colors unlock at level 15.");
        Guild changed=g.withExtras(g.extras().withColor(value));replace(changed);return changed;
    }
    Guild emblem(UUID actor,GuildExtras.Emblem value){
        Guild g=requireGuild(actor);leader(g,actor);
        require(GuildProgression.level(g.xp())>=GuildExtras.EMBLEM_LEVEL,"Emblems unlock at level 25.");
        Guild changed=g.withExtras(g.extras().withEmblem(value));replace(changed);return changed;
    }
    /**
     * Credits one accepted donation. Its ID and the credit are one atomic file replacement, so a crash
     * keeps both or neither. A failed save keeps neither and is not retried.
     */
    Donation donate(UUID actor,int amount,UUID donation){
        if(donated.contains(donation))return Donation.DUPLICATE;
        Guild g=find(actor).orElse(null);
        if(g==null)return Donation.NO_GUILD;
        var members=new LinkedHashMap<>(g.members());members.put(actor,members.get(actor).withDonation(amount));
        var next=new LinkedHashMap<>(guilds);next.put(g.id(),g.withMembers(members).withExtras(g.extras().donation(amount)));
        var ids=new LinkedHashSet<>(donated);ids.add(donation);
        while(ids.size()>REMEMBERED)ids.removeFirst();
        commit(next,ids);return Donation.CREDITED;
    }
    private void prune() {
        long now = clock.millis();
        invites.values().forEach(v -> v.values().removeIf(i -> i.expires() <= now || !guilds.containsKey(i.guild())));
        invites.values().removeIf(Map::isEmpty);
    }
    void invite(UUID actor, UUID target) {
        prune();
        Guild g = requireGuild(actor); officer(g, actor);
        require(!actor.equals(target), "You cannot invite yourself.");
        require(find(target).isEmpty(), "That player is already in a guild.");
        require(g.members().size() < capacity(g), "Your guild is full.");
        Map<UUID,Invite> existing = invites.getOrDefault(target, Map.of());
        require(!existing.containsKey(g.id()), "That player already has an active invitation from your guild.");
        require(existing.size() < 10, "That player has too many pending invitations.");
        long pending = invites.values().stream().filter(v -> v.containsKey(g.id())).count();
        require(pending < capacity(g) * 2L, "Your guild has too many pending invitations.");
        invites.computeIfAbsent(target, k -> new HashMap<>()).put(g.id(), new Invite(g.id(),target,clock.millis()+inviteSeconds*1000L));
    }
    List<Guild> invitations(UUID target) {
        prune();
        return invites.getOrDefault(target, Map.of()).values().stream().map(i -> guilds.get(i.guild())).sorted(Comparator.comparing(Guild::name)).toList();
    }
    Guild accept(UUID target, String username, UUID guildId) {
        requireUsername(username);
        prune();
        require(find(target).isEmpty(), "Leave your current guild first.");
        require(invites.getOrDefault(target, Map.of()).containsKey(guildId), "You do not have an active invitation from that guild.");
        Guild g = guilds.get(guildId);
        require(g != null && g.members().size() < capacity(g), "That guild is full or no longer exists.");
        var m = new LinkedHashMap<>(g.members()); m.put(target,new Member(target,username,Role.MEMBER));
        Guild changed = g.withMembers(m); replace(changed); invites.remove(target); return changed;
    }
    void decline(UUID target, UUID guildId) {
        prune();
        require(invites.getOrDefault(target, Map.of()).containsKey(guildId), "You do not have an active invitation from that guild.");
        invites.get(target).remove(guildId);
    }
    void leave(UUID actor) {
        Guild g = requireGuild(actor);
        require(role(g, actor) != Role.LEADER, "Transfer leadership or disband your guild before leaving.");
        var m = new LinkedHashMap<>(g.members()); m.remove(actor); replace(g.withMembers(m));
    }
    void kick(UUID actor, UUID target) {
        Guild g = requireGuild(actor); officer(g, actor);
        Member t = g.members().get(target);
        require(t != null && !actor.equals(target), "Choose another member.");
        require(t.role() != Role.LEADER && (role(g, actor) == Role.LEADER || t.role() == Role.MEMBER), "You cannot remove that member.");
        var m = new LinkedHashMap<>(g.members()); m.remove(target); replace(g.withMembers(m));
    }
    void changeRole(UUID actor, UUID target, Role desired) {
        Guild g = requireGuild(actor); leader(g, actor);
        Member t = g.members().get(target);
        require(t != null && t.role() != Role.LEADER && desired != Role.LEADER && t.role() != desired, "That role change is not allowed.");
        var m = new LinkedHashMap<>(g.members()); m.put(target,t.withRole(desired)); replace(g.withMembers(m));
    }
    void transfer(UUID actor, UUID target) {
        Guild g = requireGuild(actor); leader(g, actor);
        Member t = g.members().get(target);
        require(t != null && !actor.equals(target), "Choose another guild member.");
        var m = new LinkedHashMap<>(g.members()); Member a = m.get(actor);
        m.put(actor,a.withRole(Role.OFFICER)); m.put(target,t.withRole(Role.LEADER)); replace(g.withMembers(m));
    }
    void disband(UUID actor) {
        Guild g = requireGuild(actor); leader(g, actor);
        var next = new LinkedHashMap<>(guilds); next.remove(g.id()); commit(next); prune();
    }
    Guild byId(UUID id) {
        Guild g = guilds.get(id); require(g != null, "Guild not found."); return g;
    }
    Guild adminRename(UUID id, String name) {
        Guild g = byId(id); String n = validName(name);
        require(guilds.values().stream().noneMatch(o -> !o.id().equals(id) && o.name().equalsIgnoreCase(n)), "That guild name is already taken.");
        Guild changed = new Guild(id,n,g.tag(),g.description(),g.created(),g.members(),g.xp(),g.extras()); replace(changed); return changed;
    }
    Guild adminClear(UUID id, boolean tag) {
        Guild g = byId(id);
        Guild changed = new Guild(id,g.name(),tag?"":g.tag(),tag?g.description():"",g.created(),g.members(),g.xp(),g.extras()); replace(changed); return changed;
    }
    void adminDisband(UUID id) {
        byId(id); var next = new LinkedHashMap<>(guilds); next.remove(id); commit(next); prune();
    }
    void refreshName(UUID id, String username) {
        find(id).ifPresent(g -> {
            requireUsername(username);
            Member m = g.members().get(id);
            if (!m.name().equals(username)) {
                var updated = new LinkedHashMap<>(g.members());
                updated.put(id,m.withName(username)); replace(g.withMembers(updated));
            }
        });
    }
    private Loaded load() throws IOException {
        if (Files.notExists(file)) return new Loaded(new LinkedHashMap<>(),today(),new HashMap<>(),new HashMap<>(),new LinkedHashSet<>());
        var p = new Properties();
        try (InputStream in = Files.newInputStream(file)) { p.load(in); }
        catch (IllegalArgumentException e) { throw new IOException("Invalid guild file",e); }
        try {
            String schema=p.getProperty("schema");
            if(!"1".equals(schema)&&!"2".equals(schema)&&!"3".equals(schema))throw new IllegalArgumentException("Unknown guild schema");
            boolean v3="3".equals(schema),v2=v3||"2".equals(schema);
            LocalDate day=v2?LocalDate.parse(Objects.requireNonNull(p.getProperty("daily.date"))):today();
            Map<UUID,Integer> ledger=new HashMap<>();
            if(v2)for(String raw:Objects.requireNonNull(p.getProperty("daily.players")).split(",")){
                if(raw.isEmpty())continue;
                UUID player=UUID.fromString(raw);
                int amount=Integer.parseInt(Objects.requireNonNull(p.getProperty("daily."+player)));
                if(amount<1||ledger.put(player,amount)!=null)throw new IllegalArgumentException("Invalid daily XP");
            }
            Map<UUID,Integer> activityLedger=new HashMap<>();
            if(v3)for(String raw:Objects.requireNonNull(p.getProperty("activity.players")).split(",")){
                if(raw.isEmpty())continue;
                UUID player=UUID.fromString(raw);int amount=Integer.parseInt(p.getProperty("activity."+player));
                if(amount<1||activityLedger.put(player,amount)!=null)throw new IllegalArgumentException("Invalid activity ledger");
            }
            // Migration: pre-update XP cannot be re-used to farm extra challenge credits that day.
            if(!v3)ledger.forEach((id,amount)->activityLedger.put(id,Math.max(1,(amount+awardXp-1)/awardXp)));
            var result = new LinkedHashMap<UUID,Guild>();
            Set<UUID> players = new HashSet<>(); Set<String> names = new HashSet<>(), tags = new HashSet<>();
            for (String raw : Objects.requireNonNull(p.getProperty("guilds")).split(",")) {
                if (raw.isEmpty()) continue;
                UUID id = UUID.fromString(raw); String k = "guild."+id+".";
                String name = validName(Objects.requireNonNull(p.getProperty(k+"name")));
                String tag = p.getProperty(k+"tag",""), description = p.getProperty(k+"description","");
                if (!names.add(name.toLowerCase(Locale.ROOT)) || (!tag.isEmpty() && (!TAG.matcher(tag).matches() || !tags.add(tag))) || description.length() > 100 || description.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid or duplicate guild metadata");
                long created = Long.parseLong(p.getProperty(k+"created"));
                long xp=v2?Long.parseLong(Objects.requireNonNull(p.getProperty(k+"xp"))):0;
                if(xp<0||xp>GuildProgression.maxXp())throw new IllegalArgumentException("Invalid guild XP");
                GuildExtras extras=v3?GuildExtras.load(p,k+"extra."):GuildExtras.initial(today());
                long sum=0,donationSum=0;
                var members = new LinkedHashMap<UUID,Member>();
                for (String member : Objects.requireNonNull(p.getProperty(k+"members")).split(",")) {
                    if (member.isEmpty()) continue;
                    UUID mid = UUID.fromString(member); String prefix = k+"member."+mid+".";
                    String username = Objects.requireNonNull(p.getProperty(prefix+"name"));
                    if (!players.add(mid) || !validUsername(username)) throw new IllegalArgumentException("Duplicate or invalid member");
                    long earned=v2?Long.parseLong(Objects.requireNonNull(p.getProperty(prefix+"xp"))):0;
                    if(earned<0||earned>xp)throw new IllegalArgumentException("Invalid contributed XP");
                    sum+=earned;if(sum>xp)throw new IllegalArgumentException("Member contribution exceeds guild XP");
                    long donated=v3?Long.parseLong(p.getProperty(prefix+"donations")):0;
                    if(donated<0||donated>extras.donations())throw new IllegalArgumentException("Invalid donation amount");
                    donationSum=Math.addExact(donationSum,donated);
                    if(donationSum>extras.donations())throw new IllegalArgumentException("Member donations exceed guild total");
                    members.put(mid,new Member(mid,username,Role.valueOf(p.getProperty(prefix+"role")),earned,donated));
                }
                if (members.size()>40 || members.values().stream().filter(m -> m.role()==Role.LEADER).count()!=1) throw new IllegalArgumentException("Guild must have one leader");
                if (result.put(id,new Guild(id,name,tag,description,created,members,xp,extras)) != null) throw new IllegalArgumentException("Duplicate guild UUID");
            }
            // Absent in data saved by 0.6.2 and older, which also ignore it after a rollback.
            Set<UUID> ids=new LinkedHashSet<>();
            for(String raw:p.getProperty(DONATED,"").split(","))if(!raw.isEmpty())ids.add(UUID.fromString(raw));
            return new Loaded(result,day,ledger,activityLedger,ids);
        } catch (RuntimeException e) { throw new IOException("Guild data is invalid; refusing to replace it.",e); }
    }
    private void save(Map<UUID,Guild> data,LocalDate day,Map<UUID,Integer> ledger,Map<UUID,Integer> activityLedger,Set<UUID> donations) throws IOException {
        var p = new Properties(); p.setProperty("schema","3");
        p.setProperty(DONATED,String.join(",",donations.stream().map(UUID::toString).toList()));
        p.setProperty("daily.date",day.toString());
        p.setProperty("daily.players",String.join(",",ledger.keySet().stream().map(UUID::toString).toList()));
        for(var entry:ledger.entrySet())p.setProperty("daily."+entry.getKey(),entry.getValue().toString());
        p.setProperty("activity.players",String.join(",",activityLedger.keySet().stream().map(UUID::toString).toList()));
        for(var entry:activityLedger.entrySet())p.setProperty("activity."+entry.getKey(),entry.getValue().toString());
        p.setProperty("guilds",String.join(",",data.keySet().stream().map(UUID::toString).toList()));
        for (Guild g : data.values()) {
            String k = "guild."+g.id()+".";
            p.setProperty(k+"name",g.name()); p.setProperty(k+"tag",g.tag()); p.setProperty(k+"description",g.description());
            p.setProperty(k+"created",Long.toString(g.created()));p.setProperty(k+"xp",Long.toString(g.xp()));
            g.extras().save(p,k+"extra.");
            p.setProperty(k+"members",String.join(",",g.members().keySet().stream().map(UUID::toString).toList()));
            for (Member m : g.members().values()) {
                p.setProperty(k+"member."+m.id()+".name",m.name()); p.setProperty(k+"member."+m.id()+".role",m.role().name());p.setProperty(k+"member."+m.id()+".xp",Long.toString(m.xp()));p.setProperty(k+"member."+m.id()+".donations",Long.toString(m.donations()));
            }
        }
        Path dir = file.toAbsolutePath().getParent(); Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir,"guilds-", ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp.toFile())) { p.store(out,"Eloadoa Guilds - do not edit while running"); out.getFD().sync(); }
            Files.move(tmp,file.toAbsolutePath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { try { Files.deleteIfExists(tmp); } catch (IOException ignored) {} }
    }
}
