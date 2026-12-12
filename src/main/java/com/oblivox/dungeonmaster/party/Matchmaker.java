package com.oblivox.dungeonmaster.party;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.DungeonDefinition;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

/** Cola de emparejamiento: agrupa jugadores sueltos para una mazmorra/dificultad y lanza la partida. */
public final class Matchmaker {
    private record Entry(UUID player, long since) {}

    private final DungeonMasterPlugin plugin;
    private final Map<String, List<Entry>> queues = new LinkedHashMap<>();
    private BukkitTask task;

    public Matchmaker(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::process, 100L, 100L);
    }

    public void stop() { if (task != null) task.cancel(); }

    public boolean enabled() { return plugin.cfg().get("parties.yml").getBoolean("matchmaking.enabled", true); }

    public void join(Player p, String dungeonId, String difficulty) {
        if (!enabled()) { plugin.lang().send(p, "queue.disabled"); return; }
        DungeonDefinition def = plugin.registry().get(dungeonId);
        if (def == null || !def.enabled) { plugin.lang().send(p, "dungeon.unknown", "dungeon", dungeonId); return; }
        if (plugin.party().of(p.getUniqueId()) != null || plugin.instances().byPlayer(p.getUniqueId()) != null) { plugin.lang().send(p, "queue.in-party"); return; }
        dequeue(p.getUniqueId());
        String key = def.id + ":" + def.difficulty(difficulty).id();
        queues.computeIfAbsent(key, k -> new ArrayList<>()).add(new Entry(p.getUniqueId(), System.currentTimeMillis()));
        plugin.lang().send(p, "queue.joined", "dungeon", def.display);
        process();
    }

    public boolean dequeue(UUID id) {
        boolean r = false;
        for (List<Entry> l : queues.values()) r |= l.removeIf(e -> e.player().equals(id));
        return r;
    }

    public boolean queued(UUID id) {
        for (List<Entry> l : queues.values()) for (Entry e : l) if (e.player().equals(id)) return true;
        return false;
    }

    private void process() {
        long fill = plugin.cfg().get("parties.yml").getLong("matchmaking.fill-timeout-seconds", 20) * 1000L;
        for (Map.Entry<String, List<Entry>> q : new ArrayList<>(queues.entrySet())) {
            String[] k = q.getKey().split(":");
            DungeonDefinition def = plugin.registry().get(k[0]);
            List<Entry> list = q.getValue();
            list.removeIf(e -> Bukkit.getPlayer(e.player()) == null);
            if (def == null || list.isEmpty()) continue;
            int cap = Math.min(def.maxPlayers, plugin.party().maxMembers());
            boolean enough = list.size() >= def.minPlayers;
            boolean full = list.size() >= cap;
            boolean timeout = System.currentTimeMillis() - list.get(0).since() >= fill;
            if (!enough || !(full || timeout)) continue;
            List<Player> group = new ArrayList<>();
            for (int i = 0; i < Math.min(cap, list.size()); i++) { Player p = Bukkit.getPlayer(list.get(i).player()); if (p != null) group.add(p); }
            list.removeIf(e -> group.stream().anyMatch(p -> p.getUniqueId().equals(e.player())));
            if (group.size() < def.minPlayers) continue;
            Party party = plugin.party().create(group.get(0));
            if (party == null) continue;
            for (int i = 1; i < group.size(); i++) plugin.party().join(party, group.get(i));
            party.dungeon = def.id;
            party.difficulty = k[1];
            plugin.party().broadcast(party, "queue.match-found", "dungeon", def.display);
            plugin.entry().start(party, true);
        }
    }
}
