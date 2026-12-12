package com.oblivox.dungeonmaster.dungeon;

import com.oblivox.dungeonmaster.dungeon.Enums.*;
import com.oblivox.dungeonmaster.dungeon.Specs.*;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.*;

/** Lee un YAML de mazmorra y lo valida. Los errores se acumulan; una mazmorra inválida se descarta sin afectar al resto. */
public final class DungeonLoader {
    private final List<String> errors;
    private final Map<String, Difficulty> globalDifficulties;
    private String ctx = "";

    public DungeonLoader(Map<String, Difficulty> globalDifficulties, List<String> errors) {
        this.globalDifficulties = globalDifficulties;
        this.errors = errors;
    }

    public static Map<String, Difficulty> parseGlobalDifficulties(ConfigurationSection sec) {
        Map<String, Difficulty> m = new LinkedHashMap<>();
        if (sec != null) for (String k : sec.getKeys(false)) {
            ConfigurationSection s = sec.getConfigurationSection(k);
            if (s != null) m.put(k.toLowerCase(Locale.ROOT), parseDifficulty(k.toLowerCase(Locale.ROOT), s, null));
        }
        if (m.isEmpty()) m.put("normal", new Difficulty("normal", "Normal", 1, 1, 1, 0, 1, 1, 0, 0.25, 0.25));
        return m;
    }

    public static Difficulty parseDifficulty(String id, ConfigurationSection s, Difficulty b) {
        return new Difficulty(id, s.getString("display", b != null ? b.display() : id),
                s.getDouble("health", b != null ? b.health() : 1), s.getDouble("damage", b != null ? b.damage() : 1),
                s.getDouble("count", b != null ? b.count() : 1), s.getInt("extra-waves", b != null ? b.extraWaves() : 0),
                s.getDouble("boss-health", b != null ? b.bossHealth() : 1), s.getDouble("reward", b != null ? b.reward() : 1),
                s.getInt("unlock-level", b != null ? b.unlockLevel() : 0),
                s.getDouble("per-player-health", b != null ? b.perPlayerHealth() : 0.25),
                s.getDouble("per-player-count", b != null ? b.perPlayerCount() : 0.25));
    }

    private void err(String m) { errors.add("dungeons/" + ctx + ": " + m); }

    private Material mat(String s, Material def, String where) {
        if (s == null) return def;
        Material m = Material.matchMaterial(s);
        if (m == null) { err(where + ": material desconocido '" + s + "', usando " + def); return def; }
        return m;
    }

    private <E extends Enum<E>> E en(Class<E> c, String s, E def, String where) {
        if (s == null) return def;
        try { return Enum.valueOf(c, s.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { err(where + ": valor '" + s + "' inválido, usando " + def); return def; }
    }

    private static double[] vec(Object o) {
        if (!(o instanceof List<?> l) || l.size() < 3) return null;
        try { return new double[]{((Number) l.get(0)).doubleValue(), ((Number) l.get(1)).doubleValue(), ((Number) l.get(2)).doubleValue()}; }
        catch (Exception e) { return null; }
    }

    private static int[] ivec(Object o) {
        double[] v = vec(o);
        return v == null ? null : new int[]{(int) Math.floor(v[0]), (int) Math.floor(v[1]), (int) Math.floor(v[2])};
    }

    public DungeonDefinition load(File file) {
        String id = file.getName().replaceFirst("\\.ya?ml$", "").toLowerCase(Locale.ROOT);
        ctx = file.getName();
        YamlConfiguration y = new YamlConfiguration();
        try { y.load(file); } catch (Exception e) { err("YAML inválido: " + e.getMessage().split("\n")[0]); return null; }
        try { return build(id, y, file); }
        catch (Exception e) { err("error inesperado: " + e); return null; }
    }

    private DungeonDefinition build(String id, YamlConfiguration y, File file) {
        String display = y.getString("display-name", id);
        DungeonType type = en(DungeonType.class, y.getString("type"), DungeonType.NORMAL, "type");
        int minP = Math.max(1, y.getInt("players.min", 1)), maxP = Math.max(minP, y.getInt("players.max", 4));
        ConfigurationSection req = y.getConfigurationSection("requirements");
        String perm = req == null ? null : req.getString("permission");
        String key = req == null ? null : req.getString("key");
        String keyMode = req == null ? "EACH" : req.getString("key-mode", "EACH").toUpperCase(Locale.ROOT);
        String costMode = req == null ? "EACH" : req.getString("cost-mode", "EACH").toUpperCase(Locale.ROOT);
        int minLevel = req == null ? 0 : req.getInt("level", 0);
        double cost = req == null ? 0 : req.getDouble("cost", 0);

        Map<String, Difficulty> diffs = new LinkedHashMap<>();
        List<String> allowed = y.getStringList("enabled-difficulties");
        for (Map.Entry<String, Difficulty> e : globalDifficulties.entrySet()) {
            if (!allowed.isEmpty() && !allowed.contains(e.getKey())) continue;
            ConfigurationSection o = y.getConfigurationSection("difficulties." + e.getKey());
            diffs.put(e.getKey(), o == null ? e.getValue() : parseDifficulty(e.getKey(), o, e.getValue()));
        }
        ConfigurationSection dsec = y.getConfigurationSection("difficulties");
        if (dsec != null) for (String k : dsec.getKeys(false)) {
            String lk = k.toLowerCase(Locale.ROOT);
            if (!diffs.containsKey(lk) && dsec.getConfigurationSection(k) != null && (allowed.isEmpty() || allowed.contains(lk)))
                diffs.put(lk, parseDifficulty(lk, dsec.getConfigurationSection(k), null));
        }
        if (diffs.isEmpty()) { err("sin dificultades válidas"); return null; }
        String defDiff = y.getString("default-difficulty", "normal").toLowerCase(Locale.ROOT);
        if (!diffs.containsKey(defDiff)) defDiff = diffs.keySet().iterator().next();

        // rooms
        Map<String, RoomDef> rooms = new LinkedHashMap<>();
        ConfigurationSection rs = y.getConfigurationSection("rooms");
        if (rs == null) { err("falta la sección 'rooms'"); return null; }
        for (String rid : rs.getKeys(false)) {
            ConfigurationSection r = rs.getConfigurationSection(rid);
            if (r == null) continue;
            RoomDef rd = room(rid, r);
            if (rd != null) rooms.put(rid, rd);
        }
        SequenceMode mode = en(SequenceMode.class, y.getString("sequence.mode"), SequenceMode.FIXED, "sequence.mode");
        List<String> fixed = y.getStringList("sequence.fixed");
        List<String> pool = y.getStringList("sequence.pool");
        String entrance = y.getString("sequence.entrance"), fin = y.getString("sequence.final");
        if (mode == SequenceMode.FIXED) {
            for (String r : fixed) if (!rooms.containsKey(r)) { err("sequence.fixed referencia sala inexistente '" + r + "'"); return null; }
            if (fixed.isEmpty()) { err("sequence.fixed vacío"); return null; }
        } else {
            if (!rooms.containsKey(entrance) || !rooms.containsKey(fin)) { err("sequence.entrance/final inválidos"); return null; }
            pool.removeIf(r -> !rooms.containsKey(r));
            if (pool.isEmpty()) { err("sequence.pool vacío"); return null; }
        }
        for (RoomDef r : rooms.values()) if (r.secretRoom() != null && !rooms.containsKey(r.secretRoom())) {
            err("sala '" + r.id() + "' referencia sala secreta inexistente '" + r.secretRoom() + "'"); return null;
        }

        Map<String, String> rew = new HashMap<>();
        ConfigurationSection rsec = y.getConfigurationSection("rewards");
        if (rsec != null) for (String k : rsec.getKeys(false)) rew.put(k, rsec.getString(k));

        ConfigurationSection d = y.getConfigurationSection("death");
        DeathSettings death = new DeathSettings(
                d == null ? "RESPAWN" : d.getString("mode", "RESPAWN").toUpperCase(Locale.ROOT),
                d == null ? 3 : d.getInt("lives", 3), d == null || d.getBoolean("respawn-at-checkpoint", true),
                d == null || d.getBoolean("revive-on-room-clear", true), d != null && d.getBoolean("revive.enabled", false),
                d == null ? "" : d.getString("revive.item", ""), d == null ? 0 : d.getDouble("penalty.xp-percent", 0),
                d == null ? 0 : d.getDouble("penalty.money", 0));

        return new DungeonDefinition(id, display, y.getStringList("description"),
                mat(y.getString("icon"), Material.IRON_SWORD, "icon"), type, y.getBoolean("enabled", true),
                y.getBoolean("template", false), perm, key, keyMode, costMode, minP, maxP,
                y.getInt("time-limit-seconds", type == DungeonType.TIMED ? 900 : 0), minLevel,
                Math.max(2, y.getInt("sequence.corridor-length", 6)), Math.max(1, y.getInt("sequence.count", 3)),
                Math.max(0, y.getInt("sequence.size-variance", 4)), cost,
                mat(y.getString("sequence.corridor-material"), Material.STONE_BRICKS, "corridor-material"),
                diffs, defDiff, mode, fixed, pool, entrance, fin, rooms, rew, death, y.getStringList("seasons"), y);
    }

    private MobSpec mob(Object o) {
        if (o instanceof Map<?, ?> m) {
            String entity = m.get("entity") == null ? "ZOMBIE" : m.get("entity").toString();
            String mythic = m.get("mythic") == null ? null : m.get("mythic").toString();
            int count = m.get("count") instanceof Number n ? n.intValue() : 1;
            String name = m.get("name") == null ? null : m.get("name").toString();
            String model = m.get("model") == null ? null : m.get("model").toString();
            List<double[]> pts = new ArrayList<>();
            if (m.get("points") instanceof List<?> pl) for (Object p : pl) { double[] v = vec(p); if (v != null) pts.add(v); }
            return new MobSpec(entity, mythic, Math.max(1, count), name, pts, model);
        }
        return null;
    }

    private List<MobSpec> mobs(List<?> l) {
        List<MobSpec> out = new ArrayList<>();
        if (l != null) for (Object o : l) { MobSpec m = mob(o); if (m != null) out.add(m); }
        return out;
    }

    private RoomDef room(String id, ConfigurationSection r) {
        String w = "rooms." + id;
        RoomType type = en(RoomType.class, r.getString("type"), RoomType.COMBAT, w + ".type");
        List<Integer> size = r.getIntegerList("size");
        if (size.size() < 3 || size.get(0) < 5 || size.get(1) < 4 || size.get(2) < 5) {
            err(w + ": 'size' debe ser [x,y,z] con mínimos 5,4,5"); return null;
        }
        Material wall = mat(r.getString("materials.wall"), Material.STONE_BRICKS, w);
        Objective def = switch (type) {
            case COMBAT -> Objective.KILL_ALL; case BOSS -> Objective.BOSS; case PUZZLE -> Objective.TRIGGERS;
            default -> Objective.NONE; };
        Objective obj = en(Objective.class, r.getString("objective"), def, w + ".objective");
        List<Wave> waves = new ArrayList<>();
        List<?> wl = r.getList("waves");
        if (wl != null) for (Object o : wl) if (o instanceof Map<?, ?> m) {
            waves.add(new Wave(mobs(m.get("mobs") instanceof List<?> ml ? ml : null), m.get("delay") instanceof Number n ? n.intValue() : 3));
        }
        List<int[]> triggers = new ArrayList<>();
        List<?> tl = r.getList("triggers");
        if (tl != null) for (Object o : tl) { int[] v = ivec(o); if (v != null) triggers.add(v); }
        List<Box> decor = new ArrayList<>();
        List<?> dl = r.getList("decor");
        if (dl != null) for (Object o : dl) if (o instanceof Map<?, ?> m && m.get("box") instanceof List<?> b && b.size() >= 6) {
            try {
                Material bm = mat(String.valueOf(m.get("material")), Material.STONE, w + ".decor");
                decor.add(new Box(((Number) b.get(0)).intValue(), ((Number) b.get(1)).intValue(), ((Number) b.get(2)).intValue(),
                        ((Number) b.get(3)).intValue(), ((Number) b.get(4)).intValue(), ((Number) b.get(5)).intValue(), bm));
            } catch (Exception e) { err(w + ".decor: caja inválida"); }
        }
        List<ChestSpec> chests = new ArrayList<>();
        List<?> cl = r.getList("chests");
        if (cl != null) for (Object o : cl) if (o instanceof Map<?, ?> m) {
            int[] p = ivec(m.get("pos"));
            if (p == null) { err(w + ".chests: 'pos' inválido"); continue; }
            chests.add(new ChestSpec(p[0], p[1], p[2], String.valueOf(m.get("table")), "c" + chests.size()));
        }
        double[] spawn = vec(r.get("spawn"));
        if (spawn == null) spawn = new double[]{size.get(0) / 2.0 + 0.5, 1, size.get(2) / 2.0 + 0.5};
        String secretRoom = r.getString("secret.room");
        int[] st = ivec(r.get("secret.trigger"));
        if (secretRoom != null && st == null) { err(w + ": secret.trigger requerido"); secretRoom = null; }
        return new RoomDef(id, type, size.get(0), size.get(1), size.get(2),
                mat(r.getString("materials.floor"), Material.STONE, w), wall,
                mat(r.getString("materials.ceiling"), wall, w), mat(r.getString("materials.door"), Material.OBSIDIAN, w),
                mat(r.getString("materials.light"), Material.SEA_LANTERN, w), obj, mobs(r.getList("mobs")), waves,
                r.getInt("survive-seconds", 60), Math.max(1, r.getInt("survive-spawn-interval", 10)), triggers,
                mat(r.getString("trigger-material"), Material.STONE_PRESSURE_PLATE, w), decor, chests,
                r.getBoolean("checkpoint", false), spawn, r.getString("boss"), vec(r.get("boss-pos")), secretRoom, st,
                mat(r.getString("secret.trigger-material"), wall, w));
    }
}
