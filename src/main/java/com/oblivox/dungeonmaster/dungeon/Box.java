package com.oblivox.dungeonmaster.dungeon;

import org.bukkit.Material;

/** Caja de bloques inclusiva (normalizada). */
public record Box(int x1, int y1, int z1, int x2, int y2, int z2, Material material) {
    public Box {
        if (x1 > x2) { int t = x1; x1 = x2; x2 = t; }
        if (y1 > y2) { int t = y1; y1 = y2; y2 = t; }
        if (z1 > z2) { int t = z1; z1 = z2; z2 = t; }
    }

    public Box shift(int dx, int dy, int dz) {
        return new Box(x1 + dx, y1 + dy, z1 + dz, x2 + dx, y2 + dy, z2 + dz, material);
    }

    public Box with(Material m) {
        return new Box(x1, y1, z1, x2, y2, z2, m);
    }

    public long volume() {
        return (long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1);
    }
}
