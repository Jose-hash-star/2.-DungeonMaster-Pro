package com.oblivox.dungeonmaster.integration;

import org.bukkit.Location;
import org.bukkit.entity.Entity;

import java.lang.reflect.Method;
import java.util.Optional;

/** Adaptador de MythicMobs 5.x (reflexión; nunca recrea su funcionalidad). */
public final class MythicAdapter {
    private Object helper, mobManager;
    private Method spawn;

    public String init() {
        try {
            Class<?> mb = Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
            Object inst = mb.getMethod("inst").invoke(null);
            helper = mb.getMethod("getAPIHelper").invoke(inst);
            mobManager = mb.getMethod("getMobManager").invoke(inst);
            spawn = Class.forName("io.lumine.mythic.bukkit.BukkitAPIHelper").getMethod("spawnMythicMob", String.class, Location.class);
            return null;
        } catch (Throwable t) {
            return "API de MythicMobs incompatible: " + t;
        }
    }

    public boolean exists(String id) {
        try {
            Object o = Class.forName("io.lumine.mythic.core.mobs.MobExecutor").getMethod("getMythicMob", String.class).invoke(mobManager, id);
            return o instanceof Optional<?> opt && opt.isPresent();
        } catch (Throwable t) {
            return false;
        }
    }

    public Entity spawn(String id, Location loc) {
        try {
            Object e = spawn.invoke(helper, id, loc);
            return e instanceof Entity en ? en : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
