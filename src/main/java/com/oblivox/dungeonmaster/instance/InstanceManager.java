package com.oblivox.dungeonmaster.instance;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.api.DungeonEvents;
import com.oblivox.dungeonmaster.dungeon.*;
import com.oblivox.dungeonmaster.dungeon.Enums.*;
import com.oblivox.dungeonmaster.dungeon.Specs.*;
import com.oblivox.dungeonmaster.dungeon.Specs.Difficulty;   // desambigua frente a org.bukkit.Difficulty
import com.oblivox.dungeonmaster.party.Party;
import com.oblivox.dungeonmaster.protection.ProtectionProfile;
import com.oblivox.dungeonmaster.util.Compat;
import com.oblivox.dungeonmaster.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Gestor de instancias: asignación, construcción por bloques, ciclo de juego, muerte/revivir, salida y limpieza segura. */
public final class InstanceManager {
    public interface Callback {
        void started(DungeonInstance in);
        void failed(String reason);
    }

    private final DungeonMasterPlugin plugin;
    private World world;
    private final Map<String, DungeonInstance> instances = new ConcurrentHashMap<>();
    private final Map<UUID, DungeonInstance> byPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, DungeonInstance> byEntity = new ConcurrentHashMap<>();
    private final BitSet slots = new BitSet();
    private BukkitTask ticker;

    public InstanceManager(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    // ================= ciclo de vida del gestor =================
    public void init() {
        var c = plugin.cfg().main();
        String name = c.getString("instances.world-name", "dungeonmaster_instances");
        File folder = new File(Bukkit.getWorldContainer(), name);
        if (Bukkit.getWorld(name) == null && c.getBoolean("instances.purge-on-start", true) && folder.exists()) deleteRecursive(folder);
        try {
            world = Bukkit.createWorld(new WorldCreator(name).generator(new VoidGenerator()).generateStructures(false));
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "No se pudo crear el mundo de instancias; las mazmorras no estarán disponibles", t);
        }
        if (world != null) {
            for (String r : new String[]{"doMobSpawning", "doDaylightCycle", "doWeatherCycle", "doFireTick", "mobGriefing", "doTraderSpawning", "doPatrolSpawning", "doInsomnia"})
                Compat.gameRule(world, r, false);
            Compat.gameRule(world, "keepInventory", true);
            try { world.setTime(18000); world.setDifficulty(org.bukkit.Difficulty.NORMAL); world.setPVP(true); } catch (Throwable ignored) {}
        }
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tickAll, 10L, 10L);
    }

    public void shutdown() {
        if (ticker != null) ticker.cancel();
        for (DungeonInstance in : instances.values()) {
            for (UUID u : in.entities) { Entity e = Bukkit.getEntity(u); if (e != null) e.remove(); }
            if (in.boss != null) in.boss.end();
        }
        // los snapshots permanecen en BD: los jugadores se restauran al reconectar
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }

    public World world() { return world; }
    public boolean ready() { return world != null; }
    public DungeonInstance byPlayer(UUID id) { return byPlayer.get(id); }
    public DungeonInstance get(String id) { return instances.get(id); }
    public Collection<DungeonInstance> all() { return instances.values(); }
    public void bindEntity(UUID id, DungeonInstance in) { byEntity.put(id, in); }

    /** Instancia cuya región contiene la ubicación (aislamiento), o null. */
    public DungeonInstance at(Location l) {
        if (world == null || l.getWorld() != world) return null;
        for (DungeonInstance in : instances.values()) {
            int half = plugin.cfg().main().getInt("instances.slot-spacing", 512) / 2;
            if (Math.abs(l.getBlockZ() - in.origin.getBlockZ()) < half) return in;
        }
        return null;
    }

    private void broadcast(DungeonInstance in, String key, Object... kv) {
        for (Player p : in.allOnline()) plugin.lang().send(p, key, kv);
    }

    // ================= creación =================
    public void start(DungeonDefinition def, Difficulty diff, List<Player> players, Party party, boolean edit, Callback cb) {
        if (world == null) { cb.failed(plugin.lang().plain("instance.no-world")); return; }
        var pre = new DungeonEvents.PreStart(def.id, diff.id(), players);
        Bukkit.getPluginManager().callEvent(pre);
        if (pre.isCancelled()) { cb.failed(pre.getReason().isEmpty() ? plugin.lang().plain("instance.cancelled") : pre.getReason()); return; }
        if (instances.size() >= plugin.cfg().main().getInt("instances.max-concurrent", 20)) { cb.failed(plugin.lang().plain("instance.full")); return; }
        for (Player p : players) if (byPlayer.containsKey(p.getUniqueId())) { cb.failed(plugin.lang().plain("entry.already-inside")); return; }
        int slot = slots.nextClearBit(0);
        slots.set(slot);
        int spacing = plugin.cfg().main().getInt("instances.slot-spacing", 512);
        Location origin = new Location(world, 0, plugin.cfg().main().getInt("instances.base-y", 100), slot * spacing);
        ProtectionProfile prof = edit ? ProtectionProfile.permissive() : new ProtectionProfile(plugin.cfg().main(), def.raw);
        DungeonInstance in = new DungeonInstance(def, diff, slot, origin, edit, party, prof);
        instances.put(in.id, in);
        for (Player p : players) { in.participants.add(p.getUniqueId()); in.active.add(p.getUniqueId()); byPlayer.put(p.getUniqueId(), in); }
        try {
            plan(in);
        } catch (Exception ex) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Error al planificar " + def.id, ex);
            abortBuild(in);
            cb.failed(plugin.lang().plain("instance.plan-error", "error", String.valueOf(ex.getMessage())));
            return;
        }
        broadcast(in, "instance.building", "dungeon", def.display);
        preload(in, new ArrayList<>(in.chunks), 0, () -> {
            if (in.state == DungeonInstance.State.CLEANING) return;
            int budget = plugin.cfg().main().getInt("instances.blocks-per-tick", 4000);
            new BlockJob(world, in.placed, budget, false, () -> prepareEntry(in, cb)).runTaskTimer(plugin, 1L, 1L);
        });
    }

    private void plan(DungeonInstance in) {
        DungeonDefinition def = in.def;
        List<RoomDef> chain = def.chain(in.rnd);
        if (chain.isEmpty()) throw new IllegalStateException("secuencia vacía");
        List<RoomLayout.Dim> dims = new ArrayList<>();
        for (RoomDef r : chain) {
            RoomDef sec = r.secretRoom() == null ? null : def.rooms.get(r.secretRoom());
            dims.add(new RoomLayout.Dim(r.id(), r.sx(), r.sy(), r.sz(), sec == null ? null : new RoomLayout.Dim(sec.id(), sec.sx(), sec.sy(), sec.sz(), null)));
        }
        List<RoomLayout.Placed> placed = RoomLayout.plan(dims, def.corridor);
        int ox = in.origin.getBlockX(), oy = in.origin.getBlockY(), oz = in.origin.getBlockZ();
        int mainIdx = 0;
        RoomDef lastMain = null;
        Map<RoomRuntime, RoomRuntime> parentOf = new HashMap<>();
        RoomRuntime lastRt = null;
        for (RoomLayout.Placed p : placed) {
            if (!p.secret()) {
                lastMain = chain.get(mainIdx++);
                RoomRuntime rr = new RoomRuntime(lastMain, p, ox, oy, oz);
                in.main.add(rr);
                lastRt = rr;
            } else {
                RoomRuntime rr = new RoomRuntime(def.rooms.get(lastMain.secretRoom()), p, ox, oy, oz);
                in.secrets.add(rr);
                parentOf.put(rr, lastRt);
            }
        }
        int corr = 3;
        Material cm = def.corridorMaterial;
        for (int i = 0; i < in.main.size(); i++) {
            RoomRuntime rr = in.main.get(i);
            roomBoxes(in, rr, i > 0, i < in.main.size() - 1);
        }
        for (RoomRuntime s : in.secrets) roomBoxes(in, s, false, false);
        int y0 = oy, zAxis = oz;
        for (int i = 0; i < in.main.size() - 1; i++) {
            RoomRuntime a = in.main.get(i), b = in.main.get(i + 1);
            int x1 = a.maxX + 1, x2 = b.minX - 1;
            if (x2 < x1) continue;
            in.placed.add(new Box(x1, y0, zAxis - 2, x2, y0, zAxis + 2, cm));
            in.placed.add(new Box(x1, y0 + corr + 1, zAxis - 2, x2, y0 + corr + 1, zAxis + 2, cm));
            in.placed.add(new Box(x1, y0 + 1, zAxis - 2, x2, y0 + corr, zAxis - 2, cm));
            in.placed.add(new Box(x1, y0 + 1, zAxis + 2, x2, y0 + corr, zAxis + 2, cm));
            in.placed.add(new Box(x1, y0 + 1, zAxis - 1, x2, y0 + corr, zAxis + 1, Material.AIR));
        }
        for (Map.Entry<RoomRuntime, RoomRuntime> e : parentOf.entrySet()) {
            RoomRuntime s = e.getKey(), p = e.getValue();
            int xc = p.minX + (p.def.sx() + 2) / 2, z0 = p.minZ;
            in.placed.add(new Box(xc - 2, y0, z0 - 2, xc + 2, y0, z0 - 1, cm));
            in.placed.add(new Box(xc - 2, y0 + corr + 1, z0 - 2, xc + 2, y0 + corr + 1, z0 - 1, cm));
            in.placed.add(new Box(xc - 2, y0 + 1, z0 - 2, xc - 2, y0 + corr, z0 - 1, cm));
            in.placed.add(new Box(xc + 2, y0 + 1, z0 - 2, xc + 2, y0 + corr, z0 - 1, cm));
            in.placed.add(new Box(xc - 1, y0 + 1, z0 - 2, xc + 1, y0 + corr, z0 - 1, Material.AIR));
            in.placed.add(new Box(xc - 1, y0 + 1, s.maxZ, xc + 1, y0 + corr, s.maxZ, Material.AIR));
            p.secretWall = new Box(xc - 1, y0 + 1, z0, xc + 1, y0 + corr, z0, Material.AIR);
            if (in.edit) in.placed.add(p.secretWall);
        }
        for (Box b : in.placed) {
            for (int cx = b.x1() >> 4; cx <= b.x2() >> 4; cx++)
                for (int cz = b.z1() >> 4; cz <= b.z2() >> 4; cz++) in.chunks.add(((long) cx << 32) | (cz & 0xffffffffL));
        }
        in.checkpoint = in.main.get(0).spawn(world);
        for (UUID u : in.active) in.lives.put(u, def.death.lives());
    }

    private void roomBoxes(DungeonInstance in, RoomRuntime rr, boolean hasWest, boolean hasEast) {
        RoomDef d = rr.def;
        int ax = rr.minX, ay = rr.minY, az = rr.minZ, W = d.sx() + 2, H = d.sy() + 2, D = d.sz() + 2;
        List<Box> b = in.placed;
        if (d.floor() != Material.AIR) b.add(new Box(ax, ay, az, ax + W - 1, ay, az + D - 1, d.floor()));
        if (d.ceiling() != Material.AIR) b.add(new Box(ax, ay + H - 1, az, ax + W - 1, ay + H - 1, az + D - 1, d.ceiling()));
        Material wall = d.wall();
        b.add(new Box(ax, ay + 1, az, ax, ay + H - 2, az + D - 1, wall));
        b.add(new Box(ax + W - 1, ay + 1, az, ax + W - 1, ay + H - 2, az + D - 1, wall));
        b.add(new Box(ax + 1, ay + 1, az, ax + W - 2, ay + H - 2, az, wall));
        b.add(new Box(ax + 1, ay + 1, az + D - 1, ax + W - 2, ay + H - 2, az + D - 1, wall));
        if (d.ceiling() != Material.AIR)
            for (int x = 2; x < W - 2; x += 5) for (int z = 2; z < D - 2; z += 5) b.add(new Box(ax + x, ay + H - 1, az + z, ax + x, ay + H - 1, az + z, d.light()));
        int zc = D / 2;
        if (hasWest) b.add(new Box(ax, ay + 1, az + zc - 1, ax, ay + 3, az + zc + 1, Material.AIR));
        if (hasEast) {
            b.add(new Box(ax + W - 1, ay + 1, az + zc - 1, ax + W - 1, ay + 3, az + zc + 1, Material.AIR));
            rr.doorBox = new Box(ax + W - 1, ay + 1, az + zc - 1, ax + W - 1, ay + 3, az + zc + 1, d.door());
            if (!in.edit) b.add(rr.doorBox);
        }
        for (Box x : d.decor()) b.add(x.shift(ax, ay, az));
        for (ChestSpec c : d.chests()) b.add(new Box(ax + c.x(), ay + c.y(), az + c.z(), ax + c.x(), ay + c.y(), az + c.z(), Material.CHEST));
        for (int[] t : d.triggers()) b.add(new Box(ax + t[0], ay + t[1], az + t[2], ax + t[0], ay + t[1], az + t[2], d.triggerMaterial()));
        if (d.secretTrigger() != null) {
            int[] t = d.secretTrigger();
            b.add(new Box(ax + t[0], ay + t[1], az + t[2], ax + t[0], ay + t[1], az + t[2], d.secretTriggerMaterial()));
        }
    }

    private void preload(DungeonInstance in, List<Long> list, int idx, Runnable then) {
        if (idx >= list.size()) { then.run(); return; }
        int end = Math.min(list.size(), idx + 8);
        List<CompletableFuture<Chunk>> fs = new ArrayList<>();
        for (int i = idx; i < end; i++) {
            long k = list.get(i);
            fs.add(world.getChunkAtAsync((int) (k >> 32), (int) k));
        }
        CompletableFuture.allOf(fs.toArray(new CompletableFuture[0])).whenComplete((v, t) -> plugin.sync(() -> {
            if (in.state == DungeonInstance.State.CLEANING) return;
            for (int i = idx; i < end; i++) { long k = list.get(i); world.addPluginChunkTicket((int) (k >> 32), (int) k, plugin); }
            preload(in, list, end, then);
        }));
    }

    // ================= entrada =================
    private void prepareEntry(DungeonInstance in, Callback cb) {
        if (in.state == DungeonInstance.State.CLEANING) return;
        List<Player> ps = in.allOnline();
        if (ps.isEmpty()) { abortBuild(in); cb.failed(plugin.lang().plain("instance.offline")); return; }
        boolean isolate = plugin.cfg().main().getBoolean("session.isolate-inventory", false) && !in.edit;
        AtomicInteger left = new AtomicInteger(ps.size());
        AtomicBoolean fail = new AtomicBoolean();
        for (Player p : ps) {
            prepare(p, in, isolate, ok -> {
                if (!ok) fail.set(true);
                if (left.decrementAndGet() == 0) afterPrepared(in, cb, fail.get(), isolate);
            });
        }
    }

    private void prepare(Player p, DungeonInstance in, boolean isolate, Consumer<Boolean> done) {
        plugin.sessions().hasSnapshot(p.getUniqueId()).whenComplete((has, err) -> plugin.sync(() -> {
            if (!p.isOnline()) { done.accept(false); return; }
            Runnable cap = () -> plugin.sessions().capture(p, in.id, isolate).whenComplete((ok, e2) -> plugin.sync(() -> done.accept(Boolean.TRUE.equals(ok))));
            if (Boolean.TRUE.equals(has)) plugin.sessions().restore(p, r -> cap.run());
            else cap.run();
        }));
    }

    private void afterPrepared(DungeonInstance in, Callback cb, boolean fail, boolean isolate) {
        if (in.state == DungeonInstance.State.CLEANING) return;
        if (fail) { rollback(in); cb.failed(plugin.lang().plain("instance.session-error")); return; }
        DungeonDefinition def = in.def;
        if (!in.edit) {
            List<Runnable> undo = new ArrayList<>();
            boolean ok = true;
            for (Player p : in.allOnline()) {
                boolean leader = in.party == null || p.getUniqueId().equals(in.party.leader);
                if (def.keyId != null && !def.keyId.isEmpty() && (def.keyMode.equals("EACH") || leader)) {
                    if (plugin.keys().consume(p, def.keyId, def.id)) undo.add(() -> plugin.keys().refund(p, def.keyId)); else ok = false;
                }
                if (ok && def.cost > 0 && plugin.economy().available() && (def.costMode.equals("EACH") || leader)) {
                    if (plugin.economy().withdraw(p, def.cost)) undo.add(() -> plugin.economy().deposit(p.getUniqueId(), def.cost)); else ok = false;
                }
                if (!ok) break;
            }
            if (!ok) { undo.forEach(Runnable::run); rollback(in); cb.failed(plugin.lang().plain("instance.charge-failed")); return; }
        }
        RoomRuntime first = in.main.get(0);
        Location spawn = first.spawn(world);
        GameMode gm = GameMode.ADVENTURE;
        try { gm = GameMode.valueOf(plugin.cfg().main().getString("session.game-mode", "ADVENTURE").toUpperCase(Locale.ROOT)); } catch (Exception ignored) {}
        if (in.edit) gm = GameMode.CREATIVE;
        for (Player p : in.allOnline()) {
            if (isolate) { p.getInventory().clear(); p.setLevel(0); p.setExp(0); for (var e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType()); }
            plugin.protection().internalGameMode(p, gm);
            p.setAllowFlight(in.edit);
            p.setHealth(Compat.maxHealth(p));
            p.setFoodLevel(20);
            plugin.sessions().teleport(p, spawn);
        }
        in.state = DungeonInstance.State.RUNNING;
        in.startedAt = System.currentTimeMillis();
        if (def.timeLimitSeconds > 0 && !in.edit) {
            in.infoBar = BossBar.bossBar(Text.mm("<yellow>" + Text.formatTime(def.timeLimitSeconds * 1000L)), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
            for (Player p : in.allOnline()) p.showBossBar(in.infoBar);
        }
        Bukkit.getPluginManager().callEvent(new DungeonEvents.Start(in.id, def.id, in.diff.id(), new ArrayList<>(in.active)));
        broadcast(in, in.edit ? "editor.preview-ready" : "instance.entered", "dungeon", def.display, "difficulty", in.diff.display());
        cb.started(in);
    }

    private void rollback(DungeonInstance in) {
        for (Player p : in.allOnline()) {
            byPlayer.remove(p.getUniqueId());
            plugin.sessions().restore(p, r -> { if (!r) plugin.sessions().teleport(p, Bukkit.getWorlds().get(0).getSpawnLocation()); });
        }
        abortBuild(in);
    }

    private void abortBuild(DungeonInstance in) {
        for (UUID u : in.participants) byPlayer.remove(u);
        in.active.clear();
        if (in.party != null) plugin.party().dungeonEnded(in.party);
        endInstance(in);
    }

    // ================= bucle de juego =================
    private void tickAll() {
        for (DungeonInstance in : new ArrayList<>(instances.values())) {
            try { tick(in); }
            catch (Throwable t) { plugin.getLogger().log(java.util.logging.Level.WARNING, "Error en instancia " + in.id, t); }
        }
    }

    private void tick(DungeonInstance in) {
        DungeonInstance.State st = in.state;
        if (st == DungeonInstance.State.CLEANING || st == DungeonInstance.State.BUILDING) return;
        long now = System.currentTimeMillis();
        long grace = plugin.cfg().main().getLong("session.disconnect-grace-seconds", 120) * 1000L;
        for (UUID u : new ArrayList<>(in.active)) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) {
                Long since = in.offlineSince.putIfAbsent(u, now);
                if (since != null && now - since > grace) dropOffline(in, u);
            } else in.offlineSince.remove(u);
        }
        if (in.active.isEmpty()) { endInstance(in); return; }
        if (in.edit || st != DungeonInstance.State.RUNNING) return;

        if (in.def.timeLimitSeconds > 0) {
            long left = in.def.timeLimitSeconds * 1000L - (now - in.startedAt);
            if (in.infoBar != null) {
                in.infoBar.name(Text.mm("<yellow>⌛ " + Text.formatTime(Math.max(0, left))));
                in.infoBar.progress((float) Math.max(0, Math.min(1, left / (in.def.timeLimitSeconds * 1000.0))));
            }
            if (left <= 0) { fail(in, "timeout"); return; }
        }
        for (Player p : in.alivePlayers()) {
            if (p.getLocation().getY() < in.origin.getBlockY() - 20) {
                p.setFallDistance(0);
                plugin.sessions().teleport(p, in.checkpoint);
            }
        }
        RoomRuntime rr = in.currentRoom();
        if (rr == null) return;
        if (rr.state == RoomRuntime.State.IDLE) {
            for (Player p : in.alivePlayers()) if (rr.contains(p.getLocation())) { activate(in, rr); break; }
        } else if (rr.state == RoomRuntime.State.ACTIVE) {
            updateRoom(in, rr, now);
        }
        if (in.boss != null) in.boss.tick();
    }

    private void dropOffline(DungeonInstance in, UUID u) {
        in.active.remove(u);
        byPlayer.remove(u);
        in.offlineSince.remove(u);
        in.dead.remove(u);
        plugin.getLogger().info("Jugador " + u + " expulsado de la instancia " + in.id + " por desconexión; se restaurará al reconectar");
    }

    private void activate(DungeonInstance in, RoomRuntime rr) {
        rr.state = RoomRuntime.State.ACTIVE;
        rr.activatedAt = System.currentTimeMillis();
        rr.lastSpawnAt = rr.activatedAt;
        switch (rr.def.objective()) {
            case NONE -> clear(in, rr);
            case KILL_ALL -> {
                if (rr.def.mobs().isEmpty()) { clear(in, rr); return; }
                for (MobSpec m : rr.def.mobs()) plugin.mobs().spawn(in, rr, m, 1.0);
                broadcast(in, "room.combat");
            }
            case WAVES, ENDLESS -> { rr.wave = 0; spawnWave(in, rr); }
            case SURVIVE -> {
                for (MobSpec m : rr.def.mobs()) plugin.mobs().spawn(in, rr, m, 1.0);
                broadcast(in, "room.survive", "seconds", rr.def.surviveSeconds());
            }
            case TRIGGERS -> broadcast(in, "room.puzzle", "count", rr.def.triggers().size());
            case BOSS -> {
                in.boss = plugin.bosses().start(in, rr);
                if (in.boss == null) { broadcast(in, "room.boss-missing"); clear(in, rr); }
            }
        }
    }

    private List<Wave> waves(RoomRuntime rr) {
        return rr.def.waves().isEmpty() ? List.of(new Wave(rr.def.mobs(), 3)) : rr.def.waves();
    }

    private void spawnWave(DungeonInstance in, RoomRuntime rr) {
        List<Wave> w = waves(rr);
        int idx = Math.min(rr.wave, w.size() - 1);
        double scale = rr.def.objective() == Objective.ENDLESS ? 1 + 0.15 * rr.wave : (rr.wave >= w.size() ? 1 + 0.15 * (rr.wave - w.size() + 1) : 1);
        for (MobSpec m : w.get(idx).mobs()) plugin.mobs().spawn(in, rr, m, scale);
        broadcast(in, "room.wave", "wave", rr.wave + 1);
    }

    private void updateRoom(DungeonInstance in, RoomRuntime rr, long now) {
        Objective obj = rr.def.objective();
        if (obj != Objective.BOSS) rr.mobs.removeIf(u -> { Entity e = Bukkit.getEntity(u); return e == null || !e.isValid() || e.isDead(); });
        switch (obj) {
            case KILL_ALL -> { if (rr.mobs.isEmpty()) clear(in, rr); }
            case WAVES, ENDLESS -> {
                if (!rr.mobs.isEmpty()) return;
                int total = waves(rr).size() + in.diff.extraWaves();
                if (rr.nextWaveAt == 0) {
                    rr.wavesCleared++;
                    in.wavesCleared++;
                    if (obj == Objective.ENDLESS) rewardWave(in, rr.wave);
                    if (obj == Objective.WAVES && rr.wave + 1 >= total) { clear(in, rr); return; }
                    List<Wave> w = waves(rr);
                    rr.nextWaveAt = now + w.get(Math.min(rr.wave, w.size() - 1)).delay() * 1000L;
                } else if (now >= rr.nextWaveAt) {
                    rr.wave++;
                    rr.nextWaveAt = 0;
                    spawnWave(in, rr);
                }
            }
            case SURVIVE -> {
                if (now - rr.activatedAt >= rr.def.surviveSeconds() * 1000L) {
                    for (UUID u : new ArrayList<>(rr.mobs)) { Entity e = Bukkit.getEntity(u); if (e != null) e.remove(); }
                    rr.mobs.clear();
                    clear(in, rr);
                } else if (now - rr.lastSpawnAt >= rr.def.surviveInterval() * 1000L) {
                    rr.lastSpawnAt = now;
                    for (MobSpec m : rr.def.mobs()) plugin.mobs().spawn(in, rr, m, 1.0);
                }
            }
            case TRIGGERS -> { if (rr.triggersHit.size() >= rr.def.triggers().size()) clear(in, rr); }
            default -> {}
        }
    }

    private void rewardWave(DungeonInstance in, int wave) {
        String table = in.def.rewardTable("wave");
        if (table == null) return;
        for (Player p : in.alivePlayers())
            plugin.rewards().grant(p.getUniqueId(), in.id + ":" + p.getUniqueId() + ":wave:" + wave, "wave", plugin.rewards().roll(table, in.diff.reward()));
    }

    private void fill(Box b, Material m) {
        for (int x = b.x1(); x <= b.x2(); x++) for (int y = b.y1(); y <= b.y2(); y++) for (int z = b.z1(); z <= b.z2(); z++) world.getBlockAt(x, y, z).setType(m, false);
    }

    private void clear(DungeonInstance in, RoomRuntime rr) {
        if (rr.state == RoomRuntime.State.CLEARED) return;
        rr.state = RoomRuntime.State.CLEARED;
        if (rr.doorBox != null) { fill(rr.doorBox, Material.AIR); Compat.sound(world, rr.doorBox.x1() == 0 ? in.origin : new Location(world, rr.doorBox.x1(), rr.doorBox.y1(), rr.doorBox.z1()), "block.iron_door.open", 1f, 1f); }
        Bukkit.getPluginManager().callEvent(new DungeonEvents.RoomCleared(in.id, in.def.id, rr.def.id()));
        if (rr.def.objective() != Objective.NONE) broadcast(in, "room.cleared");
        if (rr.def.checkpoint()) { in.checkpoint = rr.spawn(world); broadcast(in, "room.checkpoint"); }
        if (in.def.death.reviveOnClear()) reviveAll(in);
        if (rr.secret) return;
        if (in.current >= in.main.size() - 1) complete(in);
        else in.current++;
    }

    // ================= finales =================
    private void complete(DungeonInstance in) {
        if (in.state != DungeonInstance.State.RUNNING) return;
        in.state = DungeonInstance.State.COMPLETED;
        in.endedAt = System.currentTimeMillis();
        long time = in.endedAt - in.startedAt;
        List<UUID> who = new ArrayList<>(in.active);
        Bukkit.getPluginManager().callEvent(new DungeonEvents.Complete(in.id, in.def.id, time, who));
        StringBuilder names = new StringBuilder();
        for (UUID u : who) {
            int deaths = in.deaths.getOrDefault(u, 0);
            plugin.stats().recordCompletion(u, in.def.id, time, in.wavesCleared);
            plugin.progression().questEvent(u, "COMPLETE_DUNGEON", in.def.id, 1);
            plugin.progression().onComplete(u, in.def.id, time, deaths);
            Player p = Bukkit.getPlayer(u);
            if (names.length() > 0) names.append(", ");
            names.append(p != null ? p.getName() : String.valueOf(Bukkit.getOfflinePlayer(u).getName()));
            giveTable(in, u, "completion", "completion", false);
            if (deaths == 0) giveTable(in, u, "no-death", "nodeath", false);
        }
        String group = in.def.rewardTable("group");
        if (group != null) {
            List<String> lines = plugin.rewards().roll(group, in.diff.reward());
            for (UUID u : who) plugin.rewards().grant(u, in.id + ":" + u + ":group", "group", lines);
        }
        if (who.size() > 1 || in.party != null) plugin.stats().recordPartyRecord(in.def.id, names.toString(), time);
        for (Player p : in.allOnline()) {
            p.showTitle(Title.title(plugin.lang().component("instance.completed-title"), plugin.lang().component("instance.completed-sub", "time", Text.formatTime(time))));
            plugin.lang().send(p, "instance.exit-soon", "seconds", plugin.cfg().main().getInt("instances.exit-delay-seconds", 20));
        }
        scheduleExit(in, plugin.cfg().main().getInt("instances.exit-delay-seconds", 20) * 20L);
    }

    private void giveTable(DungeonInstance in, UUID u, String key, String suffix, boolean unused) {
        String table = in.def.rewardTable(key);
        if (table == null) return;
        List<String> lines = plugin.rewards().roll(table, in.diff.reward());
        plugin.rewards().grant(u, in.id + ":" + u + ":" + suffix, key, lines);
        Player p = Bukkit.getPlayer(u);
        if (p != null && !lines.isEmpty()) plugin.lang().send(p, "reward.pending", "rewards", plugin.rewards().describe(lines));
    }

    public void fail(DungeonInstance in, String reason) {
        if (in.state != DungeonInstance.State.RUNNING) return;
        boolean endless = in.main.stream().anyMatch(r -> r.def.objective() == Objective.ENDLESS);
        in.endedAt = System.currentTimeMillis();
        long time = in.endedAt - in.startedAt;
        if (endless && in.wavesCleared > 0) {
            in.state = DungeonInstance.State.COMPLETED;
            for (UUID u : new ArrayList<>(in.active)) {
                plugin.stats().recordCompletion(u, in.def.id, 0, in.wavesCleared);
                plugin.progression().questEvent(u, "COMPLETE_DUNGEON", in.def.id, 1);
                giveTable(in, u, "completion", "completion", false);
            }
            for (Player p : in.allOnline()) plugin.lang().send(p, "instance.endless-end", "waves", in.wavesCleared);
            scheduleExit(in, 160L);
            return;
        }
        in.state = DungeonInstance.State.FAILED;
        Bukkit.getPluginManager().callEvent(new DungeonEvents.Fail(in.id, in.def.id, reason));
        for (UUID u : in.active) plugin.stats().recordFailure(u, in.def.id, in.wavesCleared);
        for (Player p : in.allOnline()) {
            p.showTitle(Title.title(plugin.lang().component("instance.failed-title"), plugin.lang().component("instance.failed-reason." + reason)));
        }
        scheduleExit(in, 160L);
    }

    private void scheduleExit(DungeonInstance in, long ticks) {
        if (in.scheduledExit) return;
        in.scheduledExit = true;
        in.exitTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Player p : in.allOnline()) exitPlayer(p, true);
            if (in.active.isEmpty()) endInstance(in);
        }, ticks);
    }

    /** Administrativo / API: detiene la instancia y devuelve a todos los jugadores. */
    public boolean stop(String id, String reason) {
        DungeonInstance in = instances.get(id);
        if (in == null) return false;
        if (in.state == DungeonInstance.State.RUNNING && !in.edit) {
            in.state = DungeonInstance.State.FAILED;
            Bukkit.getPluginManager().callEvent(new DungeonEvents.Fail(in.id, in.def.id, reason));
        }
        for (UUID u : new ArrayList<>(in.active)) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) exitPlayer(p, true); else dropOffline(in, u);
        }
        endInstance(in);
        return true;
    }

    public void exitPlayer(Player p, boolean notify) {
        UUID id = p.getUniqueId();
        DungeonInstance in = byPlayer.remove(id);
        if (in == null) return;
        in.active.remove(id);
        in.dead.remove(id);
        if (in.boss != null) p.hideBossBar(bossBarOf(in));
        if (in.infoBar != null) p.hideBossBar(in.infoBar);
        p.clearTitle();
        p.setFireTicks(0);
        plugin.sessions().restore(p, ok -> {
            if (!ok) {
                plugin.protection().internalGameMode(p, GameMode.SURVIVAL);
                plugin.sessions().teleport(p, Bukkit.getWorlds().get(0).getSpawnLocation());
            }
            plugin.rewards().deliverPending(p);
            if (notify) plugin.lang().send(p, "instance.left");
        });
        if (in.active.isEmpty()) endInstance(in);
    }

    private BossBar bossBarOf(DungeonInstance in) {
        return in.boss == null ? in.infoBar : in.boss.bar();
    }

    private void endInstance(DungeonInstance in) {
        if (in.state == DungeonInstance.State.CLEANING) return;
        if (in.state == DungeonInstance.State.RUNNING && !in.edit) {
            in.state = DungeonInstance.State.FAILED;
            Bukkit.getPluginManager().callEvent(new DungeonEvents.Fail(in.id, in.def.id, "abandoned"));
        }
        in.state = DungeonInstance.State.CLEANING;
        if (in.exitTask != null) in.exitTask.cancel();
        for (UUID u : in.participants) byPlayer.remove(u, in);
        for (UUID u : in.entities) { Entity e = Bukkit.getEntity(u); if (e != null) e.remove(); byEntity.remove(u); }
        if (in.boss != null) { in.boss.end(); in.boss = null; }
        if (in.party != null) plugin.party().dungeonEnded(in.party);
        // elimina entidades sueltas de la región (objetos, proyectiles...)
        int half = plugin.cfg().main().getInt("instances.slot-spacing", 512) / 2;
        for (Entity e : world.getEntities()) {
            if (e instanceof Player) continue;
            if (Math.abs(e.getLocation().getBlockZ() - in.origin.getBlockZ()) < half) e.remove();
        }
        int budget = plugin.cfg().main().getInt("instances.blocks-per-tick", 4000);
        Runnable fin = () -> {
            for (long k : in.chunks) world.removePluginChunkTicket((int) (k >> 32), (int) k, plugin);
            for (long k : in.chunks) { try { world.unloadChunkRequest((int) (k >> 32), (int) k); } catch (Throwable ignored) {} }
            slots.clear(in.slot);
            instances.remove(in.id);
        };
        if (in.placed.isEmpty()) fin.run();
        else new BlockJob(world, in.placed, budget, true, fin).runTaskTimer(plugin, 1L, 1L);
    }

    // ================= eventos =================
    public void handleEntityDeath(LivingEntity e, EntityDeathEvent ev) {
        DungeonInstance in = byEntity.remove(e.getUniqueId());
        if (in == null) return;
        ev.getDrops().clear();
        ev.setDroppedExp(0);
        in.entities.remove(e.getUniqueId());
        for (RoomRuntime rr : in.allRooms()) rr.mobs.remove(e.getUniqueId());
        Player k = e.getKiller();
        if (k != null && in.active.contains(k.getUniqueId())) plugin.progression().questEvent(k.getUniqueId(), "KILL_MOBS", in.def.id, 1);
        if (in.boss != null && in.boss.entity.getUniqueId().equals(e.getUniqueId())) bossDefeated(in);
    }

    private void bossDefeated(DungeonInstance in) {
        var bf = in.boss;
        in.boss = null;
        bf.end();
        bf.announceDeath();
        Bukkit.getPluginManager().callEvent(new DungeonEvents.BossDefeated(in.id, in.def.id, bf.bossId));
        var cfg = bf.config();
        String indTable = cfg.getString("rewards.individual"), grpTable = cfg.getString("rewards.group");
        List<String> groupLines = grpTable == null ? List.of() : plugin.rewards().roll(grpTable, in.diff.reward());
        for (UUID u : new ArrayList<>(in.active)) {
            plugin.stats().recordBossKill(u, in.def.id, bf.bossId);
            plugin.progression().questEvent(u, "KILL_BOSS", in.def.id, 1);
            plugin.progression().onBossKill(u, bf.bossId);
            if (indTable != null) plugin.rewards().grant(u, in.id + ":" + u + ":boss:" + bf.bossId, "boss", plugin.rewards().roll(indTable, in.diff.reward()));
            if (!groupLines.isEmpty()) plugin.rewards().grant(u, in.id + ":" + u + ":bossgroup:" + bf.bossId, "boss-group", groupLines);
        }
        for (RoomRuntime rr : in.main) if (rr.def.objective() == Objective.BOSS && rr.state == RoomRuntime.State.ACTIVE) clear(in, rr);
    }

    /** Interacciones con cofres virtuales, placas/palancas de puzzle y disparadores secretos. true = cancelar el evento. */
    public boolean handleInteract(Player p, Block b, boolean physical) {
        DungeonInstance in = byPlayer.get(p.getUniqueId());
        if (in == null || in.state == DungeonInstance.State.CLEANING || in.dead.contains(p.getUniqueId())) return false;
        Location l = b.getLocation();
        for (RoomRuntime rr : in.allRooms()) {
            if (!rr.contains(l)) continue;
            int lx = l.getBlockX() - rr.minX, ly = l.getBlockY() - rr.minY, lz = l.getBlockZ() - rr.minZ;
            if (!physical) for (ChestSpec c : rr.def.chests()) if (c.x() == lx && c.y() == ly && c.z() == lz) { openChest(in, p, rr, c); return true; }
            if (rr.state == RoomRuntime.State.ACTIVE || in.edit)
                for (int[] t : rr.def.triggers()) if (t[0] == lx && t[1] == ly && t[2] == lz) {
                    long key = ((long) lx << 40) ^ ((long) ly << 20) ^ lz;
                    if (rr.triggersHit.add(key)) {
                        broadcast(in, "room.puzzle-progress", "done", rr.triggersHit.size(), "total", rr.def.triggers().size());
                        Compat.sound(world, l, "block.note_block.chime", 1f, 1.4f);
                    }
                    return !physical;
                }
            int[] st = rr.def.secretTrigger();
            if (!physical && st != null && st[0] == lx && st[1] == ly && st[2] == lz && !rr.secretOpened && rr.secretWall != null) {
                rr.secretOpened = true;
                fill(rr.secretWall, Material.AIR);
                in.secretFound = true;
                plugin.progression().onSecret(p.getUniqueId());
                broadcast(in, "room.secret-found");
                Compat.sound(world, l, "block.stone.break", 1f, 0.6f);
                return true;
            }
        }
        return false;
    }

    private void openChest(DungeonInstance in, Player p, RoomRuntime rr, ChestSpec c) {
        String key = p.getUniqueId() + ":" + rr.def.id() + ":" + c.id();
        if (!in.openedChests.add(key)) { plugin.lang().send(p, "chest.already"); return; }
        String table = c.table() == null || c.table().equals("null") ? in.def.rewardTable("chest-default") : c.table();
        List<String> lines = plugin.rewards().roll(table, in.diff.reward());
        plugin.rewards().grant(p.getUniqueId(), in.id + ":" + p.getUniqueId() + ":chest:" + rr.def.id() + ":" + c.id(), "chest", lines);
        plugin.lang().send(p, lines.isEmpty() ? "chest.empty" : "chest.opened", "rewards", plugin.rewards().describe(lines));
        Compat.particle(world, "happy_villager", p.getLocation().add(0, 1, 0), 15, 0.5);
        Compat.sound(world, p.getLocation(), "block.chest.open", 1f, 1f);
    }

    /** Un administrador observa la instancia en modo espectador (no se vuelve participante). */
    public void adminTeleport(Player p, DungeonInstance in) {
        plugin.protection().internalGameMode(p, GameMode.SPECTATOR);
        plugin.sessions().teleport(p, in.checkpoint != null ? in.checkpoint : in.origin);
    }

    // ================= muerte y revivir =================
    public void handleDeath(Player p, DungeonInstance in) {
        UUID id = p.getUniqueId();
        in.deaths.merge(id, 1, Integer::sum);
        plugin.stats().recordDeath(id, in.def.id);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setHealth(Compat.maxHealth(p));
        p.setFoodLevel(20);
        for (var e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        DeathSettings ds = in.def.death;
        boolean spectate = false;
        if (ds.mode().equals("SPECTATOR")) spectate = true;
        else if (ds.mode().equals("LIVES")) {
            int remaining = in.lives.merge(id, -1, Integer::sum);
            if (remaining <= 0) spectate = true; else plugin.lang().send(p, "death.lives-left", "lives", remaining);
        } else {
            if (ds.xpPenaltyPercent() > 0) p.giveExp(-(int) (p.getTotalExperience() * ds.xpPenaltyPercent() / 100.0));
            if (ds.moneyPenalty() > 0) plugin.economy().withdraw(p, ds.moneyPenalty());
        }
        Compat.sound(world, p.getLocation(), "entity.player.death", 1f, 1f);
        if (spectate) {
            in.dead.add(id);
            plugin.protection().internalGameMode(p, GameMode.SPECTATOR);
            plugin.lang().send(p, "death.spectator");
            broadcast(in, "death.player-down", "player", p.getName());
            if (in.alivePlayers().isEmpty()) fail(in, "wipe");
        } else {
            Location to = ds.respawnAtCheckpoint() && in.checkpoint != null ? in.checkpoint : (in.currentRoom() != null ? in.currentRoom().spawn(world) : in.checkpoint);
            plugin.sessions().teleport(p, to);
            p.setNoDamageTicks(40);
            plugin.lang().send(p, "death.respawn");
        }
    }

    public boolean revive(DungeonInstance in, Player target) {
        UUID id = target.getUniqueId();
        if (!in.dead.remove(id)) return false;
        GameMode gm = GameMode.ADVENTURE;
        try { gm = GameMode.valueOf(plugin.cfg().main().getString("session.game-mode", "ADVENTURE").toUpperCase(Locale.ROOT)); } catch (Exception ignored) {}
        plugin.protection().internalGameMode(target, gm);
        in.lives.put(id, Math.max(1, in.def.death.lives()));
        target.setHealth(Compat.maxHealth(target));
        plugin.sessions().teleport(target, in.checkpoint);
        plugin.lang().send(target, "death.revived");
        return true;
    }

    private void reviveAll(DungeonInstance in) {
        for (UUID u : new ArrayList<>(in.dead)) { Player p = Bukkit.getPlayer(u); if (p != null) revive(in, p); }
    }

    /** /dungeon revive: un compañero vivo gasta el objeto de revivir configurado. */
    public void reviveCommand(Player reviver, Player target) {
        DungeonInstance in = byPlayer.get(reviver.getUniqueId());
        if (in == null || byPlayer.get(target.getUniqueId()) != in) { plugin.lang().send(reviver, "revive.not-same"); return; }
        if (in.dead.contains(reviver.getUniqueId())) return;
        DeathSettings ds = in.def.death;
        if (!ds.reviveItemEnabled()) { plugin.lang().send(reviver, "revive.disabled"); return; }
        Material m = Material.matchMaterial(ds.reviveItem());
        if (m == null || !reviver.getInventory().contains(m)) { plugin.lang().send(reviver, "revive.need-item", "item", ds.reviveItem()); return; }
        if (!in.dead.contains(target.getUniqueId())) { plugin.lang().send(reviver, "revive.not-dead", "player", target.getName()); return; }
        reviver.getInventory().removeItem(new ItemStack(m, 1));
        revive(in, target);
        broadcast(in, "revive.done", "player", target.getName(), "reviver", reviver.getName());
    }
}
