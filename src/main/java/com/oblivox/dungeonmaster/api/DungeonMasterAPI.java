package com.oblivox.dungeonmaster.api;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;

/** API pública de DungeonMaster Pro (versionada). Obtener con {@link #get()}. */
public interface DungeonMasterAPI {
    int API_VERSION = 1;

    static DungeonMasterAPI get() {
        RegisteredServiceProvider<DungeonMasterAPI> r = Bukkit.getServicesManager().getRegistration(DungeonMasterAPI.class);
        return r == null ? null : r.getProvider();
    }

    int apiVersion();

    // ---- mazmorras ----
    Collection<DungeonInfo> getDungeons();

    Optional<DungeonInfo> getDungeon(String id);

    // ---- sesiones ----
    /** Construye e inicia una sesión. El futuro se completa cuando los jugadores están dentro, o falla con el motivo. */
    CompletableFuture<SessionInfo> createSession(Collection<Player> players, String dungeonId, String difficulty);

    Collection<SessionInfo> getSessions();

    Optional<SessionInfo> getSession(String sessionId);

    Optional<SessionInfo> getSessionOf(UUID player);

    boolean stopSession(String sessionId, String reason);

    // ---- grupos y progresión ----
    Optional<PartyInfo> getParty(UUID player);

    Optional<ProgressInfo> getProgress(UUID player);

    // ---- extensión ----
    /** Registra un tipo de recompensa propio. Línea de tabla: "type: MI_TIPO" -> handler(player, item). */
    void registerRewardType(String type, BiPredicate<Player, String> handler);

    void registerIntegration(DungeonIntegration integration);

    record DungeonInfo(String id, String displayName, String type, int minPlayers, int maxPlayers, boolean enabled,
                       List<String> difficulties) {}

    record SessionInfo(String id, String dungeonId, String difficulty, String state, List<UUID> players, long startedAt) {}

    record PartyInfo(UUID id, UUID leader, List<UUID> members, String dungeon, String difficulty) {}

    record ProgressInfo(UUID player, int level, long xp) {}
}
