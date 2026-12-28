package dev.eloadoa.guilds;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.Properties;

/** Immutable cosmetic and challenge state. All dates use the service's Eastern clock. */
record GuildExtras(TagColor color, Emblem emblem, LocalDate day, LocalDate week,
                   int daily, int weekly, long dailyWins, long weeklyWins, long donations) {
    static final int DAILY_GOAL=10, WEEKLY_GOAL=60;
    static final int COLOR_LEVEL=15, EMBLEM_LEVEL=25;
    enum TagColor {
        GOLD("6"), AQUA("b"), GREEN("a"), PURPLE("d"), BLUE("9"), RED("c"), WHITE("f");
        final String code;
        TagColor(String code){this.code=code;}
    }
    enum Emblem { SHIELD, STAR, CROWN, CRYSTAL, FLAME, COMPASS }
    GuildExtras {
        if(day==null||week==null||week.getDayOfWeek()!=DayOfWeek.MONDAY||daily<0||daily>DAILY_GOAL
            ||weekly<0||weekly>WEEKLY_GOAL||dailyWins<0||weeklyWins<0||donations<0
            ||color==null||emblem==null)throw new IllegalArgumentException("Invalid guild extras");
    }
    static LocalDate monday(LocalDate date){return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));}
    static GuildExtras initial(LocalDate date){return new GuildExtras(TagColor.GOLD,Emblem.SHIELD,date,monday(date),0,0,0,0,0);}
    GuildExtras normalized(LocalDate date){
        // Never rewind challenge windows if the system clock moves backwards.
        LocalDate w=monday(date);
        return new GuildExtras(color,emblem,date.isAfter(day)?date:day,w.isAfter(week)?w:week,
            date.isAfter(day)?0:daily,w.isAfter(week)?0:weekly,dailyWins,weeklyWins,donations);
    }
    GuildExtras activity(LocalDate date){
        GuildExtras e=normalized(date);
        int d=Math.min(DAILY_GOAL,e.daily+1),w=Math.min(WEEKLY_GOAL,e.weekly+1);
        return new GuildExtras(color,emblem,e.day,e.week,d,w,
            d==DAILY_GOAL&&e.daily<d?Math.addExact(dailyWins,1):dailyWins,
            w==WEEKLY_GOAL&&e.weekly<w?Math.addExact(weeklyWins,1):weeklyWins,donations);
    }
    GuildExtras donation(long amount){return new GuildExtras(color,emblem,day,week,daily,weekly,dailyWins,weeklyWins,Math.addExact(donations,amount));}
    GuildExtras withColor(TagColor value){return new GuildExtras(value,emblem,day,week,daily,weekly,dailyWins,weeklyWins,donations);}
    GuildExtras withEmblem(Emblem value){return new GuildExtras(color,value,day,week,daily,weekly,dailyWins,weeklyWins,donations);}
    static GuildExtras load(Properties p,String key){
        return new GuildExtras(TagColor.valueOf(p.getProperty(key+"color")),Emblem.valueOf(p.getProperty(key+"emblem")),
            LocalDate.parse(p.getProperty(key+"day")),LocalDate.parse(p.getProperty(key+"week")),
            Integer.parseInt(p.getProperty(key+"daily")),Integer.parseInt(p.getProperty(key+"weekly")),
            Long.parseLong(p.getProperty(key+"dailyWins")),Long.parseLong(p.getProperty(key+"weeklyWins")),Long.parseLong(p.getProperty(key+"donations")));
    }
    void save(Properties p,String key){
        p.setProperty(key+"color",color.name());p.setProperty(key+"emblem",emblem.name());
        p.setProperty(key+"day",day.toString());p.setProperty(key+"week",week.toString());
        p.setProperty(key+"daily",Integer.toString(daily));p.setProperty(key+"weekly",Integer.toString(weekly));
        p.setProperty(key+"dailyWins",Long.toString(dailyWins));p.setProperty(key+"weeklyWins",Long.toString(weeklyWins));
        p.setProperty(key+"donations",Long.toString(donations));
    }
}
