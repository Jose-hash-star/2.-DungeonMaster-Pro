package com.oblivox.dungeonmaster.dungeon;

import com.oblivox.dungeonmaster.dungeon.Enums.*;
import com.oblivox.dungeonmaster.dungeon.Specs.*;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.*;

/** Definición inmutable de una mazmorra (una instantánea: recargar la config no afecta a sesiones activas). */
public final class DungeonDefinition {
    public final String id, display;
    public final List<String> description;
    public final Material icon;
    public final DungeonType type;
    public final boolean enabled, template;
    public final String permission, keyId, keyMode, costMode;
    public final int minPlayers, maxPlayers, timeLimitSeconds, minLevel, corridor, count, sizeVariance;
    public final double cost;
    public final Material corridorMaterial;
    public final Map<String, Difficulty> difficulties;
    public final String defaultDifficulty;
    public final SequenceMode sequenceMode;
    public final List<String> fixed, pool;
    public final String entranceRoom, finalRoom;
    public final Map<String, RoomDef> rooms;
    public final Map<String, String> rewardTables;
    public final DeathSettings death;
    public final List<String> seasonIds;
    public final ConfigurationSection raw;

    public DungeonDefinition(String id, String display, List<String> description, Material icon, DungeonType type,
                             boolean enabled, boolean template, String permission, String keyId, String keyMode,
                             String costMode, int minPlayers, int maxPlayers, int timeLimitSeconds, int minLevel,
                             int corridor, int count, int sizeVariance, double cost, Material corridorMaterial,
                             Map<String, Difficulty> difficulties, String defaultDifficulty, SequenceMode sequenceMode,
                             List<String> fixed, List<String> pool, String entranceRoom, String finalRoom,
                             Map<String, RoomDef> rooms, Map<String, String> rewardTables, DeathSettings death,
                             List<String> seasonIds, ConfigurationSection raw) {
        this.id = id; this.display = display; this.description = description; this.icon = icon; this.type = type;
        this.enabled = enabled; this.template = template; this.permission = permission; this.keyId = keyId;
        this.keyMode = keyMode; this.costMode = costMode; this.minPlayers = minPlayers; this.maxPlayers = maxPlayers;
        this.timeLimitSeconds = timeLimitSeconds; this.minLevel = minLevel; this.corridor = corridor; this.count = count;
        this.sizeVariance = sizeVariance; this.cost = cost; this.corridorMaterial = corridorMaterial;
        this.difficulties = difficulties; this.defaultDifficulty = defaultDifficulty; this.sequenceMode = sequenceMode;
        this.fixed = fixed; this.pool = pool; this.entranceRoom = entranceRoom; this.finalRoom = finalRoom;
        this.rooms = rooms; this.rewardTables = rewardTables; this.death = death; this.seasonIds = seasonIds; this.raw = raw;
    }

    public Difficulty difficulty(String id) {
        Difficulty d = id == null ? null : difficulties.get(id.toLowerCase(Locale.ROOT));
        return d != null ? d : difficulties.get(defaultDifficulty);
    }

    public String rewardTable(String key) {
        return rewardTables.get(key);
    }

    /** Secuencia de salas principales para una instancia. */
    public List<RoomDef> chain(Random rnd) {
        List<RoomDef> out = new ArrayList<>();
        if (sequenceMode == SequenceMode.FIXED) {
            for (String rid : fixed) { RoomDef r = rooms.get(rid); if (r != null) out.add(r); }
            return out;
        }
        RoomDef ent = rooms.get(entranceRoom);
        if (ent != null) out.add(ent);
        List<String> bag = new ArrayList<>(pool);
        Collections.shuffle(bag, rnd);
        for (int i = 0; i < count && !bag.isEmpty(); i++) {
            RoomDef r = rooms.get(bag.get(i % bag.size()));
            if (r == null) continue;
            if (sequenceMode == SequenceMode.PROCEDURAL && sizeVariance > 0) {
                r = r.withSize(r.sx() + rnd.nextInt(sizeVariance + 1), r.sz() + rnd.nextInt(sizeVariance + 1));
            }
            out.add(r);
        }
        RoomDef fin = rooms.get(finalRoom);
        if (fin != null) out.add(fin);
        return out;
    }
}
