package com.oblivox.dungeonmaster.dungeon;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;

import java.io.File;
import java.util.*;

/** Registro de mazmorras cargadas. reload() construye uno nuevo y lo intercambia atómicamente. */
public final class DungeonRegistry {
    private final DungeonMasterPlugin plugin;
    private volatile Map<String, DungeonDefinition> dungeons = new LinkedHashMap<>();

    public DungeonRegistry(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public File folder() {
        return new File(plugin.getDataFolder(), "dungeons");
    }

    public List<String> reload() {
        List<String> errors = new ArrayList<>();
        File dir = folder();
        if (!dir.exists()) dir.mkdirs();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml") || n.endsWith(".yaml"));
        if (files == null || files.length == 0) {
            for (String t : new String[]{"warden_abyss.yml", "dragon_dominion.yml"}) plugin.saveResource("dungeons/" + t, false);
            files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        }
        Map<String, DungeonDefinition> next = new LinkedHashMap<>();
        var globals = DungeonLoader.parseGlobalDifficulties(plugin.cfg().main().getConfigurationSection("difficulties"));
        Arrays.sort(files);
        for (File f : files) {
            DungeonDefinition d = new DungeonLoader(globals, errors).load(f);
            if (d != null) next.put(d.id, d);
        }
        dungeons = next;
        return errors;
    }

    public DungeonDefinition get(String id) {
        return id == null ? null : dungeons.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<DungeonDefinition> all() {
        return dungeons.values();
    }

    public List<String> ids() {
        return new ArrayList<>(dungeons.keySet());
    }
}
