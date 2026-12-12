package com.oblivox.dungeonmaster.integration;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.api.DungeonIntegration;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.*;

/** Detecta plugins opcionales y activa solo los adaptadores disponibles. El núcleo nunca depende de ellos. */
public final class IntegrationManager {
    private final DungeonMasterPlugin plugin;
    private final Map<String, String> status = new LinkedHashMap<>();
    private final List<DungeonIntegration> custom = new ArrayList<>();
    private MythicAdapter mythic;
    private ItemsAdderAdapter itemsAdder;
    private ModelEngineAdapter modelEngine;

    public IntegrationManager(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public void detect() {
        status.clear();
        mythic = null; itemsAdder = null; modelEngine = null;
        YamlConfiguration c = plugin.cfg().get("integrations.yml");
        for (String name : new String[]{"MythicMobs", "ModelEngine", "ItemsAdder", "Vault", "PlayerPoints", "PlaceholderAPI",
                "WorldEdit", "WorldGuard", "LuckPerms", "Citizens", "ProtocolLib"}) {
            String key = "integrations." + name.toLowerCase(Locale.ROOT) + ".enabled";
            boolean enabled = c.getBoolean(key, true);
            var pl = Bukkit.getPluginManager().getPlugin(name);
            if (pl == null) { status.put(name, "no instalado"); continue; }
            String ver = pl.getDescription().getVersion();
            if (!enabled) { status.put(name, "desactivado en integrations.yml (v" + ver + ")"); continue; }
            String err = null;
            switch (name) {
                case "MythicMobs" -> { var a = new MythicAdapter(); err = a.init(); if (err == null) mythic = a; }
                case "ItemsAdder" -> { var a = new ItemsAdderAdapter(); err = a.init(); if (err == null) itemsAdder = a; }
                case "ModelEngine" -> { var a = new ModelEngineAdapter(); err = a.init(); if (err == null) modelEngine = a; }
                case "Vault", "PlayerPoints" -> { /* gestionados por EconomyService */ }
                default -> status.put(name, "detectado v" + ver + " (sin adaptador en esta versión)");
            }
            if (err != null) status.put(name, "ERROR: " + err);
            else if (!status.containsKey(name)) status.put(name, "activo v" + ver);
        }
        for (DungeonIntegration i : custom) status.put("ext:" + i.name(), "registrada por API");
        status.forEach((k, v) -> plugin.getLogger().info("Integración " + k + ": " + v));
    }

    public void register(DungeonIntegration i) {
        custom.add(i);
        try { i.enable(plugin.api()); } catch (Throwable t) { plugin.getLogger().warning("Integración externa " + i.name() + " falló: " + t); }
        status.put("ext:" + i.name(), "registrada por API");
    }

    public void shutdown() {
        for (DungeonIntegration i : custom) try { i.disable(); } catch (Throwable ignored) {}
    }

    public Map<String, String> status() { return status; }
    public MythicAdapter mythic() { return mythic; }
    public ItemsAdderAdapter itemsAdder() { return itemsAdder; }
    public ModelEngineAdapter modelEngine() { return modelEngine; }
}
