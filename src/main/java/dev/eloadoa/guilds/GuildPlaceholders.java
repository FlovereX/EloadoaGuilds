package dev.eloadoa.guilds;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import java.util.Locale;

/** Loaded only if PlaceholderAPI is enabled; reads immutable snapshots. */
final class GuildPlaceholders extends PlaceholderExpansion {
    private final GuildService service;
    GuildPlaceholders(GuildService service){this.service=service;}
    static Runnable install(GuildService service){
        GuildPlaceholders expansion=new GuildPlaceholders(service);
        return expansion.register()?()->expansion.unregister():null;
    }
    @Override public String getIdentifier(){return "eloadoaguilds";}
    @Override public String getAuthor(){return "Eloadoa Network";}
    @Override public String getVersion(){return "0.6.2";}
    @Override public boolean persist(){return true;}
    @Override public String onRequest(OfflinePlayer player,String params){
        return GuildIdentity.placeholder(player==null?null:service.find(player.getUniqueId()).orElse(null),params.toLowerCase(Locale.ROOT));
    }
}
