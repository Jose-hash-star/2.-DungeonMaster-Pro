package com.oblivox.dungeonmaster.dungeon;

import java.util.ArrayList;
import java.util.List;

/**
 * Planificador puro de posiciones (sin dependencias de Bukkit, testeable).
 * Las salas principales se alinean en +X sobre el eje z=0; las salas secretas cuelgan al norte (-z).
 * Coordenadas = esquina mínima de la carcasa exterior (interior + 1 bloque de pared por lado).
 */
public final class RoomLayout {
    private RoomLayout() {}

    public record Dim(String id, int sx, int sy, int sz, Dim secret) {}

    public record Placed(String id, int x, int z, int sx, int sy, int sz, boolean secret, String parent) {}

    public static List<Placed> plan(List<Dim> chain, int corridor) {
        List<Placed> out = new ArrayList<>();
        int x = 0;
        for (Dim d : chain) {
            int z = -(d.sz() + 2) / 2;
            out.add(new Placed(d.id(), x, z, d.sx(), d.sy(), d.sz(), false, null));
            if (d.secret() != null) {
                Dim s = d.secret();
                int sz0 = z - 3 - (s.sz() + 1);
                int sx0 = x + (d.sx() - s.sx()) / 2;
                out.add(new Placed(s.id(), sx0, sz0, s.sx(), s.sy(), s.sz(), true, d.id()));
            }
            x += d.sx() + 2 + corridor;
        }
        return out;
    }
}
