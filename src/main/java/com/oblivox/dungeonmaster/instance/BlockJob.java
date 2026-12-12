package com.oblivox.dungeonmaster.instance;

import com.oblivox.dungeonmaster.dungeon.Box;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.List;

/** Colocación de bloques repartida en ticks (presupuesto de bloques por tick) para no bloquear el servidor. */
final class BlockJob extends BukkitRunnable {
    private final World world;
    private final List<Box> boxes;
    private final int budget;
    private final Runnable done;
    private final boolean clear;
    private int bi = 0;
    private long cur = 0;

    BlockJob(World world, List<Box> boxes, int budget, boolean clear, Runnable done) {
        this.world = world; this.boxes = boxes; this.budget = budget; this.clear = clear; this.done = done;
    }

    @Override
    public void run() {
        int n = 0;
        try {
            while (n < budget && bi < boxes.size()) {
                Box b = boxes.get(bi);
                long dx = b.x2() - b.x1() + 1, dy = b.y2() - b.y1() + 1, dz = b.z2() - b.z1() + 1;
                long total = dx * dy * dz;
                org.bukkit.Material m = clear ? org.bukkit.Material.AIR : b.material();
                while (cur < total && n < budget) {
                    int ix = (int) (cur % dx), iy = (int) ((cur / dx) % dy), iz = (int) (cur / (dx * dy));
                    world.getBlockAt(b.x1() + ix, b.y1() + iy, b.z1() + iz).setType(m, false);
                    cur++; n++;
                }
                if (cur >= total) { bi++; cur = 0; }
            }
        } catch (Throwable t) {
            cancel();
            throw t;
        }
        if (bi >= boxes.size()) {
            cancel();
            done.run();
        }
    }
}
