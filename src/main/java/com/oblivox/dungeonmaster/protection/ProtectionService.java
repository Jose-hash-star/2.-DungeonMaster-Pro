package com.oblivox.dungeonmaster.protection;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Utilidades de protección: teletransportes/cambios de modo internos y filtrado de comandos. */
public final class ProtectionService {
    private final DungeonMasterPlugin plugin;
    private final Map<UUID, Integer> internalTp = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> internalGm = new ConcurrentHashMap<>();

    public ProtectionService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public void markTeleport(UUID id) { internalTp.merge(id, 1, Integer::sum); }

    public void unmarkTeleport(UUID id) { internalTp.computeIfPresent(id, (k, v) -> v <= 1 ? null : v - 1); }

    public boolean isInternalTeleport(UUID id) { return internalTp.containsKey(id); }

    public boolean isInternalGameMode(UUID id) { return internalGm.containsKey(id); }

    public void internalGameMode(Player p, GameMode gm) {
        internalGm.put(p.getUniqueId(), true);
        try { p.setGameMode(gm); } finally { internalGm.remove(p.getUniqueId()); }
    }

    /** true si el comando está permitido para el perfil. Resuelve alias y prefijos de espacio de nombres. */
    public boolean commandAllowed(Player p, ProtectionProfile prof, String rawMessage) {
        if (!prof.commandsEnabled) return true;
        if (p.hasPermission(prof.bypassPermission)) return true;
        String msg = rawMessage.startsWith("/") ? rawMessage.substring(1) : rawMessage;
        String label = msg.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        String bare = label.contains(":") ? label.substring(label.indexOf(':') + 1) : label;
        Command cmd = plugin.getServer().getCommandMap().getCommand(label);
        if (cmd == null) cmd = plugin.getServer().getCommandMap().getCommand(bare);
        java.util.Set<String> names = new java.util.HashSet<>();
        names.add(label); names.add(bare);
        if (cmd != null) {
            names.add(cmd.getName().toLowerCase(Locale.ROOT));
            for (String a : cmd.getAliases()) names.add(a.toLowerCase(Locale.ROOT));
        }
        if (prof.allowlistMode) {
            // permitido solo si la etiqueta o el nombre real del comando están en la lista
            if (prof.allowlist.contains(label) || prof.allowlist.contains(bare)) return true;
            return cmd != null && prof.allowlist.contains(cmd.getName().toLowerCase(Locale.ROOT));
        }
        for (String n : names) if (prof.denylist.contains(n)) return false;
        return true;
    }
}
