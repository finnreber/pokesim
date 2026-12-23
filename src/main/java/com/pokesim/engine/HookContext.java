package com.pokesim.engine;

/** What a {@link BattleHooks} event may see and do. The engine does the work, so rules and log lines stay in one place. */
interface HookContext {
    BattlePokemon self();
    BattlePokemon foe();
    /** Random number from 0 to bound - 1. */
    int random(int bound);
    /** Logs "P1's arcanine's Intimidate!". */
    void announce();
    void inflictOnFoe(StatusCondition status);
    void lowerFoeStat(Stat stat);
    void healSelf(int amount);
    void cureSelf();
    void endConfusion();
    void raiseSelfStat(Stat stat);
    /** NONE while it is suppressed. */
    Weather weather();
    /** Lasts until something else replaces it. */
    void startWeather(Weather weather);
    void changeSelfType(PokemonType type);
    void hurtFoe(int amount);
    /** Logs the held item and removes it. */
    void useUp();
}
