package com.oblivox.dungeonmaster.api;

import com.oblivox.dungeonmaster.DungeonMasterPlugin;
import com.oblivox.dungeonmaster.dungeon.DungeonDefinition;
import com.oblivox.dungeonmaster.instance.DungeonInstance;
import com.oblivox.dungeonmaster.instance.InstanceManager;
import com.oblivox.dungeonmaster.party.Party;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;

public final class ApiImpl implements DungeonMasterAPI {
    private final DungeonMasterPlugin plugin;

    public ApiImpl(DungeonMasterPlugin plugin) {
        this.plugin = plugin;
    }

    @Override public int apiVersion() { return API_VERSION; }

    private static DungeonInfo info(DungeonDefinition d) {
        return new DungeonInfo(d.id, d.display, d.type.name(), d.minPlayers, d.maxPlayers, d.enabled, new ArrayList<>(d.difficulties.keySet()));
    }

    private static SessionInfo info(DungeonInstance i) {
        return new SessionInfo(i.id, i.def.id, i.diff.id(), i.state.name(), new ArrayList<>(i.active), i.startedAt);
    }

    @Override public Collection<DungeonInfo> getDungeons() { return plugin.registry().all().stream().map(ApiImpl::info).toList(); }

    @Override public Optional<DungeonInfo> getDungeon(String id) { return Optional.ofNullable(plugin.registry().get(id)).map(ApiImpl::info); }

    @Override
    public CompletableFuture<SessionInfo> createSession(Collection<Player> players, String dungeonId, String difficulty) {
        CompletableFuture<SessionInfo> f = new CompletableFuture<>();
        plugin.sync(() -> {
            DungeonDefinition d = plugin.registry().get(dungeonId);
            if (d == null || !d.enabled) { f.completeExceptionally(new IllegalArgumentException("Mazmorra inexistente o desactivada: " + dungeonId)); return; }
            plugin.instances().start(d, d.difficulty(difficulty), new ArrayList<>(players), null, false, new InstanceManager.Callback() {
                @Override public void started(DungeonInstance in) { f.complete(info(in)); }
                @Override public void failed(String reason) { f.completeExceptionally(new IllegalStateException(reason)); }
            });
        });
        return f;
    }

    @Override public Collection<SessionInfo> getSessions() { return plugin.instances().all().stream().map(ApiImpl::info).toList(); }

    @Override public Optional<SessionInfo> getSession(String id) { return Optional.ofNullable(plugin.instances().get(id)).map(ApiImpl::info); }

    @Override public Optional<SessionInfo> getSessionOf(UUID player) { return Optional.ofNullable(plugin.instances().byPlayer(player)).map(ApiImpl::info); }

    @Override public boolean stopSession(String id, String reason) { return plugin.instances().stop(id, reason == null ? "api" : reason); }

    @Override
    public Optional<PartyInfo> getParty(UUID player) {
        Party p = plugin.party().of(player);
        return p == null ? Optional.empty() : Optional.of(new PartyInfo(p.id, p.leader, p.memberList(), p.dungeon, p.difficulty));
    }

    @Override
    public Optional<ProgressInfo> getProgress(UUID player) {
        var d = plugin.progression().data(player);
        return d == null ? Optional.empty() : Optional.of(new ProgressInfo(player, d.level, d.xp));
    }

    @Override public void registerRewardType(String type, BiPredicate<Player, String> handler) { plugin.rewards().registerType(type, handler); }

    @Override public void registerIntegration(DungeonIntegration i) { plugin.integrations().register(i); }
}
