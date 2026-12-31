package dev.eloadoa.guilds;

import net.kyori.adventure.text.Component;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.chat.ChatRenderer;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.IOException;
import java.time.Clock;
import java.util.*;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.stream.Collectors;
import static dev.eloadoa.guilds.GuildService.*;

public final class EloadoaGuilds extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final TextColor GOLD = TextColor.color(0xE9B75B), PURPLE = TextColor.color(0xB18DF4);
    private static final String USE = "eloadoa.guilds.use", CHAT = "eloadoa.guilds.chat", ADMIN = "eloadoa.guilds.admin";
    private GuildService service;
    private ActivePlayTracker activity;
    private boolean xpEnabled, chatTags;
    private ForemanHook foreman;
    private MemberHeads memberHeads;
    private Runnable unregisterPlaceholders;
    private final DonationTracker donations=new DonationTracker(Bukkit::getCurrentTick);
    private static final int FOREMAN_ATTEMPTS=10;
    private boolean foremanWarned;
    private int activeMinutes;
    private Set<String> xpWorlds=Set.of();
    private static final String EARN="eloadoa.guilds.earn-xp";
    private static long now(){return System.nanoTime()/1_000_000L;}
    private final Map<UUID,Long> lastChat = new HashMap<>();
    private final Map<UUID,Long> lastInvite = new HashMap<>(), lastMutation = new HashMap<>();
    @Override public void onEnable() {
        SafeConfig.Loaded checked=SafeConfig.load(this);
        if(!checked.valid()){
            getLogger().severe("config.yml has a mistake and was left unchanged: "+checked.problem()+". EloadoaGuilds is disabled; guild data is safe. Fix the file and restart.");
            getServer().getPluginManager().disablePlugin(this); return;
        }
        reloadConfig();
        activeMinutes=Math.clamp(getConfig().getInt("progression.active-minutes-per-award",5),1,60);
        activity=new ActivePlayTracker(activeMinutes);
        xpEnabled=getConfig().getBoolean("progression.enabled",true);
        xpWorlds=Set.copyOf(getConfig().getStringList("progression.worlds"));
        try {
            service = new GuildService(getDataFolder().toPath().resolve("guilds.properties"),
                Math.clamp(getConfig().getInt("max-members",10),2,40),
                Math.clamp(getConfig().getInt("max-guilds",500),1,2000),
                Math.clamp(getConfig().getInt("invite-expiry-seconds",600),60,3600),
                Math.clamp(getConfig().getInt("progression.xp-per-award",25),1,1000),
                Math.clamp(getConfig().getInt("progression.daily-xp-cap",600),1,100000),
                Clock.systemUTC(),e -> getLogger().log(Level.SEVERE,"Guild save failed",e));
        } catch (IOException e) {
            getLogger().log(Level.SEVERE,"Guild data could not be loaded. Disabling without altering existing data.",e);
            getServer().getPluginManager().disablePlugin(this); return;
        }
        memberHeads=new MemberHeads(this,this::refreshMemberHeads);
        for (String name : List.of("guild","gc")) {
            PluginCommand c = Objects.requireNonNull(getCommand(name));
            c.setExecutor(this); c.setTabCompleter(this);
        }
        getServer().getPluginManager().registerEvents(this,this);
        if(xpEnabled) {
            if(xpWorlds.isEmpty())getLogger().warning("No progression worlds configured; XP will not accrue.");
            getServer().getScheduler().runTaskTimer(this,this::sampleActivity,1200L,1200L);
        }
        chatTags=getConfig().getBoolean("chat.append-guild-tag",true);
        if(getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")){
            try{
                unregisterPlaceholders=GuildPlaceholders.install(service);
                if(unregisterPlaceholders!=null)getLogger().info("Guild PlaceholderAPI expansion registered.");
                else getLogger().warning("Guild placeholder registration failed.");
            }catch(RuntimeException|LinkageError e){getLogger().log(Level.WARNING,"Guild placeholders unavailable",e);}
        }
        if(getConfig().getBoolean("foreman.enabled",true)&&getServer().getPluginManager().isPluginEnabled("Skript")){
            try{foreman=new ForemanHook(Objects.requireNonNull(getServer().getPluginManager().getPlugin("Skript")));getLogger().info("Read-only Eloadoa Foreman hook enabled.");}
            catch(ReflectiveOperationException|RuntimeException|LinkageError e){getLogger().log(Level.WARNING,"Foreman hook unavailable; guild donations disabled.",e);}
        }
        getLogger().info("EloadoaGuilds enabled: "+service.all().size()+" guilds loaded.");
    }
    @Override public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
        if(unregisterPlaceholders!=null)unregisterPlaceholders.run();
        donations.clear();
        if(memberHeads!=null)memberHeads.clear();
        lastChat.clear(); lastInvite.clear(); lastMutation.clear(); if(activity!=null)activity.clear();
    }
    private static Component c(String s, TextColor color) { return Component.text(s,color).decoration(TextDecoration.ITALIC,false); }
    private static Component prefix() { return c("GUILDS",GOLD).decorate(TextDecoration.BOLD).append(c(" » ",NamedTextColor.DARK_GRAY)); }
    private static void msg(Player p,String s) { p.sendMessage(prefix().append(c(s,NamedTextColor.GRAY))); }
    private static void success(Player p,String s) { p.sendMessage(prefix().append(c(s,NamedTextColor.GREEN))); }
    private static void error(Player p,String s) { p.sendMessage(prefix().append(c(s,NamedTextColor.RED))); }
    private static String join(String[] a,int start) { return String.join(" ",Arrays.copyOfRange(a,start,a.length)); }
    private static void need(String[] a,int n,String usage) { if(a.length<n) throw new Denied("Usage: "+usage); }
    private static void exact(String[] a,int n,String usage) { if(a.length!=n) throw new Denied("Usage: "+usage); }
    private static void confirm(String[] a,String usage) {
        if(a.length!=2 || !a[1].equalsIgnoreCase("confirm")) throw new Denied("To confirm, type "+usage);
    }
    private static String label(Guild g) { return g.tag().isEmpty()?g.name():GuildIdentity.tag(g)+" "+g.name(); }
    private static void notify(UUID player,String message) { Player p=Bukkit.getPlayer(player); if(p!=null) msg(p,message); }
    private static void tellGuild(Guild g,String text) { for(UUID id:g.members().keySet()) notify(id,text); }
    private boolean eligible(Player p){
        return xpEnabled&&p.hasPermission(USE)&&p.hasPermission(EARN)&&p.getGameMode()==GameMode.SURVIVAL
            &&!p.isDead()&&!p.isFlying()&&xpWorlds.contains(p.getWorld().getName());
    }
    private void resetTracking(UUID id){activity.reset(id);donations.reset(id);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void onPublicChat(AsyncChatEvent event){
        if(!chatTags)return;
        Guild guild=service.find(event.getPlayer().getUniqueId()).orElse(null);
        if(guild==null||guild.tag().isEmpty())return;
        ChatRenderer previous=event.renderer();
        Component tag=Component.space().append(GuildIdentity.component(guild));
        event.renderer((source,displayName,message,viewer)->previous.render(source,displayName.append(tag),message,viewer));
    }
    private boolean donationEligible(Player p){
        return p.hasPermission(USE)&&p.getGameMode()==GameMode.SURVIVAL&&!p.isDead()&&xpWorlds.contains(p.getWorld().getName());
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void onDonationCommand(PlayerCommandPreprocessEvent event){
        Player p=event.getPlayer();
        if(foreman==null||!donationEligible(p)||!event.getMessage().strip().equalsIgnoreCase("/donate"))return;
        UUID id=p.getUniqueId();Guild g=service.find(id).orElse(null);
        if(g==null)return;
        OptionalLong before=readForeman(g,id);
        if(before.isEmpty()){donations.repeated(id);return;}
        DonationTracker.Pending pending=donations.begin(id,g.id(),before.getAsLong());
        if(pending!=null)Bukkit.getScheduler().runTask(this,()->settleDonation(p,pending,1));
    }
    /** Compares against the baseline once a valid reading is available. An unreadable total keeps the baseline. */
    private void settleDonation(Player p,DonationTracker.Pending pending,int attempt){
        UUID id=p.getUniqueId();
        if(!donations.current(id,pending))return;
        Guild current=service.find(id).orElse(null);
        if(foreman==null||!p.isOnline()||!donationEligible(p)||current==null){donations.reset(id);return;}
        OptionalLong after=readForeman(current,id);
        if(after.isEmpty()||!donations.readable(pending,after.getAsLong())){
            if(attempt>=FOREMAN_ATTEMPTS)donations.reset(id);
            else Bukkit.getScheduler().runTaskLater(this,()->settleDonation(p,pending,attempt+1),20L);
            return;
        }
        if(donations.excessive(pending,after.getAsLong()))
            getLogger().warning("Foreman total of "+p.getName()+" rose by more than one stack per /donate command; no guild credit given.");
        long amount=donations.finish(id,pending,current.id(),after.getAsLong());
        try{if(amount>0&&service.donate(id,current.id(),amount))msg(p,"Guild Foreman contribution: +"+amount+" materials!");}
        catch(Denied e){error(p,e.getMessage());}
    }
    /** Empty means "cannot tell right now". Only a hook that no longer fits Skript is switched off. */
    private OptionalLong readForeman(Guild g,UUID id){
        // Credited materials were part of the total once, so they still count as history after a restart.
        if(g!=null&&g.members().containsKey(id))donations.history(id,g.members().get(id).donations());
        try{
            // A missing value reads as zero; the tracker decides whether that can be trusted.
            OptionalLong total=OptionalLong.of(foreman.total(id).orElse(0));
            foremanWarned=false;return total;
        }catch(IllegalAccessException|LinkageError e){
            foreman=null;donations.clear();getLogger().log(Level.WARNING,"Foreman hook disabled: this Skript version is not supported.",e);
        }catch(ReflectiveOperationException|RuntimeException e){
            if(!foremanWarned)getLogger().log(Level.WARNING,"Foreman total could not be read; donation credit waits for a valid reading.",e);
            foremanWarned=true;
        }
        return OptionalLong.empty();
    }
    private void markActivity(Player p){if(eligible(p))activity.activity(p.getUniqueId(),now());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void onMove(PlayerMoveEvent e){
        if(e instanceof PlayerTeleportEvent||e.getTo()==null)return;
        Location from=e.getFrom(),to=e.getTo();
        if(from.getBlockX()!=to.getBlockX()||from.getBlockY()!=to.getBlockY()||from.getBlockZ()!=to.getBlockZ())markActivity(e.getPlayer());
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void onBreak(BlockBreakEvent e){markActivity(e.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void onPlace(BlockPlaceEvent e){markActivity(e.getPlayer());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void onInteract(PlayerInteractEvent e){if(e.getClickedBlock()!=null&&e.getHand()==EquipmentSlot.HAND)markActivity(e.getPlayer());}
    @EventHandler public void onWorldChange(PlayerChangedWorldEvent e){resetTracking(e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void onModeChange(PlayerGameModeChangeEvent e){resetTracking(e.getPlayer().getUniqueId());}
    @EventHandler public void onRespawn(PlayerRespawnEvent e){resetTracking(e.getPlayer().getUniqueId());}
    private void sampleActivity(){
        long now=now();Map<UUID,UUID> eligibleAwards=new LinkedHashMap<>();
        for(Player player:Bukkit.getOnlinePlayers()){
            UUID id=player.getUniqueId();Guild guild=eligible(player)?service.find(id).orElse(null):null;
            if(guild==null||(service.creditsToday(id)>=service.activityCap()&&(service.earnedToday(id)>=service.dailyCap()||guild.xp()>=GuildProgression.maxXp()))){
                activity.reset(id);continue;
            }
            if(activity.sample(id,guild.id(),player.getWorld().getName(),now))eligibleAwards.put(id,guild.id());
        }
        if(eligibleAwards.isEmpty())return;
        try{
            ActivityResult result=service.recordActivity(eligibleAwards);
            for(Award award:result.awards()){
                Player player=Bukkit.getPlayer(award.player());
                if(player!=null)player.sendActionBar(c("GUILD XP  ",GOLD).decorate(TextDecoration.BOLD).append(c("+"+award.xp()+" XP",NamedTextColor.GREEN)));
                if(award.newLevel()>award.oldLevel()){
                    Guild g=service.byId(award.guild());
                    tellGuild(g,"Guild level "+award.newLevel()+" reached! Member capacity: "+service.capacity(g)+".");
                    if(award.oldLevel()<5&&award.newLevel()>=5)tellGuild(g,"Guild tags are now unlocked!");
                    if(award.oldLevel()<15&&award.newLevel()>=15)tellGuild(g,"Tag colors are now unlocked!");
                    if(award.oldLevel()<25&&award.newLevel()>=25)tellGuild(g,"Guild emblems are now unlocked!");
                    if(award.oldLevel()<50&&award.newLevel()>=50)tellGuild(g,"Prestige unlocked!");
                }
            }
            for(Completion completed:result.completions()){
                Guild g=service.byId(completed.guild());
                if(completed.daily())tellGuild(g,"Daily guild challenge completed! Achievement recorded.");
                if(completed.weekly())tellGuild(g,"Weekly guild challenge completed! Achievement recorded.");
            }
        }catch(Denied e){getLogger().warning("Guild XP batch rejected; no XP was committed.");}
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        resetTracking(e.getPlayer().getUniqueId());
        if(foreman!=null)readForeman(service.find(e.getPlayer().getUniqueId()).orElse(null),e.getPlayer().getUniqueId()).ifPresent(total->donations.observe(e.getPlayer().getUniqueId(),total));
        if(service.find(e.getPlayer().getUniqueId()).isPresent()){memberHeads.remember(e.getPlayer());refreshMemberHeads(e.getPlayer().getUniqueId());}
        try { service.refreshName(e.getPlayer().getUniqueId(),e.getPlayer().getName()); }
        catch (Denied ex) { error(e.getPlayer(),ex.getMessage()); }
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) { if(service.find(e.getPlayer().getUniqueId()).isPresent())memberHeads.remember(e.getPlayer()); lastChat.remove(e.getPlayer().getUniqueId()); lastInvite.remove(e.getPlayer().getUniqueId()); lastMutation.remove(e.getPlayer().getUniqueId()); resetTracking(e.getPlayer().getUniqueId()); }
    @Override public boolean onCommand(CommandSender sender, Command command, String used, String[] args) {
        if(command.getName().equalsIgnoreCase("guild") && args.length>0 && args[0].equalsIgnoreCase("admin")) {
            if(!sender.hasPermission(ADMIN)){sender.sendMessage(prefix().append(c("Guild moderation permission required.",NamedTextColor.RED)));return true;}
            try { admin(sender,args); }
            catch(Denied e){sender.sendMessage(prefix().append(c(e.getMessage(),NamedTextColor.RED)));}
            return true;
        }
        if (!(sender instanceof Player p)) { sender.sendMessage("This command is for players."); return true; }
        if (!p.hasPermission(USE)) { error(p,"You do not have guild access."); return true; }
        try {
            if (command.getName().equalsIgnoreCase("gc")) { chat(p,join(args,0)); return true; }
            if(args.length==0) { mainMenu(p); return true; }
            UUID id=p.getUniqueId();
            String sub=args[0].toLowerCase(Locale.ROOT);
            if(Set.of("create","invite","accept","decline","leave","kick","promote","demote","transfer","disband","tag","description","desc","color","emblem").contains(sub)) throttleMutation(p);
            switch(sub) {
                case "help" -> help(p);
                case "create" -> { need(args,2,"/guild create <name>"); Guild g=service.create(id,p.getName(),join(args,1)); resetTracking(id); success(p,"Welcome to "+g.name()+"!"); mainMenu(p); }
                case "invite" -> {
                    exact(args,2,"/guild invite <player>");
                    Player target=Bukkit.getPlayerExact(args[1]);
                    if(target==null || !target.hasPermission(USE)) throw new Denied("That player must be online and have guild access.");
                    long now=System.currentTimeMillis();
                    if(now-lastInvite.getOrDefault(id,0L)<3000L) throw new Denied("Wait a few seconds before inviting again.");
                    service.invite(id,target.getUniqueId()); lastInvite.put(id,now);
                    Guild g=service.requireGuild(id);
                    success(p,"Invitation sent to "+target.getName()+".");
                    msg(target,p.getName()+" invited you to "+g.name()+". Open /guild invites to accept or decline.");
                }
                case "invites" -> inviteMenu(p);
                case "accept" -> { need(args,2,"/guild accept <guild name>"); accept(p,service.lookup(join(args,1)).id()); }
                case "decline" -> { need(args,2,"/guild decline <guild name>"); service.decline(id,service.lookup(join(args,1)).id()); success(p,"Invitation declined."); }
                case "leave" -> { confirm(args,"/guild leave confirm"); Guild g=service.requireGuild(id); service.leave(id); resetTracking(id); service.all().stream().filter(x->x.id().equals(g.id())).findFirst().ifPresent(x->tellGuild(x,p.getName()+" left the guild.")); success(p,"You left "+g.name()+"."); }
                case "kick" -> {
                    exact(args,2,"/guild kick <member>"); Guild g=service.requireGuild(id); Member target=byName(g,args[1]);
                    service.kick(id,target.id()); resetTracking(target.id()); notify(target.id(),"You were removed from "+g.name()+"."); success(p,target.name()+" was removed.");
                }
                case "promote","demote" -> {
                    exact(args,2,"/guild "+args[0]+" <member>"); Member target=byName(service.requireGuild(id),args[1]);
                    Role role=args[0].equalsIgnoreCase("promote")?Role.OFFICER:Role.MEMBER;
                    service.changeRole(id,target.id(),role); notify(target.id(),"Your guild role is now "+roleName(role)+"."); success(p,target.name()+" is now "+roleName(role)+".");
                }
                case "transfer" -> {
                    exact(args,3,"/guild transfer <member> confirm");
                    if(!args[2].equalsIgnoreCase("confirm")) throw new Denied("You must confirm the leadership transfer.");
                    Member target=byName(service.requireGuild(id),args[1]); service.transfer(id,target.id());
                    tellGuild(service.requireGuild(id),target.name()+" is the new guild leader.");
                }
                case "disband" -> {
                    confirm(args,"/guild disband confirm"); Guild g=service.requireGuild(id); service.disband(id); g.members().keySet().forEach(this::resetTracking); tellGuild(g,g.name()+" has been disbanded.");
                }
                case "tag" -> { exact(args,2,"/guild tag <tag|clear>"); Guild g=service.tag(id,args[1]); success(p,g.tag().isEmpty()?"Guild tag cleared.":"Guild tag set to ["+g.tag()+"]."); }
                case "description","desc" -> { need(args,2,"/guild description <text|clear>"); String d=join(args,1); service.description(id,d.equalsIgnoreCase("clear")?"":d); success(p,"Guild description updated."); }
                case "members" -> memberMenu(p);
                case "settings","manage" -> managementMenu(p);
                case "info" -> info(p,args.length==1?service.requireGuild(id):service.lookup(join(args,1)));
                case "list" -> directoryMenu(p,0);
                case "progress","xp","level" -> progressMenu(p);
                case "challenges" -> challengesMenu(p);
                case "cosmetics" -> cosmeticsMenu(p);
                case "foreman" -> foremanMenu(p);
                case "color" -> {exact(args,2,"/guild color <gold|aqua|green|purple|blue|red|white>");service.color(id,choice(GuildExtras.TagColor.class,args[1]));success(p,"Guild tag color updated.");cosmeticsMenu(p);}
                case "emblem" -> {exact(args,2,"/guild emblem <shield|star|crown|crystal|flame|compass>");service.emblem(id,choice(GuildExtras.Emblem.class,args[1]));success(p,"Guild emblem updated.");cosmeticsMenu(p);}
                case "top" -> leaderboardMenu(p,0);
                case "chat" -> chat(p,join(args,1));
                default -> help(p);
            }
        } catch(Denied e) { error(p,e.getMessage()); }
        return true;
    }
    private static <E extends Enum<E>> E choice(Class<E> type,String value){
        try{return Enum.valueOf(type,value.toUpperCase(Locale.ROOT));}
        catch(IllegalArgumentException e){throw new Denied("Choose: "+Arrays.stream(type.getEnumConstants()).map(x->x.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(", ")));}
    }
    private void admin(CommandSender sender,String[] args) {
        if(args.length<2 || args[1].equalsIgnoreCase("help")) {
            sender.sendMessage("/guild admin list [page]");
            sender.sendMessage("/guild admin rename <guild UUID> <new name>");
            sender.sendMessage("/guild admin clear <guild UUID> <tag|description>");
            sender.sendMessage("/guild admin disband <guild UUID> confirm");
            return;
        }
        if(args[1].equalsIgnoreCase("list")) {
            List<Guild> list=service.all().stream().sorted(Comparator.comparing(Guild::name,String.CASE_INSENSITIVE_ORDER)).toList();
            int last=Math.max(1,(list.size()+19)/20),page=1;
            if(args.length>2)try{page=Integer.parseInt(args[2]);}catch(NumberFormatException e){throw new Denied("Page must be a number.");}
            if(page<1||page>last)throw new Denied("Page must be between 1 and "+last+".");
            sender.sendMessage("Guilds: "+list.size()+" | Page "+page+"/"+last);
            for(int i=(page-1)*20;i<Math.min(page*20,list.size());i++) {
                Guild g=list.get(i);sender.sendMessage(g.id()+" | "+label(g)+" | "+g.members().size()+" members");
            }
            return;
        }
        need(args,3,"/guild admin help");
        UUID gid;
        try{gid=UUID.fromString(args[2]);}catch(IllegalArgumentException e){throw new Denied("Use a guild UUID from /guild admin list.");}
        Guild before=service.byId(gid);String action=args[1].toLowerCase(Locale.ROOT);
        switch(action){
            case "rename" -> {need(args,4,"/guild admin rename <guild UUID> <new name>");Guild g=service.adminRename(gid,join(args,3));tellGuild(g,"Staff renamed your guild to "+g.name()+".");}
            case "clear" -> {exact(args,4,"/guild admin clear <guild UUID> <tag|description>");String field=args[3].toLowerCase(Locale.ROOT);if(!Set.of("tag","description").contains(field))throw new Denied("Choose tag or description.");Guild g=service.adminClear(gid,field.equals("tag"));tellGuild(g,"Staff cleared your guild "+field+".");}
            case "disband" -> {exact(args,4,"/guild admin disband <guild UUID> confirm");if(!args[3].equalsIgnoreCase("confirm"))throw new Denied("Explicit confirmation is required.");service.adminDisband(gid);before.members().keySet().forEach(this::resetTracking);tellGuild(before,"Staff disbanded "+before.name()+".");}
            default -> throw new Denied("Unknown action. Use /guild admin help.");
        }
        getLogger().info("Guild moderation: "+sender.getName()+" | "+action+" | "+gid);
        sender.sendMessage(prefix().append(c("Guild updated.",NamedTextColor.GREEN)));
    }
    private void throttleMutation(Player p) {
        long now=System.nanoTime(); Long previous=lastMutation.get(p.getUniqueId());
        if(previous!=null && now-previous<1_000_000_000L)throw new Denied("Wait a second before making another guild change.");
        lastMutation.put(p.getUniqueId(),now);
    }
    private void accept(Player p,UUID guildId) {
        Guild g=service.accept(p.getUniqueId(),p.getName(),guildId);resetTracking(p.getUniqueId());
        tellGuild(g,p.getName()+" joined "+g.name()+"!"); mainMenu(p);
    }
    private void chat(Player p,String raw) {
        if(!p.hasPermission(CHAT))throw new Denied("You cannot send guild chat messages.");
        Guild g=service.requireGuild(p.getUniqueId()); String text=raw.strip();
        if(text.isEmpty() || text.length()>250 || text.codePoints().anyMatch(Character::isISOControl)) throw new Denied("Usage: /gc <message> (1-250 characters)");
        switch(MuteCheck.of(p.getUniqueId())){
            case MUTED->throw new Denied("You are muted and cannot use guild chat.");
            case UNAVAILABLE->throw new Denied("Your mute status could not be checked, so the message was not sent. Try again or contact staff.");
            case CLEAR->{}
        }
        long now=System.currentTimeMillis();
        if(now-lastChat.getOrDefault(p.getUniqueId(),0L)<1000L) throw new Denied("Please slow down.");
        lastChat.put(p.getUniqueId(),now);
        Component line=c("GUILD",PURPLE).decorate(TextDecoration.BOLD).append(c(" » ",NamedTextColor.DARK_GRAY))
            .append(c(p.getName(),GOLD)).append(c(": ",NamedTextColor.GRAY)).append(c(text,NamedTextColor.WHITE));
        for(UUID id:g.members().keySet()) { Player recipient=Bukkit.getPlayer(id); if(recipient!=null && recipient.hasPermission(USE)) recipient.sendMessage(line); }
    }
    private static String roleName(Role role) { return switch(role){case LEADER -> "Leader";case OFFICER -> "Officer";case MEMBER -> "Member";}; }
    private void info(Player p,Guild g) {
        msg(p,label(g)+" | "+g.members().size()+"/"+service.capacity(g)+" members");
        msg(p,"Level "+GuildProgression.level(g.xp())+" | "+g.xp()+" total XP");
        msg(p,"Challenges: "+g.extras().dailyWins()+" daily, "+g.extras().weeklyWins()+" weekly | Foreman: "+g.extras().donations()+" materials");
        msg(p,"Leader: "+g.members().values().stream().filter(m->m.role()==Role.LEADER).findFirst().orElseThrow().name());
        if(!g.description().isEmpty()) msg(p,g.description());
    }
    private void help(Player p) {
        msg(p,"/guild • Open your guild dashboard");
        msg(p,"/guild create <name> • Found a guild");
        msg(p,"/guild list | invites | members | info | settings");
        msg(p,"/guild progress | top | challenges | cosmetics | foreman");
        msg(p,"/guild invite <player> | accept <guild> | decline <guild>");
        msg(p,"/gc <message> • Private guild chat");
        msg(p,"/guild leave confirm • Leave your guild");
        service.find(p.getUniqueId()).ifPresent(g -> {
            Role r=g.members().get(p.getUniqueId()).role();
            if(r!=Role.MEMBER) msg(p,"/guild kick <member>");
            if(r==Role.LEADER) {
                msg(p,"/guild promote|demote <member> | tag <tag|clear>");
                msg(p,"/guild description <text> | transfer <member> confirm");
                msg(p,"/guild color <color> | emblem <emblem> | disband confirm");
            }
        });
    }
    private static final class Menu implements InventoryHolder {
        private Inventory inventory;
        private final UUID viewer;
        private UUID headGuild;
        private final Map<Integer,UUID> headMembers=new HashMap<>();
        private final Map<Integer,Consumer<Player>> left=new HashMap<>(),right=new HashMap<>();
        Menu(UUID viewer){this.viewer=viewer;}
        @Override public Inventory getInventory(){return inventory;}
    }
    private Menu menu(Player p,String title,int size) {
        Menu m=new Menu(p.getUniqueId());
        m.inventory=Bukkit.createInventory(m,size,c("ELOADOA  /  ",GOLD).append(c(title,PURPLE).decorate(TextDecoration.BOLD)));
        return m;
    }
    private static ItemStack item(Material mat,String name,TextColor color,String... lore) {
        ItemStack stack=new ItemStack(mat);
        ItemMeta meta=stack.getItemMeta();
        meta.displayName(c(name,color).decorate(TextDecoration.BOLD));
        meta.lore(Arrays.stream(lore).map(s->c(s,NamedTextColor.GRAY)).toList());
        stack.setItemMeta(meta);return stack;
    }
    private static void put(Menu m,int slot,Material mat,String title,TextColor color,Consumer<Player> action,String... lore) {
        m.inventory.setItem(slot,item(mat,title,color,lore)); if(action!=null)m.left.put(slot,action);
    }
    private void putMemberHead(Menu m,int slot,UUID guild,UUID member,String title,TextColor color,String... lore){
        ItemStack head=item(Material.PLAYER_HEAD,title,color,lore);
        MemberHeads.apply(head,memberHeads.get(member));
        m.headGuild=guild;m.headMembers.put(slot,member);m.inventory.setItem(slot,head);
    }
    private void refreshMemberHeads(UUID member){
        var profile=memberHeads.cached(member);
        if(profile==null)return;
        for(Player viewer:Bukkit.getOnlinePlayers()){
            if(!(viewer.getOpenInventory().getTopInventory().getHolder() instanceof Menu m)
                ||m.headGuild==null||!m.headMembers.containsValue(member)
                ||!viewer.getUniqueId().equals(m.viewer)||!viewer.hasPermission(USE))continue;
            Guild current=service.find(viewer.getUniqueId()).orElse(null);
            if(current==null||!current.id().equals(m.headGuild)||!current.members().containsKey(member))continue;
            m.headMembers.forEach((slot,id)->{
                if(!member.equals(id))return;
                ItemStack head=m.inventory.getItem(slot);
                if(head==null||head.getType()!=Material.PLAYER_HEAD)return;
                MemberHeads.apply(head,profile);m.inventory.setItem(slot,head);
            });
        }
    }
    private static void border(Menu m) {
        for(int i=0;i<m.inventory.getSize();i++) if(i<9 || i>=m.inventory.getSize()-9 || i%9==0 || i%9==8)
            m.inventory.setItem(i,item(Material.GRAY_STAINED_GLASS_PANE," ",NamedTextColor.GRAY));
    }
    private static void prompt(Player p,String command) { p.closeInventory(); msg(p,command); }
    private void mainMenu(Player p) {
        Menu m=menu(p,"GUILDS",54); border(m);
        Optional<Guild> current=service.find(p.getUniqueId());
        if(current.isEmpty()) {
            put(m,13,Material.NETHER_STAR,"Find your people",GOLD,null,"Create a guild or join via invitation.","Guilds are exclusive to Eloadoa SMP.");
            put(m,20,Material.WRITABLE_BOOK,"Create a guild",NamedTextColor.GREEN,v->prompt(v,"Type /guild create <name>"),"Choose a unique name.","Start with "+service.maxMembers()+" member slots.","Click for command");
            put(m,22,Material.PAPER,"Invitations",PURPLE,this::inviteMenu,service.invitations(p.getUniqueId()).size()+" pending invitations","Click to view");
            put(m,24,Material.COMPASS,"Browse guilds",GOLD,v->directoryMenu(v,0),service.all().size()+" established guilds","Click to explore");
            put(m,31,Material.GOLD_INGOT,"Guild rankings",GOLD,v->leaderboardMenu(v,0),"Browse the highest-XP guilds.");
        } else {
            Guild g=current.get(); Role r=g.members().get(p.getUniqueId()).role();
            long online=g.members().keySet().stream().filter(id->Bukkit.getPlayer(id)!=null).count();
            put(m,13,emblem(g),label(g),GuildIdentity.color(g),null,roleName(r)+" • "+g.members().size()+"/"+service.capacity(g)+" members","Level "+GuildProgression.level(g.xp())+" • "+online+" online",g.description().isEmpty()?"No description set.":g.description());
            put(m,20,Material.PLAYER_HEAD,"Members",PURPLE,this::memberMenu,"View roles and online status");
            put(m,22,Material.WRITABLE_BOOK,"Guild chat",NamedTextColor.GREEN,v->prompt(v,"Type /gc <message> to chat privately."),"Only your online guild members can read it.");
            put(m,24,Material.COMPARATOR,"Guild management",GOLD,this::managementMenu,"Your role: "+roleName(r),"View available commands");
            putProgress(m,29,g,this::progressMenu);
            put(m,31,Material.GOLD_INGOT,"Guild rankings",GOLD,v->leaderboardMenu(v,0),"Compare guild XP and levels.");
            put(m,33,Material.COMPASS,"Browse guilds",GOLD,v->directoryMenu(v,0),service.all().size()+" established guilds");
            put(m,38,Material.CLOCK,"Daily & weekly challenges",PURPLE,this::challengesMenu,"Complete challenges together.");
            put(m,40,Material.AMETHYST_SHARD,"Guild cosmetics",GOLD,this::cosmeticsMenu,"Unlock colors, emblems and prestige.");
            put(m,42,Material.BRICKS,"Community Foreman",NamedTextColor.GREEN,this::foremanMenu,"Guild materials donated: "+g.extras().donations());
        }
        put(m,49,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);
        p.openInventory(m.inventory);
    }
    private void memberMenu(Player p) {
        Guild g=service.requireGuild(p.getUniqueId()); Menu m=menu(p,"MEMBERS",54);
        List<Member> members=g.members().values().stream().sorted(Comparator.comparing(Member::role).thenComparing(Member::name,String.CASE_INSENSITIVE_ORDER)).toList();
        int i=0;
        for(Member member:members) {
            if(i>=45)break;
            boolean online=Bukkit.getPlayer(member.id())!=null;
            TextColor color=member.role()==Role.LEADER?GOLD:member.role()==Role.OFFICER?PURPLE:NamedTextColor.WHITE;
            putMemberHead(m,i++,g.id(),member.id(),member.name(),color,roleName(member.role()),online?"Online":"Offline",member.xp()+" XP contributed",member.donations()+" Foreman materials");
        }
        put(m,45,Material.ARROW,"Back",GOLD,this::mainMenu);
        if(g.members().get(p.getUniqueId()).role()!=Role.MEMBER)put(m,49,Material.PAPER,"Invite player",NamedTextColor.GREEN,v->prompt(v,"Type /guild invite <online player>."));
        put(m,53,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);
        p.openInventory(m.inventory);
    }
    private void managementMenu(Player p) {
        Guild g=service.requireGuild(p.getUniqueId()); Role r=g.members().get(p.getUniqueId()).role();
        Menu m=menu(p,"MANAGEMENT",45); border(m);
        put(m,13,Material.SHIELD,"Your role: "+roleName(r),GOLD,null,"Management actions are role-restricted.");
        if(r!=Role.MEMBER) {
            put(m,20,Material.PAPER,"Invite",NamedTextColor.GREEN,v->prompt(v,"/guild invite <online player>"));
            put(m,21,Material.IRON_DOOR,"Remove member",PURPLE,v->prompt(v,"/guild kick <member>"));
        }
        if(r==Role.LEADER) {
            if(GuildProgression.level(g.xp())>=5)put(m,22,Material.NAME_TAG,"Change tag",GOLD,v->prompt(v,"/guild tag <tag|clear>"),"2-6 letters or numbers");
            else if(!g.tag().isEmpty())put(m,22,Material.NAME_TAG,"Existing tag: ["+g.tag()+"]",GOLD,v->prompt(v,"/guild tag clear"),"Your existing tag is preserved.","Changes unlock at level 5.");
            else put(m,22,Material.GRAY_DYE,"Guild tag locked",NamedTextColor.GRAY,null,"Unlocks at guild level 5.");
            put(m,23,Material.WRITABLE_BOOK,"Description",PURPLE,v->prompt(v,"/guild description <text|clear>"));
            put(m,24,Material.GOLDEN_HELMET,"Member roles",GOLD,v->prompt(v,"/guild promote <member> or /guild demote <member>"));
            put(m,30,Material.GOLD_BLOCK,"Transfer leadership",NamedTextColor.RED,v->prompt(v,"/guild transfer <member> confirm"),"Requires explicit command confirmation.");
            put(m,32,Material.TNT,"Disband guild",NamedTextColor.RED,v->prompt(v,"/guild disband confirm"),"Permanently removes the guild.","Requires explicit command confirmation.");
        } else {
            put(m,31,Material.OAK_DOOR,"Leave guild",NamedTextColor.RED,v->prompt(v,"/guild leave confirm"),"Requires explicit command confirmation.");
        }
        put(m,36,Material.ARROW,"Back",GOLD,this::mainMenu);
        put(m,44,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);
        p.openInventory(m.inventory);
    }
    private void inviteMenu(Player p) {
        Menu m=menu(p,"INVITATIONS",27);
        List<Guild> invites=service.invitations(p.getUniqueId());
        int index=0;
        for(Guild g:invites) {
            int slot=index++;
            put(m,slot,Material.PAPER,label(g),PURPLE,v->{throttleMutation(v);accept(v,g.id());},"Left-click to join","Right-click to decline");
            m.right.put(slot,v->{throttleMutation(v);service.decline(v.getUniqueId(),g.id());success(v,"Invitation declined.");inviteMenu(v);});
        }
        if(invites.isEmpty())put(m,13,Material.BOOK,"No invitations",NamedTextColor.GRAY,null,"Ask a guild leader or officer for an invitation.");
        put(m,18,Material.ARROW,"Back",GOLD,this::mainMenu);
        put(m,26,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);
        p.openInventory(m.inventory);
    }
    private void directoryMenu(Player p,int requested) {
        List<Guild> list=service.all().stream().sorted(Comparator.comparing(Guild::name,String.CASE_INSENSITIVE_ORDER)).toList();
        int last=Math.max(0,(list.size()-1)/45),page=Math.clamp(requested,0,last);
        Menu m=menu(p,"DIRECTORY",54);
        for(int n=page*45;n<Math.min((page+1)*45,list.size());n++) {
            Guild g=list.get(n);
            put(m,n%45,emblem(g),label(g),GuildIdentity.color(g),v->{v.closeInventory();info(v,service.lookup(g.name()));},"Level "+GuildProgression.level(g.xp())+" • "+g.members().size()+"/"+service.capacity(g)+" members",g.description().isEmpty()?"Invite-only guild":g.description(),"Click to view details");
        }
        if(list.isEmpty())put(m,22,Material.BOOK,"No guilds yet",NamedTextColor.GRAY,null,"Be the first to create one.");
        put(m,45,Material.ARROW,"Back",GOLD,this::mainMenu);
        if(page>0)put(m,47,Material.SPECTRAL_ARROW,"Previous page",PURPLE,v->directoryMenu(v,page-1));
        put(m,49,Material.PAPER,"Page "+(page+1)+"/"+(last+1),GOLD,null);
        if(page<last)put(m,51,Material.SPECTRAL_ARROW,"Next page",PURPLE,v->directoryMenu(v,page+1));
        put(m,53,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);
        p.openInventory(m.inventory);
    }
    private static Component bar(long xp){
        int filled=GuildProgression.progressPercent(xp)/5;
        return c("|".repeat(filled),NamedTextColor.GREEN).append(c("|".repeat(20-filled),NamedTextColor.DARK_GRAY))
            .append(c(" "+GuildProgression.progressPercent(xp)+"%",NamedTextColor.WHITE));
    }
    private void putProgress(Menu m,int slot,Guild g,Consumer<Player> action){
        int l=GuildProgression.level(g.xp());
        ItemStack stack=item(Material.EXPERIENCE_BOTTLE,l==50?"Level 50 • Prestige":"Guild level "+l,PURPLE);
        ItemMeta meta=stack.getItemMeta();List<Component> lore=new ArrayList<>();
        lore.add(bar(g.xp()));lore.add(c(g.xp()+" total XP",NamedTextColor.GRAY));
        if(l<50)lore.add(c(GuildProgression.withinLevel(g.xp())+" / "+GuildProgression.levelSize(g.xp())+" XP to next level",NamedTextColor.GRAY));
        else lore.add(c("Maximum level reached • Prestige ★",GOLD));
        if(action!=null)lore.add(c("Click for progression",NamedTextColor.YELLOW));
        meta.lore(lore);stack.setItemMeta(meta);m.inventory.setItem(slot,stack);
        if(action!=null)m.left.put(slot,action);
    }
    private void milestone(Menu m,int slot,int level,Guild g,String text,Material material){
        boolean unlocked=GuildProgression.level(g.xp())>=level;
        put(m,slot,unlocked?material:Material.GRAY_DYE,"Level "+level,unlocked?GOLD:NamedTextColor.GRAY,null,
            text,unlocked?"Unlocked":"Locked • "+GuildProgression.threshold(level)+" total XP");
    }
    private void progressMenu(Player p){
        Guild g=service.requireGuild(p.getUniqueId());Menu m=menu(p,"PROGRESSION",45);border(m);
        putProgress(m,13,g,null);
        putMemberHead(m,20,g.id(),p.getUniqueId(),"Your contribution",GOLD,g.members().get(p.getUniqueId()).xp()+" XP in this membership",
            service.earnedToday(p.getUniqueId())+" / "+service.dailyCap()+" XP earned today","Daily limit resets at midnight Eastern.");
        put(m,22,Material.SHIELD,"Guild capacity",PURPLE,null,g.members().size()+"/"+service.capacity(g)+" members","Capacity increases at levels 10, 20 and 30.");
        put(m,24,Material.CLOCK,"Earn guild XP",NamedTextColor.GREEN,null,
            xpEnabled?service.awardXp()+" XP per "+activeMinutes+" sampled active minutes":"XP earning is disabled.",
            "Active survival play only.","No XP in the hub, creative mode or offline.");
        milestone(m,29,5,g,"Custom guild tag",Material.NAME_TAG);
        milestone(m,30,10,g,"+10 member slots (max 40)",Material.PLAYER_HEAD);
        milestone(m,31,20,g,"+20 member slots total (max 40)",Material.PLAYER_HEAD);
        milestone(m,32,30,g,"+30 member slots total (max 40)",Material.PLAYER_HEAD);
        milestone(m,33,50,g,"Prestige status",Material.NETHER_STAR);
        put(m,36,Material.ARROW,"Back",GOLD,this::mainMenu);
        put(m,39,Material.AMETHYST_SHARD,"Cosmetics",GOLD,this::cosmeticsMenu,"Colors at level 15; emblems at level 25.");
        put(m,41,Material.GOLD_INGOT,"Guild rankings",GOLD,v->leaderboardMenu(v,0));
        put(m,44,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);
        p.openInventory(m.inventory);
    }
    private static Material emblem(Guild g){
        return switch(g.extras().emblem()){
            case SHIELD->Material.SHIELD;case STAR->Material.NETHER_STAR;case CROWN->Material.GOLDEN_HELMET;
            case CRYSTAL->Material.AMETHYST_SHARD;case FLAME->Material.BLAZE_POWDER;case COMPASS->Material.COMPASS;
        };
    }
    private static String progressText(int count,int goal){
        int bars=count*20/goal;return "["+"|".repeat(bars)+".".repeat(20-bars)+"] "+count+"/"+goal;
    }
    private void challengesMenu(Player p){
        Guild g=service.requireGuild(p.getUniqueId());GuildExtras e=service.challenges(g);
        Menu m=menu(p,"CHALLENGES",45);border(m);
        put(m,13,Material.BOOK,"Guild challenges",GOLD,null,"Earn one credit per "+activeMinutes+" sampled active minutes.","Across all guilds: "+service.activityCap()+" credits per player/day.","Challenges award achievements, not extra XP or money.");
        put(m,20,Material.CLOCK,"Daily activity",e.daily()==GuildExtras.DAILY_GOAL?NamedTextColor.GREEN:PURPLE,null,
            progressText(e.daily(),GuildExtras.DAILY_GOAL),e.daily()==GuildExtras.DAILY_GOAL?"Completed!":"Play survival together.","Resets midnight Eastern.","Lifetime completed: "+e.dailyWins());
        put(m,24,Material.COMPASS,"Weekly activity",e.weekly()==GuildExtras.WEEKLY_GOAL?NamedTextColor.GREEN:PURPLE,null,
            progressText(e.weekly(),GuildExtras.WEEKLY_GOAL),e.weekly()==GuildExtras.WEEKLY_GOAL?"Completed!":"Play survival together.","Resets Monday midnight Eastern.","Lifetime completed: "+e.weeklyWins());
        put(m,31,Material.EXPERIENCE_BOTTLE,"Your daily credits",GOLD,null,service.creditsToday(p.getUniqueId())+"/"+service.activityCap(),"Even max-level guilds can earn challenge credits.");
        put(m,36,Material.ARROW,"Back",GOLD,this::mainMenu);put(m,40,Material.PAPER,"Refresh",PURPLE,this::challengesMenu);
        put(m,44,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);p.openInventory(m.inventory);
    }
    private void cosmeticsMenu(Player p){
        Guild g=service.requireGuild(p.getUniqueId());int level=GuildProgression.level(g.xp());boolean leader=g.members().get(p.getUniqueId()).role()==Role.LEADER;
        Menu m=menu(p,"COSMETICS",45);border(m);
        put(m,13,emblem(g),label(g),GuildIdentity.color(g),null,"Level "+level,"Cosmetic rewards never affect combat or economy.");
        put(m,20,level>=15?Material.NAME_TAG:Material.GRAY_DYE,"Tag color",level>=15?GOLD:NamedTextColor.GRAY,
            leader&&level>=15?v->prompt(v,"/guild color <gold|aqua|green|purple|blue|red|white>"):null,
            "Current: "+g.extras().color(),level>=15?(leader?"Click for command":"Leader only"):"Unlocks at level 15");
        put(m,22,level>=25?emblem(g):Material.GRAY_DYE,"Guild emblem",level>=25?GOLD:NamedTextColor.GRAY,
            leader&&level>=25?v->prompt(v,"/guild emblem <shield|star|crown|crystal|flame|compass>"):null,
            "Current: "+g.extras().emblem(),level>=25?(leader?"Click for command":"Leader only"):"Unlocks at level 25");
        put(m,24,level==50?Material.NETHER_STAR:Material.GRAY_DYE,"Prestige ★",level==50?GOLD:NamedTextColor.GRAY,null,
            level==50?"Prestige star automatically added to your tag.":"Unlocks automatically at level 50.","No level reset.");
        put(m,31,Material.GOLD_INGOT,"Challenge achievements",PURPLE,this::challengesMenu,
            g.extras().dailyWins()+" daily • "+g.extras().weeklyWins()+" weekly completed");
        put(m,36,Material.ARROW,"Back",GOLD,this::mainMenu);put(m,44,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);p.openInventory(m.inventory);
    }
    private void foremanMenu(Player p){
        Guild g=service.requireGuild(p.getUniqueId());long count=g.extras().donations();
        Menu m=menu(p,"FOREMAN CONTRIBUTIONS",45);border(m);
        put(m,13,Material.BRICKS,"Community Foreman",GOLD,null,foreman==null?"Integration unavailable.":"Verified /donate materials counted for your guild.",
            "Guild total: "+count,"Your current membership: "+g.members().get(p.getUniqueId()).donations(),"Does not alter community phases or grant XP.");
        int[] goals={64,512,4096};String[] titles={"Helping hand","Master builders","Community champions"};
        for(int i=0;i<goals.length;i++)put(m,20+i*2,count>=goals[i]?Material.GOLD_INGOT:Material.GRAY_DYE,titles[i],count>=goals[i]?GOLD:NamedTextColor.GRAY,null,
            Math.min(count,goals[i])+"/"+goals[i]+" materials",count>=goals[i]?"Achievement unlocked":"Keep donating in Eloadoa survival.");
        put(m,31,Material.WRITABLE_BOOK,"How to donate",NamedTextColor.GREEN,v->prompt(v,"Hold required materials in survival and run /donate. Use /project to see needs."),"Existing Foreman rules apply.");
        put(m,36,Material.ARROW,"Back",GOLD,this::mainMenu);put(m,40,Material.PAPER,"Refresh",PURPLE,this::foremanMenu);
        put(m,44,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);p.openInventory(m.inventory);
    }
    private void leaderboardMenu(Player p,int requested){
        List<Guild> list=service.leaderboard();int last=Math.max(0,(list.size()-1)/45),page=Math.clamp(requested,0,last);
        Menu m=menu(p,"GUILD RANKINGS",54);
        for(int n=page*45;n<Math.min((page+1)*45,list.size());n++){
            Guild g=list.get(n);Material icon=n==0?Material.GOLD_BLOCK:n==1?Material.IRON_BLOCK:n==2?Material.COPPER_BLOCK:Material.SHIELD;
            put(m,n%45,icon,"#"+(n+1)+"  "+label(g),n<3?GOLD:PURPLE,v->{v.closeInventory();info(v,service.byId(g.id()));},
                "Level "+GuildProgression.level(g.xp())+" • "+g.xp()+" XP",g.members().size()+"/"+service.capacity(g)+" members","Click for guild details");
        }
        if(list.isEmpty())put(m,22,Material.BOOK,"No guilds yet",NamedTextColor.GRAY,null,"Create a guild to begin progression.");
        put(m,45,Material.ARROW,"Back",GOLD,this::mainMenu);
        if(page>0)put(m,47,Material.SPECTRAL_ARROW,"Previous page",PURPLE,v->leaderboardMenu(v,page-1));
        put(m,49,Material.PAPER,"Page "+(page+1)+"/"+(last+1),GOLD,null,"Sorted by total XP; ties by guild name.");
        if(page<last)put(m,51,Material.SPECTRAL_ARROW,"Next page",PURPLE,v->leaderboardMenu(v,page+1));
        put(m,53,Material.BARRIER,"Close",NamedTextColor.RED,Player::closeInventory);
        p.openInventory(m.inventory);
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void click(InventoryClickEvent e) {
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p) || !p.getUniqueId().equals(m.viewer) || !p.hasPermission(USE))return;
        if(e.getRawSlot()<0 || e.getRawSlot()>=m.inventory.getSize())return;
        Consumer<Player> action=e.getClick()==ClickType.LEFT?m.left.get(e.getRawSlot()):e.getClick()==ClickType.RIGHT?m.right.get(e.getRawSlot()):null;
        if(action==null)return;
        // Inventory transitions are deferred out of InventoryClickEvent, as required by Bukkit.
        Bukkit.getScheduler().runTask(this,()->{
            if(!p.isOnline() || !p.hasPermission(USE) || p.getOpenInventory().getTopInventory().getHolder()!=m)return;
            try {action.accept(p);}catch(Denied ex){error(p,ex.getMessage());mainMenu(p);}
        });
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void drag(InventoryDragEvent e) {if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] a) {
        if(!(sender instanceof Player p)||!p.hasPermission(USE)||!command.getName().equals("guild")||a.length==0)return List.of();
        Optional<Guild> g=service.find(p.getUniqueId());List<String> options=new ArrayList<>();
        if(a.length==1) {
            options.addAll(List.of("help","list","info","invites","top"));
            if(p.hasPermission(ADMIN))options.add("admin");
            if(g.isEmpty())options.addAll(List.of("create","accept","decline"));
            else{
                options.addAll(List.of("members","settings","chat","leave","progress","challenges","cosmetics","foreman"));
                Role r=g.get().members().get(p.getUniqueId()).role();
                if(r!=Role.MEMBER)options.addAll(List.of("invite","kick"));
                if(r==Role.LEADER)options.addAll(List.of("promote","demote","tag","description","transfer","disband","color","emblem"));
            }
        } else if(a.length==2) {
            String sub=a[0].toLowerCase(Locale.ROOT);
            if(sub.equals("invite") && g.isPresent() && g.get().members().get(p.getUniqueId()).role()!=Role.MEMBER)
                Bukkit.getOnlinePlayers().stream().filter(x->x.hasPermission(USE)&&service.find(x.getUniqueId()).isEmpty()).map(Player::getName).forEach(options::add);
            if(Set.of("kick","promote","demote","transfer").contains(sub)&&g.isPresent())g.get().members().values().stream().filter(m->!m.id().equals(p.getUniqueId())).map(Member::name).forEach(options::add);
            if(Set.of("accept","decline").contains(sub))service.invitations(p.getUniqueId()).stream().map(Guild::name).forEach(options::add);
            if(sub.equals("color"))Arrays.stream(GuildExtras.TagColor.values()).map(x->x.name().toLowerCase(Locale.ROOT)).forEach(options::add);
            if(sub.equals("emblem"))Arrays.stream(GuildExtras.Emblem.values()).map(x->x.name().toLowerCase(Locale.ROOT)).forEach(options::add);
            if(Set.of("leave","disband").contains(sub))options.add("confirm");
        } else if(a.length==3&&a[0].equalsIgnoreCase("transfer"))options.add("confirm");
        String prefix=a[a.length-1].toLowerCase(Locale.ROOT);
        return options.stream().filter(s->s.toLowerCase(Locale.ROOT).startsWith(prefix)).sorted().collect(Collectors.toList());
    }
}
