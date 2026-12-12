package com.oblivox.dungeonmaster.util;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.potion.PotionEffectType;

/** Capa de compatibilidad entre versiones de Paper (nombres de atributos, registros, reglas de juego). */
public final class Compat {
    private Compat() {}

    public static Attribute attribute(String name) {
        for (String k : new String[]{name, "generic." + name}) {
            try {
                Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(k));
                if (a != null) return a;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static void multiplyAttribute(LivingEntity e, String name, double mult) {
        if (mult == 1.0) return;
        Attribute a = attribute(name);
        if (a == null) return;
        AttributeInstance inst = e.getAttribute(a);
        if (inst != null) inst.setBaseValue(inst.getBaseValue() * mult);
    }

    public static void fillHealth(LivingEntity e) {
        Attribute a = attribute("max_health");
        if (a == null) return;
        AttributeInstance inst = e.getAttribute(a);
        if (inst != null) e.setHealth(Math.max(1.0, inst.getValue()));
    }

    public static double maxHealth(LivingEntity e) {
        Attribute a = attribute("max_health");
        AttributeInstance inst = a == null ? null : e.getAttribute(a);
        return inst == null ? e.getHealth() : inst.getValue();
    }

    public static EntityType entityType(String name) {
        if (name == null) return null;
        try {
            return Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(name.toLowerCase(java.util.Locale.ROOT)));
        } catch (Throwable t) {
            return null;
        }
    }

    public static PotionEffectType effect(String name) {
        try {
            return Registry.POTION_EFFECT_TYPE.get(NamespacedKey.minecraft(name.toLowerCase(java.util.Locale.ROOT)));
        } catch (Throwable t) {
            return null;
        }
    }

    public static void particle(World w, String name, Location loc, int count, double spread) {
        try {
            Particle p = Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft(name));
            if (p != null) w.spawnParticle(p, loc, count, spread, spread, spread, 0);
        } catch (Throwable ignored) {}
    }

    public static void sound(World w, Location loc, String key, float vol, float pitch) {
        try {
            w.playSound(loc, key, SoundCategory.MASTER, vol, pitch);
        } catch (Throwable ignored) {}
    }

    /** Aplica reglas de juego sin romper si cambian de nombre entre versiones. */
    public static void gameRule(World w, String legacyName, Object value) {
        try {
            @SuppressWarnings("unchecked")
            GameRule<Object> r = (GameRule<Object>) GameRule.getByName(legacyName);
            if (r != null) w.setGameRule(r, value);
        } catch (Throwable ignored) {}
    }
}
