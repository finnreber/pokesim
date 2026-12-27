package com.pokesim.engine;

/**
 * Pure function of its inputs: no randomness inside. The caller supplies the crit flag and the
 * random roll (85-100), which makes every number hand-verifiable in a unit test.
 */
public final class DamageCalculator {
    private final Ruleset rules;

    public DamageCalculator(Ruleset rules) { this.rules = rules; }

    /** Product of the multiplier against each of the defender's types (e.g. 4.0, 2.0, 0.25), or 0 if its ability protects it. */
    public double effectiveness(Move move, BattlePokemon defender) {
        if (defender.ability().immuneTo(move)) return 0;
        double result = 1.0;
        for (PokemonType t : defender.types()) result *= rules.typeEffectiveness(move.type(), t);
        boolean guarded = defender.ability().onlyHurtBySuperEffectiveMoves() && move.type() != PokemonType.TYPELESS;
        return guarded && result <= 1 ? 0 : result;
    }

    public int calculate(BattlePokemon attacker, BattlePokemon defender, Move move, boolean crit, int roll) {
        return calculate(attacker, defender, move, crit, roll, Weather.NONE);
    }

    public int calculate(BattlePokemon attacker, BattlePokemon defender, Move move, boolean crit, int roll, Weather weather) {
        if (!move.isDamaging()) return 0;
        if (effectiveness(move, defender) == 0) return 0;

        MoveCategory category = rules.categoryOf(move);
        boolean physical = category == MoveCategory.PHYSICAL;
        int atkStage = attacker.stage(physical ? Stat.ATTACK : Stat.SP_ATTACK);
        int defStage = defender.stage(physical ? Stat.DEFENSE : Stat.SP_DEFENSE);
        if (crit) {   // a critical hit ignores the stages that would have weakened it
            atkStage = Math.max(0, atkStage);
            defStage = Math.min(0, defStage);
        }
        int atk = (physical ? attacker.stats().attack() : attacker.stats().spAttack()) * rules.statStagePercent(atkStage) / 100;
        int power = move.power();
        for (BattleHooks h : attacker.hooks()) {
            atk = scale(atk, h.attackPercent(attacker, category));
            power = scale(power, h.powerPercent(attacker, move));
        }
        for (BattleHooks h : defender.hooks()) atk = scale(atk, h.foeAttackPercent(move));
        if (defender.isHidden() && defender.charge().doubledBy(move)) power *= 2;
        int def = Math.max(1, (physical ? defender.stats().defense() : defender.stats().spDefense()) * rules.statStagePercent(defStage) / 100);
        for (BattleHooks h : defender.hooks()) def = scale(def, h.defensePercent(defender, category));
        if (!physical && weather == Weather.SANDSTORM && defender.types().contains(PokemonType.ROCK)) def = scale(def, 150);

        if (weather.weakens(move)) power /= 2;
        int damage = (2 * attacker.level() / 5 + 2) * power * atk / def / 50 + 2;
        damage = scale(damage, weather.powerPercent(move));
        if (crit) damage *= rules.criticalHitMultiplier();
        damage = damage * roll / 100;
        if (attacker.types().contains(move.type())) damage = scale(damage, (int) (100 * rules.stabMultiplier()));
        for (PokemonType t : defender.types()) {
            damage = (int) Math.floor(damage * rules.typeEffectiveness(move.type(), t));
        }
        if (physical && attacker.status() == StatusCondition.BURN && !attacker.ability().ignoresBurnPenalty()) damage = scale(damage, 50);
        return Math.max(1, damage);
    }

    /** Rounds to the nearest whole number, and halves down, like the games do. */
    private static int scale(int value, int percent) { return (value * percent + 49) / 100; }
}
