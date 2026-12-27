package com.pokesim.api.dto;

import com.pokesim.engine.MoveLock;
import com.pokesim.engine.Weather;
import java.util.List;
import java.util.UUID;

/**
 * One player's view of a battle. {@code winner} is YOU, OPPONENT or DRAW once finished; {@code opponent} is null in a lobby;
 * {@code trapped} means the opponent or a two-turn move keeps you from switching.
 * {@code usableMoves} are the indexes you may pick (none: Struggle), and {@code moveLock} says why the
 * choice is limited, if it is. {@code weatherTurns} is 0 for
 * weather that stays. {@code ratingChange} is yours, and null unless this battle was rated. {@code ai} is null unless you are playing the AI.
 */
public record BattleView(UUID id, String phase, int turn, String youAre, boolean awaitingYourAction, String winner,
                         boolean trapped,
                         List<Integer> usableMoves, MoveLock moveLock, Weather weather, int weatherTurns,
                         SideView you, SideView opponent, Integer ratingChange, AiNote ai) { }
