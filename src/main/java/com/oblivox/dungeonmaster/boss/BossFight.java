package com.oblivox.dungeonmaster.boss;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.Specs.MobSpec;
import com.oblivox.dungeonmaster.instance.DungeonInstance;
import com.oblivox.dungeonmaster.instance.RoomRuntime;
import com.oblivox.dungeonmaster.util.Compat;
import com.oblivox.dungeonmaster.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

/** Estado de un combate contra jefe. tick() se llama cada 10 ticks. */
public final class BossFight {
    private final DungeonMasterPlugin plugin;
    private final DungeonInstance in;
    private final RoomRuntime room;
    public final String bossId;
    private final ConfigurationSection cfg;
    public final Entity entity;
    private final BossBar bar;
    private final List<ConfigurationSection> phases = new ArrayList<>();
    private final boolean[] phaseDone;
    private final long startMs = System.currentTimeMillis();
    private final long[] nextAbility;
    private final List<ConfigurationSection> abilities = new ArrayList<>();
    private boolean enraged;
    private final Random rnd = new Random();

    @SuppressWarnings("unchecked")
    BossFight(DungeonMasterPlugin plugin, DungeonInstance in, RoomRuntime room, String bossId, ConfigurationSection cfg, Entity e, String display) {
        this.plugin = plugin; this.in = in; this.room = room; this.bossId = bossId; this.cfg = cfg; this.entity = e;
        BossBar.Color color = BossBar.Color.PURPLE; BossBar.Overlay overlay = BossBar.Overlay.PROGRESS;
        try { color = BossBar.Color.valueOf(cfg.getString("bar.color", "PURPLE").toUpperCase(Locale.ROOT)); } catch (Exception ignored) {}
        try { overlay = BossBar.Overlay.valueOf(cfg.getString("bar.overlay", "PROGRESS").toUpperCase(Locale.ROOT)); } catch (Exception ignored) {}
        bar = BossBar.bossBar(Text.mm(display), 1f, color, overlay);
        for (Map<?, ?> m : cfg.getMapList("phases")) phases.add(toSection(m));
        for (Map<?, ?> m : cfg.getMapList("abilities")) abilities.add(toSection(m));
        phases.sort(Comparator.comparingDouble((ConfigurationSection s) -> -s.getDouble("at-health", 0)));
        phaseDone = new boolean[phases.size()];
        nextAbility = new long[abilities.size()];
        for (int i = 0; i < abilities.size(); i++) nextAbility[i] = startMs + abilities.get(i).getLong("interval", 15) * 1000L;
        for (Player p : in.alivePlayers()) p.showBossBar(bar);
        String ann = cfg.getString("announce-spawn");
        if (ann != null && !ann.isEmpty()) in.broadcastRaw(ann);
        Compat.sound(entity.getWorld(), entity.getLocation(), "entity.wither.spawn", 0.6f, 1.2f);
    }

    private static ConfigurationSection toSection(Map<?, ?> m) {
        org.bukkit.configuration.MemoryConfiguration mc = new org.bukkit.configuration.MemoryConfiguration();
        for (Map.Entry<?, ?> e : m.entrySet()) mc.set(String.valueOf(e.getKey()), e.getValue());
        return mc;
    }

    public void showTo(Player p) { p.showBossBar(bar); }

    public BossBar bar() { return bar; }

    public void tick() {
        if (!(entity instanceof LivingEntity le) || !entity.isValid()) return;
        double max = Compat.maxHealth(le);
        double ratio = Math.max(0, Math.min(1, le.getHealth() / Math.max(1, max)));
        bar.progress((float) ratio);
        for (Player p : in.alivePlayers()) p.showBossBar(bar);
        // fases
        for (int i = 0; i < phases.size(); i++) {
            if (!phaseDone[i] && ratio <= phases.get(i).getDouble("at-health", 0)) { phaseDone[i] = true; phase(le, phases.get(i)); }
        }
        // enfurecimiento
        ConfigurationSection en = cfg.getConfigurationSection("enrage");
        if (en != null && !enraged && System.currentTimeMillis() - startMs >= en.getLong("after-seconds", 600) * 1000L) {
            enraged = true;
            Compat.multiplyAttribute(le, "attack_damage", en.getDouble("damage-multiplier", 1.5));
            Compat.multiplyAttribute(le, "movement_speed", en.getDouble("speed-multiplier", 1.2));
            String msg = en.getString("message");
            if (msg != null) in.broadcastRaw(msg);
            Compat.sound(le.getWorld(), le.getLocation(), "entity.ender_dragon.growl", 1f, 0.8f);
        }
        // ataques especiales
        long now = System.currentTimeMillis();
        for (int i = 0; i < abilities.size(); i++) {
            ConfigurationSection a = abilities.get(i);
            if (now < nextAbility[i]) continue;
            nextAbility[i] = now + a.getLong("interval", 15) * 1000L;
            int minPhase = a.getInt("min-phase", 0);
            int phasesDone = 0;
            for (boolean b : phaseDone) if (b) phasesDone++;
            if (phasesDone < minPhase) continue;
            try { ability(le, a); } catch (Throwable t) { plugin.getLogger().warning("Habilidad de jefe falló: " + t); }
        }
    }

    private void phase(LivingEntity le, ConfigurationSection p) {
        String msg = p.getString("message");
        if (msg != null) {
            in.broadcastRaw(msg);
            for (Player pl : in.alivePlayers()) pl.showTitle(Title.title(net.kyori.adventure.text.Component.empty(), Text.mm(msg)));
        }
        double heal = p.getDouble("heal-percent", 0);
        if (heal > 0) le.setHealth(Math.min(Compat.maxHealth(le), le.getHealth() + Compat.maxHealth(le) * heal / 100.0));
        Compat.multiplyAttribute(le, "attack_damage", p.getDouble("damage-multiplier", 1.0));
        Compat.multiplyAttribute(le, "movement_speed", p.getDouble("speed-multiplier", 1.0));
        for (String ef : p.getStringList("effects")) {
            String[] f = ef.split(":");
            PotionEffectType t = Compat.effect(f[0]);
            if (t != null) le.addPotionEffect(new PotionEffect(t, 20 * 600, f.length > 1 ? Integer.parseInt(f[1]) : 0));
        }
        List<?> summons = p.getList("summon");
        if (summons != null) summon(summons);
        Compat.sound(le.getWorld(), le.getLocation(), "entity.wither.ambient", 1f, 0.7f);
    }

    private void summon(List<?> list) {
        for (Object o : list) if (o instanceof Map<?, ?> m) {
            String ent = m.get("entity") == null ? "ZOMBIE" : m.get("entity").toString();
            String my = m.get("mythic") == null ? null : m.get("mythic").toString();
            int c = m.get("count") instanceof Number n ? n.intValue() : 1;
            plugin.mobs().spawn(in, room, new MobSpec(ent, my, c, null, List.of(), null), 1.0);
        }
    }

    private void ability(LivingEntity le, ConfigurationSection a) {
        String type = a.getString("type", "SLAM").toUpperCase(Locale.ROOT);
        List<Player> targets = in.alivePlayers();
        if (targets.isEmpty()) return;
        double dmg = a.getDouble("damage", 6) * in.diff.damage();
        double radius = a.getDouble("radius", 6);
        Location bl = le.getLocation();
        switch (type) {
            case "SLAM" -> {
                Compat.particle(bl.getWorld(), "explosion", bl, 6, radius / 3);
                Compat.sound(bl.getWorld(), bl, "entity.generic.explode", 1f, 0.8f);
                for (Player p : targets) if (p.getLocation().distanceSquared(bl) <= radius * radius) {
                    p.damage(dmg, le);
                    p.setVelocity(p.getVelocity().add(new org.bukkit.util.Vector(0, 0.6, 0)));
                }
            }
            case "LIGHTNING" -> {
                Player t = targets.get(rnd.nextInt(targets.size()));
                t.getWorld().strikeLightningEffect(t.getLocation());
                t.damage(dmg, le);
            }
            case "TELEPORT" -> {
                Player t = targets.get(rnd.nextInt(targets.size()));
                le.teleport(t.getLocation().add(2, 0, 0));
                Compat.sound(le.getWorld(), le.getLocation(), "entity.enderman.teleport", 1f, 1f);
            }
            case "POTION" -> {
                PotionEffectType t = Compat.effect(a.getString("effect", "slowness"));
                if (t == null) return;
                for (Player p : targets) if (p.getLocation().distanceSquared(bl) <= radius * radius)
                    p.addPotionEffect(new PotionEffect(t, a.getInt("duration", 100), a.getInt("amplifier", 0)));
            }
            case "SUMMON" -> { List<?> l = a.getList("mobs"); if (l != null) summon(l); }
            default -> plugin.getLogger().warning("Tipo de habilidad desconocido: " + type);
        }
        String msg = a.getString("message");
        if (msg != null) in.broadcastRaw(msg);
    }

    public void end() {
        for (Player p : in.allOnline()) p.hideBossBar(bar);
    }

    public void announceDeath() {
        String ann = cfg.getString("announce-death");
        if (ann != null && !ann.isEmpty()) in.broadcastRaw(ann);
    }

    public ConfigurationSection config() { return cfg; }
}
