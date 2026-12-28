package com.pokesim.engine;

/**
 * Pure function of its inputs: no randomness inside. The caller supplies the crit flag and the
 * random roll (85-100), which makes every number hand-verifiable in a unit test.
 */
public final class DamageCalculator {
    private final Ruleset rules;

    public DamageCalculator(Ruleset rules) { this.rules = rules; }

    /** Product of the multiplier against each of the defender's types (e.g. 4.0, 2.0, 0.25), or 0 if its ability protects it. */
    public double effectiveness(Move move, BattlePokemon attacker, BattlePokemon defender) {
        if (defender.immuneTo(move)) return 0;
        if (move.is(Special.SHARED_TYPE) && defender.types().stream().noneMatch(attacker.types()::contains)) return 0;
        if (move.is(Special.SKY_DROP) && defender.types().contains(PokemonType.FLYING)) return 0;
        double result = 1.0;
        for (PokemonType t : defender.types()) result *= against(t, move, attacker, defender);
        boolean guarded = defender.ability().onlyHurtBySuperEffectiveMoves() && move.type() != PokemonType.TYPELESS;
        return guarded && result <= 1 ? 0 : result;
    }

    /** Some immunities can be lifted. */
    private double against(PokemonType type, Move move, BattlePokemon attacker, BattlePokemon defender) {
        boolean lifted = type == PokemonType.GHOST && (defender.has(Mark.IDENTIFIED) || attacker.ability().hitsGhosts())
                || type == PokemonType.FLYING && defender.isPulledDown()
                || type == PokemonType.DARK && defender.has(Mark.MIRACLE_EYE)
                || defender.activeItem().liftsImmunities();
        double normal = rules.typeEffectiveness(move.type(), type);
        return normal == 0 && lifted ? 1 : normal;
    }

    /** What a move with {@link Special#fixedDamage} takes. Psywave: its average. */
    int fixedDamage(BattlePokemon attacker, BattlePokemon defender, Move move) {
        return switch (move.effects().special()) {
            case TWENTY_DAMAGE -> 20;
            case FORTY_DAMAGE -> 40;
            case HALF_HP -> Math.max(1, defender.currentHp() / 2);
            case ENDEAVOR -> Math.max(0, defender.currentHp() - attacker.currentHp());
            case ONE_HIT_KO -> defender.currentHp();
            case FINAL_GAMBIT -> attacker.currentHp();
            default -> attacker.level();
        };
    }

    /** Pure stats: what makes a Pokemon move first by chance is not here. */
    int speed(BattlePokemon p, Weather weather) {
        int speed = p.stats().speed() * rules.statStagePercent(p.stage(Stat.SPEED)) / 100;
        for (BattleHooks h : p.hooks()) speed = speed * h.speedPercent(p, weather) / 100;
        if (p.under(SideMark.TAILWIND)) speed *= 2;
        if (p.status() == StatusCondition.PARALYSIS) speed = (int) (speed * rules.paralysisSpeedMultiplier());
        return speed;
    }

    private static int raised(BattlePokemon p) { return p.stages().values().stream().filter(s -> s > 0).mapToInt(s -> s).sum(); }

    /** The move's own power this time, before abilities and items. For random power, its average. */
    int basePower(BattlePokemon attacker, BattlePokemon defender, Move move, Weather weather) {
        int power = move.power();
        if ((move.name().equals("stomp") || move.name().equals("steamroller")) && defender.has(Mark.MINIMIZED)) return power * 2;
        return move.effects().special() == null ? power : switch (move.effects().special()) {
            case HP_POWER -> Math.max(1, power * attacker.currentHp() / attacker.maxHp());
            case FLAIL -> {
                int left = 48 * attacker.currentHp() / attacker.maxHp();
                yield left <= 1 ? 200 : left <= 4 ? 150 : left <= 9 ? 100 : left <= 16 ? 80 : left <= 32 ? 40 : 20;
            }
            case LOW_KICK -> {
                int weight = defender.weight();
                yield weight < 100 ? 20 : weight < 250 ? 40 : weight < 500 ? 60 : weight < 1000 ? 80 : weight < 2000 ? 100 : 120;
            }
            case FACADE -> switch (attacker.status()) {
                case BURN, POISON, BADLY_POISONED, PARALYSIS -> power * 2;
                default -> power;
            };
            case ACROBATICS -> attacker.activeItem() == Item.NONE ? power * 2 : power;
            case ASSURANCE -> defender.wasHit() ? power * 2 : power;
            case BRINE -> defender.currentHp() * 2 <= defender.maxHp() ? power * 2 : power;
            case WRING_OUT -> Math.max(1, 120 * defender.currentHp() / defender.maxHp());
            case ECHOED_VOICE -> power * Math.min(5, 1 + attacker.mark(Mark.ECHO));
            case ELECTRO_BALL -> {
                int times = speed(attacker, weather) / Math.max(1, speed(defender, weather));
                yield times >= 4 ? 150 : times == 3 ? 120 : times == 2 ? 80 : 60;
            }
            case GYRO_BALL -> Math.clamp(25 * speed(defender, weather) / Math.max(1, speed(attacker, weather)) + 1, 1, 150);
            case HEAVY_SLAM -> {
                int times = attacker.weight() / defender.weight();
                yield times >= 5 ? 120 : times == 4 ? 100 : times == 3 ? 80 : times == 2 ? 60 : 40;
            }
            case HEX -> defender.status() != StatusCondition.NONE ? power * 2 : power;
            case VENOSHOCK -> defender.status() == StatusCondition.POISON || defender.status() == StatusCondition.BADLY_POISONED ? power * 2 : power;
            case WAKE_UP_SLAP -> defender.status() == StatusCondition.SLEEP && !defender.hasSubstitute() ? power * 2 : power;
            case PAYBACK -> defender.hasActed() ? power * 2 : power;
            case PUNISHMENT -> Math.min(200, 60 + 20 * raised(defender));
            case STORED_POWER -> power * (1 + raised(attacker));
            case RETALIATE -> attacker.under(SideMark.FALLEN) ? power * 2 : power;
            case TRUMP_CARD -> {
                int left = attacker.lastMove() != null && attacker.lastMove().move().is(Special.TRUMP_CARD) ? attacker.lastMove().pp() : 4;
                yield left == 0 ? 200 : left == 1 ? 80 : left == 2 ? 60 : left == 3 ? 50 : 40;
            }
            case FUSION -> defender.hasActed() && defender.lastMove() != null && defender.lastMove().move().is(Special.FUSION)
                    && !defender.lastMove().move().name().equals(move.name()) ? power * 2 : power;
            case SMELLING_SALTS -> defender.status() == StatusCondition.PARALYSIS && !defender.hasSubstitute() ? power * 2 : power;
            case REVENGE -> attacker.wasHit() ? power * 2 : power;
            case PURSUIT -> defender.isLeaving() ? power * 2 : power;
            case FURY_CUTTER -> Math.min(160, power << attacker.mark(Mark.FURY));
            case ROLL -> (power << attacker.mark(Mark.ROLL)) * (attacker.has(Mark.CURLED) ? 2 : 1);
            case SPIT_UP -> 100 * attacker.mark(Mark.STOCKPILE);
            case MAGNITUDE -> power > 1 ? power : 70;
            case PRESENT -> power > 1 ? power : 50;
            case TRIPLE_KICK -> power > 1 ? power : 20;
            case BEAT_UP -> power > 1 ? power : 15;
            default -> power;
        };
    }

    public int calculate(BattlePokemon attacker, BattlePokemon defender, Move move, boolean crit, int roll) {
        return calculate(attacker, defender, move, crit, roll, Weather.NONE);
    }

    public int calculate(BattlePokemon attacker, BattlePokemon defender, Move move, boolean crit, int roll, Weather weather) {
        if (!move.isDamaging()) return 0;
        double effectiveness = effectiveness(move, attacker, defender);
        if (effectiveness == 0) return 0;
        if (move.effects().special() != null && move.effects().special().fixedDamage()) return fixedDamage(attacker, defender, move);

        MoveCategory category = rules.categoryOf(move);
        boolean physical = category == MoveCategory.PHYSICAL;
        BattlePokemon source = move.is(Special.FOUL_PLAY) ? defender : attacker;
        boolean onDefense = physical || move.is(Special.PHYSICAL_DEFENSE);   // which stat resists it
        int atkStage = defender.ability().ignoresStages() ? 0 : source.stage(physical ? Stat.ATTACK : Stat.SP_ATTACK);
        int defStage = attacker.ability().ignoresStages() || move.is(Special.IGNORE_STAGES) ? 0 : defender.stage(onDefense ? Stat.DEFENSE : Stat.SP_DEFENSE);
        if (crit) {   // a critical hit ignores the stages that would have weakened it
            atkStage = Math.max(0, atkStage);
            defStage = Math.min(0, defStage);
        }
        int atk = (physical ? source.stats().attack() : source.stats().spAttack()) * rules.statStagePercent(atkStage) / 100;
        Move sized = move.withPower(basePower(attacker, defender, move, weather));
        int power = sized.power();
        for (BattleHooks h : attacker.hooks()) {
            atk = scale(atk, h.attackPercent(attacker, category, weather));
            power = scale(power, h.powerPercent(attacker, defender, sized, weather));
        }
        for (BattleHooks h : defender.hooks()) atk = scale(atk, h.foeAttackPercent(move));
        if (move.type() == PokemonType.ELECTRIC && attacker.has(Mark.CHARGED)) power *= 2;
        Mark sport = move.type() == PokemonType.ELECTRIC ? Mark.MUD_SPORT : move.type() == PokemonType.FIRE ? Mark.WATER_SPORT : null;
        if (sport != null && (attacker.has(sport) || defender.has(sport))) power = scale(power, 33);
        if (defender.isHidden() && defender.charge().doubledBy(move)) power *= 2;
        int def = Math.max(1, (onDefense != defender.under(SideMark.WONDER_ROOM) ? defender.stats().defense() : defender.stats().spDefense()) * rules.statStagePercent(defStage) / 100);
        for (BattleHooks h : defender.hooks()) def = scale(def, h.defensePercent(defender, onDefense ? MoveCategory.PHYSICAL : MoveCategory.SPECIAL, weather));
        if (!onDefense && weather == Weather.SANDSTORM && defender.types().contains(PokemonType.ROCK)) def = scale(def, 150);

        if (weather.weakens(move)) power /= 2;
        int damage = (2 * attacker.level() / 5 + 2) * power * atk / def / 50 + 2;
        damage = scale(damage, weather.powerPercent(move));
        if (crit) damage *= rules.criticalHitMultiplier();
        damage = damage * roll / 100;
        if (attacker.types().contains(move.type())) damage = scale(damage, attacker.ability().stabPercent());
        for (PokemonType t : defender.types()) {
            damage = (int) Math.floor(damage * against(t, move, attacker, defender));
        }
        if (physical && attacker.status() == StatusCondition.BURN && !attacker.ability().ignoresBurnPenalty()) damage = scale(damage, 50);
        for (BattleHooks h : attacker.hooks()) damage = scale(damage, h.damagePercent(effectiveness, crit));
        boolean spoiled = attacker.ability().spoilsBerries() && defender.item().kind() == Item.Kind.BERRY;
        for (BattleHooks h : defender.hooks()) if (!(spoiled && h instanceof Item)) damage = scale(damage, h.damageTakenPercent(defender, move, effectiveness));
        return Math.max(1, damage);
    }

    /** Rounds to the nearest whole number, and halves down, like the games do. */
    private static int scale(int value, int percent) { return (value * percent + 49) / 100; }
}
