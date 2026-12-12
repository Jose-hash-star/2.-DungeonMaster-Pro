package com.oblivox.dungeonmaster.api;

/** Integración personalizada registrable por plugins externos. */
public interface DungeonIntegration {
    String name();

    void enable(DungeonMasterAPI api);

    default void disable() {}
}
