package com.oblivox.dungeonmaster.db;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;

import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.logging.Level;

/**
 * Acceso a base de datos (SQLite por defecto, MySQL/MariaDB opcional). Todas las operaciones
 * se ejecutan en un hilo dedicado: nunca se bloquea el hilo principal del servidor.
 */
public final class Database {
    public interface SqlFn<T> { T apply(Connection c) throws SQLException; }
    public interface RowMapper<T> { T map(ResultSet rs) throws SQLException; }

    private final DungeonMasterPlugin plugin;
    private ExecutorService exec;
    private Connection conn;
    private boolean mysql;
    private String url, user, pass;

    public Database(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isMysql() { return mysql; }

    public void connect() throws Exception {
        var c = plugin.cfg().main();
        String type = c.getString("database.type", "SQLITE").toUpperCase(Locale.ROOT);
        mysql = type.equals("MYSQL") || type.equals("MARIADB");
        exec = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "DungeonMaster-DB");
            t.setDaemon(true);
            return t;
        });
        if (mysql) {
            try { Class.forName("com.mysql.cj.jdbc.Driver"); } catch (ClassNotFoundException ignored) {}
            url = "jdbc:mysql://" + c.getString("database.mysql.host", "localhost") + ":" + c.getInt("database.mysql.port", 3306)
                    + "/" + c.getString("database.mysql.database", "dungeonmaster")
                    + "?useSSL=" + c.getBoolean("database.mysql.ssl", false) + "&characterEncoding=utf8&autoReconnect=true";
            user = c.getString("database.mysql.user", "root");
            pass = c.getString("database.mysql.password", "");
        } else {
            try { Class.forName("org.sqlite.JDBC"); } catch (ClassNotFoundException ignored) {}
            File f = new File(plugin.getDataFolder(), "data/dungeonmaster.db");
            f.getParentFile().mkdirs();
            url = "jdbc:sqlite:" + f.getAbsolutePath();
        }
        conn = exec.submit(this::open).get();
    }

    private Connection open() throws SQLException {
        Connection c = mysql ? DriverManager.getConnection(url, user, pass) : DriverManager.getConnection(url);
        if (!mysql) {
            try (Statement s = c.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("PRAGMA synchronous=NORMAL");
                s.execute("PRAGMA busy_timeout=5000");
            }
        }
        return c;
    }

    private Connection ensure() throws SQLException {
        if (conn == null || conn.isClosed() || (mysql && !conn.isValid(2))) conn = open();
        return conn;
    }

    // ---------- dialect helpers ----------
    public String up(String col) { return mysql ? "VALUES(" + col + ")" : "excluded." + col; }

    public String onConflict(String keys) { return mysql ? "ON DUPLICATE KEY UPDATE" : "ON CONFLICT(" + keys + ") DO UPDATE SET"; }

    public String insertIgnore() { return mysql ? "INSERT IGNORE INTO" : "INSERT OR IGNORE INTO"; }

    // ---------- execution ----------
    public <T> CompletableFuture<T> supply(SqlFn<T> fn) {
        CompletableFuture<T> f = new CompletableFuture<>();
        try {
            exec.execute(() -> {
                try {
                    f.complete(fn.apply(ensure()));
                } catch (Throwable t) {
                    plugin.getLogger().log(Level.WARNING, "Error de base de datos", t);
                    f.completeExceptionally(t);
                }
            });
        } catch (RejectedExecutionException e) {
            f.completeExceptionally(e);
        }
        return f;
    }

    private static void bind(PreparedStatement ps, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
    }

    public CompletableFuture<Integer> update(String sql, Object... params) {
        return supply(c -> {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                bind(ps, params);
                return ps.executeUpdate();
            }
        });
    }

    public <T> CompletableFuture<List<T>> query(String sql, RowMapper<T> m, Object... params) {
        return supply(c -> {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                bind(ps, params);
                try (ResultSet rs = ps.executeQuery()) {
                    List<T> out = new ArrayList<>();
                    while (rs.next()) out.add(m.map(rs));
                    return out;
                }
            }
        });
    }

    /** Ejecuta varias sentencias en una transacción atómica. */
    public CompletableFuture<Void> transaction(List<String> sqls, List<Object[]> params) {
        return supply(c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                for (int i = 0; i < sqls.size(); i++) {
                    try (PreparedStatement ps = c.prepareStatement(sqls.get(i))) {
                        bind(ps, params.get(i));
                        ps.executeUpdate();
                    }
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
            return null;
        });
    }

    public void log(String actor, String action, String detail) {
        plugin.getLogger().info("[admin] " + actor + " " + action + " " + detail);
        update("INSERT INTO admin_log(ts,actor,action,detail) VALUES(?,?,?,?)", System.currentTimeMillis(), actor, action, detail);
    }

    // ---------- migrations ----------
    private static final String[][] MIGRATIONS = {
            { // v1
                    "CREATE TABLE IF NOT EXISTS player_progress(uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(32), xp BIGINT NOT NULL DEFAULT 0, level INT NOT NULL DEFAULT 1, last_seen BIGINT NOT NULL DEFAULT 0)",
                    "CREATE TABLE IF NOT EXISTS player_stats(uuid VARCHAR(36), dungeon VARCHAR(64), season VARCHAR(32), completed INT NOT NULL DEFAULT 0, failed INT NOT NULL DEFAULT 0, deaths INT NOT NULL DEFAULT 0, boss_kills INT NOT NULL DEFAULT 0, best_time_ms BIGINT NOT NULL DEFAULT 0, best_wave INT NOT NULL DEFAULT 0, PRIMARY KEY(uuid,dungeon,season))",
                    "CREATE TABLE IF NOT EXISTS party_records(id VARCHAR(40) PRIMARY KEY, dungeon VARCHAR(64), season VARCHAR(32), members TEXT, time_ms BIGINT, achieved BIGINT)",
                    "CREATE TABLE IF NOT EXISTS reward_tx(id VARCHAR(160) PRIMARY KEY, uuid VARCHAR(36), source VARCHAR(64), status VARCHAR(12), payload TEXT, created BIGINT, delivered BIGINT)",
                    "CREATE INDEX idx_reward_tx_player ON reward_tx(uuid,status)",
                    "CREATE TABLE IF NOT EXISTS player_snapshot(uuid VARCHAR(36) PRIMARY KEY, data {BLOB}, created BIGINT, instance VARCHAR(40))",
                    "CREATE TABLE IF NOT EXISTS achievements(uuid VARCHAR(36), id VARCHAR(64), unlocked BIGINT, PRIMARY KEY(uuid,id))",
                    "CREATE TABLE IF NOT EXISTS boss_kills(uuid VARCHAR(36), boss VARCHAR(64), kills INT NOT NULL DEFAULT 0, PRIMARY KEY(uuid,boss))",
                    "CREATE TABLE IF NOT EXISTS quest_progress(uuid VARCHAR(36), quest VARCHAR(64), period VARCHAR(32), progress INT NOT NULL DEFAULT 0, completed INT NOT NULL DEFAULT 0, PRIMARY KEY(uuid,quest,period))",
                    "CREATE TABLE IF NOT EXISTS key_usage(uuid VARCHAR(36), key_id VARCHAR(64), uses INT NOT NULL DEFAULT 0, PRIMARY KEY(uuid,key_id))",
                    "CREATE TABLE IF NOT EXISTS cooldowns(uuid VARCHAR(36), name VARCHAR(64), expires BIGINT, PRIMARY KEY(uuid,name))",
                    "CREATE TABLE IF NOT EXISTS seasons(id VARCHAR(32) PRIMARY KEY, name VARCHAR(64), start_ms BIGINT, end_ms BIGINT, active INT)",
                    "CREATE TABLE IF NOT EXISTS admin_log(ts BIGINT, actor VARCHAR(40), action VARCHAR(64), detail TEXT)"
            }
    };

    public void migrate() throws Exception {
        exec.submit(() -> {
            Connection c = ensure();
            try (Statement s = c.createStatement()) {
                s.execute("CREATE TABLE IF NOT EXISTS schema_version(version INT NOT NULL)");
            }
            int cur = 0;
            try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT MAX(version) FROM schema_version")) {
                if (rs.next()) cur = rs.getInt(1);
            }
            for (int v = cur; v < MIGRATIONS.length; v++) {
                c.setAutoCommit(false);
                try {
                    for (String sql : MIGRATIONS[v]) {
                        try (Statement s = c.createStatement()) {
                            s.execute(sql.replace("{BLOB}", mysql ? "LONGBLOB" : "BLOB"));
                        } catch (SQLException e) {
                            // los índices no admiten IF NOT EXISTS en MySQL: ignorar duplicados
                            if (!sql.startsWith("CREATE INDEX")) throw e;
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO schema_version(version) VALUES(?)")) {
                        ps.setInt(1, v + 1);
                        ps.executeUpdate();
                    }
                    c.commit();
                } catch (SQLException e) {
                    c.rollback();
                    throw e;
                } finally {
                    c.setAutoCommit(true);
                }
            }
            return null;
        }).get();
    }

    /** Copia consistente de la base SQLite (VACUUM INTO). */
    public CompletableFuture<Boolean> snapshotTo(File target) {
        if (mysql) return CompletableFuture.completedFuture(false);
        return supply(c -> {
            if (target.exists()) target.delete();
            try (Statement s = c.createStatement()) {
                s.execute("VACUUM INTO '" + target.getAbsolutePath().replace("'", "''") + "'");
            }
            return true;
        });
    }

    public void close() {
        if (exec == null) return;
        exec.shutdown();
        try { exec.awaitTermination(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        try { if (conn != null) conn.close(); } catch (SQLException ignored) {}
    }
}
