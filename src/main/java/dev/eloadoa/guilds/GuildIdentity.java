package dev.eloadoa.guilds;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import static dev.eloadoa.guilds.GuildService.Guild;

final class GuildIdentity {
    private GuildIdentity(){}
    static String tag(Guild guild){
        if(guild.tag().isEmpty())return "";
        return "["+guild.tag()+(GuildProgression.level(guild.xp())==50?" ★":"")+"]";
    }
    static String colored(Guild guild){
        String tag=tag(guild);return tag.isEmpty()?"":"&"+guild.extras().color().code+tag+"&r";
    }
    static NamedTextColor color(Guild guild){
        return switch(guild.extras().color()){
            case GOLD->NamedTextColor.GOLD;case AQUA->NamedTextColor.AQUA;
            case GREEN->NamedTextColor.GREEN;case PURPLE->NamedTextColor.LIGHT_PURPLE;
            case BLUE->NamedTextColor.BLUE;case RED->NamedTextColor.RED;case WHITE->NamedTextColor.WHITE;
        };
    }
    static Component component(Guild guild){return Component.text(tag(guild),color(guild));}
    static String placeholder(Guild guild,String key){
        if(guild==null)return switch(key){case "tag","tag_colored","name","level","xp","prestige","foreman","emblem","daily_wins","weekly_wins"->"";default->null;};
        return switch(key){
            case "tag"->tag(guild);case "tag_colored"->colored(guild);case "name"->guild.name();
            case "level"->Integer.toString(GuildProgression.level(guild.xp()));case "xp"->Long.toString(guild.xp());
            case "prestige"->GuildProgression.level(guild.xp())==50?"★":"";
            case "foreman"->Long.toString(guild.extras().donations());case "emblem"->guild.extras().emblem().name();
            case "daily_wins"->Long.toString(guild.extras().dailyWins());case "weekly_wins"->Long.toString(guild.extras().weeklyWins());
            default->null;
        };
    }
}
