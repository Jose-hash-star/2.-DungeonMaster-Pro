package com.oblivox.dungeonmaster.progress;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.time.*;
import java.util.List;
import java.util.UUID;

/** Temporadas: rankings y misiones estacionales. Al reiniciar solo se abre una temporada nueva; nunca se borran datos. */
public final class SeasonService {
    private final DungeonMasterPlugin plugin;
    private volatile String current = "S1";
    private volatile long endMs = 0;
    private BukkitTask task;

    public SeasonService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public String currentId() { return current; }
    public long endMs() { return endMs; }

    public void start() {
        var db = plugin.db();
        db.query("SELECT id,end_ms FROM seasons WHERE active=1", rs -> new Object[]{rs.getString(1), rs.getLong(2)}).thenAccept(l -> {
            if (l.isEmpty()) createSeason(1);
            else { current = (String) l.get(0)[0]; endMs = (Long) l.get(0)[1]; }
        });
        long period = 20L * 60 * 5;
        task = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::check, period, period);
    }

    public void stop() { if (task != null) task.cancel(); }

    private long computeEnd(long from) {
        var c = plugin.cfg().main();
        for (String d : c.getStringList("seasons.reset-dates")) {
            try {
                long t = LocalDate.parse(d).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
                if (t > from) return t;
            } catch (Exception ignored) {}
        }
        return from + c.getLong("seasons.length-days", 30) * 86_400_000L;
    }

    private void createSeason(int n) {
        long now = System.currentTimeMillis();
        String id = String.format(plugin.cfg().main().getString("seasons.id-format", "S%d"), n);
        long end = computeEnd(now);
        plugin.db().update("INSERT INTO seasons(id,name,start_ms,end_ms,active) VALUES(?,?,?,?,1)", id, id, now, end);
        current = id; endMs = end;
    }

    private void check() {
        if (!plugin.cfg().main().getBoolean("seasons.enabled", true) || endMs <= 0 || System.currentTimeMillis() < endMs) return;
        String closing = current;
        plugin.db().update("UPDATE seasons SET active=0 WHERE id=?", closing).thenCompose(n ->
                plugin.db().query("SELECT COUNT(*) FROM seasons", rs -> rs.getInt(1))).thenAccept(l -> {
            createSeason((l.isEmpty() ? 1 : l.get(0)) + 1);
            rewardTop(closing);
            plugin.getLogger().info("Temporada " + closing + " cerrada; nueva temporada " + current);
        });
    }

    private void rewardTop(String season) {
        var c = plugin.cfg().main();
        plugin.db().query("SELECT s.uuid, SUM(s.completed) v FROM player_stats s WHERE s.season=? GROUP BY s.uuid ORDER BY v DESC LIMIT 3",
                rs -> rs.getString(1), season).thenAccept((List<String> top) -> {
            for (int i = 0; i < top.size(); i++) {
                String table = c.getString("seasons.rewards.rank-" + (i + 1));
                if (table == null) continue;
                UUID id = UUID.fromString(top.get(i));
                plugin.sync(() -> plugin.rewards().grant(id, "season:" + season + ":" + id, "season", plugin.rewards().roll(table, 1.0)));
            }
        });
    }

    public void forceRollover() {
        endMs = System.currentTimeMillis() - 1;
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, this::check);
    }
}
