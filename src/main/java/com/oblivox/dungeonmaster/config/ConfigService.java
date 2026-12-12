package com.oblivox.dungeonmaster.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/** Carga, valida, migra y recarga los YAML globales sin lanzar excepciones al servidor. */
public final class ConfigService {
    public static final String[] FILES = {"config.yml", "parties.yml", "keys.yml", "rewards.yml", "bosses.yml",
            "economy.yml", "integrations.yml", "messages.yml", "permissions.yml"};
    private final JavaPlugin plugin;
    private volatile Map<String, YamlConfiguration> files = new HashMap<>();

    public ConfigService(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Devuelve la lista de errores/avisos; nunca lanza. Si un YAML es inválido mantiene la copia anterior. */
    public synchronized List<String> load() {
        List<String> errors = new ArrayList<>();
        Map<String, YamlConfiguration> next = new HashMap<>();
        for (String name : FILES) {
            File f = new File(plugin.getDataFolder(), name);
            if (!f.exists()) plugin.saveResource(name, false);
            YamlConfiguration jar = readJar(name);
            YamlConfiguration cfg = new YamlConfiguration();
            try {
                cfg.load(f);
            } catch (Exception e) {
                YamlConfiguration prev = files.get(name);
                errors.add(name + ": YAML inválido (" + e.getMessage().split("\n")[0] + "). Se usa "
                        + (prev != null ? "la copia cargada anteriormente" : "la configuración por defecto"));
                next.put(name, prev != null ? prev : jar);
                continue;
            }
            migrate(name, f, cfg, jar, errors);
            next.put(name, cfg);
        }
        files = next;
        validate(errors);
        return errors;
    }

    private void migrate(String name, File f, YamlConfiguration cfg, YamlConfiguration jar, List<String> errors) {
        int diskV = cfg.getInt("config-version", 0);
        int jarV = jar.getInt("config-version", 1);
        if (diskV >= jarV) return;
        try {
            Files.copy(f.toPath(), new File(plugin.getDataFolder(), name + ".bak-v" + diskV).toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
            int added = 0;
            for (String k : jar.getKeys(true)) {
                if (jar.isConfigurationSection(k)) continue;
                if (!cfg.isSet(k)) {
                    cfg.set(k, jar.get(k));
                    added++;
                }
            }
            cfg.set("config-version", jarV);
            cfg.save(f);
            errors.add(name + ": migrada de v" + diskV + " a v" + jarV + " (" + added + " claves nuevas, copia .bak creada)");
        } catch (Exception e) {
            errors.add(name + ": fallo al migrar (" + e.getMessage() + ")");
        }
    }

    private void validate(List<String> errors) {
        YamlConfiguration c = main();
        fix(c, "party.max-members", 1, 50, errors);
        fix(c, "party.invitations.expiration", 5, 3600, errors);
        fix(c, "instances.max-concurrent", 1, 500, errors);
        fix(c, "instances.slot-spacing", 128, 100000, errors);
        fix(c, "instances.blocks-per-tick", 100, 200000, errors);
        fix(c, "session.disconnect-grace-seconds", 0, 3600, errors);
        fix(c, "progression.max-level", 1, 1000, errors);
        String db = c.getString("database.type", "SQLITE").toUpperCase(Locale.ROOT);
        if (!db.equals("SQLITE") && !db.equals("MYSQL") && !db.equals("MARIADB")) {
            errors.add("config.yml: database.type inválido '" + db + "', usando SQLITE");
            c.set("database.type", "SQLITE");
        }
    }

    private void fix(YamlConfiguration c, String path, int min, int max, List<String> errors) {
        int v = c.getInt(path);
        if (v < min || v > max) {
            int fixed = Math.max(min, Math.min(max, v));
            errors.add("config.yml: " + path + "=" + v + " fuera de rango [" + min + "," + max + "], usando " + fixed);
            c.set(path, fixed);
        }
    }

    private YamlConfiguration readJar(String name) {
        var in = plugin.getResource(name);
        if (in == null) return new YamlConfiguration();
        return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    public YamlConfiguration get(String name) {
        YamlConfiguration c = files.get(name);
        return c != null ? c : new YamlConfiguration();
    }

    public YamlConfiguration main() {
        return get("config.yml");
    }
}
