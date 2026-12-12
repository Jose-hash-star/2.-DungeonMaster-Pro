package com.oblivox.dungeonmaster.integration;

import org.bukkit.inventory.ItemStack;

/** Adaptador de ItemsAdder: valida identificadores antes de entregar. */
public final class ItemsAdderAdapter {
    private static final String CS = "dev.lumine.itemsadder.api.CustomStack";

    public String init() {
        try {
            Class.forName(CS).getMethod("isInRegistry", String.class);
            return null;
        } catch (Throwable t) {
            return "API de ItemsAdder incompatible: " + t;
        }
    }

    public boolean exists(String namespacedId) {
        try {
            return (boolean) Reflect.callStatic(CS, "isInRegistry", new Class<?>[]{String.class}, namespacedId);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Devuelve el item o null si el id no es válido. */
    public ItemStack stack(String namespacedId, int amount) {
        try {
            Object cs = Reflect.callStatic(CS, "getInstance", new Class<?>[]{String.class}, namespacedId);
            if (cs == null) return null;
            ItemStack it = ((ItemStack) Reflect.call(cs, "getItemStack", new Class<?>[0])).clone();
            it.setAmount(Math.max(1, amount));
            return it;
        } catch (Throwable t) {
            return null;
        }
    }
}
