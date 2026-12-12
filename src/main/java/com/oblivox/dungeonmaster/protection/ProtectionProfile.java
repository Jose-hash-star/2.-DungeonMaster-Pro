package com.oblivox.dungeonmaster.protection;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.*;

/**
 * Perfil de protección inmutable resuelto al crear la instancia (global + sobrescrituras de la mazmorra).
 * Cada clave indica si la acción está PERMITIDA (false = bloqueada). Recargar config no altera sesiones activas.
 */
public final class ProtectionProfile {
    public static final Map<String, Boolean> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put("drop-items", false); DEFAULTS.put("pickup-items", true); DEFAULTS.put("friendly-fire", false);
        DEFAULTS.put("elytra", false); DEFAULTS.put("flight", false); DEFAULTS.put("external-teleport", false);
        DEFAULTS.put("gamemode-change", false); DEFAULTS.put("portals", false); DEFAULTS.put("block-break", false);
        DEFAULTS.put("block-place", false); DEFAULTS.put("chest-interact", false); DEFAULTS.put("ender-pearls", false);
        DEFAULTS.put("chorus-fruit", false);
    }

    private final Map<String, Boolean> flags = new HashMap<>();
    public final boolean commandsEnabled;
    public final boolean allowlistMode;
    public final Set<String> allowlist = new HashSet<>(), denylist = new HashSet<>();
    public final String bypassPermission;

    private ProtectionProfile(boolean permissive) {
        for (var e : DEFAULTS.entrySet()) flags.put(e.getKey(), permissive || e.getValue());
        commandsEnabled = !permissive;
        allowlistMode = true;
        bypassPermission = "dungeonmaster.bypass";
    }

    public static ProtectionProfile permissive() { return new ProtectionProfile(true); }

    public ProtectionProfile(YamlConfiguration global, ConfigurationSection dungeon) {
        for (var e : DEFAULTS.entrySet()) {
            String path = "protections." + e.getKey();
            boolean v = dungeon != null && dungeon.isSet(path) ? dungeon.getBoolean(path) : global.getBoolean(path, e.getValue());
            flags.put(e.getKey(), v);
        }
        boolean dOverride = dungeon != null && dungeon.isSet("protections.commands.enabled");
        commandsEnabled = dOverride ? dungeon.getBoolean("protections.commands.enabled") : global.getBoolean("protections.commands.enabled", true);
        String mode = dungeon != null && dungeon.isSet("protections.commands.mode") ? dungeon.getString("protections.commands.mode")
                : global.getString("protections.commands.mode", "ALLOWLIST");
        allowlistMode = !"DENYLIST".equalsIgnoreCase(mode);
        List<String> al = dungeon != null && dungeon.isSet("protections.commands.allowlist") ? dungeon.getStringList("protections.commands.allowlist")
                : global.getStringList("protections.commands.allowlist");
        List<String> dl = dungeon != null && dungeon.isSet("protections.commands.denylist") ? dungeon.getStringList("protections.commands.denylist")
                : global.getStringList("protections.commands.denylist");
        for (String s : al) allowlist.add(s.toLowerCase(Locale.ROOT));
        for (String s : dl) denylist.add(s.toLowerCase(Locale.ROOT));
        bypassPermission = global.getString("protections.commands.bypass-permission", "dungeonmaster.bypass");
    }

    public boolean allows(String flag) { return flags.getOrDefault(flag, DEFAULTS.getOrDefault(flag, false)); }
}
