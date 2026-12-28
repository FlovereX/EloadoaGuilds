package dev.eloadoa.guilds;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

final class GuildService {
    enum Role { LEADER, OFFICER, MEMBER }
    record Member(UUID id, String name, Role role, long xp) {
        Member(UUID id,String name,Role role){this(id,name,role,0);}
        Member withRole(Role role){return new Member(id,name,role,xp);}
        Member withName(String name){return new Member(id,name,role,xp);}
        Member withXp(long xp){return new Member(id,name,role,xp);}
    }
    record Guild(UUID id, String name, String tag, String description, long created, Map<UUID, Member> members, long xp) {
        Guild(UUID id,String name,String tag,String description,long created,Map<UUID,Member> members){this(id,name,tag,description,created,members,0);}
        Guild { members = Collections.unmodifiableMap(new LinkedHashMap<>(members)); }
        Guild withMembers(Map<UUID, Member> updated) { return new Guild(id, name, tag, description, created, updated,xp); }
    }
    record Invite(UUID guild, UUID player, long expires) {}
    record Award(UUID player, UUID guild, int xp, int oldLevel, int newLevel) {}
    private record Loaded(Map<UUID,Guild> guilds, LocalDate day, Map<UUID,Integer> daily) {}
    private static final ZoneId XP_ZONE=ZoneId.of("America/New_York");
    static final class Denied extends RuntimeException { private static final long serialVersionUID = 1L; Denied(String message) { super(message); } }
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9 _-]{2,23}");
    private static final Pattern TAG = Pattern.compile("[A-Z0-9]{2,6}");
    private static final Pattern USER = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private final Path file;
    private final int maxMembers, maxGuilds, inviteSeconds;
    private final Clock clock;
    private final Consumer<IOException> onSaveError;
    private Map<UUID, Guild> guilds;
    private Map<UUID,UUID> membership;
    private LocalDate dailyDate;
    private Map<UUID,Integer> daily;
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
        this.guilds=loaded.guilds();this.dailyDate=loaded.day();this.daily=loaded.daily();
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
        Map<UUID,UUID> index=new HashMap<>();
        guilds.values().forEach(g->g.members().keySet().forEach(p->index.put(p,g.id())));
        membership=index;
    }
    List<Guild> leaderboard(){
        return guilds.values().stream().sorted(Comparator.comparingLong(Guild::xp).reversed()
            .thenComparing(Guild::name,String.CASE_INSENSITIVE_ORDER).thenComparing(Guild::id)).toList();
    }
    Collection<Guild> all() { return List.copyOf(guilds.values()); }
    Optional<Guild> find(UUID player) { return Optional.ofNullable(membership.get(player)).map(guilds::get); }
    Guild requireGuild(UUID player) { return find(player).orElseThrow(() -> new Denied("You are not in a guild.")); }
    Guild lookup(String name) { return guilds.values().stream().filter(g -> g.name().equalsIgnoreCase(name.strip().replaceAll(" +"," "))).findFirst().orElseThrow(() -> new Denied("Guild not found.")); }
    static Member byName(Guild g, String name) {
        return g.members().values().stream().filter(m -> m.name().equalsIgnoreCase(name)).findFirst().orElseThrow(() -> new Denied("That player is not in your guild."));
    }
    private static Role role(Guild g, UUID actor) { return g.members().get(actor).role(); }
    private static void officer(Guild g, UUID actor) { require(role(g, actor) != Role.MEMBER, "Only guild leaders and officers can do that."); }
    private static void leader(Guild g, UUID actor) { require(role(g, actor) == Role.LEADER, "Only the guild leader can do that."); }
    private void commit(Map<UUID, Guild> candidate) {
        LocalDate now=today();commit(candidate,now,dailyDate.equals(now)?daily:Map.of());
    }
    private void commit(Map<UUID,Guild> candidate,LocalDate day,Map<UUID,Integer> ledger){
        try { save(candidate,day,ledger); }
        catch (IOException e) { onSaveError.accept(e); throw new Denied("Could not save guild data. No changes were made. Contact staff."); }
        guilds=candidate; dailyDate=day; daily=new HashMap<>(ledger);rebuildMembership();
    }
    // A single atomic save for each scheduler batch, including the cross-guild daily ledger.
    List<Award> awardActiveBatch(Map<UUID,UUID> eligible){
        var next=new LinkedHashMap<>(guilds);LocalDate date=today();
        var ledger=new HashMap<UUID,Integer>(dailyDate.equals(date)?daily:Map.of());
        var awards=new ArrayList<Award>();
        for(var entry:eligible.entrySet()){
            UUID player=entry.getKey();Guild g=next.get(entry.getValue());
            if(g==null||!g.members().containsKey(player))continue;
            long remaining=GuildProgression.maxXp()-g.xp();
            int amount=(int)Math.min(remaining,Math.min(awardXp,Math.max(0,dailyCap-ledger.getOrDefault(player,0))));
            if(amount<=0)continue;
            Member m=g.members().get(player);var members=new LinkedHashMap<>(g.members());
            members.put(player,m.withXp(m.xp()+amount));
            long newXp=g.xp()+amount;
            next.put(g.id(),new Guild(g.id(),g.name(),g.tag(),g.description(),g.created(),members,newXp));
            ledger.merge(player,amount,Integer::sum);
            awards.add(new Award(player,g.id(),amount,GuildProgression.level(g.xp()),GuildProgression.level(newXp)));
        }
        if(!awards.isEmpty())commit(next,date,ledger);
        return List.copyOf(awards);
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
        require(find(actor).isEmpty(), "Leave your current guild first.");
        require(guilds.size() < maxGuilds, "The server guild limit has been reached.");
        String n = validName(name);
        require(guilds.values().stream().noneMatch(g -> g.name().equalsIgnoreCase(n)), "That guild name is already taken.");
        Guild g = new Guild(UUID.randomUUID(), n, "", "", clock.millis(), Map.of(actor, new Member(actor, username, Role.LEADER)));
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
        Guild changed = new Guild(g.id(),g.name(),tag,g.description(),g.created(),g.members(),g.xp()); replace(changed); return changed;
    }
    Guild description(UUID actor, String text) {
        Guild g = requireGuild(actor); leader(g, actor);
        String d = text.strip();
        require(d.length() <= 100 && d.codePoints().noneMatch(Character::isISOControl), "Descriptions must be at most 100 characters.");
        Guild changed = new Guild(g.id(),g.name(),g.tag(),d,g.created(),g.members(),g.xp()); replace(changed); return changed;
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
        Guild changed = new Guild(id,n,g.tag(),g.description(),g.created(),g.members(),g.xp()); replace(changed); return changed;
    }
    Guild adminClear(UUID id, boolean tag) {
        Guild g = byId(id);
        Guild changed = new Guild(id,g.name(),tag?"":g.tag(),tag?g.description():"",g.created(),g.members(),g.xp()); replace(changed); return changed;
    }
    void adminDisband(UUID id) {
        byId(id); var next = new LinkedHashMap<>(guilds); next.remove(id); commit(next); prune();
    }
    void refreshName(UUID id, String username) {
        find(id).ifPresent(g -> {
            Member m = g.members().get(id);
            if (!m.name().equals(username)) {
                var updated = new LinkedHashMap<>(g.members());
                updated.put(id,m.withName(username)); replace(g.withMembers(updated));
            }
        });
    }
    private Loaded load() throws IOException {
        if (Files.notExists(file)) return new Loaded(new LinkedHashMap<>(),today(),new HashMap<>());
        var p = new Properties();
        try (InputStream in = Files.newInputStream(file)) { p.load(in); }
        catch (IllegalArgumentException e) { throw new IOException("Invalid guild file",e); }
        try {
            String schema=p.getProperty("schema");
            if(!"1".equals(schema)&&!"2".equals(schema))throw new IllegalArgumentException("Unknown guild schema");
            boolean v2="2".equals(schema);
            LocalDate day=v2?LocalDate.parse(Objects.requireNonNull(p.getProperty("daily.date"))):today();
            Map<UUID,Integer> ledger=new HashMap<>();
            if(v2)for(String raw:Objects.requireNonNull(p.getProperty("daily.players")).split(",")){
                if(raw.isEmpty())continue;
                UUID player=UUID.fromString(raw);
                int amount=Integer.parseInt(Objects.requireNonNull(p.getProperty("daily."+player)));
                if(amount<1||ledger.put(player,amount)!=null)throw new IllegalArgumentException("Invalid daily XP");
            }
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
                long sum=0;
                var members = new LinkedHashMap<UUID,Member>();
                for (String member : Objects.requireNonNull(p.getProperty(k+"members")).split(",")) {
                    if (member.isEmpty()) continue;
                    UUID mid = UUID.fromString(member); String prefix = k+"member."+mid+".";
                    String username = Objects.requireNonNull(p.getProperty(prefix+"name"));
                    if (!players.add(mid) || !USER.matcher(username).matches()) throw new IllegalArgumentException("Duplicate or invalid member");
                    long earned=v2?Long.parseLong(Objects.requireNonNull(p.getProperty(prefix+"xp"))):0;
                    if(earned<0||earned>xp)throw new IllegalArgumentException("Invalid contributed XP");
                    sum+=earned;if(sum>xp)throw new IllegalArgumentException("Member contribution exceeds guild XP");
                    members.put(mid,new Member(mid,username,Role.valueOf(p.getProperty(prefix+"role")),earned));
                }
                if (members.size()>40 || members.values().stream().filter(m -> m.role()==Role.LEADER).count()!=1) throw new IllegalArgumentException("Guild must have one leader");
                if (result.put(id,new Guild(id,name,tag,description,created,members,xp)) != null) throw new IllegalArgumentException("Duplicate guild UUID");
            }
            return new Loaded(result,day,ledger);
        } catch (RuntimeException e) { throw new IOException("Guild data is invalid; refusing to replace it.",e); }
    }
    private void save(Map<UUID,Guild> data,LocalDate day,Map<UUID,Integer> ledger) throws IOException {
        var p = new Properties(); p.setProperty("schema","2");
        p.setProperty("daily.date",day.toString());
        p.setProperty("daily.players",String.join(",",ledger.keySet().stream().map(UUID::toString).toList()));
        for(var entry:ledger.entrySet())p.setProperty("daily."+entry.getKey(),entry.getValue().toString());
        p.setProperty("guilds",String.join(",",data.keySet().stream().map(UUID::toString).toList()));
        for (Guild g : data.values()) {
            String k = "guild."+g.id()+".";
            p.setProperty(k+"name",g.name()); p.setProperty(k+"tag",g.tag()); p.setProperty(k+"description",g.description());
            p.setProperty(k+"created",Long.toString(g.created()));p.setProperty(k+"xp",Long.toString(g.xp()));
            p.setProperty(k+"members",String.join(",",g.members().keySet().stream().map(UUID::toString).toList()));
            for (Member m : g.members().values()) {
                p.setProperty(k+"member."+m.id()+".name",m.name()); p.setProperty(k+"member."+m.id()+".role",m.role().name());p.setProperty(k+"member."+m.id()+".xp",Long.toString(m.xp()));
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
