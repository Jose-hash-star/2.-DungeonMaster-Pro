package com.oblivox.dungeonmaster.util;

/** Curva de nivel: XP total necesaria para el nivel L = base * (L-1)^exponent. */
public final class XpCurve {
    private final double base, exponent;

    public XpCurve(double base, double exponent) {
        this.base = Math.max(1, base);
        this.exponent = Math.max(0.1, exponent);
    }

    public long totalXpForLevel(int level) {
        if (level <= 1) return 0;
        return (long) (base * Math.pow(level - 1, exponent));
    }

    public int levelForXp(long xp, int maxLevel) {
        int l = 1;
        while (l < maxLevel && xp >= totalXpForLevel(l + 1)) l++;
        return l;
    }
}
