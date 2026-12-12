package com.oblivox.dungeonmaster.session;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Protección de sesión: guarda el estado original del jugador en BD (a prueba de caídas) antes de entrar
 * y lo restaura al salir o tras un reinicio. Nunca sobrescribe un snapshot existente con otro incompleto.
 */
public final class SessionService {
    private final DungeonMasterPlugin plugin;

    public SessionService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    // ---------- serialización ----------
    private byte[] serialize(Player p, boolean isolated) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream o = new DataOutputStream(bos)) {
            o.writeInt(1);
            o.writeBoolean(isolated);
            Location l = p.getLocation();
            o.writeUTF(l.getWorld().getName());
            o.writeDouble(l.getX()); o.writeDouble(l.getY()); o.writeDouble(l.getZ());
            o.writeFloat(l.getYaw()); o.writeFloat(l.getPitch());
            o.writeUTF(p.getGameMode().name());
            o.writeInt(p.getLevel()); o.writeFloat(p.getExp());
            o.writeDouble(p.getHealth()); o.writeInt(p.getFoodLevel()); o.writeFloat(p.getSaturation());
            o.writeBoolean(p.getAllowFlight()); o.writeBoolean(p.isFlying());
            byte[] inv = ItemStack.serializeItemsAsBytes(p.getInventory().getContents());
            o.writeInt(inv.length); o.write(inv);
            Collection<PotionEffect> effects = p.getActivePotionEffects();
            o.writeInt(effects.size());
            for (PotionEffect e : effects) {
                o.writeUTF(e.getType().getKey().toString());
                o.writeInt(e.getDuration()); o.writeInt(e.getAmplifier());
                o.writeBoolean(e.isAmbient()); o.writeBoolean(e.hasParticles()); o.writeBoolean(e.hasIcon());
            }
        }
        return bos.toByteArray();
    }

    private boolean apply(Player p, byte[] data) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            in.readInt();
            boolean isolated = in.readBoolean();
            String world = in.readUTF();
            double x = in.readDouble(), y = in.readDouble(), z = in.readDouble();
            float yaw = in.readFloat(), pitch = in.readFloat();
            GameMode gm = GameMode.valueOf(in.readUTF());
            int level = in.readInt(); float exp = in.readFloat();
            double health = in.readDouble(); int food = in.readInt(); float sat = in.readFloat();
            boolean allowFlight = in.readBoolean(), flying = in.readBoolean();
            byte[] inv = new byte[in.readInt()]; in.readFully(inv);
            int n = in.readInt();
            List<PotionEffect> effects = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                String key = in.readUTF(); int dur = in.readInt(), amp = in.readInt();
                boolean amb = in.readBoolean(), par = in.readBoolean(), ic = in.readBoolean();
                PotionEffectType t = Registry.POTION_EFFECT_TYPE.get(NamespacedKey.fromString(key));
                if (t != null) effects.add(new PotionEffect(t, dur, amp, amb, par, ic));
            }
            if (isolated) {
                p.getInventory().setContents(ItemStack.deserializeItemsFromBytes(inv));
                p.setLevel(level); p.setExp(exp);
                for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
                for (PotionEffect e : effects) p.addPotionEffect(e);
                p.setFoodLevel(food); p.setSaturation(sat);
                p.setHealth(Math.max(1, Math.min(health, Compat2.maxHealth(p))));
            }
            plugin.protection().internalGameMode(p, gm);
            p.setAllowFlight(allowFlight || gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR);
            p.setFlying(flying && p.getAllowFlight());
            World w = Bukkit.getWorld(world);
            Location target = w != null ? new Location(w, x, y, z, yaw, pitch) : fallbackLocation();
            teleport(p, target);
            return true;
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Snapshot de " + p.getName() + " corrupto; se envía al spawn", e);
            plugin.protection().internalGameMode(p, GameMode.SURVIVAL);
            teleport(p, fallbackLocation());
            return false;
        }
    }

    /** Evita importar utilidades en la clase por una sola llamada. */
    private static final class Compat2 {
        static double maxHealth(Player p) { return com.oblivox.dungeonmaster.util.Compat.maxHealth(p); }
    }

    private Location fallbackLocation() {
        return Bukkit.getWorlds().get(0).getSpawnLocation();
    }

    // ---------- API ----------
    public void teleport(Player p, Location loc) {
        plugin.protection().markTeleport(p.getUniqueId());
        p.teleportAsync(loc).whenComplete((ok, err) -> plugin.sync(() -> plugin.protection().unmarkTeleport(p.getUniqueId())));
    }

    public CompletableFuture<Boolean> hasSnapshot(UUID id) {
        return plugin.db().query("SELECT 1 FROM player_snapshot WHERE uuid=?", rs -> 1, id.toString()).thenApply(l -> !l.isEmpty());
    }

    /** Guarda el snapshot (no sobrescribe uno existente). Completa true cuando el estado quedó protegido en BD. */
    public CompletableFuture<Boolean> capture(Player p, String instanceId, boolean isolated) {
        byte[] data;
        try {
            data = serialize(p, isolated);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "No se pudo serializar el estado de " + p.getName(), e);
            return CompletableFuture.completedFuture(false);
        }
        String sql = plugin.db().insertIgnore() + " player_snapshot(uuid,data,created,instance) VALUES(?,?,?,?)";
        return plugin.db().update(sql, p.getUniqueId().toString(), data, System.currentTimeMillis(), instanceId)
                .thenApply(n -> true).exceptionally(t -> false);
    }

    /** Restaura y borra el snapshot. done(true) si había snapshot. Se invoca en el hilo principal. */
    public void restore(Player p, Consumer<Boolean> done) {
        plugin.db().query("SELECT data FROM player_snapshot WHERE uuid=?", rs -> rs.getBytes(1), p.getUniqueId().toString())
                .whenComplete((list, err) -> plugin.sync(() -> {
                    if (err != null || list == null || list.isEmpty()) { done.accept(false); return; }
                    apply(p, list.get(0));
                    plugin.db().update("DELETE FROM player_snapshot WHERE uuid=?", p.getUniqueId().toString());
                    done.accept(true);
                }));
    }

    /** Recuperación al conectar: si hay snapshot activo y el jugador no está en una instancia, se restaura. */
    public void recoverOnJoin(Player p) {
        if (plugin.instances().byPlayer(p.getUniqueId()) != null) return;
        hasSnapshot(p.getUniqueId()).whenComplete((has, err) -> plugin.sync(() -> {
            if (!p.isOnline() || plugin.instances().byPlayer(p.getUniqueId()) != null) return;
            if (Boolean.TRUE.equals(has)) {
                restore(p, ok -> {
                    if (ok) plugin.lang().send(p, "session.recovered");
                    plugin.rewards().deliverPending(p);
                });
            } else {
                plugin.rewards().deliverPending(p);
            }
        }));
    }
}
