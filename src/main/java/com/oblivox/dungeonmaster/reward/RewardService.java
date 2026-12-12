package com.oblivox.dungeonmaster.reward;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.util.AmountRange;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;

/**
 * Recompensas con transacciones persistentes. Cada recompensa tiene un id determinista (PK en BD), por lo que no
 * puede crearse dos veces; la entrega usa PENDING -> DELIVERED con UPDATE condicional (como máximo una vez).
 */
public final class RewardService {
    private final DungeonMasterPlugin plugin;
    private final Random rnd = new Random();
    private final Map<String, BiPredicate<Player, String>> custom = new ConcurrentHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    public RewardService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public void registerType(String type, BiPredicate<Player, String> handler) {
        custom.put(type.toUpperCase(Locale.ROOT), handler);
    }

    // ---------- tiradas ----------
    public boolean tableExists(String id) {
        return id != null && plugin.cfg().get("rewards.yml").isConfigurationSection("tables." + id);
    }

    public List<String> roll(String tableId, double multiplier) {
        List<String> out = new ArrayList<>();
        if (tableId == null) return out;
        YamlConfiguration c = plugin.cfg().get("rewards.yml");
        if (!c.isConfigurationSection("tables." + tableId)) {
            if (warned.add("table:" + tableId)) plugin.getLogger().warning("Tabla de recompensas inexistente: " + tableId);
            return out;
        }
        List<Map<?, ?>> entries = c.getMapList("tables." + tableId + ".entries");
        String mode = c.getString("tables." + tableId + ".mode", "CHANCE").toUpperCase(Locale.ROOT);
        if (mode.equals("WEIGHTED")) {
            int rolls = Math.max(1, c.getInt("tables." + tableId + ".rolls", 1));
            double total = 0;
            for (Map<?, ?> e : entries) total += num(e.get("weight"), 1);
            for (int i = 0; i < rolls && total > 0; i++) {
                double r = rnd.nextDouble() * total, acc = 0;
                for (Map<?, ?> e : entries) {
                    acc += num(e.get("weight"), 1);
                    if (r <= acc) { line(e, multiplier, out); break; }
                }
            }
        } else {
            for (Map<?, ?> e : entries) if (rnd.nextDouble() * 100.0 < num(e.get("chance"), 100)) line(e, multiplier, out);
        }
        return out;
    }

    private static double num(Object o, double def) {
        return o instanceof Number n ? n.doubleValue() : def;
    }

    private void line(Map<?, ?> e, double mult, List<String> out) {
        String type = String.valueOf(e.get("type")).toUpperCase(Locale.ROOT);
        int amt = Math.max(1, (int) Math.round(AmountRange.parse(e.get("amount")).roll(rnd) * mult));
        String item = e.get("item") == null ? "" : String.valueOf(e.get("item"));
        switch (type) {
            case "ITEM" -> out.add("ITEM|" + item + "|" + amt);
            case "ITEMSADDER" -> out.add("IA|" + item + "|" + amt + "|" + (e.get("fallback") == null ? "" : e.get("fallback")));
            case "MONEY" -> out.add("MONEY|" + amt);
            case "XP" -> out.add("XP|" + amt);
            case "KEY" -> out.add("KEY|" + item + "|" + Math.max(1, AmountRange.parse(e.get("amount")).roll(rnd)));
            case "COMMAND" -> out.add("CMD|" + e.get("command"));
            default -> out.add(type + "|" + item + "|" + amt);
        }
    }

    // ---------- transacciones ----------
    public CompletableFuture<Boolean> grant(UUID player, String txId, String source, List<String> lines) {
        if (lines.isEmpty()) return CompletableFuture.completedFuture(false);
        String sql = plugin.db().insertIgnore() + " reward_tx(id,uuid,source,status,payload,created,delivered) VALUES(?,?,?,'PENDING',?,?,0)";
        return plugin.db().update(sql, txId, player.toString(), source, String.join("\n", lines), System.currentTimeMillis())
                .thenApply(n -> {
                    if (n > 0) plugin.sync(() -> { Player p = Bukkit.getPlayer(player); if (p != null) deliverPending(p); });
                    return n > 0;
                }).exceptionally(t -> false);
    }

    public void deliverPending(Player p) {
        if (plugin.instances().byPlayer(p.getUniqueId()) != null) return;
        UUID id = p.getUniqueId();
        plugin.db().query("SELECT id,payload FROM reward_tx WHERE uuid=? AND status='PENDING' ORDER BY created",
                rs -> new String[]{rs.getString(1), rs.getString(2)}, id.toString()).thenAccept(list -> {
            for (String[] tx : list) {
                plugin.db().update("UPDATE reward_tx SET status='DELIVERED', delivered=? WHERE id=? AND status='PENDING'",
                        System.currentTimeMillis(), tx[0]).thenAccept(n -> {
                    if (n != 1) return; // otro hilo ya lo entregó
                    plugin.sync(() -> {
                        Player pl = Bukkit.getPlayer(id);
                        if (pl == null || plugin.instances().byPlayer(id) != null) {
                            plugin.db().update("UPDATE reward_tx SET status='PENDING' WHERE id=? AND status='DELIVERED'", tx[0]);
                            return;
                        }
                        for (String line : tx[1].split("\n")) {
                            try { give(pl, line); }
                            catch (Throwable t) { plugin.getLogger().warning("Fallo al entregar '" + line + "': " + t); }
                        }
                    });
                });
            }
        });
    }

    public CompletableFuture<List<String[]>> list(UUID id) {
        return plugin.db().query("SELECT id,status,source FROM reward_tx WHERE uuid=? ORDER BY created DESC LIMIT 20",
                rs -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3)}, id.toString());
    }

    public CompletableFuture<Integer> reissue(String txId) {
        return plugin.db().update("UPDATE reward_tx SET status='PENDING' WHERE id=?", txId);
    }

    // ---------- entrega ----------
    private void give(Player p, String line) {
        String[] f = line.split("\\|", -1);
        switch (f[0]) {
            case "ITEM" -> {
                Material m = Material.matchMaterial(f[1]);
                if (m == null) { plugin.getLogger().warning("Material de recompensa inválido: " + f[1]); return; }
                giveItem(p, new ItemStack(m, Integer.parseInt(f[2])));
            }
            case "IA" -> {
                ItemStack it = plugin.integrations().itemsAdder() == null ? null : plugin.integrations().itemsAdder().stack(f[1], Integer.parseInt(f[2]));
                if (it == null && !f[3].isEmpty()) {
                    Material m = Material.matchMaterial(f[3]);
                    if (m != null) it = new ItemStack(m, Integer.parseInt(f[2]));
                }
                if (it == null) {
                    if (warned.add("ia:" + f[1])) plugin.getLogger().warning("Item de ItemsAdder no válido o ItemsAdder ausente: " + f[1]);
                    return;
                }
                giveItem(p, it);
            }
            case "MONEY" -> { if (!plugin.economy().deposit(p.getUniqueId(), Double.parseDouble(f[1]))) plugin.getLogger().warning("No se pudo ingresar dinero a " + p.getName()); }
            case "XP" -> plugin.progression().addXp(p.getUniqueId(), p.getName(), Long.parseLong(f[1]));
            case "KEY" -> {
                ItemStack k = plugin.keys().create(f[1], Integer.parseInt(f[2]));
                if (k != null) giveItem(p, k);
            }
            case "CMD" -> {
                if (!plugin.cfg().get("rewards.yml").getBoolean("allow-commands", false)) { plugin.getLogger().warning("Recompensa COMMAND ignorada (allow-commands=false)"); return; }
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), f[1].replace("%player%", p.getName()));
            }
            default -> {
                BiPredicate<Player, String> h = custom.get(f[0]);
                if (h != null) h.test(p, f.length > 1 ? f[1] : "");
                else plugin.getLogger().warning("Tipo de recompensa desconocido: " + f[0]);
            }
        }
    }

    private void giveItem(Player p, ItemStack it) {
        Map<Integer, ItemStack> left = p.getInventory().addItem(it);
        for (ItemStack l : left.values()) p.getWorld().dropItem(p.getLocation(), l);
        plugin.lang().send(p, "reward.item", "item", it.getType().name().toLowerCase(Locale.ROOT).replace('_', ' '), "amount", it.getAmount());
    }

    /** Resumen legible de líneas para mostrar al jugador. */
    public String describe(List<String> lines) {
        List<String> parts = new ArrayList<>();
        for (String l : lines) {
            String[] f = l.split("\\|", -1);
            switch (f[0]) {
                case "ITEM", "IA", "KEY" -> parts.add(f[2] + "x " + f[1]);
                case "MONEY" -> parts.add(f[1] + " $");
                case "XP" -> parts.add(f[1] + " XP");
                default -> parts.add(f[0]);
            }
        }
        return String.join(", ", parts);
    }
}
