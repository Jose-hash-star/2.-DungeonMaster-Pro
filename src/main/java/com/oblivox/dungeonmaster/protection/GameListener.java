package com.oblivox.dungeonmaster.protection;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.instance.DungeonInstance;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.projectiles.ProjectileSource;

import java.util.Set;
import java.util.UUID;

/** Protecciones de jugador y combate, y puente de eventos hacia el gestor de instancias (eventos correctos de Paper). */
public final class GameListener implements Listener {
    private static final Set<String> HARMFUL = Set.of("poison", "instant_damage", "harming", "slowness", "weakness", "wither",
            "blindness", "hunger", "nausea", "levitation", "mining_fatigue", "darkness", "slow", "confusion", "harm");
    private final DungeonMasterPlugin plugin;

    public GameListener(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    /** Instancia activa del jugador (las protecciones empiezan cuando termina la construcción). */
    private DungeonInstance inst(Player p) {
        DungeonInstance in = plugin.instances().byPlayer(p.getUniqueId());
        return in == null || in.state == DungeonInstance.State.BUILDING ? null : in;
    }

    private boolean bypass(Player p) { return p.hasPermission(plugin.perm("bypass")); }

    // ---------- conexión ----------
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        plugin.progression().load(p);
        DungeonInstance in = inst(p);
        if (in != null) {
            in.offlineSince.remove(p.getUniqueId());
            if (in.boss != null) in.boss.showTo(p);
            if (in.infoBar != null) p.showBossBar(in.infoBar);
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> plugin.sessions().recoverOnJoin(p), 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        plugin.party().onQuit(p);
        plugin.progression().unload(p.getUniqueId());
    }

    // ---------- objetos ----------
    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        DungeonInstance in = inst(e.getPlayer());
        if (in != null && !in.profile.allows("drop-items")) { e.setCancelled(true); plugin.lang().send(e.getPlayer(), "protect.drop"); }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        DungeonInstance in = inst(p);
        if (in != null && !in.profile.allows("pickup-items")) e.setCancelled(true);
    }

    // ---------- movimiento ----------
    @EventHandler(ignoreCancelled = true)
    public void onFlight(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        DungeonInstance in = inst(p);
        if (in != null && e.isFlying() && !in.profile.allows("flight") && !bypass(p)) {
            e.setCancelled(true);
            p.setAllowFlight(false);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) {
        if (!(e.getEntity() instanceof Player p) || !e.isGliding()) return;
        DungeonInstance in = inst(p);
        if (in != null && !in.profile.allows("elytra") && !bypass(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        if (plugin.protection().isInternalTeleport(p.getUniqueId())) return;
        if (bypass(p)) return;
        DungeonInstance in = inst(p);
        var world = plugin.instances().world();
        if (in == null) {
            // nadie ajeno puede entrar al mundo de instancias
            if (world != null && e.getTo() != null && e.getTo().getWorld() == world) e.setCancelled(true);
            return;
        }
        PlayerTeleportEvent.TeleportCause c = e.getCause();
        if (c == PlayerTeleportEvent.TeleportCause.SPECTATE && in.dead.contains(p.getUniqueId())) return;
        boolean sameWorld = e.getTo() != null && e.getTo().getWorld() == world;
        if (c == PlayerTeleportEvent.TeleportCause.ENDER_PEARL) { if (!(in.profile.allows("ender-pearls") && sameWorld)) { e.setCancelled(true); plugin.lang().send(p, "protect.pearl"); } return; }
        if (c == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT) { if (!(in.profile.allows("chorus-fruit") && sameWorld)) e.setCancelled(true); return; }
        if (!in.profile.allows("external-teleport")) { e.setCancelled(true); plugin.lang().send(p, "protect.teleport"); }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent e) {
        Player p = e.getPlayer();
        if (plugin.protection().isInternalGameMode(p.getUniqueId()) || bypass(p)) return;
        DungeonInstance in = inst(p);
        if (in != null && !in.profile.allows("gamemode-change")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        DungeonInstance in = inst(e.getPlayer());
        if (in != null && !in.profile.allows("portals") && !bypass(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent e) {
        if (plugin.instances().world() != null && e.getEntity().getWorld() == plugin.instances().world()) e.setCancelled(true);
    }

    // ---------- bloques ----------
    private boolean blockDenied(Player p, String flag) {
        var world = plugin.instances().world();
        if (world == null || p.getWorld() != world || bypass(p)) return false;
        DungeonInstance in = inst(p);
        return in == null || !in.profile.allows(flag);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) { if (blockDenied(e.getPlayer(), "block-break")) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) { if (blockDenied(e.getPlayer(), "block-place")) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (plugin.instances().world() != null && e.getLocation().getWorld() == plugin.instances().world()) e.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (plugin.instances().world() != null && e.getBlock().getWorld() == plugin.instances().world()) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        if (b == null) return;
        if (e.getAction() == Action.PHYSICAL) {
            if (plugin.instances().handleInteract(p, b, true)) e.setCancelled(true);
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        DungeonInstance in = inst(p);
        if (in != null) {
            if (plugin.instances().handleInteract(p, b, false)) { e.setCancelled(true); return; }
            if (!in.profile.allows("chest-interact") && !bypass(p) && b.getState() instanceof Container) e.setCancelled(true);
            return;
        }
        if (plugin.keys().lootChestAt(b.getLocation()) != null) {
            e.setCancelled(true);
            plugin.keys().openLootChest(p, b.getLocation());
        }
    }

    // ---------- comandos ----------
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        DungeonInstance in = inst(p);
        if (in == null) return;
        if (!plugin.protection().commandAllowed(p, in.profile, e.getMessage())) {
            e.setCancelled(true);
            plugin.lang().send(p, "protect.command");
        }
    }

    // ---------- combate ----------
    private Player shooterOf(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr) { ProjectileSource s = pr.getShooter(); return s instanceof Player p ? p : null; }
        if (damager instanceof Tameable t && t.getOwner() instanceof Player p) return p;
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) return p;
        if (damager instanceof AreaEffectCloud c && c.getSource() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        DungeonInstance vi = inst(victim);
        if (vi == null) return;
        Player attacker = shooterOf(e.getDamager());
        if (attacker == null || attacker.equals(victim)) return;
        DungeonInstance ai = inst(attacker);
        if (ai != vi) { if (!bypass(attacker)) e.setCancelled(true); return; } // interferencia externa
        if (!vi.profile.allows("friendly-fire")) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        DungeonInstance in = inst(p);
        if (in == null) return;
        if (in.edit || in.state != DungeonInstance.State.RUNNING || in.dead.contains(p.getUniqueId())) { e.setCancelled(true); return; }
        if (p.getHealth() - e.getFinalDamage() <= 0) {
            e.setCancelled(true);
            plugin.instances().handleDeath(p, in);
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        DungeonInstance in = inst(p);
        if (in == null) return;
        e.setKeepInventory(true); e.setKeepLevel(true); e.getDrops().clear(); e.setDroppedExp(0);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        DungeonInstance in = inst(e.getPlayer());
        if (in != null && in.checkpoint != null) e.setRespawnLocation(in.checkpoint);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPotion(PotionSplashEvent e) {
        if (!(e.getPotion().getShooter() instanceof Player shooter)) return;
        DungeonInstance si = inst(shooter);
        if (si == null || si.profile.allows("friendly-fire")) return;
        boolean harmful = e.getPotion().getEffects().stream().anyMatch(x -> HARMFUL.contains(x.getType().getKey().getKey()));
        if (!harmful) return;
        for (LivingEntity le : e.getAffectedEntities()) if (le instanceof Player v && inst(v) == si) e.setIntensity(le, 0);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent e) {
        if (!(e.getEntity().getSource() instanceof Player shooter)) return;
        DungeonInstance si = inst(shooter);
        if (si == null || si.profile.allows("friendly-fire")) return;
        boolean harmful = e.getEntity().getCustomEffects().stream().anyMatch(x -> HARMFUL.contains(x.getType().getKey().getKey()));
        try {
            var base = e.getEntity().getBasePotionType();
            if (base != null) harmful |= base.getPotionEffects().stream().anyMatch(x -> HARMFUL.contains(x.getType().getKey().getKey()));
        } catch (Throwable ignored) {}
        if (harmful) e.getAffectedEntities().removeIf(le -> le instanceof Player v && inst(v) == si);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPush(EntityPushedByEntityAttackEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        DungeonInstance vi = inst(victim);
        if (vi == null || vi.profile.allows("friendly-fire")) return;
        Player pusher = shooterOf(e.getPushedBy());
        if (pusher != null && inst(pusher) == vi) e.setCancelled(true);
    }

    // ---------- muerte de enemigos ----------
    @EventHandler(priority = EventPriority.HIGH)
    public void onMobDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Player) return;
        plugin.instances().handleEntityDeath(e.getEntity(), e);
    }
}
