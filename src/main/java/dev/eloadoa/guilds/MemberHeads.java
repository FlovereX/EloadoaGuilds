package dev.eloadoa.guilds;

import com.destroystokyo.paper.profile.PlayerProfile;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Look up the authenticated UUID, never a possibly stale member name. */
final class MemberHeads {
    private static final long MINUTE=60_000;
    private final HeadCache<PlayerProfile> cache=new HeadCache<>(4096,64,30*MINUTE,MINUTE);
    private final JavaPlugin plugin;
    private final Consumer<UUID> refresh;
    MemberHeads(JavaPlugin plugin,Consumer<UUID> refresh){this.plugin=plugin;this.refresh=refresh;}
    private static long now(){return System.nanoTime()/1_000_000;}
    private static boolean usable(UUID id,PlayerProfile profile){
        return profile!=null&&id.equals(profile.getId())&&profile.getName()!=null&&profile.getTextures().getSkin()!=null;
    }
    void remember(Player player){
        UUID id=player.getUniqueId();
        PlayerProfile profile=player.getPlayerProfile();
        if(usable(id,profile))cache.remember(id,profile.clone(),now());
    }
    PlayerProfile get(UUID id){
        Player online=Bukkit.getPlayer(id);
        if(online!=null)remember(online);
        long time=now();
        PlayerProfile cached=cache.get(id,time);
        if(cached!=null)return cached;
        long token=cache.begin(id,time);
        if(token==0)return null;
        try {
            Bukkit.createProfile(id).update().orTimeout(15,TimeUnit.SECONDS)
                .whenComplete((profile,failure)->{
                    if(!plugin.isEnabled())return;
                    try {
                        Bukkit.getScheduler().runTask(plugin,()->{
                            if(!plugin.isEnabled())return;
                            PlayerProfile resolved=failure==null&&usable(id,profile)?profile:null;
                            if(cache.finish(id,token,resolved,now())&&resolved!=null)refresh.accept(id);
                        });
                    } catch(IllegalPluginAccessException ignored){/* disabled during lookup */}
                });
        } catch(RuntimeException unavailable){cache.finish(id,token,null,now());}
        return null;
    }
    PlayerProfile cached(UUID id){return cache.get(id,now());}
    static void apply(ItemStack head,PlayerProfile profile){
        if(profile==null||!(head.getItemMeta() instanceof SkullMeta meta))return;
        // Preserve the existing display name and lore when adding the skin.
        meta.setPlayerProfile(profile.clone());
        head.setItemMeta(meta);
    }
    void clear(){cache.clear();}
}
