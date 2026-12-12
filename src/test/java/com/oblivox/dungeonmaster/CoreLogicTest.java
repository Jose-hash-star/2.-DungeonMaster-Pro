package com.oblivox.dungeonmaster;

import com.oblivox.dungeonmaster.dungeon.RoomLayout;
import com.oblivox.dungeonmaster.util.AmountRange;
import com.oblivox.dungeonmaster.util.XpCurve;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CoreLogicTest {
    @Test void amountRangeParsesSingleAndRange() {
        assertEquals(new AmountRange(3, 3), AmountRange.parse("3"));
        assertEquals(new AmountRange(1, 5), AmountRange.parse("5-1"));
        assertEquals(new AmountRange(1, 1), AmountRange.parse("abc"));
        Random r = new Random(1);
        for (int i = 0; i < 100; i++) { int v = AmountRange.parse("2-4").roll(r); assertTrue(v >= 2 && v <= 4); }
    }

    @Test void xpCurveIsMonotonic() {
        XpCurve c = new XpCurve(100, 1.5);
        assertEquals(0, c.totalXpForLevel(1));
        assertEquals(1, c.levelForXp(0, 50));
        long prev = 0;
        for (int l = 2; l < 30; l++) { long t = c.totalXpForLevel(l); assertTrue(t > prev); prev = t; }
        assertEquals(5, c.levelForXp(c.totalXpForLevel(5), 50));
        assertEquals(10, c.levelForXp(Long.MAX_VALUE, 10));
    }

    @Test void layoutChainsRoomsAndHangsSecretsNorth() {
        var secret = new RoomLayout.Dim("vault", 6, 4, 6, null);
        var chain = List.of(new RoomLayout.Dim("a", 10, 5, 10, null), new RoomLayout.Dim("b", 12, 5, 12, secret));
        var placed = RoomLayout.plan(chain, 6);
        assertEquals(3, placed.size());
        assertEquals(0, placed.get(0).x());
        assertEquals(10 + 2 + 6, placed.get(1).x());
        var sec = placed.get(2);
        assertTrue(sec.secret());
        assertEquals("b", sec.parent());
        // la sala secreta queda estrictamente al norte de la sala padre, separada por 2 bloques de pasillo
        assertEquals(placed.get(1).z() - 3, sec.z() + sec.sz() + 1);
    }
}
