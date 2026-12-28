package com.pokesim.engine;

/**
 * The points where something a Pokemon has can change a battle. {@link BattleEngine} calls every hook at the right moment
 * and never asks which ability or item it is talking to. {@code self} is always the owner. Defaults change nothing.
 */
interface BattleHooks {
    String label();

    // ---------------------------------------------------------------- permanent traits

    default boolean blocks(StatusCondition status) { return false; }
    /** Any status condition, in this weather. */
    default boolean blocksStatusIn(Weather weather) { return false; }
    default boolean blocksInfatuation() { return false; }
    /** Self-destruct and the like fail for everyone. */
    default boolean blocksExplosions() { return false; }
    /** Roar and Whirlwind. */
    default boolean blocksForcedSwitch() { return false; }
    /** Everything that takes HP except attacks and what it pays itself. */
    default boolean blocksIndirectDamage() { return false; }
    default boolean weatherproof(Weather weather) { return false; }
    /** Sends status moves back. */
    default boolean reflectsMoves() { return false; }
    default boolean blocksConfusion() { return false; }
    default boolean blocksFlinching() { return false; }
    default boolean blocksCriticalHits() { return false; }
    /** Only drops caused by the opponent. */
    default boolean blocksStatDrop(Stat stat) { return false; }
    /** Extra effects of damaging moves used against the owner. */
    default boolean blocksSecondaryEffects() { return false; }
    default boolean blocksRecoil() { return false; }
    default boolean immuneTo(Move move) { return false; }
    default boolean onlyHurtBySuperEffectiveMoves() { return false; }
    /** Rests after every move. */
    default boolean loafs() { return false; }

    /** Percentages: 150 means 1.5 times. */
    /** The move already has the power it will use. */
    default int powerPercent(BattlePokemon self, BattlePokemon foe, Move move, Weather weather) { return 100; }
    default int attackPercent(BattlePokemon self, MoveCategory category, Weather weather) { return 100; }
    default int foeAttackPercent(Move move) { return 100; }
    default int defensePercent(BattlePokemon self, MoveCategory category, Weather weather) { return 100; }
    default int accuracyPercent(BattlePokemon foe, MoveCategory category) { return 100; }
    default int foeAccuracyPercent(BattlePokemon self, Move move, Weather weather) { return 100; }
    default int speedPercent(BattlePokemon self, Weather weather) { return 100; }
    /** Of the final damage it does and takes. */
    default int damagePercent(double effectiveness, boolean crit) { return 100; }
    default int damageTakenPercent(BattlePokemon self, Move move, double effectiveness) { return 100; }
    /** The bonus for attacks of its own type. */
    default int stabPercent() { return 150; }
    default int weightPercent() { return 100; }
    /** Multiplies every change to its stat stages. */
    default int stageFactor() { return 1; }
    default int secondaryChancePercent() { return 100; }

    /** Plain chances from 0 to 100. */
    default int moveFirstPercent(BattlePokemon self) { return 0; }
    default int survivePercent(BattlePokemon self) { return 0; }
    /** For attacks that cannot already make the target flinch. */
    default int flinchPercent() { return 0; }
    /** Added to the move's own critical stage. */
    default int critStage(BattlePokemon self) { return 0; }
    /** The opponent's stat stages do not matter to it. */
    default boolean ignoresStages() { return false; }
    /** The opponent's ability cannot get in the way of its moves. */
    default boolean ignoresAbilities() { return false; }
    /** Reflect, Light Screen, Safeguard and Mist. */
    default boolean ignoresScreens() { return false; }
    /** Normal and Fighting moves. */
    default boolean hitsGhosts() { return false; }
    /** Moves it uses, and moves used against it. */
    default boolean neverMisses() { return false; }
    default boolean alwaysHitsMostTimes() { return false; }
    default boolean tradesSecondaryEffects() { return false; }
    /** The type its moves take, or null. */
    default PokemonType moveType() { return null; }
    default int priorityBonus(Move move) { return 0; }
    /** Among moves of the same priority. */
    default boolean movesLast() { return false; }
    default boolean healsFromPoison() { return false; }
    /** Damage from being burned. */
    default boolean halvesBurns() { return false; }
    /** Its item does nothing. */
    default boolean disablesItem() { return false; }
    /** Its types do not make it immune to anything. */
    default boolean liftsImmunities() { return false; }
    /** It can always switch out. */
    default boolean escapes() { return false; }
    /** Turns that the weather, screens and trapping moves it makes last longer. */
    default int extraWeatherTurns(Weather weather) { return 0; }
    default int extraScreenTurns() { return 0; }
    default int extraTrapTurns() { return 0; }
    /** Trapping moves take 1/16 of max HP every turn, or this part. */
    default int trapDivisor() { return 16; }
    default int drainPercent() { return 100; }
    /** Whoever infatuates it falls in love too. */
    default boolean sharesLove() { return false; }
    /** An item that is gone once it did its job: surviving a hit, or skipping the first turn of a two-turn move. */
    default boolean worksOnce() { return false; }
    default boolean skipsCharge() { return false; }
    /** The opponent does not eat berries. */
    default boolean spoilsBerries() { return false; }
    /** Berries that wait for a quarter of its HP work at half already. */
    default boolean eatsEarly() { return false; }

    /** Only the first move used can be used again, until the owner leaves battle. */
    default boolean locksMove() { return false; }
    /** The opponent cannot take or knock off the owner's item. */
    default boolean keepsItem() { return false; }

    /** Weather has no effect while the owner is in battle. */
    default boolean suppressesWeather() { return false; }
    default boolean ignoresBurnPenalty() { return false; }
    default int sleepTurnsPerTurn() { return 1; }
    default int foePpCost() { return 1; }
    /** Draining moves used against the owner hurt the user instead. */
    default boolean hurtsDrainers() { return false; }
    default boolean traps(BattlePokemon foe) { return false; }

    // ---------------------------------------------------------------- events

    /** Once each time the owner enters battle, as soon as both sides have a standing Pokemon. */
    default void onEnter(HookContext ctx) { }
    default void onLeave(BattlePokemon self) { }
    /** The opponent used a move that the owner is {@link #immuneTo immune to}. */
    default void onImmune(HookContext ctx, Move move) { }
    /** The opponent's move touched the owner and did damage. */
    default void onContact(HookContext ctx) { }
    /** The owner's move touched the opponent and did damage. */
    default void onTouch(HookContext ctx) { }
    default void onCrit(HookContext ctx) { }
    default void onFlinch(HookContext ctx) { }
    /** The opponent lowered one of its stats. */
    default void onStatDropped(HookContext ctx) { }
    /** The opponent's move knocked the owner out. */
    default void onKnockedOut(HookContext ctx, boolean contact) { }
    /** The owner's move knocked the opponent out. */
    default void onKnockout(HookContext ctx) { }
    /** Once after each move that took HP from the owner and left it standing. */
    default void onHit(HookContext ctx, Move move) { }
    /** When the opponent's attack is over, if it took HP from the owner and left it standing. The only place where either may leave. */
    default void afterHit(HookContext ctx) { }
    /** The opponent gave the owner a status condition. */
    default void onAfflicted(HookContext ctx, StatusCondition status) { }
    default void onDamageDealt(HookContext ctx, int dealt) { }
    /** After each side's action, and after the end-of-turn damage. */
    default void onMoveEnd(HookContext ctx) { }
    /** Before burn and poison damage. */
    default void onTurnEnd(HookContext ctx) { }
}
