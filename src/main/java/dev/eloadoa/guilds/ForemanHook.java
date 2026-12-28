package dev.eloadoa.guilds;

import org.bukkit.event.Event;
import org.bukkit.plugin.Plugin;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.UUID;

/** Read-only Skript hook; no changes to Foreman variables or unlocks. */
final class ForemanHook {
    private final Method getter;
    ForemanHook(Plugin skript)throws ReflectiveOperationException {
        Class<?> variables=Class.forName("ch.njol.skript.variables.Variables",true,skript.getClass().getClassLoader());
        getter=variables.getMethod("getVariable",String.class,Event.class,boolean.class);
    }
    long total(UUID player)throws ReflectiveOperationException {
        Object v=getter.invoke(null,"eloadoa::foreman-v2::players::"+player+"::total",null,false);
        if(v==null)return 0;
        if(!(v instanceof Number n))throw new IllegalArgumentException("Foreman total not numeric");
        long value=new BigDecimal(n.toString()).longValueExact();
        if(value<0)throw new IllegalArgumentException("Negative Foreman total");
        return value;
    }
}
