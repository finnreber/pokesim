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
                battle.weather(), battle.weatherTurns(), battle.midTurn());
    }

    public static SideSnapshot captureSide(BattleSide side) {
        return new SideSnapshot(side.team().stream().map(BattleSnapshots::capture).toList(), side.activeIndex(), side.marks());
    }

    private static PokemonSnapshot capture(BattlePokemon p) {
        List<MoveState> moves = p.moves().stream().map(MoveState::of).toList();
        return new PokemonSnapshot(p.species().dexNumber(), p.species().name(), p.species().types(), p.species().baseStats(), p.level(),
                p.stats(), moves, p.currentHp(), p.status(), p.sleepTurns(), p.toxicCounter(), p.stages(),
                p.confusionTurns(), p.ownAbility(), p.ability(), p.hasEntered(), p.isFired(), p.item(),
                p.committedMove(), p.isRecharging(), p.choiceMove(), p.conditions(), p.sleepLength(),
                p.gender(), p.species().weight(), p.usedItem(), p.ownForm(), p.species().evolves(), p.disguise());
    }

    public static Battle restore(BattleSnapshot snapshot) {
        if (snapshot.p2() == null) throw new IllegalStateException("Cannot restore a battle that has no second player");
        Battle battle = new Battle(restoreSide(Side.P1, snapshot.p1()), restoreSide(Side.P2, snapshot.p2()));
        battle.restore(snapshot.turn(), snapshot.status(), snapshot.pendingReplacements(), snapshot.winner());
        battle.setWeather(snapshot.weather(), snapshot.weatherTurns());
        battle.setMidTurn(snapshot.midTurn());
        return battle;
    }

    public static BattleSide restoreSide(Side id, SideSnapshot snapshot) {
        BattleSide side = new BattleSide(id, snapshot.team().stream().map(BattleSnapshots::restore).toList());
        side.setActive(snapshot.activeIndex());
        snapshot.marks().forEach(side::setMark);
        return side;
    }

    private static BattlePokemon restore(PokemonSnapshot s) {
        Species species = new Species(s.dexNumber(), s.name(), s.types(), s.baseStats(), s.weight(), s.evolves());
        List<MoveSlot> moves = s.moves().stream().map(MoveState::toSlot).toList();
        OwnForm own = s.ownForm() != null ? s.ownForm()
                : new OwnForm(s.dexNumber(), s.types(), s.baseStats(), s.weight(), s.stats(), s.moves());
        BattlePokemon pokemon = new BattlePokemon(new Species(own.dexNumber(), s.name(), own.types(), own.baseStats(), own.weight(), s.evolves()), s.level(),
                own.stats(), own.moves().stream().map(MoveState::toMove).toList(), s.ownAbility(), s.item(), s.gender());
        for (int i = 0; i < own.moves().size(); i++) pokemon.moves().get(i).setPp(own.moves().get(i).pp());
        if (s.ownForm() != null) pokemon.takeForm(species, s.stats(), moves);
        pokemon.setUsedItem(s.usedItem());
        pokemon.restoreState(s.currentHp(), s.status(), s.sleepTurns(), s.sleepLength(), s.toxicCounter(), s.stages(), s.confusionTurns(),
                s.ability(), s.entered(), s.fired());
        pokemon.restoreChoices(s.committedMove(), s.recharging(), s.choiceMove());
        pokemon.setConditions(s.conditions());
        pokemon.setDisguise(s.disguise());
        return pokemon;
    }
}
