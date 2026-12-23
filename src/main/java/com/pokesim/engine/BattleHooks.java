package com.pokesim.engine;

/**
 * The points where something a Pokemon has can change a battle. {@link BattleEngine} calls every hook at the right moment
 * and never asks which ability it is talking to. {@code self} is always the owner. Defaults change nothing.
 */
interface BattleHooks {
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

    /** Percentages: 150 means 1.5 times. */
    default int powerPercent(BattlePokemon self, Move move) { return 100; }
    default int attackPercent(BattlePokemon self, MoveCategory category) { return 100; }
    default int foeAttackPercent(Move move) { return 100; }
    default int accuracyPercent() { return 100; }
    default int secondaryChancePercent() { return 100; }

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
    /** The opponent gave the owner a status condition. */
    default void onAfflicted(HookContext ctx, StatusCondition status) { }
    /** Before burn and poison damage. */
    default void onTurnEnd(HookContext ctx) { }
}
