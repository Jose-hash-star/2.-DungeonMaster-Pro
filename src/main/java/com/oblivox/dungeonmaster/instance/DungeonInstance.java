package com.oblivox.dungeonmaster.instance;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.boss.BossFight;
import com.oblivox.dungeonmaster.dungeon.Box;
import com.oblivox.dungeonmaster.dungeon.DungeonDefinition;
import com.oblivox.dungeonmaster.dungeon.Specs.Difficulty;
import com.oblivox.dungeonmaster.party.Party;
import com.oblivox.dungeonmaster.protection.ProtectionProfile;
import com.oblivox.dungeonmaster.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Sesión de mazmorra activa. Aislada: sus jugadores solo interactúan con su propia región del mundo de instancias. */
public final class DungeonInstance {
    public enum State { BUILDING, RUNNING, COMPLETED, FAILED, CLEANING }

    public final String id = UUID.randomUUID().toString().substring(0, 8);
    public final DungeonDefinition def;
    public final Difficulty diff;
    public final int slot;
    public final Location origin;
    public final boolean edit;
    public final Party party;
    public final ProtectionProfile profile;
    public volatile State state = State.BUILDING;

    public final Set<UUID> participants = ConcurrentHashMap.newKeySet();
    public final Set<UUID> active = ConcurrentHashMap.newKeySet();
    public final Set<UUID> dead = ConcurrentHashMap.newKeySet();
    public final Map<UUID, Integer> deaths = new ConcurrentHashMap<>();
    public final Map<UUID, Integer> lives = new ConcurrentHashMap<>();
    public final Map<UUID, Long> offlineSince = new ConcurrentHashMap<>();
    public final Set<String> openedChests = ConcurrentHashMap.newKeySet();
    public final Set<UUID> entities = ConcurrentHashMap.newKeySet();

    public final List<RoomRuntime> main = new ArrayList<>();
    public final List<RoomRuntime> secrets = new ArrayList<>();
    public int current = 0;
    public Location checkpoint;
    public long startedAt, endedAt;
    public BossFight boss;
    public final List<Box> placed = new ArrayList<>();
    public final Set<Long> chunks = new HashSet<>();
    public BossBar infoBar;
    public int wavesCleared;
    public boolean scheduledExit;
    public boolean secretFound;
    public org.bukkit.scheduler.BukkitTask exitTask;
    public final Random rnd = new Random();

    public DungeonInstance(DungeonDefinition def, Difficulty diff, int slot, Location origin, boolean edit, Party party, ProtectionProfile profile) {
        this.def = def; this.diff = diff; this.slot = slot; this.origin = origin; this.edit = edit; this.party = party; this.profile = profile;
    }

    public World world() { return origin.getWorld(); }

    public int activeCount() { return Math.max(1, (int) active.stream().filter(u -> !dead.contains(u)).count()); }

    public List<Player> alivePlayers() {
        List<Player> out = new ArrayList<>();
        for (UUID u : active) { Player p = Bukkit.getPlayer(u); if (p != null && !dead.contains(u)) out.add(p); }
        return out;
    }

    public List<Player> allOnline() {
        List<Player> out = new ArrayList<>();
        for (UUID u : active) { Player p = Bukkit.getPlayer(u); if (p != null) out.add(p); }
        return out;
    }

    public Player nearestAlive(Location l) {
        Player best = null; double bd = Double.MAX_VALUE;
        for (Player p : alivePlayers()) {
            if (p.getWorld() != l.getWorld()) continue;
            double d = p.getLocation().distanceSquared(l);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    public void registerEntity(UUID id) {
        entities.add(id);
        DungeonMasterPlugin.get().instances().bindEntity(id, this);
    }

    public void broadcastRaw(String miniMessage) {
        for (Player p : allOnline()) p.sendMessage(Text.mm(miniMessage));
    }

    public RoomRuntime currentRoom() { return current < main.size() ? main.get(current) : null; }

    public Iterable<RoomRuntime> allRooms() {
        List<RoomRuntime> l = new ArrayList<>(main);
        l.addAll(secrets);
        return l;
    }
}
