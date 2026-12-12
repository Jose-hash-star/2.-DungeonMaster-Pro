package com.oblivox.dungeonmaster.boss;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.Specs.MobSpec;
import com.oblivox.dungeonmaster.instance.DungeonInstance;
import com.oblivox.dungeonmaster.instance.RoomRuntime;
import com.oblivox.dungeonmaster.util.Compat;
import com.oblivox.dungeonmaster.util.Text;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;

import java.util.*;

/** Jefes: MythicMobs/vanilla/definiciones propias, fases por vida, enfurecimiento, ataques especiales y barra de vida. */
public final class BossService {
    private final DungeonMasterPlugin plugin;

    public BossService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public ConfigurationSection spec(String id) {
        return id == null ? null : plugin.cfg().get("bosses.yml").getConfigurationSection("bosses." + id);
    }

    public boolean exists(String id) { return spec(id) != null; }

    /** Crea el combate; devuelve null si no se pudo aparecer el jefe. */
    public BossFight start(DungeonInstance in, RoomRuntime rr) {
        String id = rr.def.boss();
        ConfigurationSection s = spec(id);
        if (s == null) { plugin.getLogger().warning("Jefe '" + id + "' no definido en bosses.yml (sala " + rr.def.id() + ")"); return null; }
        double[] bp = rr.def.bossPos() != null ? rr.def.bossPos() : new double[]{rr.def.sx() / 2.0 + 0.5, 1, rr.def.sz() / 2.0 + 0.5};
        Location loc = rr.abs(in.world(), bp[0], bp[1], bp[2]);
        String mythic = s.getString("mythic", "");
        boolean preferMythic = !"VANILLA".equalsIgnoreCase(s.getString("prefer", "MYTHIC"));
        Entity e = null;
        boolean fromMythic = false;
        if (preferMythic && !mythic.isEmpty() && plugin.integrations().mythic() != null && plugin.integrations().mythic().exists(mythic)) {
            e = plugin.integrations().mythic().spawn(mythic, loc);
            fromMythic = e != null;
        }
        if (e == null) e = plugin.mobs().spawnOne(s.getString("entity", "ZOMBIE"), null, loc);
        if (e == null) return null;
        var d = in.diff;
        int players = Math.max(1, in.activeCount());
        double scale = d.bossHealth() * (1 + d.perPlayerHealth() * (players - 1));
        plugin.mobs().prepare(in, e, 1.0, d.damage() * s.getDouble("damage-multiplier", 1.0), null);
        if (e instanceof LivingEntity le) {
            if (!fromMythic && s.getDouble("health", 0) > 0) {
                var a = Compat.attribute("max_health");
                if (a != null && le.getAttribute(a) != null) le.getAttribute(a).setBaseValue(s.getDouble("health") * scale);
            } else Compat.multiplyAttribute(le, "max_health", scale);
            Compat.fillHealth(le);
        }
        String display = s.getString("display-name", id);
        if (!fromMythic) { e.customName(Text.mm(display)); e.setCustomNameVisible(true); }
        String model = s.getString("model", "");
        if (!fromMythic && !model.isEmpty() && plugin.integrations().modelEngine() != null) plugin.integrations().modelEngine().apply(e, model);
        rr.mobs.add(e.getUniqueId());
        in.registerEntity(e.getUniqueId());
        plugin.mobs().engage(e, in);
        return new BossFight(plugin, in, rr, id, s, e, display);
    }
}
