package com.oblivox.dungeonmaster.dungeon;

public final class Enums {
    private Enums() {}
    public enum DungeonType { NORMAL, INFINITE, WAVE, SURVIVAL, TIMED, BOSS }
    public enum RoomType { ENTRANCE, COMBAT, TREASURE, SECRET, PUZZLE, BOSS, CHECKPOINT }
    public enum Objective { NONE, KILL_ALL, WAVES, ENDLESS, SURVIVE, TRIGGERS, BOSS }
    public enum SequenceMode { FIXED, RANDOM, PROCEDURAL }
}
