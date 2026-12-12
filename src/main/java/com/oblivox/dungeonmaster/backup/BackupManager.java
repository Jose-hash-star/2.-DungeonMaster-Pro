package com.oblivox.dungeonmaster.backup;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.scheduler.BukkitTask;

import java.io.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Copias de seguridad manuales y automáticas (ZIP): configuración, mazmorras, idiomas, cofres de botín y
 * la base de datos SQLite (VACUUM INTO, consistente). La restauración de BD se aplica al siguiente arranque.
 */
public final class BackupManager {
    private final DungeonMasterPlugin plugin;
    private BukkitTask task;

    public BackupManager(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    private File dir() { File d = new File(plugin.getDataFolder(), "backups"); d.mkdirs(); return d; }

    private File marker() { return new File(plugin.getDataFolder(), "data/restore.pending"); }

    public void startAuto() {
        var c = plugin.cfg().main();
        if (!c.getBoolean("backup.auto.enabled", true)) return;
        long ticks = Math.max(1, c.getLong("backup.auto.interval-hours", 12)) * 72000L;
        task = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> create("auto", null), ticks, ticks);
    }

    public void stop() { if (task != null) task.cancel(); }

    public void create(String reason, CommandSender notify) {
        String name = "backup-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".zip";
        File out = new File(dir(), name);
        File dbCopy = new File(plugin.getDataFolder(), "data/backup-tmp.db");
        plugin.db().snapshotTo(dbCopy).whenComplete((dbOk, err) -> {
            try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
                for (String f : com.oblivox.dungeonmaster.config.ConfigService.FILES) add(z, new File(plugin.getDataFolder(), f), f);
                addDir(z, new File(plugin.getDataFolder(), "dungeons"), "dungeons");
                addDir(z, new File(plugin.getDataFolder(), "languages"), "languages");
                add(z, new File(plugin.getDataFolder(), "data/lootchests.yml"), "data/lootchests.yml");
                if (Boolean.TRUE.equals(dbOk) && dbCopy.exists()) add(z, dbCopy, "dungeonmaster.db");
                plugin.getLogger().info("Backup creado (" + reason + "): " + name);
                rotate();
                if (notify != null) plugin.sync(() -> plugin.lang().send(notify, "backup.created", "file", name));
            } catch (IOException e) {
                plugin.getLogger().warning("Fallo al crear backup: " + e);
                if (notify != null) plugin.sync(() -> plugin.lang().send(notify, "backup.failed", "error", String.valueOf(e.getMessage())));
            } finally {
                dbCopy.delete();
            }
        });
    }

    private void add(ZipOutputStream z, File f, String entry) throws IOException {
        if (!f.exists() || !f.isFile()) return;
        z.putNextEntry(new ZipEntry(entry));
        Files.copy(f.toPath(), z);
        z.closeEntry();
    }

    private void addDir(ZipOutputStream z, File d, String prefix) throws IOException {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) if (f.isFile() && !f.getName().startsWith(".")) add(z, f, prefix + "/" + f.getName());
    }

    private void rotate() {
        int keep = Math.max(1, plugin.cfg().main().getInt("backup.keep", 10));
        File[] fs = dir().listFiles((d, n) -> n.endsWith(".zip"));
        if (fs == null || fs.length <= keep) return;
        Arrays.sort(fs, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < fs.length - keep; i++) fs[i].delete();
    }

    public List<String> list() {
        File[] fs = dir().listFiles((d, n) -> n.endsWith(".zip"));
        List<String> out = new ArrayList<>();
        if (fs != null) { Arrays.sort(fs); for (File f : fs) out.add(f.getName()); }
        return out;
    }

    private static boolean allowed(String n) {
        if (n.contains("..") || n.startsWith("/") || n.contains("\\")) return false;
        return n.equals("dungeonmaster.db") || n.equals("data/lootchests.yml") || n.startsWith("dungeons/") || n.startsWith("languages/")
                || Arrays.asList(com.oblivox.dungeonmaster.config.ConfigService.FILES).contains(n);
    }

    /** Restaura configuraciones y mazmorras al instante; la BD queda marcada para restaurarse en el próximo arranque. */
    public void restore(String name, CommandSender sender) {
        File zip = new File(dir(), name);
        if (!zip.getName().equals(name) || !zip.exists()) { plugin.lang().send(sender, "backup.not-found", "file", name); return; }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            boolean hasDb = false;
            try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
                ZipEntry e;
                while ((e = in.getNextEntry()) != null) {
                    String n = e.getName();
                    if (!allowed(n)) continue;
                    if (n.equals("dungeonmaster.db")) { hasDb = true; continue; }
                    Path target = plugin.getDataFolder().toPath().resolve(n).normalize();
                    if (!target.startsWith(plugin.getDataFolder().toPath())) continue;
                    Files.createDirectories(target.getParent());
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                if (hasDb && !plugin.db().isMysql()) {
                    marker().getParentFile().mkdirs();
                    Files.writeString(marker().toPath(), name);
                }
                final boolean db = hasDb && !plugin.db().isMysql();
                plugin.sync(() -> {
                    plugin.reloadAll();
                    plugin.lang().send(sender, db ? "backup.restored-restart" : "backup.restored", "file", name);
                });
            } catch (IOException ex) {
                plugin.sync(() -> plugin.lang().send(sender, "backup.failed", "error", String.valueOf(ex.getMessage())));
            }
        });
    }

    /** Se llama antes de abrir la base de datos en onEnable. */
    public void applyPendingRestore() {
        File m = marker();
        if (!m.exists()) return;
        try {
            String name = Files.readString(m.toPath()).trim();
            File zip = new File(dir(), name);
            Path dbPath = plugin.getDataFolder().toPath().resolve("data/dungeonmaster.db");
            if (zip.exists() && zip.getName().equals(name)) {
                try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
                    ZipEntry e;
                    while ((e = in.getNextEntry()) != null) {
                        if (!e.getName().equals("dungeonmaster.db")) continue;
                        if (Files.exists(dbPath)) Files.move(dbPath, dbPath.resolveSibling("dungeonmaster.db.pre-restore"), StandardCopyOption.REPLACE_EXISTING);
                        Files.deleteIfExists(dbPath.resolveSibling("dungeonmaster.db-wal"));
                        Files.deleteIfExists(dbPath.resolveSibling("dungeonmaster.db-shm"));
                        Files.copy(in, dbPath, StandardCopyOption.REPLACE_EXISTING);
                        plugin.getLogger().info("Base de datos restaurada desde " + name + " (copia previa: dungeonmaster.db.pre-restore)");
                    }
                }
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo aplicar la restauración pendiente: " + ex);
        } finally {
            m.delete();
        }
    }
}
