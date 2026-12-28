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
    default void raiseSelfStat(Stat stat) { changeSelfStat(stat, 1); }
    void changeSelfStat(Stat stat, int by);
    /** NONE while it is suppressed. */
    Weather weather();
    /** Lasts until something else replaces it. */
    void startWeather(Weather weather);
    void changeSelfType(PokemonType type);
    void hurtFoe(int amount);
    void hurtSelf(int amount);
    /** Logs the held item and removes it. */
    void useUp();
    /** Gets an item it does not have now. */
    void takeItem(Item item);
    void stealItem();
    void infatuateFoe();
    /** The move the opponent just used. */
    void disableFoeMove();
    /** Turns into the opponent. */
    void transform();
    /** Whether this move would be super effective against the owner, or knock it out at once. */
    boolean threatens(Move move);
    void inflictOnSelf(StatusCondition status);
    void changeFoeAbility(Ability ability);
    /** Null: back to its own. */
    void changeForm(Form form);
    /** Ends Attract, Taunt and other limits on its choices. */
    void clearMind();
    /** Another Pokemon of its team, or of the opponent's, comes in. Uses up the item, unless nobody can. */
    void stepOut();
    void forceFoeOut();
    /** Whoever touched it now has the item, unless it holds one. */
    void passItem();
    /** Logs a line that changes nothing. */
    void say(String message);
}
