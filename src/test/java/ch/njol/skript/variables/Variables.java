package ch.njol.skript.variables;

import org.bukkit.event.Event;

/** Test stand-in for Skript's variable API, found by name through the Skript plugin's class loader. */
public final class Variables {
    public interface Source { Object read(String name); }
    public static Source source=name->null;
    private Variables(){}
    public static Object getVariable(String name,Event event,boolean local){return source.read(name);}
}
