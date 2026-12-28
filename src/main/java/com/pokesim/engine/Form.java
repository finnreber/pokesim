package com.pokesim.engine;

import java.util.List;

/** What a few Pokemon turn into in the middle of a battle. Forms that are chosen beforehand, like Rotom's, are species of their own. */
enum Form {
    ZEN("darmanitan", 10017, List.of(PokemonType.FIRE, PokemonType.PSYCHIC), new StatBlock(105, 30, 105, 140, 105, 55)),
    PIROUETTE("meloetta", 10018, List.of(PokemonType.NORMAL, PokemonType.FIGHTING), new StatBlock(100, 128, 90, 77, 77, 128)),
    /** A frozen Sky Forme. */
    LAND("shaymin-sky", 492, List.of(PokemonType.GRASS), new StatBlock(100, 100, 100, 100, 100, 100));

    final String of;
    final int dexNumber;
    final List<PokemonType> types;
    final StatBlock baseStats;

    Form(String of, int dexNumber, List<PokemonType> types, StatBlock baseStats) {
        this.of = of;
        this.dexNumber = dexNumber;
        this.types = types;
        this.baseStats = baseStats;
    }
}
