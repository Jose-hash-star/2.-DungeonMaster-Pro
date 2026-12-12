package com.oblivox.dungeonmaster.progress;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.util.XpCurve;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** XP y niveles de mazmorra, misiones diarias/semanales/especiales/de temporada y logros. */
public final class ProgressionService {
    public static final class PlayerData {
        public volatile long xp;
        public volatile int level = 1;
        public final Map<String, Integer> keyUses = new ConcurrentHashMap<>();
    }

    private final DungeonMasterPlugin plugin;
    private final Map<UUID, PlayerData> cache = new ConcurrentHashMap<>();
    private XpCurve curve = new XpCurve(100, 1.6);
    private int maxLevel = 50;

    public ProgressionService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        YamlConfiguration c = plugin.cfg().main();
        curve = new XpCurve(c.getDouble("progression.xp-base", 100), c.getDouble("progression.xp-exponent", 1.6));
        maxLevel = Math.max(1, c.getInt("progression.max-level", 50));
    }

    public PlayerData data(UUID id) { return cache.get(id); }

    public int level(UUID id) { PlayerData d = cache.get(id); return d == null ? 1 : d.level; }

    public XpCurve curve() { return curve; }

    public void load(Player p) {
        UUID id = p.getUniqueId();
        plugin.db().query("SELECT xp,level FROM player_progress WHERE uuid=?", rs -> new long[]{rs.getLong(1), rs.getInt(2)}, id.toString())
                .thenAccept(l -> {
                    PlayerData d = new PlayerData();
                    if (!l.isEmpty()) { d.xp = l.get(0)[0]; d.level = (int) l.get(0)[1]; }
                    cache.put(id, d);
                    String sql = "INSERT INTO player_progress(uuid,name,xp,level,last_seen) VALUES(?,?,?,?,?) "
                            + plugin.db().onConflict("uuid") + " name=" + plugin.db().up("name") + ", last_seen=" + plugin.db().up("last_seen");
                    plugin.db().update(sql, id.toString(), p.getName(), d.xp, d.level, System.currentTimeMillis());
                });
        plugin.db().query("SELECT key_id,uses FROM key_usage WHERE uuid=?", rs -> new Object[]{rs.getString(1), rs.getInt(2)}, id.toString())
                .thenAccept(l -> {
                    PlayerData d = cache.computeIfAbsent(id, k -> new PlayerData());
                    for (Object[] r : l) d.keyUses.put((String) r[0], (Integer) r[1]);
                });
    }

    public void unload(UUID id) { cache.remove(id); }

    public void addXp(UUID id, String name, long amount) {
        PlayerData d = cache.computeIfAbsent(id, k -> new PlayerData());
        synchronized (d) {
            d.xp += amount;
            int nl = curve.levelForXp(d.xp, maxLevel);
            boolean up = nl > d.level;
            d.level = Math.max(d.level, nl);
            String sql = "INSERT INTO player_progress(uuid,name,xp,level,last_seen) VALUES(?,?,?,?,?) "
                    + plugin.db().onConflict("uuid") + " xp=" + plugin.db().up("xp") + ", level=" + plugin.db().up("level");
            plugin.db().update(sql, id.toString(), name, d.xp, d.level, System.currentTimeMillis());
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                plugin.lang().send(p, "progress.xp", "amount", amount);
                if (up) {
                    p.showTitle(Title.title(plugin.lang().component("progress.level-up-title"), plugin.lang().component("progress.level-up-sub", "level", d.level)));
                }
            }
        }
    }

    // ---------- misiones ----------
    private String period(String type) {
        LocalDate d = LocalDate.now();
        return switch (type) {
            case "DAILY" -> d.toString();
            case "WEEKLY" -> d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
            case "SEASONAL" -> plugin.seasons().currentId();
            default -> "special";
        };
    }

    public ConfigurationSection quests() { return plugin.cfg().main().getConfigurationSection("quests"); }

    /** objective: COMPLETE_DUNGEON | KILL_BOSS | KILL_MOBS */
    public void questEvent(UUID id, String objective, String dungeon, int amount) {
        ConfigurationSection q = quests();
        if (q == null) return;
        for (String qid : q.getKeys(false)) {
            ConfigurationSection s = q.getConfigurationSection(qid);
            if (s == null || !s.getString("objective", "").equalsIgnoreCase(objective)) continue;
            String d = s.getString("dungeon", "any");
            if (!d.equalsIgnoreCase("any") && !d.equalsIgnoreCase(dungeon)) continue;
            String type = s.getString("type", "DAILY").toUpperCase(Locale.ROOT);
            String per = period(type);
            int goal = Math.max(1, s.getInt("amount", 1));
            String sql = "INSERT INTO quest_progress(uuid,quest,period,progress,completed) VALUES(?,?,?,?,0) "
                    + plugin.db().onConflict("uuid,quest,period") + " progress=progress+" + (plugin.db().isMysql() ? "VALUES(progress)" : "excluded.progress");
            plugin.db().update(sql, id.toString(), qid, per, amount).thenCompose(n ->
                    plugin.db().query("SELECT progress,completed FROM quest_progress WHERE uuid=? AND quest=? AND period=?",
                            rs -> new int[]{rs.getInt(1), rs.getInt(2)}, id.toString(), qid, per)).thenAccept(l -> {
                if (l.isEmpty() || l.get(0)[1] == 1 || l.get(0)[0] < goal) return;
                plugin.db().update("UPDATE quest_progress SET completed=1 WHERE uuid=? AND quest=? AND period=? AND completed=0",
                        id.toString(), qid, per).thenAccept(c -> {
                    if (c != 1) return;
                    plugin.sync(() -> {
                        Player p = Bukkit.getPlayer(id);
                        if (p != null) plugin.lang().send(p, "quest.completed", "quest", s.getString("name", qid));
                    });
                    String table = s.getString("reward");
                    if (table != null) plugin.rewards().grant(id, "quest:" + qid + ":" + per + ":" + id, "quest", plugin.rewards().roll(table, 1.0));
                });
            });
        }
    }

    // ---------- logros ----------
    public ConfigurationSection achievements() { return plugin.cfg().main().getConfigurationSection("achievements"); }

    public void unlock(UUID id, String achId) {
        ConfigurationSection a = achievements() == null ? null : achievements().getConfigurationSection(achId);
        if (a == null) return;
        String sql = plugin.db().insertIgnore() + " achievements(uuid,id,unlocked) VALUES(?,?,?)";
        plugin.db().update(sql, id.toString(), achId, System.currentTimeMillis()).thenAccept(n -> {
            if (n != 1) return;
            plugin.sync(() -> {
                Player p = Bukkit.getPlayer(id);
                if (p != null) plugin.lang().send(p, "achievement.unlocked", "name", a.getString("name", achId));
            });
            String table = a.getString("reward");
            if (table != null) plugin.rewards().grant(id, "achievement:" + achId + ":" + id, "achievement", plugin.rewards().roll(table, 1.0));
        });
    }

    private void forCondition(String cond, java.util.function.Predicate<ConfigurationSection> extra, UUID id) {
        ConfigurationSection a = achievements();
        if (a == null) return;
        for (String k : a.getKeys(false)) {
            ConfigurationSection s = a.getConfigurationSection(k);
            if (s != null && s.getString("condition", "").equalsIgnoreCase(cond) && extra.test(s)) unlock(id, k);
        }
    }

    public void onComplete(UUID id, String dungeon, long timeMs, int deaths) {
        forCondition("FIRST_COMPLETE", s -> true, id);
        if (deaths == 0) forCondition("NO_DEATH", s -> s.getString("dungeon", "any").equalsIgnoreCase("any") || s.getString("dungeon").equalsIgnoreCase(dungeon), id);
        forCondition("SPEEDRUN", s -> (s.getString("dungeon", "any").equalsIgnoreCase("any") || s.getString("dungeon").equalsIgnoreCase(dungeon))
                && timeMs <= s.getLong("seconds", 600) * 1000L, id);
    }

    public void onBossKill(UUID id, String bossId) {
        forCondition("BOSS_KILL", s -> true, id);
        Set<String> all = new HashSet<>();
        for (var d : plugin.registry().all()) for (var r : d.rooms.values()) if (r.boss() != null) all.add(r.boss());
        plugin.db().query("SELECT COUNT(*) FROM boss_kills WHERE uuid=?", rs -> rs.getInt(1), id.toString()).thenAccept(l -> {
            if (!l.isEmpty() && !all.isEmpty() && l.get(0) >= all.size()) forCondition("ALL_BOSSES", s -> true, id);
        });
    }

    public void onSecret(UUID id) { forCondition("SECRET_FOUND", s -> true, id); }
}
