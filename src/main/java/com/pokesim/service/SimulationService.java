package com.pokesim.service;

import com.pokesim.api.dto.EventDto;
import com.pokesim.api.dto.PokemonView;
import com.pokesim.api.dto.SimulationResult;
import com.pokesim.engine.Action;
import com.pokesim.engine.Battle;
import com.pokesim.engine.BattleEngine;
import com.pokesim.engine.BattleEvent;
import com.pokesim.engine.BattlePokemon;
import com.pokesim.engine.BattleSide;
import com.pokesim.engine.BattleSnapshots;
import com.pokesim.engine.BattleStatus;
import com.pokesim.engine.JavaRandomSource;
import com.pokesim.engine.Ruleset;
import com.pokesim.engine.Side;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public demo: two random legal teams fight to the end with random choices. Needs no login and stores nothing.
 * Fully deterministic: the same seed and team size always produce the identical battle.
 */
@Service
@Transactional(readOnly = true)
public class SimulationService {
    private static final int LEVEL = 50;
    private static final int MAX_TURNS = 300;   // hard stop: a public endpoint must never loop forever

    private final RandomTeams teams;
    private final Ruleset rules;

    public SimulationService(RandomTeams teams, Ruleset rules) {
        this.teams = teams;
        this.rules = rules;
    }

    public SimulationResult simulate(Long requestedSeed, Integer requestedSize) {
        long seed = requestedSeed != null ? requestedSeed : ThreadLocalRandom.current().nextLong();
        int size = requestedSize != null ? requestedSize : 6;
        Random choices = new Random(seed);

        BattleSide p1 = teams.side(Side.P1, size, LEVEL, choices);
        BattleSide p2 = teams.side(Side.P2, size, LEVEL, choices);
        List<PokemonView> p1Start = views(p1);
        List<PokemonView> p2Start = views(p2);
        Battle battle = new Battle(p1, p2);
        BattleEngine engine = new BattleEngine(rules, new JavaRandomSource(seed));

        List<EventDto> log = new ArrayList<>(engine.begin(battle).stream().map(e -> EventDto.of(0, e)).toList());
        while (battle.status() != BattleStatus.FINISHED && battle.turn() < MAX_TURNS) {
            List<BattleEvent> produced = new ArrayList<>();
            if (battle.status() == BattleStatus.AWAITING_REPLACEMENT) {
                for (Side side : List.copyOf(battle.pendingReplacements())) {
                    produced.addAll(engine.replaceFainted(battle, side, randomAlive(battle.side(side), choices)));
                }
            } else {
                produced.addAll(engine.resolveTurn(battle, choose(battle, Side.P1, choices), choose(battle, Side.P2, choices)));
            }
            int turn = battle.turn();
            produced.forEach(e -> log.add(EventDto.of(turn, e)));
        }

        String winner = battle.status() != BattleStatus.FINISHED ? "UNDECIDED"
                : battle.winner() == null ? "DRAW" : battle.winner().name();
        return new SimulationResult(seed, battle.turn(), winner, names(p1), names(p2), p1Start, p2Start, log);
    }

    /** Mostly picks a move that still has PP; occasionally switches to a healthy teammate. */
    private Action choose(Battle battle, Side side, Random random) {
        BattleSide bs = battle.side(side);
        List<Integer> bench = new ArrayList<>();
        for (int i = 0; i < bs.team().size(); i++) {
            if (i != bs.activeIndex() && !bs.team().get(i).isFainted()) bench.add(i);
        }
        if (!bench.isEmpty() && !BattleEngine.isTrapped(battle, side) && random.nextInt(10) == 0) return new Action.Switch(bench.get(random.nextInt(bench.size())));

        BattlePokemon active = bs.active();
        List<Integer> usable = new ArrayList<>();
        for (int i = 0; i < active.moves().size(); i++) if (active.moves().get(i).pp() > 0) usable.add(i);
        return new Action.UseMove(usable.isEmpty() ? 0 : usable.get(random.nextInt(usable.size())));   // 0 = Struggle
    }

    private int randomAlive(BattleSide side, Random random) {
        List<Integer> alive = new ArrayList<>();
        for (int i = 0; i < side.team().size(); i++) if (!side.team().get(i).isFainted()) alive.add(i);
        return alive.get(random.nextInt(alive.size()));
    }

    private List<PokemonView> views(BattleSide side) {
        return BattleSnapshots.captureSide(side).team().stream().map(p -> PokemonView.of(p, false)).toList();
    }

    private List<String> names(BattleSide side) {
        return side.team().stream().map(BattlePokemon::name).toList();
    }
}
