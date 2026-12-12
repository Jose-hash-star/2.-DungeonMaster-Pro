package com.oblivox.dungeonmaster.gui;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.DungeonDefinition;
import com.oblivox.dungeonmaster.dungeon.Specs.Difficulty;
import com.oblivox.dungeonmaster.instance.DungeonInstance;
import com.oblivox.dungeonmaster.party.Party;
import com.oblivox.dungeonmaster.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;
import java.util.function.Consumer;

/** Interfaces gráficas con paginación y filtros: navegador, dificultad, grupo, tienda de llaves, estadísticas y panel admin. */
public final class GuiService implements Listener {
    static final class Menu implements InventoryHolder {
        Inventory inv;
        final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();
        @Override public Inventory getInventory() { return inv; }
    }

    private final DungeonMasterPlugin plugin;

    public GuiService(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean enabled() { return plugin.cfg().main().getBoolean("gui.enabled", true); }

    private Material filler() {
        Material m = Material.matchMaterial(plugin.cfg().main().getString("gui.filler-material", "GRAY_STAINED_GLASS_PANE"));
        return m == null ? Material.GRAY_STAINED_GLASS_PANE : m;
    }

    private ItemStack item(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Text.mm(name));
        if (lore != null) meta.lore(Text.mm(lore));
        it.setItemMeta(meta);
        return it;
    }

    private Menu menu(String titleKey, int rows, Object... kv) {
        Menu m = new Menu();
        m.inv = Bukkit.createInventory(m, rows * 9, plugin.lang().component(titleKey, kv));
        ItemStack f = item(filler(), " ", null);
        for (int i = 0; i < rows * 9; i++) m.inv.setItem(i, f);
        return m;
    }

    private void put(Menu m, int slot, ItemStack it, Consumer<InventoryClickEvent> a) {
        m.inv.setItem(slot, it);
        if (a != null) m.actions.put(slot, a); else m.actions.remove(slot);
    }

    private String t(String key, Object... kv) { return plugin.lang().raw(key); }

    // ---------- navegador de mazmorras ----------
    public void browser(Player p, int page, String type) {
        if (!enabled()) { plugin.lang().send(p, "gui.disabled"); return; }
        List<DungeonDefinition> list = new ArrayList<>();
        for (DungeonDefinition d : plugin.registry().all()) if (d.enabled && (type == null || d.type.name().equals(type))) list.add(d);
        int per = 28, pages = Math.max(1, (list.size() + per - 1) / per);
        page = Math.max(0, Math.min(page, pages - 1));
        Menu m = menu("gui.browser.title", 6);
        int[] slots = new int[28];
        int k = 0;
        for (int r = 1; r <= 4; r++) for (int c = 1; c <= 7; c++) slots[k++] = r * 9 + c;
        for (int i = 0; i < per && page * per + i < list.size(); i++) {
            DungeonDefinition d = list.get(page * per + i);
            List<String> lore = new ArrayList<>(d.description);
            lore.add("<gray>" + t("gui.type") + ": <white>" + d.type.name());
            lore.add("<gray>" + t("gui.players") + ": <white>" + d.minPlayers + "-" + d.maxPlayers);
            if (d.minLevel > 0) lore.add("<gray>" + t("gui.level") + ": <white>" + d.minLevel);
            if (d.keyId != null && !d.keyId.isEmpty()) lore.add("<gray>" + t("gui.key") + ": <white>" + plugin.keys().displayName(d.keyId));
            lore.add("");
            lore.add("<yellow>" + t("gui.click-select"));
            put(m, slots[i], item(d.icon, d.display, lore), e -> difficulty(p, d.id));
        }
        final int pg = page;
        if (page > 0) put(m, 45, item(Material.ARROW, "<yellow>" + t("gui.prev"), null), e -> browser(p, pg - 1, type));
        if (page < pages - 1) put(m, 53, item(Material.ARROW, "<yellow>" + t("gui.next"), null), e -> browser(p, pg + 1, type));
        put(m, 47, item(Material.COMPASS, "<aqua>" + t("gui.filter") + ": <white>" + (type == null ? t("gui.all") : type), List.of("<gray>" + t("gui.click-cycle"))), e -> {
            String[] order = {null, "NORMAL", "INFINITE", "WAVE", "SURVIVAL", "TIMED", "BOSS"};
            int idx = 0;
            for (int i = 0; i < order.length; i++) if (Objects.equals(order[i], type)) idx = i;
            browser(p, 0, order[(idx + 1) % order.length]);
        });
        put(m, 49, item(Material.PLAYER_HEAD, "<green>" + t("gui.party-label"), null), e -> partyMenu(p));
        put(m, 51, item(Material.TRIPWIRE_HOOK, "<gold>" + t("gui.keys-label"), null), e -> keyShop(p, 0));
        put(m, 46, item(Material.BOOK, "<aqua>" + t("gui.stats-label"), null), e -> statsMenu(p));
        p.openInventory(m.inv);
    }

    public void difficulty(Player p, String dungeonId) {
        DungeonDefinition d = plugin.registry().get(dungeonId);
        if (d == null) return;
        Menu m = menu("gui.difficulty.title", 3, "dungeon", d.display);
        int slot = 10;
        int lvl = plugin.progression().level(p.getUniqueId());
        for (Difficulty df : d.difficulties.values()) {
            boolean locked = lvl < df.unlockLevel();
            List<String> lore = new ArrayList<>();
            lore.add("<gray>" + t("gui.health") + ": <white>x" + df.health());
            lore.add("<gray>" + t("gui.damage") + ": <white>x" + df.damage());
            lore.add("<gray>" + t("gui.rewards") + ": <white>x" + df.reward());
            if (locked) lore.add("<red>" + t("gui.locked") + " (" + df.unlockLevel() + ")");
            else { lore.add(""); lore.add("<yellow>" + t("gui.click-start")); lore.add("<gray>" + t("gui.shift-select")); }
            put(m, slot++, item(locked ? Material.BARRIER : Material.NETHER_STAR, df.display(), lore), e -> {
                if (locked) return;
                plugin.party().select(p, d.id, df.id());
                if (!e.isShiftClick()) { p.closeInventory(); Party party = plugin.party().of(p.getUniqueId()); if (party != null) plugin.entry().start(party, false); }
            });
        }
        put(m, 22, item(Material.ARROW, "<yellow>" + t("gui.back"), null), e -> browser(p, 0, null));
        p.openInventory(m.inv);
    }

    public void partyMenu(Player p) {
        Menu m = menu("gui.party.title", 3);
        Party party = plugin.party().of(p.getUniqueId());
        if (party == null) {
            put(m, 13, item(Material.EMERALD, "<green>" + t("gui.party-create"), null), e -> { plugin.party().create(p); partyMenu(p); });
        } else {
            int s = 9;
            for (UUID u : party.members) {
                Player mp = Bukkit.getPlayer(u);
                String n = mp != null ? mp.getName() : String.valueOf(Bukkit.getOfflinePlayer(u).getName());
                put(m, s++, item(Material.PLAYER_HEAD, (u.equals(party.leader) ? "<gold>★ " : "<white>") + n, List.of(mp != null ? "<green>online" : "<red>offline")), null);
                if (s > 17) break;
            }
            put(m, 21, item(Material.LIME_DYE, "<green>" + t("gui.ready"), null), e -> plugin.party().ready(p, true));
            put(m, 22, item(Material.NETHER_STAR, "<gold>" + t("gui.start"), List.of("<gray>" + (party.dungeon == null ? "-" : party.dungeon))), e -> { p.closeInventory(); plugin.entry().start(party, false); });
            put(m, 23, item(Material.BARRIER, "<red>" + t("gui.leave"), null), e -> { plugin.party().leave(p); p.closeInventory(); });
            put(m, 18, item(Material.SPYGLASS, "<aqua>" + t("gui.finder") + ": " + (party.listed ? "ON" : "OFF"), null), e -> { plugin.party().toggleListed(p); partyMenu(p); });
        }
        put(m, 26, item(Material.ARROW, "<yellow>" + t("gui.back"), null), e -> browser(p, 0, null));
        p.openInventory(m.inv);
    }

    public void keyShop(Player p, int page) {
        Menu m = menu("gui.keys.title", 4);
        int slot = 9;
        for (String id : plugin.keys().ids()) {
            double price = plugin.keys().price(id);
            if (price <= 0) continue;
            ItemStack it = plugin.keys().create(id, 1);
            if (it == null || slot > 26) continue;
            ItemMeta meta = it.getItemMeta();
            List<net.kyori.adventure.text.Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
            lore.add(Text.mm("<gold>" + t("gui.price") + ": " + price));
            lore.add(Text.mm("<yellow>" + t("gui.click-buy")));
            meta.lore(lore);
            it.setItemMeta(meta);
            put(m, slot++, it, e -> { plugin.keys().buy(p, id, 1); });
        }
        put(m, 31, item(Material.ARROW, "<yellow>" + t("gui.back"), null), e -> browser(p, 0, null));
        p.openInventory(m.inv);
    }

    public void statsMenu(Player p) {
        plugin.stats().totals(p.getUniqueId(), plugin.seasons().currentId()).thenAccept(tot -> plugin.sync(() -> {
            Menu m = menu("gui.stats.title", 3);
            var d = plugin.progression().data(p.getUniqueId());
            put(m, 10, item(Material.EXPERIENCE_BOTTLE, "<green>" + t("gui.level") + ": " + (d == null ? 1 : d.level), List.of("<gray>XP: <white>" + (d == null ? 0 : d.xp))), null);
            put(m, 12, item(Material.DIAMOND, "<aqua>" + t("stats.completed") + ": " + tot[0], null), null);
            put(m, 13, item(Material.SKELETON_SKULL, "<red>" + t("stats.deaths") + ": " + tot[2], null), null);
            put(m, 14, item(Material.WITHER_SKELETON_SKULL, "<gold>" + t("stats.bosses") + ": " + tot[3], null), null);
            put(m, 16, item(Material.CLOCK, "<yellow>" + t("stats.best-time") + ": " + (tot[4] == 0 ? "-" : Text.formatTime(tot[4])), null), null);
            put(m, 22, item(Material.ARROW, "<yellow>" + t("gui.back"), null), e -> browser(p, 0, null));
            p.openInventory(m.inv);
        }));
    }

    // ---------- administración ----------
    public void admin(Player p) {
        Menu m = menu("gui.admin.title", 3);
        put(m, 10, item(Material.REDSTONE_TORCH, "<yellow>" + t("gui.admin.instances"), List.of("<gray>" + plugin.instances().all().size() + " activas")), e -> instances(p, 0));
        put(m, 12, item(Material.WRITABLE_BOOK, "<aqua>" + t("gui.admin.dungeons"), null), e -> dungeonToggles(p, 0));
        put(m, 14, item(Material.REPEATER, "<green>" + t("gui.admin.reload"), null), e -> { p.closeInventory(); plugin.reloadAll().forEach(s -> p.sendMessage(Text.mm("<yellow>" + s))); plugin.lang().send(p, "admin.reloaded"); });
        put(m, 16, item(Material.CLOCK, "<gold>" + t("gui.admin.season") + ": " + plugin.seasons().currentId(), List.of("<gray>" + new Date(plugin.seasons().endMs()))), null);
        put(m, 22, item(Material.CHEST, "<aqua>" + t("gui.admin.backup"), null), e -> { p.closeInventory(); plugin.backups().create("gui:" + p.getName(), p); });
        p.openInventory(m.inv);
    }

    private void instances(Player p, int page) {
        Menu m = menu("gui.admin.instances-title", 6);
        List<DungeonInstance> list = new ArrayList<>(plugin.instances().all());
        int per = 45, pages = Math.max(1, (list.size() + per - 1) / per);
        final int pg = Math.max(0, Math.min(page, pages - 1));
        for (int i = 0; i < per && pg * per + i < list.size(); i++) {
            DungeonInstance in = list.get(pg * per + i);
            List<String> lore = List.of("<gray>ID: <white>" + in.id, "<gray>" + t("gui.state") + ": <white>" + in.state, "<gray>" + t("gui.players") + ": <white>" + in.active.size(),
                    "<gray>" + t("gui.admin.time") + ": <white>" + (in.startedAt == 0 ? "-" : Text.formatTime(System.currentTimeMillis() - in.startedAt)), "", "<yellow>" + t("gui.admin.click-tp"), "<red>" + t("gui.admin.shift-stop"));
            put(m, i, item(in.def.icon, in.def.display, lore), e -> {
                if (e.isShiftClick()) { plugin.instances().stop(in.id, "admin"); plugin.db().log(p.getName(), "instance-stop", in.id); instances(p, pg); }
                else { p.closeInventory(); plugin.instances().adminTeleport(p, in); }
            });
        }
        if (pg > 0) put(m, 45, item(Material.ARROW, "<yellow>" + t("gui.prev"), null), e -> instances(p, pg - 1));
        if (pg < pages - 1) put(m, 53, item(Material.ARROW, "<yellow>" + t("gui.next"), null), e -> instances(p, pg + 1));
        put(m, 49, item(Material.ARROW, "<yellow>" + t("gui.back"), null), e -> admin(p));
        p.openInventory(m.inv);
    }

    private void dungeonToggles(Player p, int page) {
        Menu m = menu("gui.admin.dungeons-title", 6);
        List<DungeonDefinition> list = new ArrayList<>(plugin.registry().all());
        int per = 45;
        final int pg = Math.max(0, Math.min(page, Math.max(0, (list.size() - 1) / per)));
        for (int i = 0; i < per && pg * per + i < list.size(); i++) {
            DungeonDefinition d = list.get(pg * per + i);
            put(m, i, item(d.enabled ? d.icon : Material.RED_CONCRETE, (d.enabled ? "<green>" : "<red>") + d.display, List.of("<gray>" + d.id, "<yellow>" + t("gui.admin.click-toggle"))), e -> {
                String r = plugin.editor().setEnabled(d.id, !d.enabled);
                if (r != null) p.sendMessage(Text.mm("<red>" + r));
                plugin.db().log(p.getName(), "dungeon-toggle", d.id);
                dungeonToggles(p, pg);
            });
        }
        if (pg > 0) put(m, 45, item(Material.ARROW, "<yellow>" + t("gui.prev"), null), e -> dungeonToggles(p, pg - 1));
        if ((pg + 1) * per < list.size()) put(m, 53, item(Material.ARROW, "<yellow>" + t("gui.next"), null), e -> dungeonToggles(p, pg + 1));
        put(m, 49, item(Material.ARROW, "<yellow>" + t("gui.back"), null), e -> admin(p));
        p.openInventory(m.inv);
    }

    // ---------- eventos ----------
    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        Consumer<InventoryClickEvent> a = m.actions.get(e.getSlot());
        if (a != null) {
            try { a.accept(e); } catch (Throwable t) { plugin.getLogger().warning("Error en GUI: " + t); }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
