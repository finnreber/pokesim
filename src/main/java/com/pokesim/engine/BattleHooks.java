package com.pokesim.engine;

/**
 * The points where something a Pokemon has can change a battle. {@link BattleEngine} calls every hook at the right moment
 * and never asks which ability or item it is talking to. {@code self} is always the owner. Defaults change nothing.
 */
interface BattleHooks {
    String label();

    // ---------------------------------------------------------------- permanent traits

    default boolean blocks(StatusCondition status) { return false; }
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
    default int powerPercent(BattlePokemon self, Move move) { return 100; }
    default int attackPercent(BattlePokemon self, MoveCategory category) { return 100; }
    default int foeAttackPercent(Move move) { return 100; }
    default int defensePercent(BattlePokemon self, MoveCategory category) { return 100; }
    default int accuracyPercent(MoveCategory category) { return 100; }
    default int foeAccuracyPercent(Weather weather) { return 100; }
    default int speedPercent(Weather weather) { return 100; }
    default int secondaryChancePercent() { return 100; }

    /** Plain chances from 0 to 100. */
    default int moveFirstPercent() { return 0; }
    default int survivePercent(BattlePokemon self) { return 0; }
    /** For attacks that cannot already make the target flinch. */
    default int flinchPercent() { return 0; }
    /** Added to the move's own critical stage. */
    default int critStage() { return 0; }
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
    /** Once after each move that took HP from the owner and left it standing. */
    default void onHit(HookContext ctx, Move move) { }
    /** The opponent gave the owner a status condition. */
    default void onAfflicted(HookContext ctx, StatusCondition status) { }
    default void onDamageDealt(HookContext ctx, int dealt) { }
    /** After each side's action, and after the end-of-turn damage. */
    default void onMoveEnd(HookContext ctx) { }
    /** Before burn and poison damage. */
    default void onTurnEnd(HookContext ctx) { }
}
