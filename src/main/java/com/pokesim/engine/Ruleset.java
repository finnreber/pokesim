package com.pokesim.engine;

/**
 * The numbers that differ between generations. The game always plays by the newest generation it contains.
 */
public interface Ruleset {
    /** Every Pokemon battles at this level. */
    int LEVEL = 50;

    int generation();

    StatBlock computeStats(StatBlock base, int level);

    /** Multiplier of one attacking type against ONE defending type (0, 0.5, 1 or 2). */
    double typeEffectiveness(PokemonType attacking, PokemonType defending);

    MoveCategory categoryOf(Move move);

    boolean canBeAfflicted(BattlePokemon target, StatusCondition status);

    /** 16 means a 1/16 chance. Stage 0 is a normal move; high-critical moves are at stage 1. */
    int criticalHitDenominator(int critStage);
    /** Attack, defense and speed multiplier, as a percentage, for a stage from -6 to +6. */
    int statStagePercent(int stage);
    /** Hit chance multiplier, as a percentage, for (user's accuracy - target's evasion) from -6 to +6. */
    int accuracyStagePercent(int stage);
    int minConfusionTurns();
    int maxConfusionTurns();
    int confusionSelfHitPercent();
    int confusionSelfHitPower();
    int criticalHitMultiplier();
    double stabMultiplier();
    int fullParalysisChancePercent();
    double paralysisSpeedMultiplier();
    int thawChancePercent();
    int minSleepTurns();
    int maxSleepTurns();

    int weatherTurns();
    /** Success chance of Protect, Detect or Endure after this many successful ones in a row. */
    int guardPercent(int streak);
    /** How often a move that hits 2 to 5 times hits, for a random number from 0 to 19. */
    int hits(int random);
    int minTrapTurns();
    int maxTrapTurns();

    /** HP lost at end of turn from burn/poison/toxic. */
    int residualDamage(BattlePokemon pokemon);
}
