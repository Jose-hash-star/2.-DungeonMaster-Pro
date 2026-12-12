package com.oblivox.dungeonmaster.dungeon;

import java.util.List;

/** Registros de datos inmutables de la definición de mazmorras. */
public final class Specs {
    private Specs() {}

    /** Enemigo: entity vanilla (o fallback) + mythic opcional. points relativos a la sala (vacío = aleatorio). */
    public record MobSpec(String entity, String mythic, int count, String name, List<double[]> points, String model) {}

    public record Wave(List<MobSpec> mobs, int delay) {}

    public record ChestSpec(int x, int y, int z, String table, String id) {}

    public record DeathSettings(String mode, int lives, boolean respawnAtCheckpoint, boolean reviveOnClear,
                                boolean reviveItemEnabled, String reviveItem, double xpPenaltyPercent,
                                double moneyPenalty) {}

    public record Difficulty(String id, String display, double health, double damage, double count, int extraWaves,
                             double bossHealth, double reward, int unlockLevel, double perPlayerHealth,
                             double perPlayerCount) {
        public Difficulty applyModifier(double h, double d, double c, double r) {
            return new Difficulty(id, display, health * h, damage * d, count * c, extraWaves, bossHealth * h, reward * r,
                    unlockLevel, perPlayerHealth, perPlayerCount);
        }
    }

    public record RoomDef(String id, Enums.RoomType type, int sx, int sy, int sz,
                          org.bukkit.Material floor, org.bukkit.Material wall, org.bukkit.Material ceiling,
                          org.bukkit.Material door, org.bukkit.Material light,
                          Enums.Objective objective, List<MobSpec> mobs, List<Wave> waves, int surviveSeconds,
                          int surviveInterval, List<int[]> triggers, org.bukkit.Material triggerMaterial,
                          List<Box> decor, List<ChestSpec> chests, boolean checkpoint, double[] spawn,
                          String boss, double[] bossPos, String secretRoom, int[] secretTrigger,
                          org.bukkit.Material secretTriggerMaterial) {
        public RoomDef withSize(int nsx, int nsz) {
            return new RoomDef(id, type, nsx, sy, nsz, floor, wall, ceiling, door, light, objective, mobs, waves,
                    surviveSeconds, surviveInterval, triggers, triggerMaterial, decor, chests, checkpoint, spawn, boss,
                    bossPos, secretRoom, secretTrigger, secretTriggerMaterial);
        }
    }
}
