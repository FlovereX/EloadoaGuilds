package dev.eloadoa.guilds;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import java.util.UUID;

/** Reads EssentialsX mutes without a compile-time dependency. Anything unverifiable is not "clear". */
enum MuteCheck {
    CLEAR,MUTED,UNAVAILABLE;
    /** Server thread only: EssentialsX user data is not safe to read elsewhere. */
    static MuteCheck of(UUID player){
        if(!Bukkit.isPrimaryThread())return UNAVAILABLE;
        Plugin essentials=Bukkit.getPluginManager().getPlugin("Essentials");
        if(essentials==null||!essentials.isEnabled())return UNAVAILABLE;
        try{
            Object user=essentials.getClass().getMethod("getUser",UUID.class).invoke(essentials,player);
            if(user==null)return UNAVAILABLE;
            Object muted=user.getClass().getMethod("isMuted").invoke(user);
            return Boolean.FALSE.equals(muted)?CLEAR:Boolean.TRUE.equals(muted)?MUTED:UNAVAILABLE;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){return UNAVAILABLE;}
    }
}
