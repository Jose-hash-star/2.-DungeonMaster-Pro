package com.oblivox.dungeonmaster.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.List;
import java.util.UUID;

/** Eventos públicos. Todos se disparan en el hilo principal. */
public final class DungeonEvents {
    private DungeonEvents() {}

    public abstract static class Base extends Event {
        private static final HandlerList HANDLERS = new HandlerList();
        @Override public HandlerList getHandlers() { return HANDLERS; }
        public static HandlerList getHandlerList() { return HANDLERS; }
    }

    /** Antes de crear una instancia. Cancelable. */
    public static final class PreStart extends Base implements Cancellable {
        public final String dungeonId, difficulty; public final List<Player> players;
        private boolean cancelled; private String reason = "";
        public PreStart(String d, String diff, List<Player> p) { dungeonId = d; difficulty = diff; players = p; }
        @Override public boolean isCancelled() { return cancelled; }
        @Override public void setCancelled(boolean c) { cancelled = c; }
        public String getReason() { return reason; }
        public void setReason(String r) { reason = r; }
    }

    public static final class Start extends Base {
        public final String sessionId, dungeonId, difficulty; public final List<UUID> players;
        public Start(String s, String d, String diff, List<UUID> p) { sessionId = s; dungeonId = d; difficulty = diff; players = p; }
    }

    public static final class Complete extends Base {
        public final String sessionId, dungeonId; public final long timeMs; public final List<UUID> players;
        public Complete(String s, String d, long t, List<UUID> p) { sessionId = s; dungeonId = d; timeMs = t; players = p; }
    }

    public static final class Fail extends Base {
        public final String sessionId, dungeonId, reason;
        public Fail(String s, String d, String r) { sessionId = s; dungeonId = d; reason = r; }
    }

    public static final class RoomCleared extends Base {
        public final String sessionId, dungeonId, roomId;
        public RoomCleared(String s, String d, String r) { sessionId = s; dungeonId = d; roomId = r; }
    }

    public static final class BossDefeated extends Base {
        public final String sessionId, dungeonId, bossId;
        public BossDefeated(String s, String d, String b) { sessionId = s; dungeonId = d; bossId = b; }
    }

    public static final class PartyCreate extends Base {
        public final UUID partyId, leader;
        public PartyCreate(UUID p, UUID l) { partyId = p; leader = l; }
    }

    public static final class PartyDisband extends Base {
        public final UUID partyId;
        public PartyDisband(UUID p) { partyId = p; }
    }
}
