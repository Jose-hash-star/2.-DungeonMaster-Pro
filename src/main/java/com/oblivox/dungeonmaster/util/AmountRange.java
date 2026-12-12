package com.oblivox.dungeonmaster.util;

import java.util.Random;

/** Rango entero "N" o "A-B" usado en recompensas y apariciones. */
public record AmountRange(int min, int max) {
    public static AmountRange parse(Object o) {
        if (o == null) return new AmountRange(1, 1);
        String s = o.toString().trim();
        try {
            int i = s.indexOf('-', 1);
            if (i > 0) {
                int a = Integer.parseInt(s.substring(0, i).trim());
                int b = Integer.parseInt(s.substring(i + 1).trim());
                return new AmountRange(Math.min(a, b), Math.max(a, b));
            }
            int v = Integer.parseInt(s);
            return new AmountRange(v, v);
        } catch (NumberFormatException e) {
            return new AmountRange(1, 1);
        }
    }

    public int roll(Random r) {
        return min == max ? min : min + r.nextInt(max - min + 1);
    }
}
