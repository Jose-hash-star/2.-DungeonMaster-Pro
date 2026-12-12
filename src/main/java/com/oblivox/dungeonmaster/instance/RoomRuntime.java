package com.oblivox.dungeonmaster.instance;

import com.oblivox.dungeonmaster.dungeon.Box;
import com.oblivox.dungeonmaster.dungeon.RoomLayout;
import com.oblivox.dungeonmaster.dungeon.Specs.RoomDef;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.HashSet;
import java.util.Set;

/** Estado de ejecución de una sala dentro de una instancia. Coordenadas locales: (0,0,0) = esquina mínima exterior. */
public final class RoomRuntime {
    public enum State { IDLE, ACTIVE, CLEARED }

    public final RoomDef def;
    public final RoomLayout.Placed placed;
    public final int minX, minY, minZ, maxX, maxY, maxZ;
    public Box doorBox, secretWall;
    public volatile State state = State.IDLE;
    public final Set<java.util.UUID> mobs = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public final Set<Long> triggersHit = new HashSet<>();
    public int wave;
    public int wavesCleared;
    public long nextWaveAt, activatedAt, lastSpawnAt;
    public boolean secretOpened;
    public boolean secret;

    public RoomRuntime(RoomDef def, RoomLayout.Placed p, int ox, int oy, int oz) {
        this.def = def; this.placed = p; this.secret = p.secret();
        minX = ox + p.x(); minY = oy; minZ = oz + p.z();
        maxX = minX + p.sx() + 1; maxY = minY + p.sy() + 1; maxZ = minZ + p.sz() + 1;
    }

    public Location abs(World w, double x, double y, double z) {
        return new Location(w, minX + x, minY + y, minZ + z);
    }

    public boolean contains(Location l) {
        return l.getBlockX() >= minX && l.getBlockX() <= maxX && l.getBlockY() >= minY - 1 && l.getBlockY() <= maxY + 1
                && l.getBlockZ() >= minZ && l.getBlockZ() <= maxZ;
    }

    public Location spawn(World w) {
        return abs(w, def.spawn()[0], def.spawn()[1], def.spawn()[2]);
    }
}
