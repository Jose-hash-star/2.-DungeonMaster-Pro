package com.oblivox.dungeonmaster.progress;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Estadísticas por jugador, mazmorra y temporada (el histórico nunca se borra). */
public final class StatsService {
    private final DungeonMasterPlugin plugin;

    public StatsService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    private String upsert(String insertCols, String values, String updates) {
        return "INSERT INTO player_stats(uuid,dungeon,season," + insertCols + ") VALUES(?,?,?," + values + ") "
                + plugin.db().onConflict("uuid,dungeon,season") + " " + updates;
    }

    public void recordCompletion(UUID id, String dungeon, long timeMs, int wave) {
        var db = plugin.db();
        String up = upsert("completed,best_time_ms,best_wave", "1,?,?",
                "completed=completed+1, best_time_ms=CASE WHEN best_time_ms=0 OR (" + db.up("best_time_ms") + ">0 AND " + db.up("best_time_ms")
                        + "<best_time_ms) THEN " + db.up("best_time_ms") + " ELSE best_time_ms END, best_wave=CASE WHEN " + db.up("best_wave")
                        + ">best_wave THEN " + db.up("best_wave") + " ELSE best_wave END");
        db.update(up, id.toString(), dungeon, plugin.seasons().currentId(), timeMs, wave);
    }

    public void recordFailure(UUID id, String dungeon, int wave) {
        var db = plugin.db();
        db.update(upsert("failed,best_wave", "1,?", "failed=failed+1, best_wave=CASE WHEN " + db.up("best_wave") + ">best_wave THEN "
                + db.up("best_wave") + " ELSE best_wave END"), id.toString(), dungeon, plugin.seasons().currentId(), wave);
    }

    public void recordDeath(UUID id, String dungeon) {
        plugin.db().update(upsert("deaths", "1", "deaths=deaths+1"), id.toString(), dungeon, plugin.seasons().currentId());
    }

    public void recordBossKill(UUID id, String dungeon, String boss) {
        plugin.db().update(upsert("boss_kills", "1", "boss_kills=boss_kills+1"), id.toString(), dungeon, plugin.seasons().currentId());
        String sql = "INSERT INTO boss_kills(uuid,boss,kills) VALUES(?,?,1) " + plugin.db().onConflict("uuid,boss") + " kills=kills+1";
        plugin.db().update(sql, id.toString(), boss);
    }

    public void recordPartyRecord(String dungeon, String members, long timeMs) {
        plugin.db().update("INSERT INTO party_records(id,dungeon,season,members,time_ms,achieved) VALUES(?,?,?,?,?,?)",
                UUID.randomUUID().toString(), dungeon, plugin.seasons().currentId(), members, timeMs, System.currentTimeMillis());
    }

    /** Totales de un jugador en la temporada (o histórico si season == null). */
    public CompletableFuture<long[]> totals(UUID id, String season) {
        String sql = "SELECT COALESCE(SUM(completed),0),COALESCE(SUM(failed),0),COALESCE(SUM(deaths),0),COALESCE(SUM(boss_kills),0),COALESCE(MIN(NULLIF(best_time_ms,0)),0) FROM player_stats WHERE uuid=?"
                + (season != null ? " AND season=?" : "");
        Object[] params = season != null ? new Object[]{id.toString(), season} : new Object[]{id.toString()};
        return plugin.db().query(sql, rs -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)}, params)
                .thenApply(l -> l.isEmpty() ? new long[5] : l.get(0));
    }

    /** Ranking de jugadores: por completados o por mejor tiempo. */
    public CompletableFuture<List<String[]>> top(String dungeon, boolean byTime, String season) {
        String where = " WHERE s.season=?" + (dungeon != null ? " AND s.dungeon=?" : "") + (byTime ? " AND s.best_time_ms>0" : "");
        String sql = byTime
                ? "SELECT p.name, MIN(s.best_time_ms) v FROM player_stats s JOIN player_progress p ON p.uuid=s.uuid" + where + " GROUP BY p.name ORDER BY v ASC LIMIT 10"
                : "SELECT p.name, SUM(s.completed) v FROM player_stats s JOIN player_progress p ON p.uuid=s.uuid" + where + " GROUP BY p.name ORDER BY v DESC LIMIT 10";
        Object[] params = dungeon != null ? new Object[]{season, dungeon} : new Object[]{season};
        return plugin.db().query(sql, rs -> new String[]{rs.getString(1), String.valueOf(rs.getLong(2))}, params);
    }

    public CompletableFuture<List<String[]>> topParties(String dungeon, String season) {
        String sql = "SELECT members,time_ms FROM party_records WHERE season=?" + (dungeon != null ? " AND dungeon=?" : "") + " ORDER BY time_ms ASC LIMIT 10";
        Object[] params = dungeon != null ? new Object[]{season, dungeon} : new Object[]{season};
        return plugin.db().query(sql, rs -> new String[]{rs.getString(1), String.valueOf(rs.getLong(2))}, params);
    }
}
