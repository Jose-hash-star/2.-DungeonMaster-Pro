package com.oblivox.dungeonmaster.party;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.api.DungeonEvents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Sistema de grupos RPG: invitaciones con caducidad, permisos configurables, chat, ready check y Party Finder. */
public final class PartyManager {
    private record Invite(UUID party, UUID inviter, long expires) {}

    private final DungeonMasterPlugin plugin;
    private final Map<UUID, Party> byPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, Party> byId = new ConcurrentHashMap<>();
    private final Map<UUID, Invite> invites = new ConcurrentHashMap<>();
    private BukkitTask cleaner;

    public PartyManager(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        cleaner = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();
            invites.entrySet().removeIf(e -> e.getValue().expires() < now);
        }, 200L, 200L);
    }

    public void stop() { if (cleaner != null) cleaner.cancel(); }

    private YamlConfiguration pc() { return plugin.cfg().get("parties.yml"); }

    public boolean enabled() { return plugin.cfg().main().getBoolean("party.enabled", true); }

    public int maxMembers() { return plugin.cfg().main().getInt("party.max-members", 5); }

    public Party of(UUID p) { return byPlayer.get(p); }

    public Party byId(UUID id) { return byId.get(id); }

    public Collection<Party> all() { return byId.values(); }

    /** Permiso configurable: LEADER o ALL. */
    public boolean can(Player p, String action) {
        Party party = of(p.getUniqueId());
        if (party == null) return false;
        String rule = pc().getString("permissions." + action, "LEADER").toUpperCase(Locale.ROOT);
        return rule.equals("ALL") || party.leader.equals(p.getUniqueId());
    }

    public Party create(Player p) {
        if (!enabled()) { plugin.lang().send(p, "party.disabled"); return null; }
        if (of(p.getUniqueId()) != null) { plugin.lang().send(p, "party.already-in"); return null; }
        Party party = new Party(p.getUniqueId());
        byPlayer.put(p.getUniqueId(), party);
        byId.put(party.id, party);
        Bukkit.getPluginManager().callEvent(new DungeonEvents.PartyCreate(party.id, p.getUniqueId()));
        plugin.lang().send(p, "party.created");
        return party;
    }

    public Party ensure(Player p) {
        Party x = of(p.getUniqueId());
        if (x != null) return x;
        if (!enabled()) { // sin sistema de grupos: grupo implícito de un jugador
            Party solo = new Party(p.getUniqueId());
            byPlayer.put(p.getUniqueId(), solo);
            byId.put(solo.id, solo);
            return solo;
        }
        return create(p);
    }

    public void invite(Player leader, Player target) {
        Party party = of(leader.getUniqueId());
        if (party == null) party = create(leader);
        if (party == null) return;
        if (!can(leader, "invite")) { plugin.lang().send(leader, "party.no-permission"); return; }
        if (!plugin.cfg().main().getBoolean("party.invitations.enabled", true)) { plugin.lang().send(leader, "party.invites-disabled"); return; }
        if (leader.equals(target)) return;
        if (of(target.getUniqueId()) != null) { plugin.lang().send(leader, "party.target-in-party", "player", target.getName()); return; }
        if (party.members.size() >= maxMembers()) { plugin.lang().send(leader, "party.full"); return; }
        if (party.inDungeon) { plugin.lang().send(leader, "party.in-dungeon"); return; }
        int exp = plugin.cfg().main().getInt("party.invitations.expiration", 60);
        invites.put(target.getUniqueId(), new Invite(party.id, leader.getUniqueId(), System.currentTimeMillis() + exp * 1000L));
        plugin.lang().send(leader, "party.invite-sent", "player", target.getName());
        plugin.lang().send(target, "party.invite-received", "player", leader.getName(), "seconds", exp);
    }

    public void accept(Player p) {
        Invite inv = invites.remove(p.getUniqueId());
        if (inv == null || inv.expires() < System.currentTimeMillis()) { plugin.lang().send(p, "party.no-invite"); return; }
        Party party = byId.get(inv.party());
        if (party == null) { plugin.lang().send(p, "party.no-invite"); return; }
        if (of(p.getUniqueId()) != null) { plugin.lang().send(p, "party.already-in"); return; }
        if (party.members.size() >= maxMembers()) { plugin.lang().send(p, "party.full"); return; }
        if (party.inDungeon) { plugin.lang().send(p, "party.in-dungeon"); return; }
        join(party, p);
    }

    public void join(Party party, Player p) {
        party.members.add(p.getUniqueId());
        byPlayer.put(p.getUniqueId(), party);
        broadcast(party, "party.joined", "player", p.getName());
    }

    public void decline(Player p) {
        Invite inv = invites.remove(p.getUniqueId());
        if (inv == null) { plugin.lang().send(p, "party.no-invite"); return; }
        Player l = Bukkit.getPlayer(inv.inviter());
        if (l != null) plugin.lang().send(l, "party.declined", "player", p.getName());
        plugin.lang().send(p, "party.decline-ok");
    }

    public void leave(Player p) {
        Party party = of(p.getUniqueId());
        if (party == null) { plugin.lang().send(p, "party.not-in"); return; }
        remove(party, p.getUniqueId(), "party.left");
    }

    public void kick(Player leader, String name) {
        Party party = of(leader.getUniqueId());
        if (party == null) { plugin.lang().send(leader, "party.not-in"); return; }
        if (!can(leader, "kick")) { plugin.lang().send(leader, "party.no-permission"); return; }
        UUID target = null;
        for (UUID u : party.members) { Player pl = Bukkit.getPlayer(u); if (pl != null && pl.getName().equalsIgnoreCase(name)) target = u; }
        if (target == null || target.equals(leader.getUniqueId())) { plugin.lang().send(leader, "party.not-member", "player", name); return; }
        Player t = Bukkit.getPlayer(target);
        if (t != null) plugin.lang().send(t, "party.kicked");
        remove(party, target, "party.member-kicked");
    }

    public void transfer(Player leader, String name) {
        Party party = of(leader.getUniqueId());
        if (party == null || !party.leader.equals(leader.getUniqueId())) { plugin.lang().send(leader, "party.not-leader"); return; }
        for (UUID u : party.members) {
            Player pl = Bukkit.getPlayer(u);
            if (pl != null && pl.getName().equalsIgnoreCase(name) && !u.equals(leader.getUniqueId())) {
                party.leader = u;
                broadcast(party, "party.transferred", "player", pl.getName());
                return;
            }
        }
        plugin.lang().send(leader, "party.not-member", "player", name);
    }

    public void disband(Player leader) {
        Party party = of(leader.getUniqueId());
        if (party == null || !party.leader.equals(leader.getUniqueId())) { plugin.lang().send(leader, "party.not-leader"); return; }
        broadcast(party, "party.disbanded");
        destroy(party);
    }

    private void remove(Party party, UUID id, String msgKey) {
        Player p = Bukkit.getPlayer(id);
        String name = p != null ? p.getName() : String.valueOf(Bukkit.getOfflinePlayer(id).getName());
        party.members.remove(id);
        party.ready.remove(id);
        byPlayer.remove(id);
        plugin.matchmaker().dequeue(id);
        if (p != null && plugin.instances().byPlayer(id) != null) plugin.instances().exitPlayer(p, true);
        if (party.members.isEmpty()) { destroy(party); return; }
        if (party.leader.equals(id)) {
            party.leader = party.members.iterator().next();
            Player nl = Bukkit.getPlayer(party.leader);
            broadcast(party, "party.new-leader", "player", nl != null ? nl.getName() : "?");
        }
        broadcast(party, msgKey, "player", name);
        if (p != null) plugin.lang().send(p, "party.left-self");
    }

    private void destroy(Party party) {
        for (UUID u : new ArrayList<>(party.members)) byPlayer.remove(u);
        byId.remove(party.id);
        party.members.clear();
        Bukkit.getPluginManager().callEvent(new DungeonEvents.PartyDisband(party.id));
    }

    public void onQuit(Player p) {
        invites.remove(p.getUniqueId());
        plugin.matchmaker().dequeue(p.getUniqueId());
        Party party = of(p.getUniqueId());
        if (party == null) return;
        if (party.inDungeon) return; // se mantiene durante el periodo de gracia de la instancia
        remove(party, p.getUniqueId(), "party.member-left");
    }

    /** Llamado al terminar una instancia: libera el estado de grupo. */
    public void dungeonEnded(Party party) {
        if (party == null) return;
        party.inDungeon = false;
        party.ready.clear();
        party.readyCheckActive = false;
        party.members.removeIf(u -> Bukkit.getPlayer(u) == null);
        if (party.members.isEmpty()) { byId.remove(party.id); return; }
        if (!party.members.contains(party.leader)) party.leader = party.members.iterator().next();
        for (UUID u : party.members) byPlayer.put(u, party);
    }

    public void chat(Player p, String message) {
        Party party = of(p.getUniqueId());
        if (party == null) { plugin.lang().send(p, "party.not-in"); return; }
        Component c = MiniMessage.miniMessage().deserialize(pc().getString("chat.format", "<gold>[Party] <white><player><gray>: <white><message>"),
                Placeholder.unparsed("player", p.getName()), Placeholder.unparsed("message", message));
        for (UUID u : party.members) { Player m = Bukkit.getPlayer(u); if (m != null) m.sendMessage(c); }
    }

    public void info(Player p) {
        Party party = of(p.getUniqueId());
        if (party == null) { plugin.lang().send(p, "party.not-in"); return; }
        plugin.lang().sendRaw(p, "party.info-header", "count", party.members.size(), "max", maxMembers());
        for (UUID u : party.members) {
            Player m = Bukkit.getPlayer(u);
            String n = m != null ? m.getName() : String.valueOf(Bukkit.getOfflinePlayer(u).getName());
            plugin.lang().sendRaw(p, m != null ? "party.info-online" : "party.info-offline", "player", n,
                    "role", u.equals(party.leader) ? "★" : "", "ready", Boolean.TRUE.equals(party.ready.get(u)) ? "✔" : "");
        }
        plugin.lang().sendRaw(p, "party.info-selection", "dungeon", party.dungeon == null ? "-" : party.dungeon,
                "difficulty", party.difficulty == null ? "-" : party.difficulty,
                "modifiers", party.modifiers.isEmpty() ? "-" : String.join(", ", party.modifiers));
    }

    public void broadcast(Party party, String key, Object... kv) {
        for (UUID u : party.members) { Player m = Bukkit.getPlayer(u); if (m != null) plugin.lang().send(m, key, kv); }
    }

    // ---------- selección ----------
    public void select(Player p, String dungeon, String difficulty) {
        Party party = ensure(p);
        if (party == null) return;
        if (!can(p, "select-dungeon")) { plugin.lang().send(p, "party.no-permission"); return; }
        var def = plugin.registry().get(dungeon);
        if (def == null) { plugin.lang().send(p, "dungeon.unknown", "dungeon", dungeon); return; }
        var diff = def.difficulty(difficulty);
        party.dungeon = def.id;
        party.difficulty = diff.id();
        broadcast(party, "party.selected", "dungeon", def.display, "difficulty", diff.display());
    }

    public void toggleModifier(Player p, String id) {
        Party party = of(p.getUniqueId());
        if (party == null) { plugin.lang().send(p, "party.not-in"); return; }
        if (!can(p, "modifiers")) { plugin.lang().send(p, "party.no-permission"); return; }
        if (!plugin.cfg().main().isConfigurationSection("modifiers." + id)) { plugin.lang().send(p, "party.unknown-modifier", "modifier", id); return; }
        if (!party.modifiers.remove(id)) party.modifiers.add(id);
        broadcast(party, "party.modifiers", "modifiers", party.modifiers.isEmpty() ? "-" : String.join(", ", party.modifiers));
    }

    // ---------- ready check ----------
    public void readyCheck(Player leader, Runnable onAllReady) {
        Party party = of(leader.getUniqueId());
        if (party == null) return;
        if (!can(leader, "ready-check")) { plugin.lang().send(leader, "party.no-permission"); return; }
        if (party.readyCheckActive) { plugin.lang().send(leader, "party.ready-active"); return; }
        party.ready.clear();
        party.ready.put(leader.getUniqueId(), true);
        party.readyCheckActive = true;
        int timeout = plugin.cfg().main().getInt("party.ready-check.timeout", 30);
        broadcast(party, "party.ready-start", "seconds", timeout);
        readyCallbacks.put(party.id, onAllReady);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (party.readyCheckActive && readyCallbacks.remove(party.id) != null) {
                party.readyCheckActive = false;
                broadcast(party, "party.ready-timeout");
            }
        }, timeout * 20L);
        checkReady(party);
    }

    private final Map<UUID, Runnable> readyCallbacks = new ConcurrentHashMap<>();

    public void ready(Player p, boolean value) {
        Party party = of(p.getUniqueId());
        if (party == null || !party.readyCheckActive) { plugin.lang().send(p, "party.no-ready-check"); return; }
        party.ready.put(p.getUniqueId(), value);
        broadcast(party, value ? "party.ready-yes" : "party.ready-no", "player", p.getName());
        if (!value) { party.readyCheckActive = false; readyCallbacks.remove(party.id); broadcast(party, "party.ready-cancelled"); return; }
        checkReady(party);
    }

    private void checkReady(Party party) {
        for (UUID u : party.members) if (!Boolean.TRUE.equals(party.ready.get(u))) return;
        party.readyCheckActive = false;
        Runnable r = readyCallbacks.remove(party.id);
        if (r != null) r.run();
    }

    // ---------- party finder ----------
    public List<Party> listed() {
        List<Party> out = new ArrayList<>();
        for (Party p : byId.values()) if (p.listed && !p.inDungeon && p.members.size() < maxMembers()) out.add(p);
        return out;
    }

    public void toggleListed(Player p) {
        Party party = ensure(p);
        if (party == null) return;
        if (!party.leader.equals(p.getUniqueId())) { plugin.lang().send(p, "party.not-leader"); return; }
        party.listed = !party.listed;
        plugin.lang().send(p, party.listed ? "finder.listed" : "finder.unlisted");
    }

    public void joinListed(Player p, String leaderName) {
        if (of(p.getUniqueId()) != null) { plugin.lang().send(p, "party.already-in"); return; }
        for (Party party : listed()) {
            Player l = Bukkit.getPlayer(party.leader);
            if (l != null && l.getName().equalsIgnoreCase(leaderName)) { join(party, p); return; }
        }
        plugin.lang().send(p, "finder.not-found", "player", leaderName);
    }
}
