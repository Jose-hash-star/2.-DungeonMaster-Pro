package com.oblivox.dungeonmaster.command;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.DungeonDefinition;
import com.oblivox.dungeonmaster.editor.EditorService;
import com.oblivox.dungeonmaster.instance.DungeonInstance;
import com.oblivox.dungeonmaster.instance.RoomRuntime;
import com.oblivox.dungeonmaster.party.Party;
import com.oblivox.dungeonmaster.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.stream.Collectors;

/** /dungeon y subcomandos, con autocompletado y permisos granulares (nunca se confía solo en comandos ocultos). */
public final class DungeonCommand implements CommandExecutor, TabCompleter {
    private final DungeonMasterPlugin plugin;

    public DungeonCommand(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean need(CommandSender s, String key) {
        if (s.hasPermission(plugin.perm(key)) || s.hasPermission(plugin.perm("admin"))) return true;
        plugin.lang().send(s, "no-permission");
        return false;
    }

    private Player player(CommandSender s) {
        if (s instanceof Player p) return p;
        plugin.lang().send(s, "player-only");
        return null;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        try {
            if (c.getName().equalsIgnoreCase("pc")) {
                Player p = player(s);
                if (p != null && need(s, "party")) plugin.party().chat(p, String.join(" ", a));
                return true;
            }
            if (a.length == 0) {
                if (s instanceof Player p && need(s, "use")) plugin.gui().browser(p, 0, null); else help(s);
                return true;
            }
            String sub = a[0].toLowerCase(Locale.ROOT);
            String[] r = Arrays.copyOfRange(a, 1, a.length);
            switch (sub) {
                case "help" -> help(s);
                case "list" -> { if (need(s, "use")) list(s); }
                case "info" -> { if (need(s, "use")) info(s, r); }
                case "join" -> { if (need(s, "join")) join(s, r); }
                case "start" -> { Player p = player(s); if (p != null && need(s, "join")) { Party party = plugin.party().of(p.getUniqueId()); if (party == null) plugin.lang().send(p, "party.not-in"); else plugin.entry().start(party, false); } }
                case "leave" -> { Player p = player(s); if (p != null) leave(p); }
                case "party" -> { if (need(s, "party")) party(s, r); }
                case "ready" -> { Player p = player(s); if (p != null) plugin.party().ready(p, true); }
                case "finder" -> { if (need(s, "finder")) finder(s, r); }
                case "queue" -> { if (need(s, "queue")) queue(s, r); }
                case "revive" -> { Player p = player(s); if (p != null && r.length > 0) { Player t = Bukkit.getPlayerExact(r[0]); if (t == null) plugin.lang().send(p, "player-not-found", "player", r[0]); else plugin.instances().reviveCommand(p, t); } }
                case "stats" -> { if (need(s, "stats")) stats(s, r); }
                case "top" -> { if (need(s, "stats")) top(s, r); }
                case "keys" -> keys(s, r);
                case "quests" -> { if (need(s, "use")) quests(s); }
                case "achievements" -> { if (need(s, "use")) achievements(s); }
                case "editor" -> { if (need(s, "editor")) editor(s, r); }
                case "reload" -> { if (need(s, "admin.reload")) reload(s); }
                case "admin" -> { if (need(s, "admin")) admin(s, r); }
                default -> plugin.lang().send(s, "unknown-subcommand");
            }
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Error en comando /" + label + " " + String.join(" ", a), t);
            plugin.lang().send(s, "command-error");
        }
        return true;
    }

    private void help(CommandSender s) {
        for (String l : plugin.lang().rawList("help")) s.sendMessage(Text.mm(l));
    }

    private void list(CommandSender s) {
        plugin.lang().sendRaw(s, "dungeon.list-header");
        for (DungeonDefinition d : plugin.registry().all()) {
            if (!d.enabled) continue;
            plugin.lang().sendRaw(s, "dungeon.list-entry", "id", d.id, "name", d.display, "type", d.type.name(), "min", d.minPlayers, "max", d.maxPlayers);
        }
    }

    private void info(CommandSender s, String[] r) {
        DungeonDefinition d = r.length > 0 ? plugin.registry().get(r[0]) : null;
        if (d == null) { plugin.lang().send(s, "dungeon.unknown", "dungeon", r.length > 0 ? r[0] : "?"); return; }
        plugin.lang().sendRaw(s, "dungeon.info", "name", d.display, "type", d.type.name(), "min", d.minPlayers, "max", d.maxPlayers,
                "difficulties", String.join(", ", d.difficulties.keySet()), "level", d.minLevel,
                "key", d.keyId == null || d.keyId.isEmpty() ? "-" : plugin.keys().displayName(d.keyId), "cost", d.cost);
        for (String line : d.description) s.sendMessage(Text.mm(line));
    }

    private void join(CommandSender s, String[] r) {
        Player p = player(s);
        if (p == null) return;
        if (r.length == 0) { plugin.gui().browser(p, 0, null); return; }
        Party party = plugin.party().ensure(p);
        if (party == null) return;
        plugin.party().select(p, r[0], r.length > 1 ? r[1] : null);
        if (party.dungeon != null) plugin.entry().start(party, false);
    }

    private void leave(Player p) {
        if (plugin.instances().byPlayer(p.getUniqueId()) != null) { plugin.instances().exitPlayer(p, true); return; }
        if (plugin.matchmaker().dequeue(p.getUniqueId())) { plugin.lang().send(p, "queue.left"); return; }
        plugin.lang().send(p, "instance.not-inside");
    }

    private void party(CommandSender s, String[] r) {
        Player p = player(s);
        if (p == null) return;
        String sub = r.length == 0 ? "info" : r[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "create" -> plugin.party().create(p);
            case "invite" -> { if (r.length < 2) { plugin.lang().send(p, "usage", "usage", "/dungeon party invite <jugador>"); return; } Player t = Bukkit.getPlayerExact(r[1]); if (t == null) plugin.lang().send(p, "player-not-found", "player", r[1]); else plugin.party().invite(p, t); }
            case "accept" -> plugin.party().accept(p);
            case "decline" -> plugin.party().decline(p);
            case "leave" -> plugin.party().leave(p);
            case "kick" -> { if (r.length > 1) plugin.party().kick(p, r[1]); }
            case "transfer" -> { if (r.length > 1) plugin.party().transfer(p, r[1]); }
            case "disband" -> plugin.party().disband(p);
            case "info" -> plugin.party().info(p);
            case "chat" -> plugin.party().chat(p, String.join(" ", Arrays.copyOfRange(r, 1, r.length)));
            case "ready" -> plugin.party().ready(p, true);
            case "notready" -> plugin.party().ready(p, false);
            case "select" -> { if (r.length > 1) plugin.party().select(p, r[1], r.length > 2 ? r[2] : null); }
            case "modifier" -> { if (r.length > 1) plugin.party().toggleModifier(p, r[1]); }
            case "list" -> plugin.party().toggleListed(p);
            case "menu" -> plugin.gui().partyMenu(p);
            default -> plugin.lang().send(p, "unknown-subcommand");
        }
    }

    private void finder(CommandSender s, String[] r) {
        Player p = player(s);
        if (p == null) return;
        if (r.length == 0) {
            plugin.lang().sendRaw(p, "finder.header");
            for (Party party : plugin.party().listed()) {
                Player l = Bukkit.getPlayer(party.leader);
                if (l != null) plugin.lang().sendRaw(p, "finder.entry", "leader", l.getName(), "count", party.members.size(), "max", plugin.party().maxMembers(), "dungeon", party.dungeon == null ? "-" : party.dungeon);
            }
            return;
        }
        if (r[0].equalsIgnoreCase("list")) plugin.party().toggleListed(p);
        else if (r[0].equalsIgnoreCase("join") && r.length > 1) plugin.party().joinListed(p, r[1]);
    }

    private void queue(CommandSender s, String[] r) {
        Player p = player(s);
        if (p == null) return;
        if (r.length > 0 && r[0].equalsIgnoreCase("leave")) { plugin.matchmaker().dequeue(p.getUniqueId()); plugin.lang().send(p, "queue.left"); return; }
        if (r.length > 1 && r[0].equalsIgnoreCase("join")) plugin.matchmaker().join(p, r[1], r.length > 2 ? r[2] : null);
        else plugin.lang().send(p, "usage", "usage", "/dungeon queue join <mazmorra> [dificultad] | leave");
    }

    private void stats(CommandSender s, String[] r) {
        UUID id; String name;
        if (r.length > 0) {
            OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(r[0]);
            if (op == null) { plugin.lang().send(s, "player-not-found", "player", r[0]); return; }
            id = op.getUniqueId(); name = r[0];
        } else { Player p = player(s); if (p == null) return; id = p.getUniqueId(); name = p.getName(); }
        String season = plugin.seasons().currentId();
        plugin.stats().totals(id, season).thenAccept(t -> plugin.sync(() -> {
            var d = plugin.progression().data(id);
            plugin.lang().sendRaw(s, "stats.header", "player", name, "season", season);
            plugin.lang().sendRaw(s, "stats.line", "level", d == null ? 1 : d.level, "xp", d == null ? 0 : d.xp, "completed", t[0], "failed", t[1],
                    "deaths", t[2], "bosses", t[3], "best", t[4] == 0 ? "-" : Text.formatTime(t[4]));
        }));
    }

    private void top(CommandSender s, String[] r) {
        String dungeon = r.length > 0 && !r[0].equalsIgnoreCase("all") ? r[0].toLowerCase(Locale.ROOT) : null;
        String mode = r.length > 1 ? r[1].toLowerCase(Locale.ROOT) : "completions";
        String season = plugin.seasons().currentId();
        if (mode.equals("party") || mode.equals("parties")) {
            plugin.stats().topParties(dungeon, season).thenAccept(l -> plugin.sync(() -> {
                plugin.lang().sendRaw(s, "top.header-party", "season", season);
                int i = 1;
                for (String[] row : l) plugin.lang().sendRaw(s, "top.entry", "pos", i++, "name", row[0], "value", Text.formatTime(Long.parseLong(row[1])));
            }));
            return;
        }
        boolean byTime = mode.equals("time");
        plugin.stats().top(dungeon, byTime, season).thenAccept(l -> plugin.sync(() -> {
            plugin.lang().sendRaw(s, "top.header", "season", season, "mode", mode);
            int i = 1;
            for (String[] row : l) plugin.lang().sendRaw(s, "top.entry", "pos", i++, "name", row[0], "value", byTime ? Text.formatTime(Long.parseLong(row[1])) : row[1]);
        }));
    }

    private void keys(CommandSender s, String[] r) {
        String sub = r.length == 0 ? "list" : r[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "list" -> { if (!need(s, "keys")) return; plugin.lang().sendRaw(s, "keys.header"); for (String id : plugin.keys().ids()) plugin.lang().sendRaw(s, "keys.entry", "id", id, "name", plugin.keys().displayName(id), "type", plugin.keys().type(id), "price", plugin.keys().price(id)); }
            case "shop" -> { Player p = player(s); if (p != null && need(s, "keys.shop")) plugin.gui().keyShop(p, 0); }
            case "buy" -> { Player p = player(s); if (p != null && need(s, "keys.shop") && r.length > 1) plugin.keys().buy(p, r[1], r.length > 2 ? Math.max(1, Math.min(64, parse(r[2], 1))) : 1); }
            case "daily" -> { Player p = player(s); if (p != null && need(s, "keys.daily")) plugin.keys().claimDaily(p); }
            case "give" -> {
                if (!need(s, "admin.keys")) return;
                if (r.length < 3) { plugin.lang().send(s, "usage", "usage", "/dungeon keys give <jugador> <llave> [cantidad]"); return; }
                Player t = Bukkit.getPlayerExact(r[1]);
                if (t == null) { plugin.lang().send(s, "player-not-found", "player", r[1]); return; }
                ItemStack k = plugin.keys().create(r[2], r.length > 3 ? parse(r[3], 1) : 1);
                if (k == null) { plugin.lang().send(s, "keys.unknown", "key", r[2]); return; }
                for (ItemStack l : t.getInventory().addItem(k).values()) t.getWorld().dropItem(t.getLocation(), l);
                plugin.db().log(s.getName(), "key-give", t.getName() + " " + r[2]);
                plugin.lang().send(s, "keys.given", "player", t.getName(), "key", plugin.keys().displayName(r[2]));
            }
            case "lootchest" -> {
                Player p = player(s);
                if (p == null || !need(s, "admin.keys")) return;
                var b = p.getTargetBlockExact(6);
                if (b == null) { plugin.lang().send(p, "keys.look-at-block"); return; }
                if (r.length > 1 && r[1].equalsIgnoreCase("remove")) { plugin.keys().removeLootChest(b.getLocation()); plugin.lang().send(p, "keys.lootchest-removed"); return; }
                if (r.length < 4 || !plugin.keys().exists(r[3]) || !plugin.rewards().tableExists(r[2])) { plugin.lang().send(p, "usage", "usage", "/dungeon keys lootchest set <tabla> <llave> | remove"); return; }
                plugin.keys().setLootChest(b.getLocation(), r[2], r[3]);
                plugin.db().log(p.getName(), "lootchest-set", r[2] + " " + r[3]);
                plugin.lang().send(p, "keys.lootchest-set");
            }
            default -> plugin.lang().send(s, "unknown-subcommand");
        }
    }

    private static int parse(String s, int def) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; } }

    private void quests(CommandSender s) {
        Player p = player(s);
        if (p == null) return;
        ConfigurationSection q = plugin.progression().quests();
        if (q == null) { plugin.lang().send(p, "quest.none"); return; }
        plugin.db().query("SELECT quest,period,progress,completed FROM quest_progress WHERE uuid=?",
                rs -> new String[]{rs.getString(1), rs.getString(2), String.valueOf(rs.getInt(3)), String.valueOf(rs.getInt(4))}, p.getUniqueId().toString())
                .thenAccept(rows -> plugin.sync(() -> {
                    plugin.lang().sendRaw(p, "quest.header");
                    for (String id : q.getKeys(false)) {
                        ConfigurationSection c = q.getConfigurationSection(id);
                        if (c == null) continue;
                        int prog = 0; boolean done = false;
                        String type = c.getString("type", "DAILY").toUpperCase(Locale.ROOT);
                        for (String[] row : rows) if (row[0].equals(id) && periodMatches(type, row[1])) { prog = Integer.parseInt(row[2]); done = row[3].equals("1"); }
                        plugin.lang().sendRaw(p, "quest.entry", "name", c.getString("name", id), "type", type, "progress", Math.min(prog, c.getInt("amount", 1)), "goal", c.getInt("amount", 1), "done", done ? "✔" : "");
                    }
                }));
    }

    private boolean periodMatches(String type, String period) {
        java.time.LocalDate d = java.time.LocalDate.now();
        return switch (type) {
            case "DAILY" -> period.equals(d.toString());
            case "WEEKLY" -> period.equals(d.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR));
            case "SEASONAL" -> period.equals(plugin.seasons().currentId());
            default -> period.equals("special");
        };
    }

    private void achievements(CommandSender s) {
        Player p = player(s);
        if (p == null) return;
        ConfigurationSection a = plugin.progression().achievements();
        if (a == null) return;
        plugin.db().query("SELECT id FROM achievements WHERE uuid=?", rs -> rs.getString(1), p.getUniqueId().toString()).thenAccept(got -> plugin.sync(() -> {
            plugin.lang().sendRaw(p, "achievement.header");
            for (String id : a.getKeys(false)) {
                ConfigurationSection c = a.getConfigurationSection(id);
                if (c == null) continue;
                boolean has = got.contains(id);
                if (!has && c.getBoolean("hidden", false)) { plugin.lang().sendRaw(p, "achievement.hidden"); continue; }
                plugin.lang().sendRaw(p, "achievement.entry", "state", has ? "<green>✔" : "<red>✘", "name", c.getString("name", id), "desc", c.getString("description", ""));
            }
        }));
    }

    // ---------------- editor ----------------
    private void editor(CommandSender s, String[] r) {
        Player p = player(s);
        if (p == null) return;
        String sub = r.length == 0 ? "help" : r[0].toLowerCase(Locale.ROOT);
        var ed = plugin.editor();
        switch (sub) {
            case "create" -> { if (r.length < 2) return; String err = ed.create(r[1].toLowerCase(Locale.ROOT), r.length > 2 ? String.join(" ", Arrays.copyOfRange(r, 2, r.length)) : null); reply(p, err, "editor.created"); plugin.db().log(p.getName(), "editor-create", r[1]); }
            case "duplicate" -> { if (r.length < 3) return; reply(p, ed.duplicate(r[1].toLowerCase(Locale.ROOT), r[2].toLowerCase(Locale.ROOT)), "editor.done"); plugin.db().log(p.getName(), "editor-duplicate", r[1] + " " + r[2]); }
            case "enable", "disable" -> { if (r.length < 2) return; reply(p, ed.setEnabled(r[1].toLowerCase(Locale.ROOT), sub.equals("enable")), "editor.done"); plugin.db().log(p.getName(), "dungeon-" + sub, r[1]); }
            case "reset" -> { if (r.length < 2) return; reply(p, ed.resetTemplate(r[1].toLowerCase(Locale.ROOT)), "editor.done"); plugin.db().log(p.getName(), "template-reset", r[1]); }
            case "preview" -> { if (r.length > 1) ed.preview(p, r[1].toLowerCase(Locale.ROOT)); }
            case "refresh" -> { DungeonInstance in = ed.editInstance(p); if (in == null) { plugin.lang().send(p, "editor.not-editing"); return; } String id = in.def.id; plugin.instances().stop(in.id, "editor"); Bukkit.getScheduler().runTaskLater(plugin, () -> ed.preview(p, id), 40L); }
            case "leave" -> plugin.instances().exitPlayer(p, true);
            case "pos1" -> ed.select(p, 0);
            case "pos2" -> ed.select(p, 1);
            case "set" -> { if (r.length < 4) { plugin.lang().send(p, "usage", "usage", "/dungeon editor set <mazmorra> <ruta> <valor>"); return; } String path = r[2]; Object v = EditorService.parseValue(String.join(" ", Arrays.copyOfRange(r, 3, r.length))); reply(p, ed.edit(r[1].toLowerCase(Locale.ROOT), y -> y.set(path, v)), "editor.done"); plugin.db().log(p.getName(), "editor-set", r[1] + " " + path); }
            case "order" -> { if (r.length < 3) return; List<String> order = Arrays.asList(r[2].split(",")); reply(p, ed.edit(r[1].toLowerCase(Locale.ROOT), y -> { y.set("sequence.mode", "FIXED"); y.set("sequence.fixed", order); }), "editor.done"); }
            case "room" -> {
                if (r.length < 6) { plugin.lang().send(p, "usage", "usage", "/dungeon editor room <mazmorra> <sala> <x> <y> <z> [tipo]"); return; }
                String rid = r[2]; List<Integer> size = List.of(parse(r[3], 12), parse(r[4], 5), parse(r[5], 12)); String type = r.length > 6 ? r[6].toUpperCase(Locale.ROOT) : "COMBAT";
                reply(p, ed.edit(r[1].toLowerCase(Locale.ROOT), y -> { y.set("rooms." + rid + ".type", type); y.set("rooms." + rid + ".size", size); List<String> f = new ArrayList<>(y.getStringList("sequence.fixed")); if (!f.contains(rid)) { f.add(Math.max(0, f.size() - 1), rid); y.set("sequence.fixed", f); } }), "editor.done");
            }
            case "spawn", "boss", "checkpoint", "chest", "decor", "trigger", "secret" -> roomEdit(p, sub, r);
            default -> { for (String l : plugin.lang().rawList("editor.help")) p.sendMessage(Text.mm(l)); }
        }
    }

    private void reply(Player p, String err, String okKey) {
        if (err == null) plugin.lang().send(p, okKey); else p.sendMessage(Text.mm("<red>" + err));
    }

    private void roomEdit(Player p, String sub, String[] r) {
        var ed = plugin.editor();
        DungeonInstance in = ed.editInstance(p);
        if (in == null) { plugin.lang().send(p, "editor.not-editing"); return; }
        RoomRuntime rr = ed.roomAt(in, p.getLocation());
        if (rr == null) { plugin.lang().send(p, "editor.not-in-room"); return; }
        double[] l = ed.local(rr, p.getLocation());
        List<Double> pos = List.of(Math.round(l[0] * 2) / 2.0, Math.round(l[1] * 2) / 2.0, Math.round(l[2] * 2) / 2.0);
        List<Integer> ipos = List.of((int) Math.floor(l[0]), (int) Math.floor(l[1]), (int) Math.floor(l[2]));
        String base = "rooms." + rr.def.id() + ".";
        String id = in.def.id;
        String err = switch (sub) {
            case "spawn" -> ed.edit(id, y -> { Map<String, Object> m = new LinkedHashMap<>(); m.put("entity", r.length > 1 ? r[1].toUpperCase(Locale.ROOT) : "ZOMBIE"); m.put("count", r.length > 2 ? parse(r[2], 1) : 1); m.put("points", List.of(pos)); EditorService.appendMap(y, base + "mobs", m); });
            case "boss" -> r.length < 2 ? "Uso: /dungeon editor boss <id de bosses.yml>" : ed.edit(id, y -> { y.set(base + "type", "BOSS"); y.set(base + "boss", r[1]); y.set(base + "boss-pos", pos); });
            case "checkpoint" -> ed.edit(id, y -> { y.set(base + "checkpoint", true); y.set(base + "spawn", pos); });
            case "chest" -> r.length < 2 ? "Uso: /dungeon editor chest <tabla>" : ed.edit(id, y -> { Map<String, Object> m = new LinkedHashMap<>(); m.put("pos", ipos); m.put("table", r[1]); EditorService.appendMap(y, base + "chests", m); });
            case "trigger" -> ed.edit(id, y -> { List<List<Integer>> t = new ArrayList<>(); for (Object o : y.getList(base + "triggers", new ArrayList<>())) { if (o instanceof List<?> ll) { List<Integer> row = new ArrayList<>(); for (Object n : ll) row.add(((Number) n).intValue()); t.add(row); } } t.add(ipos); y.set(base + "triggers", t); });
            case "secret" -> r.length < 2 ? "Uso: /dungeon editor secret <sala secreta>" : ed.edit(id, y -> { y.set(base + "secret.room", r[1]); y.set(base + "secret.trigger", ipos); });
            case "decor" -> {
                int[][] sel = ed.selection(p);
                if (r.length < 2 || sel == null || sel[0] == null || sel[1] == null) yield "Uso: define pos1 y pos2 y ejecuta /dungeon editor decor <material>";
                Material m = Material.matchMaterial(r[1]);
                if (m == null) yield "Material desconocido";
                yield ed.edit(id, y -> { Map<String, Object> e = new LinkedHashMap<>(); e.put("box", List.of(sel[0][0], sel[0][1], sel[0][2], sel[1][0], sel[1][1], sel[1][2])); e.put("material", m.name()); EditorService.appendMap(y, base + "decor", e); });
            }
            default -> "?";
        };
        reply(p, err, "editor.done");
        plugin.db().log(p.getName(), "editor-" + sub, id + " " + rr.def.id());
        if (err == null) plugin.lang().send(p, "editor.refresh-hint");
    }

    // ---------------- admin ----------------
    private void reload(CommandSender s) {
        List<String> res = plugin.reloadAll();
        for (String e : res) s.sendMessage(Text.mm("<yellow>⚠ " + e));
        plugin.lang().send(s, "admin.reloaded");
        plugin.db().log(s.getName(), "reload", res.size() + " avisos");
    }

    private void admin(CommandSender s, String[] r) {
        String sub = r.length == 0 ? "gui" : r[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "gui" -> { Player p = player(s); if (p != null) plugin.gui().admin(p); }
            case "reload" -> reload(s);
            case "instances" -> {
                plugin.lang().sendRaw(s, "admin.instances-header", "count", plugin.instances().all().size());
                for (DungeonInstance in : plugin.instances().all())
                    plugin.lang().sendRaw(s, "admin.instance-entry", "id", in.id, "dungeon", in.def.id, "state", in.state.name(), "players", in.active.size(), "edit", in.edit ? "[edit]" : "");
            }
            case "stop" -> { if (r.length > 1) { boolean ok = plugin.instances().stop(r[1], "admin"); plugin.db().log(s.getName(), "instance-stop", r[1]); plugin.lang().send(s, ok ? "admin.stopped" : "admin.no-instance"); } }
            case "tp" -> { Player p = player(s); if (p != null && r.length > 1) { DungeonInstance in = plugin.instances().get(r[1]); if (in == null) plugin.lang().send(p, "admin.no-instance"); else plugin.instances().adminTeleport(p, in); } }
            case "backup" -> {
                if (!need(s, "admin.backup")) return;
                String b = r.length > 1 ? r[1].toLowerCase(Locale.ROOT) : "list";
                switch (b) {
                    case "create" -> { plugin.backups().create("manual:" + s.getName(), s); plugin.db().log(s.getName(), "backup-create", ""); }
                    case "restore" -> { if (r.length > 2) { plugin.db().log(s.getName(), "backup-restore", r[2]); plugin.backups().restore(r[2], s); } }
                    default -> { plugin.lang().sendRaw(s, "backup.header"); for (String f : plugin.backups().list()) s.sendMessage(Text.mm("<gray> - <white>" + f)); }
                }
            }
            case "rewards" -> {
                if (!need(s, "admin.rewards") || r.length < 2) return;
                if (r[1].equalsIgnoreCase("reissue") && r.length > 2) { plugin.rewards().reissue(r[2]).thenAccept(n -> plugin.sync(() -> { plugin.lang().send(s, n > 0 ? "admin.reissued" : "admin.no-tx"); Bukkit.getOnlinePlayers().forEach(plugin.rewards()::deliverPending); })); plugin.db().log(s.getName(), "reward-reissue", r[2]); return; }
                OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(r[1]);
                if (op == null) { plugin.lang().send(s, "player-not-found", "player", r[1]); return; }
                plugin.rewards().list(op.getUniqueId()).thenAccept(l -> plugin.sync(() -> { for (String[] row : l) s.sendMessage(Text.mm("<gray>" + row[1] + " <white>" + row[0] + " <dark_gray>(" + row[2] + ")")); }));
            }
            case "integrations" -> plugin.integrations().status().forEach((k, v) -> s.sendMessage(Text.mm("<gray>" + k + ": <white>" + v)));
            case "season" -> {
                if (!need(s, "admin.season")) return;
                if (r.length > 1 && r[1].equalsIgnoreCase("rollover")) { plugin.seasons().forceRollover(); plugin.db().log(s.getName(), "season-rollover", plugin.seasons().currentId()); plugin.lang().send(s, "admin.season-rollover"); }
                else plugin.lang().send(s, "admin.season-info", "season", plugin.seasons().currentId(), "ends", new Date(plugin.seasons().endMs()).toString());
            }
            case "debug" -> plugin.lang().send(s, "admin.debug", "instances", plugin.instances().all().size(), "parties", plugin.party().all().size(), "economy", plugin.economy().provider());
            default -> plugin.lang().send(s, "unknown-subcommand");
        }
    }

    // ---------------- tab ----------------
    private List<String> filter(Collection<String> opts, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return opts.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).sorted().collect(Collectors.toList());
    }

    private List<String> players() { return Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()); }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        if (c.getName().equalsIgnoreCase("pc")) return List.of();
        if (a.length == 1) return filter(List.of("help", "list", "info", "join", "start", "leave", "party", "ready", "finder", "queue", "revive", "stats", "top", "keys", "quests", "achievements", "editor", "reload", "admin"), a[0]);
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (a.length == 2) switch (sub) {
            case "info", "join", "top" -> { return filter(plugin.registry().ids(), a[1]); }
            case "party" -> { return filter(List.of("create", "invite", "accept", "decline", "leave", "kick", "transfer", "disband", "info", "chat", "ready", "notready", "select", "modifier", "list", "menu"), a[1]); }
            case "finder" -> { return filter(List.of("list", "join"), a[1]); }
            case "queue" -> { return filter(List.of("join", "leave"), a[1]); }
            case "stats", "revive" -> { return filter(players(), a[1]); }
            case "keys" -> { return filter(List.of("list", "shop", "buy", "daily", "give", "lootchest"), a[1]); }
            case "editor" -> { return filter(List.of("create", "duplicate", "enable", "disable", "reset", "preview", "refresh", "leave", "pos1", "pos2", "set", "order", "room", "spawn", "boss", "checkpoint", "chest", "decor", "trigger", "secret"), a[1]); }
            case "admin" -> { return filter(List.of("gui", "reload", "instances", "stop", "tp", "backup", "rewards", "integrations", "season", "debug"), a[1]); }
            default -> { return List.of(); }
        }
        if (a.length == 3) {
            if (sub.equals("join")) { DungeonDefinition d = plugin.registry().get(a[1]); return d == null ? List.of() : filter(d.difficulties.keySet(), a[2]); }
            if (sub.equals("top")) return filter(List.of("completions", "time", "party"), a[2]);
            if (sub.equals("party") && a[1].equalsIgnoreCase("select")) return filter(plugin.registry().ids(), a[2]);
            if (sub.equals("party") && a[1].equalsIgnoreCase("modifier")) { var m = plugin.cfg().main().getConfigurationSection("modifiers"); return m == null ? List.of() : filter(m.getKeys(false), a[2]); }
            if (sub.equals("party") && (a[1].equalsIgnoreCase("invite") || a[1].equalsIgnoreCase("kick") || a[1].equalsIgnoreCase("transfer"))) return filter(players(), a[2]);
            if (sub.equals("keys") && a[1].equalsIgnoreCase("give")) return filter(players(), a[2]);
            if (sub.equals("keys") && a[1].equalsIgnoreCase("buy")) return filter(plugin.keys().ids(), a[2]);
            if (sub.equals("queue") && a[1].equalsIgnoreCase("join")) return filter(plugin.registry().ids(), a[2]);
            if (sub.equals("editor") && List.of("duplicate", "enable", "disable", "reset", "preview", "set", "order", "room").contains(a[1].toLowerCase(Locale.ROOT))) return filter(plugin.registry().ids(), a[2]);
            if (sub.equals("editor") && a[1].equalsIgnoreCase("boss")) { var b = plugin.cfg().get("bosses.yml").getConfigurationSection("bosses"); return b == null ? List.of() : filter(b.getKeys(false), a[2]); }
            if (sub.equals("editor") && (a[1].equalsIgnoreCase("spawn"))) return filter(List.of("ZOMBIE", "SKELETON", "SPIDER", "ENDERMAN", "WITHER_SKELETON", "BLAZE", "WARDEN"), a[2]);
            if (sub.equals("admin") && a[1].equalsIgnoreCase("backup")) return filter(List.of("create", "list", "restore"), a[2]);
            if (sub.equals("admin") && (a[1].equalsIgnoreCase("stop") || a[1].equalsIgnoreCase("tp"))) return filter(plugin.instances().all().stream().map(i -> i.id).collect(Collectors.toList()), a[2]);
            if (sub.equals("admin") && a[1].equalsIgnoreCase("season")) return filter(List.of("info", "rollover"), a[2]);
            if (sub.equals("admin") && a[1].equalsIgnoreCase("rewards")) return filter(Stream(players(), List.of("reissue")), a[2]);
        }
        if (a.length == 4 && sub.equals("keys") && a[1].equalsIgnoreCase("give")) return filter(plugin.keys().ids(), a[3]);
        if (a.length == 4 && sub.equals("admin") && a[1].equalsIgnoreCase("backup") && a[2].equalsIgnoreCase("restore")) return filter(plugin.backups().list(), a[3]);
        return List.of();
    }

    private static List<String> Stream(List<String> a, List<String> b) {
        List<String> l = new ArrayList<>(a);
        l.addAll(b);
        return l;
    }
}
