package com.oblivox.dungeonmaster.key;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.util.Text;
import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.*;

/** Llaves de mazmorra (entrada) y llaves de botín (cofres de recompensa), con 7 rarezas configurables. */
public final class KeyService {
    private final DungeonMasterPlugin plugin;
    private final NamespacedKey kId, kIssued;
    private final List<NamespacedKey> recipes = new ArrayList<>();
    private YamlConfiguration lootData = new YamlConfiguration();
    private File lootFile;

    public KeyService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
        this.kId = new NamespacedKey(plugin, "dm_key");
        this.kIssued = new NamespacedKey(plugin, "dm_key_issued");
    }

    public void reload() {
        for (NamespacedKey k : recipes) Bukkit.removeRecipe(k);
        recipes.clear();
        YamlConfiguration c = cfg();
        ConfigurationSection cr = c.getConfigurationSection("crafting");
        if (cr != null) for (String id : cr.getKeys(false)) {
            try {
                ItemStack result = create(id, 1, false);
                if (result == null) continue;
                NamespacedKey nk = new NamespacedKey(plugin, "key_" + id);
                ShapedRecipe r = new ShapedRecipe(nk, result);
                List<String> shape = cr.getStringList(id + ".shape");
                r.shape(shape.toArray(new String[0]));
                ConfigurationSection ing = cr.getConfigurationSection(id + ".ingredients");
                if (ing != null) for (String ch : ing.getKeys(false)) {
                    Material m = Material.matchMaterial(ing.getString(ch, ""));
                    if (m != null) r.setIngredient(ch.charAt(0), m);
                }
                Bukkit.addRecipe(r);
                recipes.add(nk);
            } catch (Exception e) {
                plugin.getLogger().warning("Receta de llave '" + id + "' inválida: " + e.getMessage());
            }
        }
        lootFile = new File(plugin.getDataFolder(), "data/lootchests.yml");
        lootData = YamlConfiguration.loadConfiguration(lootFile);
    }

    public void shutdown() {
        for (NamespacedKey k : recipes) Bukkit.removeRecipe(k);
        recipes.clear();
    }

    private YamlConfiguration cfg() { return plugin.cfg().get("keys.yml"); }

    public Set<String> ids() {
        ConfigurationSection s = cfg().getConfigurationSection("keys");
        return s == null ? Set.of() : s.getKeys(false);
    }

    public boolean exists(String id) { return cfg().isConfigurationSection("keys." + id); }

    public String type(String id) { return cfg().getString("keys." + id + ".type", "DUNGEON").toUpperCase(Locale.ROOT); }

    public double price(String id) { return cfg().getDouble("keys." + id + ".price", 0); }

    public String displayName(String id) { return cfg().getString("keys." + id + ".name", id); }

    private String rarityColor(String rarity) { return cfg().getString("rarities." + rarity + ".color", "<white>"); }

    private String rarityName(String rarity) { return cfg().getString("rarities." + rarity + ".display", rarity); }

    public ItemStack create(String id, int amount) { return create(id, amount, true); }

    public ItemStack create(String id, int amount, boolean stamp) {
        ConfigurationSection s = cfg().getConfigurationSection("keys." + id);
        if (s == null) { plugin.getLogger().warning("Llave inexistente: " + id); return null; }
        ItemStack item = null;
        String ia = s.getString("itemsadder", "");
        boolean fromIA = false;
        if (!ia.isEmpty() && plugin.integrations().itemsAdder() != null) {
            item = plugin.integrations().itemsAdder().stack(ia, 1);
            fromIA = item != null;
            if (item == null) plugin.getLogger().warning("Llave '" + id + "': id de ItemsAdder inválido '" + ia + "', usando material");
        }
        if (item == null) {
            Material m = Material.matchMaterial(s.getString("material", "TRIPWIRE_HOOK"));
            item = new ItemStack(m == null ? Material.TRIPWIRE_HOOK : m);
        }
        item.setAmount(Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        String rarity = s.getString("rarity", "COMMON").toUpperCase(Locale.ROOT);
        if (!fromIA) {
            meta.displayName(Text.mm(rarityColor(rarity) + s.getString("name", id)));
            if (s.getInt("custom-model-data", 0) > 0) {
                try { meta.setCustomModelData(s.getInt("custom-model-data")); } catch (Throwable ignored) {}
            }
        }
        List<String> lore = new ArrayList<>(s.getStringList("description"));
        lore.add("<gray>Rareza: " + rarityColor(rarity) + rarityName(rarity));
        lore.add("<gray>Tipo: <white>" + (type(id).equals("LOOT") ? "Llave de botín" : "Llave de mazmorra"));
        if (s.getInt("expire-days", -1) > 0 && stamp) lore.add("<gray>Caduca en <white>" + s.getInt("expire-days") + " días");
        meta.lore(Text.mm(lore));
        var pdc = meta.getPersistentDataContainer();
        pdc.set(kId, PersistentDataType.STRING, id);
        pdc.set(kIssued, PersistentDataType.LONG, stamp ? System.currentTimeMillis() : 0L);
        item.setItemMeta(meta);
        return item;
    }

    public String keyIdOf(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(kId, PersistentDataType.STRING);
    }

    public boolean expired(ItemStack it, String id) {
        int days = cfg().getInt("keys." + id + ".expire-days", -1);
        if (days <= 0) return false;
        Long issued = it.getItemMeta().getPersistentDataContainer().get(kIssued, PersistentDataType.LONG);
        return issued != null && issued > 0 && issued + days * 86_400_000L < System.currentTimeMillis();
    }

    /** Slot de una llave válida en el inventario, o -1. dungeonId puede ser null para llaves de botín. */
    public int find(Player p, String keyId, String dungeonId) {
        if (!exists(keyId)) return -1;
        List<String> compat = cfg().getStringList("keys." + keyId + ".dungeons");
        if (dungeonId != null && !compat.isEmpty() && !compat.contains(dungeonId)) return -1;
        String perm = cfg().getString("keys." + keyId + ".permission", "");
        if (!perm.isEmpty() && !p.hasPermission(perm)) return -1;
        int max = cfg().getInt("keys." + keyId + ".max-uses", -1);
        if (max > 0) {
            var d = plugin.progression().data(p.getUniqueId());
            if (d != null && d.keyUses.getOrDefault(keyId, 0) >= max) return -1;
        }
        ItemStack[] c = p.getInventory().getContents();
        for (int i = 0; i < c.length; i++) {
            if (keyId.equals(keyIdOf(c[i])) && !expired(c[i], keyId)) return i;
        }
        return -1;
    }

    public boolean has(Player p, String keyId, String dungeonId) { return find(p, keyId, dungeonId) >= 0; }

    /** Consume una llave según sus reglas. Devuelve false si no había llave válida. */
    public boolean consume(Player p, String keyId, String dungeonId) {
        int slot = find(p, keyId, dungeonId);
        if (slot < 0) return false;
        if (cfg().getBoolean("keys." + keyId + ".consume", true)) {
            ItemStack it = p.getInventory().getItem(slot);
            it.setAmount(it.getAmount() - 1);
            p.getInventory().setItem(slot, it.getAmount() <= 0 ? null : it);
        }
        if (cfg().getInt("keys." + keyId + ".max-uses", -1) > 0) {
            var d = plugin.progression().data(p.getUniqueId());
            if (d != null) d.keyUses.merge(keyId, 1, Integer::sum);
            String sql = "INSERT INTO key_usage(uuid,key_id,uses) VALUES(?,?,1) " + plugin.db().onConflict("uuid,key_id")
                    + " uses=uses+1";
            plugin.db().update(sql, p.getUniqueId().toString(), keyId);
        }
        return true;
    }

    /** Devuelve una llave consumida (rollback de una entrada fallida). */
    public void refund(Player p, String keyId) {
        ItemStack k = create(keyId, 1);
        if (k != null) for (ItemStack l : p.getInventory().addItem(k).values()) p.getWorld().dropItem(p.getLocation(), l);
    }

    // ---------- tienda y diaria ----------
    public boolean buy(Player p, String keyId, int amount) {
        if (!exists(keyId) || price(keyId) <= 0 || !cfg().getBoolean("shop.enabled", true)) { plugin.lang().send(p, "keys.not-for-sale"); return false; }
        double total = price(keyId) * amount;
        if (!plugin.economy().available()) { plugin.lang().send(p, "economy.unavailable"); return false; }
        if (!plugin.economy().has(p, total) || !plugin.economy().withdraw(p, total)) { plugin.lang().send(p, "economy.insufficient", "amount", total); return false; }
        ItemStack k = create(keyId, amount);
        for (ItemStack l : p.getInventory().addItem(k).values()) p.getWorld().dropItem(p.getLocation(), l);
        plugin.lang().send(p, "keys.bought", "key", displayName(keyId), "amount", amount, "price", total);
        return true;
    }

    public void claimDaily(Player p) {
        ConfigurationSection d = cfg().getConfigurationSection("daily-reward");
        if (d == null || !d.getBoolean("enabled", true)) { plugin.lang().send(p, "keys.daily-disabled"); return; }
        long cooldown = (long) (d.getDouble("cooldown-hours", 24) * 3_600_000L);
        String uuid = p.getUniqueId().toString();
        long now = System.currentTimeMillis();
        plugin.db().query("SELECT expires FROM cooldowns WHERE uuid=? AND name='daily-key'", rs -> rs.getLong(1), uuid).thenAccept(l -> {
            long until = l.isEmpty() ? 0 : l.get(0);
            if (until > now) { plugin.sync(() -> plugin.lang().send(p, "keys.daily-wait", "time", Text.formatTime(until - now))); return; }
            String sql = "INSERT INTO cooldowns(uuid,name,expires) VALUES(?,'daily-key',?) " + plugin.db().onConflict("uuid,name") + " expires=" + plugin.db().up("expires");
            plugin.db().update(sql, uuid, now + cooldown).thenAccept(n -> plugin.sync(() -> {
                ItemStack k = create(d.getString("key", ""), d.getInt("amount", 1));
                if (k == null) return;
                for (ItemStack it : p.getInventory().addItem(k).values()) p.getWorld().dropItem(p.getLocation(), it);
                plugin.lang().send(p, "keys.daily-claimed", "key", displayName(d.getString("key", "")));
            }));
        });
    }

    // ---------- cofres de botín ----------
    private String lootId(Location l) { return l.getWorld().getName() + ";" + l.getBlockX() + ";" + l.getBlockY() + ";" + l.getBlockZ(); }

    public boolean setLootChest(Location l, String table, String keyId) {
        lootData.set("chests." + lootId(l).replace('.', '_') + ".table", table);
        lootData.set("chests." + lootId(l).replace('.', '_') + ".key", keyId);
        return saveLoot();
    }

    public boolean removeLootChest(Location l) {
        lootData.set("chests." + lootId(l).replace('.', '_'), null);
        return saveLoot();
    }

    public String[] lootChestAt(Location l) {
        String p = "chests." + lootId(l).replace('.', '_');
        if (!lootData.isConfigurationSection(p)) return null;
        return new String[]{lootData.getString(p + ".table"), lootData.getString(p + ".key")};
    }

    private boolean saveLoot() {
        try { lootFile.getParentFile().mkdirs(); lootData.save(lootFile); return true; }
        catch (Exception e) { plugin.getLogger().warning("No se pudo guardar lootchests.yml: " + e); return false; }
    }

    /** Abre un cofre de botín con la llave del jugador. */
    public void openLootChest(Player p, Location chest) {
        String[] d = lootChestAt(chest);
        if (d == null) return;
        if (!consume(p, d[1], null)) { plugin.lang().send(p, "keys.need-key", "key", displayName(d[1])); return; }
        double mult = 1.0;
        List<String> lines = plugin.rewards().roll(d[0], mult);
        String tx = "lootchest:" + UUID.randomUUID();
        plugin.rewards().grant(p.getUniqueId(), tx, "lootchest", lines);
        plugin.lang().send(p, "keys.chest-opened", "rewards", plugin.rewards().describe(lines));
        Compat3.fx(p);
    }

    private static final class Compat3 {
        static void fx(Player p) {
            com.oblivox.dungeonmaster.util.Compat.particle(p.getWorld(), "happy_villager", p.getLocation().add(0, 1, 0), 20, 0.5);
            com.oblivox.dungeonmaster.util.Compat.sound(p.getWorld(), p.getLocation(), "entity.player.levelup", 1f, 1f);
        }
    }
}
