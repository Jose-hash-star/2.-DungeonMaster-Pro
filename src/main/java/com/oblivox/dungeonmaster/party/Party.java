package com.oblivox.dungeonmaster.party;

import java.util.*;

public final class Party {
    public final UUID id = UUID.randomUUID();
    public volatile UUID leader;
    public final LinkedHashSet<UUID> members = new LinkedHashSet<>();
    public volatile String dungeon, difficulty;
    public final Set<String> modifiers = new LinkedHashSet<>();
    public final Map<UUID, Boolean> ready = new HashMap<>();
    public volatile boolean listed, readyCheckActive, inDungeon, queued;

    public Party(UUID leader) {
        this.leader = leader;
        members.add(leader);
    }

    public List<UUID> memberList() { return new ArrayList<>(members); }
}
