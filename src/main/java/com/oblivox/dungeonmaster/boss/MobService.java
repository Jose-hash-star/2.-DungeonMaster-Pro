package com.oblivox.dungeonmaster.boss;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.Specs.*;
import com.oblivox.dungeonmaster.instance.DungeonInstance;
import com.oblivox.dungeonmaster.instance.RoomRuntime;
import com.oblivox.dungeonmaster.util.Compat;
import com.oblivox.dungeonmaster.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/** Aparición de enemigos (vanilla o MythicMobs) con escalado de dificultad. */
public final class MobService {
    private final DungeonMasterPlugin plugin;
    private final Random rnd = new Random();
    private final NamespacedKey tag;

    public MobService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "dm_instance");
    }

    public NamespacedKey tag() { return tag; }

    /** Lista de entidades apareadas. scale: factor adicional de cantidad (oleadas infinitas). */
    public List<Entity> spawn(DungeonInstance in, RoomRuntime rr, MobSpec spec, double scale) {
        List<Entity> out = new ArrayList<>();
        int players = Math.max(1, in.activeCount());
        var d = in.diff;
        int n = (int) Math.max(1, Math.round(spec.count() * d.count() * (1 + d.perPlayerCount() * (players - 1)) * scale));
        for (int i = 0; i < n; i++) {
            Location loc = position(in, rr, spec, i);
            Entity e = spawnOne(spec.entity(), spec.mythic(), loc);
            if (e == null) continue;
            prepare(in, e, d.health() * (1 + d.perPlayerHealth() * (players - 1)), d.damage(), spec.name());
            if (spec.model() != null && plugin.integrations().modelEngine() != null) plugin.integrations().modelEngine().apply(e, spec.model());
            rr.mobs.add(e.getUniqueId());
            in.registerEntity(e.getUniqueId());
            out.add(e);
        }
        return out;
    }

    private Location position(DungeonInstance in, RoomRuntime rr, MobSpec spec, int i) {
        if (!spec.points().isEmpty()) {
            double[] p = spec.points().get(i % spec.points().size());
            return rr.abs(in.world(), p[0], p[1], p[2]);
        }
        int sx = rr.def.sx(), sz = rr.def.sz();
        return rr.abs(in.world(), 1.5 + rnd.nextDouble() * Math.max(1, sx - 2), 1, 1.5 + rnd.nextDouble() * Math.max(1, sz - 2));
    }

    public Entity spawnOne(String entity, String mythic, Location loc) {
        if (mythic != null && !mythic.isEmpty() && plugin.integrations().mythic() != null && plugin.integrations().mythic().exists(mythic)) {
            Entity e = plugin.integrations().mythic().spawn(mythic, loc);
            if (e != null) return e;
        }
        EntityType t = Compat.entityType(entity);
        if (t == null) { plugin.getLogger().warning("Tipo de entidad inválido: " + entity); return null; }
        try {
            return loc.getWorld().spawnEntity(loc, t);
        } catch (Throwable ex) {
            plugin.getLogger().warning("No se pudo crear " + entity + ": " + ex.getMessage());
            return null;
        }
    }

    public void prepare(DungeonInstance in, Entity e, double healthMult, double damageMult, String name) {
        e.setPersistent(false);
        e.getPersistentDataContainer().set(tag, PersistentDataType.STRING, in.id);
        if (e instanceof LivingEntity le) {
            le.setRemoveWhenFarAway(false);
            Compat.multiplyAttribute(le, "max_health", healthMult);
            Compat.fillHealth(le);
            Compat.multiplyAttribute(le, "attack_damage", damageMult);
        }
        if (name != null && !name.isEmpty()) { e.customName(Text.mm(name)); e.setCustomNameVisible(true); }
        if (e instanceof Mob m) {
            Player t = in.nearestAlive(e.getLocation());
            if (t != null) m.setTarget(t);
        }
    }

    public void engage(Entity e, DungeonInstance in) {
        if (e instanceof Warden w) {
            for (Player p : in.alivePlayers()) { try { w.setAnger(p, 80); } catch (Throwable ignored) {} }
        } else if (e instanceof Mob m) {
            Player t = in.nearestAlive(e.getLocation());
            if (t != null) m.setTarget(t);
        }
    }
}
