package com.oblivox.dungeonmaster.integration;

import org.bukkit.entity.Entity;

import java.lang.reflect.Method;

/** Adaptador de ModelEngine R4: aplica un modelo a una entidad (los modelos de MythicMobs los gestiona MythicMobs). */
public final class ModelEngineAdapter {
    private static final String API = "com.ticxo.modelengine.api.ModelEngineAPI";

    public String init() {
        try {
            Class.forName(API);
            return null;
        } catch (Throwable t) {
            return "API de ModelEngine no disponible: " + t;
        }
    }

    public boolean apply(Entity entity, String modelId) {
        try {
            Object modeled = Reflect.callStatic(API, "createModeledEntity", new Class<?>[]{Entity.class}, entity);
            Object active = Reflect.callStatic(API, "createActiveModel", new Class<?>[]{String.class}, modelId);
            if (modeled == null || active == null) return false;
            for (Method m : modeled.getClass().getMethods()) {
                if (m.getName().equals("addModel") && m.getParameterCount() == 2) {
                    m.invoke(modeled, active, true);
                    try { Reflect.call(modeled, "setBaseEntityVisible", new Class<?>[]{boolean.class}, false); } catch (Throwable ignored) {}
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
