package com.oblivox.dungeonmaster.party;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.DungeonDefinition;
import com.oblivox.dungeonmaster.dungeon.Specs.Difficulty;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.*;

/** Validación de requisitos de entrada (todos los miembros) y lanzamiento de la partida. */
public final class EntryService {
    private final DungeonMasterPlugin plugin;

    public EntryService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    /** Devuelve las claves de mensaje de error (con argumentos) o lista vacía si el jugador cumple. */
    public List<Object[]> check(Player p, DungeonDefinition def, Difficulty diff, boolean isLeader) {
        List<Object[]> errs = new ArrayList<>();
        if (!def.enabled) errs.add(new Object[]{"entry.disabled"});
        if (def.permission != null && !def.permission.isEmpty() && !p.hasPermission(def.permission)) errs.add(new Object[]{"entry.no-permission", "dungeon", def.display});
        int lvl = plugin.progression().level(p.getUniqueId());
        if (lvl < def.minLevel) errs.add(new Object[]{"entry.level", "level", def.minLevel});
        if (lvl < diff.unlockLevel()) errs.add(new Object[]{"entry.difficulty-locked", "level", diff.unlockLevel(), "difficulty", diff.display()});
        if (!def.seasonIds.isEmpty() && !def.seasonIds.contains(plugin.seasons().currentId())) errs.add(new Object[]{"entry.season"});
        if (def.keyId != null && !def.keyId.isEmpty() && (def.keyMode.equals("EACH") || isLeader)
                && !plugin.keys().has(p, def.keyId, def.id)) errs.add(new Object[]{"entry.key", "key", plugin.keys().displayName(def.keyId)});
        if (def.cost > 0 && (def.costMode.equals("EACH") || isLeader) && plugin.economy().available() && !plugin.economy().has(p, def.cost))
            errs.add(new Object[]{"entry.cost", "amount", def.cost});
        if (plugin.instances().byPlayer(p.getUniqueId()) != null) errs.add(new Object[]{"entry.already-inside"});
        return errs;
    }

    public Difficulty effective(Party party, DungeonDefinition def) {
        Difficulty d = def.difficulty(party.difficulty);
        for (String m : party.modifiers) {
            ConfigurationSection s = plugin.cfg().main().getConfigurationSection("modifiers." + m);
            if (s != null) d = d.applyModifier(s.getDouble("health", 1), s.getDouble("damage", 1), s.getDouble("count", 1), s.getDouble("reward", 1));
        }
        return d;
    }

    /** Valida y, si procede, inicia ready check y partida. */
    public void start(Party party, boolean skipReady) {
        Player leader = Bukkit.getPlayer(party.leader);
        if (leader == null) return;
        DungeonDefinition def = plugin.registry().get(party.dungeon);
        if (def == null) { plugin.lang().send(leader, "party.no-selection"); return; }
        if (party.inDungeon) { plugin.lang().send(leader, "party.in-dungeon"); return; }
        if (!plugin.party().can(leader, "start")) { plugin.lang().send(leader, "party.no-permission"); return; }
        List<Player> members = online(party);
        if (members.size() < def.minPlayers) { plugin.lang().send(leader, "entry.min-players", "min", def.minPlayers); return; }
        if (members.size() > def.maxPlayers) { plugin.lang().send(leader, "entry.max-players", "max", def.maxPlayers); return; }
        Difficulty diff = effective(party, def);
        if (!validateAll(party, members, def, diff)) return;
        Runnable go = () -> launch(party);
        if (!skipReady && members.size() > 1 && plugin.cfg().main().getBoolean("party.ready-check.enabled", true)) plugin.party().readyCheck(leader, go);
        else go.run();
    }

    private List<Player> online(Party party) {
        List<Player> out = new ArrayList<>();
        for (UUID u : party.members) { Player p = Bukkit.getPlayer(u); if (p != null) out.add(p); }
        return out;
    }

    private boolean validateAll(Party party, List<Player> members, DungeonDefinition def, Difficulty diff) {
        boolean ok = true;
        for (Player p : members) {
            for (Object[] e : check(p, def, diff, p.getUniqueId().equals(party.leader))) {
                ok = false;
                Object[] kv = Arrays.copyOfRange(e, 1, e.length);
                Object[] withName = Arrays.copyOf(kv, kv.length + 2);
                withName[kv.length] = "player"; withName[kv.length + 1] = p.getName();
                plugin.party().broadcast(party, "entry.fail-prefix", "player", p.getName());
                for (UUID u : party.members) { Player m = Bukkit.getPlayer(u); if (m != null) plugin.lang().send(m, (String) e[0], withName); }
            }
        }
        return ok;
    }

    private void launch(Party party) {
        Player leader = Bukkit.getPlayer(party.leader);
        DungeonDefinition def = plugin.registry().get(party.dungeon);
        if (leader == null || def == null) return;
        List<Player> members = online(party);
        Difficulty diff = effective(party, def);
        if (!validateAll(party, members, def, diff)) return; // revalidar tras el ready check
        party.inDungeon = true;
        plugin.instances().start(def, diff, members, party, false, new com.oblivox.dungeonmaster.instance.InstanceManager.Callback() {
            @Override public void started(com.oblivox.dungeonmaster.instance.DungeonInstance in) {}
            @Override public void failed(String reason) {
                party.inDungeon = false;
                plugin.party().broadcast(party, "entry.start-failed", "reason", reason);
            }
        });
    }
}
