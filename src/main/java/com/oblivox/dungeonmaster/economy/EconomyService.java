package com.oblivox.dungeonmaster.economy;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.UUID;

/** Economía opcional: Vault o PlayerPoints. No hay economía interna (no se puede mantener de forma segura aquí). */
public final class EconomyService {
    private final DungeonMasterPlugin plugin;
    private String provider = "NONE";
    private Object vault;
    private Object points;

    public EconomyService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public void init() {
        provider = "NONE"; vault = null; points = null;
        var c = plugin.cfg().get("economy.yml");
        if (!c.getBoolean("enabled", true)) return;
        String want = c.getString("provider", "AUTO").toUpperCase(Locale.ROOT);
        if ((want.equals("AUTO") || want.equals("VAULT")) && Bukkit.getPluginManager().getPlugin("Vault") != null
                && plugin.cfg().get("integrations.yml").getBoolean("integrations.vault.enabled", true)) {
            try {
                Class<?> eco = Class.forName("net.milkbowl.vault.economy.Economy");
                RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(eco);
                if (rsp != null) { vault = rsp.getProvider(); provider = "VAULT"; }
            } catch (Throwable t) { plugin.getLogger().warning("Vault presente pero API incompatible: " + t); }
        }
        if (provider.equals("NONE") && (want.equals("AUTO") || want.equals("PLAYERPOINTS")) && Bukkit.getPluginManager().getPlugin("PlayerPoints") != null
                && plugin.cfg().get("integrations.yml").getBoolean("integrations.playerpoints.enabled", true)) {
            try {
                Object pp = Class.forName("org.black_ixx.playerpoints.PlayerPoints").getMethod("getInstance").invoke(null);
                points = pp.getClass().getMethod("getAPI").invoke(pp);
                provider = "PLAYERPOINTS";
            } catch (Throwable t) { plugin.getLogger().warning("PlayerPoints presente pero API incompatible: " + t); }
        }
        plugin.getLogger().info("Economía: " + provider);
    }

    public boolean available() { return !provider.equals("NONE"); }
    public String provider() { return provider; }

    public boolean has(Player p, double amount) {
        if (amount <= 0) return true;
        if (!available()) return !plugin.cfg().get("economy.yml").getBoolean("require-provider-for-prices", false);
        try {
            if (vault != null) return (boolean) call(vault, "has", new Class<?>[]{OfflinePlayer.class, double.class}, p, amount);
            return (int) call(points, "look", new Class<?>[]{UUID.class}, p.getUniqueId()) >= (int) Math.ceil(amount);
        } catch (Throwable t) { return false; }
    }

    /** true si se cobró (o no hay nada que cobrar). */
    public boolean withdraw(Player p, double amount) {
        if (amount <= 0 || !available()) return true;
        try {
            if (vault != null) {
                Object r = call(vault, "withdrawPlayer", new Class<?>[]{OfflinePlayer.class, double.class}, p, amount);
                return (boolean) call(r, "transactionSuccess", new Class<?>[0]);
            }
            return (boolean) call(points, "take", new Class<?>[]{UUID.class, int.class}, p.getUniqueId(), (int) Math.ceil(amount));
        } catch (Throwable t) { return false; }
    }

    public boolean deposit(UUID id, double amount) {
        if (amount <= 0 || !available()) return false;
        try {
            if (vault != null) {
                Object r = call(vault, "depositPlayer", new Class<?>[]{OfflinePlayer.class, double.class}, Bukkit.getOfflinePlayer(id), amount);
                return (boolean) call(r, "transactionSuccess", new Class<?>[0]);
            }
            return (boolean) call(points, "give", new Class<?>[]{UUID.class, int.class}, id, (int) Math.ceil(amount));
        } catch (Throwable t) { return false; }
    }

    private static Object call(Object o, String m, Class<?>[] types, Object... args) throws Exception {
        Method me = o.getClass().getMethod(m, types);
        return me.invoke(o, args);
    }
}
