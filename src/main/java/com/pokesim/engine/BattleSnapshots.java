package com.pokesim.engine;

import java.util.List;

/**
 * Converts between the live, mutable {@link Battle} and the immutable {@link BattleSnapshot}.
 * Round-trip guarantee (tested): restore(capture(b)) behaves identically to b for every future turn.
 */
public final class BattleSnapshots {
    private BattleSnapshots() { }

    public static BattleSnapshot capture(Battle battle) {
        return new BattleSnapshot(captureSide(battle.side(Side.P1)), captureSide(battle.side(Side.P2)), battle.turn(),
                battle.status(), List.copyOf(battle.pendingReplacements()), battle.winner(),
                battle.weather(), battle.weatherTurns());
    }

    public static SideSnapshot captureSide(BattleSide side) {
        return new SideSnapshot(side.team().stream().map(BattleSnapshots::capture).toList(), side.activeIndex());
    }

    private static PokemonSnapshot capture(BattlePokemon p) {
        List<MoveState> moves = p.moves().stream().map(slot -> {
            Move m = slot.move();
            return new MoveState(m.name(), m.type(), m.power(), m.accuracy(), m.pp(), m.priority(), m.ailment(),
                    m.ailmentChance(), m.recoilDivisor(), m.effects(), slot.pp(), m.category());
        }).toList();
        return new PokemonSnapshot(p.species().dexNumber(), p.name(), p.species().types(), p.species().baseStats(), p.level(),
                p.stats(), moves, p.currentHp(), p.status(), p.sleepTurns(), p.toxicCounter(), p.stages(),
                p.confusionTurns(), p.ownAbility(), p.ability(), p.hasEntered(), p.isFired(), p.item(),
                p.committedMove(), p.isRecharging(), p.choiceMove(), p.conditions(), p.sleepLength());
    }

    public static Battle restore(BattleSnapshot snapshot) {
        if (snapshot.p2() == null) throw new IllegalStateException("Cannot restore a battle that has no second player");
        Battle battle = new Battle(restoreSide(Side.P1, snapshot.p1()), restoreSide(Side.P2, snapshot.p2()));
        battle.restore(snapshot.turn(), snapshot.status(), snapshot.pendingReplacements(), snapshot.winner());
        battle.setWeather(snapshot.weather(), snapshot.weatherTurns());
        return battle;
    }

    public static BattleSide restoreSide(Side id, SideSnapshot snapshot) {
        BattleSide side = new BattleSide(id, snapshot.team().stream().map(BattleSnapshots::restore).toList());
        side.setActive(snapshot.activeIndex());
        return side;
    }

    private static BattlePokemon restore(PokemonSnapshot s) {
        Species species = new Species(s.dexNumber(), s.name(), s.types(), s.baseStats());
        List<Move> moves = s.moves().stream().map(MoveState::toMove).toList();
        BattlePokemon pokemon = new BattlePokemon(species, s.level(), s.stats(), moves, s.ownAbility(), s.item());
        pokemon.restoreState(s.currentHp(), s.status(), s.sleepTurns(), s.sleepLength(), s.toxicCounter(), s.stages(), s.confusionTurns(),
                s.ability(), s.entered(), s.fired());
        pokemon.restoreChoices(s.committedMove(), s.recharging(), s.choiceMove());
        pokemon.setConditions(s.conditions());
        for (int i = 0; i < s.moves().size(); i++) pokemon.moves().get(i).setPp(s.moves().get(i).pp());
        return pokemon;
    }
}
