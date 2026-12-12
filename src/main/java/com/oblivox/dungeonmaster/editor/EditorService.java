package com.oblivox.dungeonmaster.editor;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.DungeonDefinition;
import com.oblivox.dungeonmaster.dungeon.DungeonLoader;
import com.oblivox.dungeonmaster.instance.DungeonInstance;
import com.oblivox.dungeonmaster.instance.InstanceManager;
import com.oblivox.dungeonmaster.instance.RoomRuntime;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.function.Consumer;

/**
 * Editor en el juego: crea/duplica/edita mazmorras sin tocar código. Cada cambio se valida con el cargador real;
 * si el resultado es inválido se revierte automáticamente al archivo anterior.
 */
public final class EditorService {
    private final DungeonMasterPlugin plugin;
    private final Map<UUID, int[][]> selection = new HashMap<>(); // [0]=pos1, [1]=pos2 relativos a la sala

    public EditorService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    private File file(String id) { return new File(plugin.registry().folder(), id + ".yml"); }

    public static boolean validId(String id) { return id != null && id.matches("[a-z0-9_\\-]{2,40}"); }

    /** Aplica un cambio con validación y rollback. Devuelve null si OK o el mensaje de error. */
    public String edit(String id, Consumer<YamlConfiguration> change) {
        File f = file(id);
        if (!f.exists()) return "Mazmorra inexistente: " + id;
        File bak = new File(f.getParentFile(), "." + id + ".bak");
        try {
            Files.copy(f.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING);
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            change.accept(y);
            y.save(f);
            List<String> errs = new ArrayList<>();
            var globals = DungeonLoader.parseGlobalDifficulties(plugin.cfg().main().getConfigurationSection("difficulties"));
            DungeonDefinition d = new DungeonLoader(globals, errs).load(f);
            if (d == null) {
                Files.copy(bak.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
                return "Cambio rechazado: " + String.join("; ", errs);
            }
            plugin.registry().reload();
            return null;
        } catch (IOException e) {
            return "Error de E/S: " + e.getMessage();
        }
    }

    public String setEnabled(String id, boolean value) { return edit(id, y -> y.set("enabled", value)); }

    public String create(String id, String display) {
        if (!validId(id)) return "ID inválido (usa a-z, 0-9, _ y -)";
        File f = file(id);
        if (f.exists()) return "Ya existe";
        YamlConfiguration y = new YamlConfiguration();
        y.set("display-name", display == null ? id : display);
        y.set("type", "NORMAL");
        y.set("enabled", false);
        y.set("icon", "IRON_SWORD");
        y.set("players.min", 1); y.set("players.max", 4);
        y.set("sequence.mode", "FIXED");
        y.set("sequence.fixed", List.of("start", "boss"));
        y.set("rooms.start.type", "ENTRANCE");
        y.set("rooms.start.size", List.of(12, 5, 12));
        y.set("rooms.start.checkpoint", true);
        y.set("rooms.boss.type", "BOSS");
        y.set("rooms.boss.size", List.of(20, 8, 20));
        y.set("rooms.boss.boss", "warden_overlord");
        y.set("rewards.completion", "starter_completion");
        try { y.save(f); } catch (IOException e) { return e.getMessage(); }
        plugin.registry().reload();
        return null;
    }

    public String duplicate(String src, String dst) {
        if (!validId(dst)) return "ID inválido";
        File s = file(src), d = file(dst);
        if (!s.exists()) return "Origen inexistente";
        if (d.exists()) return "El destino ya existe";
        try {
            Files.copy(s.toPath(), d.toPath());
            YamlConfiguration y = YamlConfiguration.loadConfiguration(d);
            y.set("template", false);
            y.set("display-name", y.getString("display-name", src) + " (copia)");
            y.save(d);
        } catch (IOException e) { return e.getMessage(); }
        plugin.registry().reload();
        return null;
    }

    /** Restablece una plantilla incluida (hace copia .bak del archivo actual). */
    public String resetTemplate(String id) {
        if (!id.equals("warden_abyss") && !id.equals("dragon_dominion")) return "Solo las plantillas incluidas se pueden restablecer";
        File f = file(id);
        try {
            if (f.exists()) Files.copy(f.toPath(), new File(f.getParentFile(), id + ".yml.bak-" + System.currentTimeMillis()).toPath());
            plugin.saveResource("dungeons/" + id + ".yml", true);
        } catch (IOException e) { return e.getMessage(); }
        plugin.registry().reload();
        return null;
    }

    // ---------- previsualización y posiciones ----------
    public void preview(Player p, String id) {
        DungeonDefinition d = plugin.registry().get(id);
        if (d == null) { plugin.lang().send(p, "dungeon.unknown", "dungeon", id); return; }
        plugin.instances().start(d, d.difficulty(null), List.of(p), null, true, new InstanceManager.Callback() {
            @Override public void started(DungeonInstance in) {}
            @Override public void failed(String reason) { plugin.lang().send(p, "entry.start-failed", "reason", reason); }
        });
    }

    public DungeonInstance editInstance(Player p) {
        DungeonInstance in = plugin.instances().byPlayer(p.getUniqueId());
        return in != null && in.edit ? in : null;
    }

    public RoomRuntime roomAt(DungeonInstance in, Location l) {
        for (RoomRuntime r : in.allRooms()) if (r.contains(l)) return r;
        return null;
    }

    public double[] local(RoomRuntime r, Location l) {
        return new double[]{l.getX() - r.minX, l.getY() - r.minY, l.getZ() - r.minZ};
    }

    public void select(Player p, int which) {
        selection.computeIfAbsent(p.getUniqueId(), k -> new int[2][]);
        DungeonInstance in = editInstance(p);
        RoomRuntime r = in == null ? null : roomAt(in, p.getLocation());
        if (r == null) { plugin.lang().send(p, "editor.not-in-room"); return; }
        Location l = p.getLocation();
        selection.get(p.getUniqueId())[which] = new int[]{l.getBlockX() - r.minX, l.getBlockY() - r.minY, l.getBlockZ() - r.minZ};
        plugin.lang().send(p, "editor.pos-set", "n", which + 1, "pos", Arrays.toString(selection.get(p.getUniqueId())[which]));
    }

    public int[][] selection(Player p) { return selection.get(p.getUniqueId()); }

    public static Object parseValue(String s) {
        if (s.equalsIgnoreCase("true") || s.equalsIgnoreCase("false")) return Boolean.parseBoolean(s);
        try { return Integer.parseInt(s); } catch (NumberFormatException ignored) {}
        try { return Double.parseDouble(s); } catch (NumberFormatException ignored) {}
        return s;
    }

    @SuppressWarnings("unchecked")
    public static void appendMap(YamlConfiguration y, String path, Map<String, Object> entry) {
        List<Map<?, ?>> l = new ArrayList<>(y.getMapList(path));
        l.add(entry);
        y.set(path, l);
    }
}
