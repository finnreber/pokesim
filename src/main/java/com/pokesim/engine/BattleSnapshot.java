package com.pokesim.engine;

import java.util.List;

/** The complete state of a battle as plain data (safe to store as JSON). {@code p2} is null while a lobby waits, {@code midTurn} between turns. */
public record BattleSnapshot(SideSnapshot p1, SideSnapshot p2, int turn, BattleStatus status,
                             List<Side> pendingReplacements, Side winner, Weather weather, int weatherTurns, MidTurn midTurn) {
    public BattleSnapshot {
        if (weather == null) weather = Weather.NONE;   // missing in battles saved before weather existed
    }

    public BattleSnapshot(SideSnapshot p1, SideSnapshot p2, int turn, BattleStatus status, List<Side> pendingReplacements, Side winner) {
        this(p1, p2, turn, status, pendingReplacements, winner, Weather.NONE, 0, null);
    }
}
