package com.pokesim.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Resolves one turn of a FireRed-style singles battle. No Spring, no database, no clock:
 * (battle state + two actions + a RandomSource) in, (mutated state + event log) out.
 *
 * Turn order: switches first, then moves by priority bracket, then speed (ties broken randomly).
 * Stat changes, confusion and flinching end when a Pokemon leaves battle. After all actions: burn/poison damage.
 * Abilities take part through {@link BattleHooks}; so do held items; nothing here depends on a particular one. Then faint handling / win check.
 */
public final class BattleEngine {
    private static final int SWITCH_PRIORITY = 6;

    private final Ruleset rules;
    private final DamageCalculator calculator;
    private final RandomSource rng;

    public BattleEngine(Ruleset rules, RandomSource rng) {
        this.rules = rules;
        this.calculator = new DamageCalculator(rules);
        this.rng = rng;
    }

    private record Queued(Side side, Action action, int priority, int speed) {}

    // ------------------------------------------------------------------ public API

    /** Call once before the first turn: some abilities act as soon as a Pokemon enters battle. */
    public List<BattleEvent> begin(Battle battle) {
        List<BattleEvent> events = new ArrayList<>();
        enterBattle(battle, events);
        return events;
    }

    /** Whether a two-turn move or the opponent's ability keeps this side's active Pokemon from switching out. */
    public static boolean isTrapped(Battle battle, Side side) {
        BattlePokemon foe = battle.side(side.opponent()).active();
        if (battle.side(side).active().committedMove() != null) return true;
        return !foe.isFainted() && foe.ability().traps(battle.side(side).active());
    }

    public List<BattleEvent> resolveTurn(Battle battle, Action p1Action, Action p2Action) {
        requireStatus(battle, BattleStatus.AWAITING_ACTIONS);
        validate(battle, Side.P1, p1Action);
        validate(battle, Side.P2, p2Action);

        List<BattleEvent> events = new ArrayList<>();
        battle.advanceTurn();
        events.add(new BattleEvent(EventType.TURN_START, null, "Turn " + battle.turn() + " begins.", battle.turn()));

        Queued q1 = enqueue(battle, Side.P1, p1Action);
        Queued q2 = enqueue(battle, Side.P2, p2Action);
        for (Queued q : executionOrder(q1, q2)) {
            if (battle.side(q.side()).active().isFainted()) continue; // KO'd earlier this turn
            switch (q.action()) {
                case Action.Switch s -> switchTo(battle, q.side(), s.teamIndex(), events);
                case Action.UseMove m -> useMove(battle, q.side(), m.moveIndex(), events);
            }
            afterMove(battle, events);
        }
        for (Side s : Side.values()) {
            BattlePokemon p = battle.side(s).active();
            p.setFlinched(false);
            if (!p.isFainted()) p.hooks().forEach(h -> h.onTurnEnd(new Context(battle, s, h, events)));
        }
        applyResidualDamage(battle, events);
        afterMove(battle, events);
        settle(battle, events);
        return events;
    }

    /** After a faint, the owner picks the next Pokemon. Both players may do this in either order. */
    public List<BattleEvent> replaceFainted(Battle battle, Side side, int teamIndex) {
        requireStatus(battle, BattleStatus.AWAITING_REPLACEMENT);
        if (!battle.pendingReplacements().contains(side)) {
            throw new IllegalActionException(side + " does not need to replace a Pokemon");
        }
        validateSwitchTarget(battle.side(side), teamIndex);

        List<BattleEvent> events = new ArrayList<>();
        battle.side(side).active().leaveBattle();
        battle.side(side).setActive(teamIndex);
        events.add(new BattleEvent(EventType.SWITCH, side,
                side + " sent out " + battle.side(side).active().name() + "!", teamIndex));
        battle.pendingReplacements().remove(side);
        if (battle.pendingReplacements().isEmpty()) battle.setStatus(BattleStatus.AWAITING_ACTIONS);
        enterBattle(battle, events);
        return events;
    }

    /** A player gives up: the opponent wins immediately. */
    public List<BattleEvent> forfeit(Battle battle, Side side) {
        if (battle.status() == BattleStatus.FINISHED) throw new IllegalActionException("The battle is already over");
        Side winner = side.opponent();
        battle.finish(winner);
        return new ArrayList<>(List.of(new BattleEvent(EventType.BATTLE_END, winner,
                side + " forfeited. " + winner + " wins the battle!", 0)));
    }

    // ------------------------------------------------------------------ validation

    private void requireStatus(Battle battle, BattleStatus expected) {
        if (battle.status() != expected) {
            throw new IllegalActionException("Battle is " + battle.status() + ", expected " + expected);
        }
    }

    /** Rejects an illegal action right when it is submitted, instead of when the turn resolves. */
    public void validate(Battle battle, Side side, Action action) {
        if (action == null) throw new IllegalActionException(side + " must submit an action");
        BattleSide bs = battle.side(side);
        switch (action) {
            case Action.UseMove m -> {
                BattlePokemon p = bs.active();
                if (m.moveIndex() < 0 || m.moveIndex() >= p.moves().size()) {
                    throw new IllegalActionException("Invalid move index " + m.moveIndex());
                }
                if (p.usableMoves().isEmpty() || p.usableMoves().contains(m.moveIndex())) return;
                String only = p.moveLock() == null ? null : p.moves().get(p.usableMoves().getFirst()).move().name();
                throw new IllegalActionException(only == null ? p.moves().get(m.moveIndex()).move().name() + " has no PP left"
                        : p.name() + " can only use " + only + " this turn");
            }
            case Action.Switch s -> {
                validateSwitchTarget(bs, s.teamIndex());
                if (isTrapped(battle, side)) {
                    throw new IllegalActionException(bs.active().committedMove() != null ? bs.active().name() + " cannot switch out in the middle of a move"
                            : battle.side(side.opponent()).active().ability().label() + " prevents switching");
                }
            }
        }
    }

    private void validateSwitchTarget(BattleSide bs, int index) {
        if (index < 0 || index >= bs.team().size()) throw new IllegalActionException("Invalid team index " + index);
        if (index == bs.activeIndex() && !bs.active().isFainted()) {
            throw new IllegalActionException("That Pokemon is already in battle");
        }
        if (bs.team().get(index).isFainted()) throw new IllegalActionException("That Pokemon has fainted");
    }

    // ------------------------------------------------------------------ turn order

    private Queued enqueue(Battle battle, Side side, Action action) {
        BattlePokemon active = battle.side(side).active();
        int priority = switch (action) {
            case Action.Switch s -> SWITCH_PRIORITY;
            case Action.UseMove m -> moveFor(active, m.moveIndex()).priority();
        };
        int first = action instanceof Action.UseMove ? active.hooks().stream().mapToInt(BattleHooks::moveFirstPercent).max().orElse(0) : 0;
        return new Queued(side, action, priority, happens(first) ? Integer.MAX_VALUE : effectiveSpeed(active));
    }

    private List<Queued> executionOrder(Queued a, Queued b) {
        boolean aFirst;
        if (a.priority() != b.priority()) aFirst = a.priority() > b.priority();
        else if (a.speed() != b.speed()) aFirst = a.speed() > b.speed();
        else aFirst = rng.nextInt(2) == 0;
        return aFirst ? List.of(a, b) : List.of(b, a);
    }

    private int effectiveSpeed(BattlePokemon p) {
        int speed = p.stats().speed() * rules.statStagePercent(p.stage(Stat.SPEED)) / 100;
        if (p.status() == StatusCondition.PARALYSIS) speed = (int) (speed * rules.paralysisSpeedMultiplier());
        return speed;
    }

    // ------------------------------------------------------------------ actions

    private void switchTo(Battle battle, Side side, int index, List<BattleEvent> events) {
        BattleSide bs = battle.side(side);
        BattlePokemon out = bs.active();
        out.leaveBattle();
        bs.setActive(index);
        events.add(new BattleEvent(EventType.SWITCH, side,
                side + " withdrew " + out.name() + " and sent out " + bs.active().name() + "!", index));
        enterBattle(battle, events);
    }

    /** Runs the entry effect of every Pokemon that came in since the last call, faster first, once both sides are standing. */
    private void enterBattle(Battle battle, List<BattleEvent> events) {
        BattlePokemon p1 = battle.side(Side.P1).active(), p2 = battle.side(Side.P2).active();
        if (p1.isFainted() || p2.isFainted()) return;
        for (Side s : effectiveSpeed(p1) >= effectiveSpeed(p2) ? List.of(Side.P1, Side.P2) : List.of(Side.P2, Side.P1)) {
            BattlePokemon p = battle.side(s).active();
            if (p.hasEntered()) continue;
            p.setEntered(true);
            p.hooks().forEach(h -> h.onEnter(new Context(battle, s, h, events)));
        }
    }

    private void afterMove(Battle battle, List<BattleEvent> events) {
        for (Side s : Side.values()) {
            BattlePokemon p = battle.side(s).active();
            if (!p.isFainted()) p.hooks().forEach(h -> h.onMoveEnd(new Context(battle, s, h, events)));
        }
    }

    /** The engine's side of {@link HookContext}, from the point of view of one side. */
    private final class Context implements HookContext {
        private final Battle battle;
        private final Side side;
        private final boolean item;
        private final List<BattleEvent> events;

        Context(Battle battle, Side side, BattleHooks owner, List<BattleEvent> events) {
            this.battle = battle;
            this.side = side;
            this.item = owner instanceof Item;
            this.events = events;
        }

        @Override public BattlePokemon self() { return battle.side(side).active(); }
        @Override public BattlePokemon foe() { return battle.side(side.opponent()).active(); }
        @Override public int random(int bound) { return rng.nextInt(bound); }

        @Override public void announce() {
            BattleHooks source = item ? self().item() : self().ability();   // looked up now: Trace changes the ability
            events.add(new BattleEvent(item ? EventType.ITEM : EventType.ABILITY, side, side + "'s " + self().name() + "'s " + source.label() + "!", 0));
        }

        @Override public void inflictOnFoe(StatusCondition status) {
            if (foe().isFainted() || !rules.canBeAfflicted(foe(), status)) return;
            announce();
            inflict(battle, side.opponent(), status, events);
        }

        @Override public void lowerFoeStat(Stat stat) {
            changeStats(side.opponent(), foe(), List.of(new StatChange(stat, -1)), true, events);
        }

        @Override public void raiseSelfStat(Stat stat) {
            changeStats(side, self(), List.of(new StatChange(stat, 1)), false, events);
        }

        @Override public void useUp() {
            announce();
            self().setItem(Item.NONE);
        }

        @Override public void endConfusion() {
            self().setConfusionTurns(0);
            events.add(new BattleEvent(EventType.CONFUSION_ENDED, side, side + "'s " + self().name() + " snapped out of its confusion!", 0));
        }

        @Override public void healSelf(int amount) { heal(side, self(), amount, events); }

        @Override public void cureSelf() {
            self().setStatus(StatusCondition.NONE);
            events.add(new BattleEvent(EventType.STATUS_CURED, side, self().name() + " is healthy again!", 0));
        }
    }

    /** Null slot means there is no move it can use, so it Struggles. */
    private MoveSlot pick(BattlePokemon p, int index) {
        return p.usableMoves().isEmpty() ? null : p.moves().get(index);
    }

    private Move moveFor(BattlePokemon p, int index) {
        MoveSlot slot = pick(p, index);
        return slot == null ? Move.struggle() : slot.move();
    }

    private void useMove(Battle battle, Side side, int index, List<BattleEvent> events) {
        BattlePokemon user = battle.side(side).active();
        BattlePokemon target = battle.side(side.opponent()).active();

        if (user.isRecharging()) {
            user.commitTo(null, false);
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " must rest!", 0));
            return;
        }
        if (!canAct(user, side, events)) {
            user.commitTo(null, false);   // a two-turn move is interrupted
            return;
        }

        MoveSlot slot = pick(user, index);
        Move move = slot == null ? Move.struggle() : slot.move();
        boolean secondTurn = user.committedMove() != null;
        user.commitTo(null, false);
        if (slot != null && user.hooks().stream().anyMatch(BattleHooks::locksMove)) user.setChoiceMove(index);
        if (slot != null && !secondTurn) slot.usePp(move.targetsFoe() ? target.ability().foePpCost() : 1);
        events.add(new BattleEvent(EventType.MOVE_USED, side, side + "'s " + user.name() + " used " + move.name() + "!", 0));
        if (move.effects().charge() != null && !secondTurn) {
            user.commitTo(index, false);
            events.add(new BattleEvent(EventType.CHARGING, side, side + "'s " + user.name() + " " + move.effects().charge().message(),
                    user.isHidden() ? 1 : 0));
            if (move.effects().onUser()) changeStats(side, user, move.effects().statChanges(), false, events);
            return;
        }

        boolean outOfReach = move.targetsFoe() && target.isHidden() && !target.charge().reachedBy(move);
        if (move.targetsFoe() && !outOfReach && target.ability().immuneTo(move)) {
            target.ability().onImmune(new Context(battle, side.opponent(), target.ability(), events), move);
            events.add(new BattleEvent(EventType.NO_EFFECT, side.opponent(), "It doesn't affect " + target.name() + "...", 0));
            return;
        }
        if (outOfReach || !accuracyCheck(user, target, move)) {
            events.add(new BattleEvent(EventType.MISSED, side, side + "'s " + user.name() + "'s attack missed!", 0));
            return;
        }
        if (move.isDamaging()) {
            dealDamage(battle, side, user, target, move, events);
            if (move.effects().recharge() && calculator.effectiveness(move, target) > 0) user.commitTo(index, true);
        } else applyStatusMove(battle, side, user, target, move, events);
    }

    /** Checked in this order: sleep or freeze, flinching, confusion, paralysis. */
    private boolean canAct(BattlePokemon user, Side side, List<BattleEvent> events) {
        if (!awake(user, side, events)) return false;
        if (user.hasFlinched()) {
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " flinched!", 0));
            return false;
        }
        if (user.isConfused() && hurtByConfusion(user, side, events)) return false;
        if (user.status() == StatusCondition.PARALYSIS && rng.nextInt(100) < rules.fullParalysisChancePercent()) {
            events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is fully paralyzed!", 0));
            return false;
        }
        return true;
    }

    /** @return true if the confused Pokemon hit itself instead of acting */
    private boolean hurtByConfusion(BattlePokemon user, Side side, List<BattleEvent> events) {
        user.setConfusionTurns(user.confusionTurns() - 1);
        if (!user.isConfused()) {
            events.add(new BattleEvent(EventType.CONFUSION_ENDED, side, side + "'s " + user.name() + " snapped out of its confusion!", 0));
            return false;
        }
        events.add(new BattleEvent(EventType.CONFUSED, side, side + "'s " + user.name() + " is confused!", 0));
        if (rng.nextInt(100) >= rules.confusionSelfHitPercent()) return false;
        Move selfHit = Move.damaging("confusion", PokemonType.TYPELESS, rules.confusionSelfHitPower(), null, 1);
        int dealt = user.takeDamage(calculator.calculate(user, user, selfHit, false, 85 + rng.nextInt(16)));
        events.add(new BattleEvent(EventType.CONFUSION_DAMAGE, side, user.name() + " hurt itself in its confusion and lost " + dealt + " HP.", dealt));
        if (user.isFainted()) events.add(faintEvent(side, user));
        return true;
    }

    private boolean awake(BattlePokemon user, Side side, List<BattleEvent> events) {
        switch (user.status()) {
            case SLEEP -> {
                if (user.sleepTurns() > 0) {
                    user.decrementSleep(user.ability().sleepTurnsPerTurn());
                    events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is fast asleep.", 0));
                    return false;
                }
                user.setStatus(StatusCondition.NONE);
                events.add(new BattleEvent(EventType.WOKE_UP, side, side + "'s " + user.name() + " woke up!", 0));
            }
            case FREEZE -> {
                if (rng.nextInt(100) < rules.thawChancePercent()) {
                    user.setStatus(StatusCondition.NONE);
                    events.add(new BattleEvent(EventType.THAWED, side, side + "'s " + user.name() + " thawed out!", 0));
                } else {
                    events.add(new BattleEvent(EventType.CANT_MOVE, side, side + "'s " + user.name() + " is frozen solid!", 0));
                    return false;
                }
            }
            default -> { }
        }
        return true;
    }

    /** Draws no random number when the move cannot miss (no accuracy value, or a chance of 100% or more). */
    private boolean accuracyCheck(BattlePokemon user, BattlePokemon target, Move move) {
        if (move.accuracy() == null) return true;
        int stage = Math.clamp(user.stage(Stat.ACCURACY) - target.stage(Stat.EVASION), -BattlePokemon.MAX_STAGE, BattlePokemon.MAX_STAGE);
        int chance = move.accuracy() * rules.accuracyStagePercent(stage) / 100;
        for (BattleHooks h : user.hooks()) chance = chance * h.accuracyPercent() / 100;
        for (BattleHooks h : target.hooks()) chance = chance * h.foeAccuracyPercent() / 100;
        return chance >= 100 || rng.nextInt(100) < chance;
    }

    private void dealDamage(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        Side targetSide = userSide.opponent();
        double effectiveness = calculator.effectiveness(move, target);
        if (effectiveness == 0) {
            events.add(new BattleEvent(EventType.NO_EFFECT, targetSide, "It doesn't affect " + target.name() + "...", 0));
            return;
        }
        int critStage = move.effects().critStage() + user.hooks().stream().mapToInt(BattleHooks::critStage).sum();
        boolean crit = !target.ability().blocksCriticalHits() && rng.nextInt(rules.criticalHitDenominator(critStage)) == 0;
        int roll = 85 + rng.nextInt(16);
        int damage = calculator.calculate(user, target, move, crit, roll);
        int survive = target.hooks().stream().mapToInt(BattleHooks::survivePercent).max().orElse(0);
        boolean hungOn = damage >= target.currentHp() && happens(survive);
        int dealt = target.takeDamage(hungOn ? target.currentHp() - 1 : damage);

        events.add(new BattleEvent(EventType.DAMAGE, targetSide, target.name() + " lost " + dealt + " HP.", dealt));
        if (crit) events.add(new BattleEvent(EventType.CRITICAL_HIT, targetSide, "A critical hit!", 0));
        if (effectiveness > 1) events.add(new BattleEvent(EventType.SUPER_EFFECTIVE, targetSide, "It's super effective!", 0));
        if (effectiveness < 1) events.add(new BattleEvent(EventType.NOT_VERY_EFFECTIVE, targetSide, "It's not very effective...", 0));
        if (hungOn) events.add(new BattleEvent(EventType.ITEM, targetSide, target.name() + " hung on using its " + target.item().label() + "!", 0));
        if (target.isFainted()) events.add(faintEvent(targetSide, target));

        applySecondaryEffects(battle, userSide, user, target, move, events);
        if (move.effects().contact() && dealt > 0) target.ability().onContact(new Context(battle, targetSide, target.ability(), events));
        if (dealt > 0) {
            moveItem(userSide, user, target, move.effects(), events);
            if (!user.isFainted()) user.hooks().forEach(h -> h.onDamageDealt(new Context(battle, userSide, h, events), dealt));
        }
        if (move.effects().drainPercent() > 0 && dealt > 0) {
            int drained = Math.max(1, dealt * move.effects().drainPercent() / 100);
            if (!target.ability().hurtsDrainers()) {
                heal(userSide, user, drained, events);
            } else {
                new Context(battle, targetSide, target.ability(), events).announce();
                hurtUser(userSide, user, drained, " is hurt by draining it!", events);
            }
        }
        boolean struggling = move.type() == PokemonType.TYPELESS;   // its recoil cannot be avoided
        if (move.recoilDivisor() > 0 && dealt > 0 && (struggling || !user.ability().blocksRecoil())) {
            hurtUser(userSide, user, Math.max(1, dealt / move.recoilDivisor()), " is hit with recoil!", events);
        }
    }

    /** Knock Off, Thief and Covet. */
    private void moveItem(Side userSide, BattlePokemon user, BattlePokemon target, MoveEffects effects, List<BattleEvent> events) {
        Item item = target.item();
        boolean steal = effects.stealsItem() && user.item() == Item.NONE && !user.isFainted();
        if (item == Item.NONE || target.ability().keepsItem() || !(steal || effects.knocksOffItem())) return;
        target.setItem(Item.NONE);
        if (steal) user.setItem(item);
        events.add(new BattleEvent(EventType.ITEM, userSide, userSide + "'s " + user.name() + (steal ? " took " : " knocked off ")
                + target.name() + "'s " + item.label() + "!", 0));
    }

    private void hurtUser(Side side, BattlePokemon user, int amount, String how, List<BattleEvent> events) {
        int dealt = user.takeDamage(amount);
        events.add(new BattleEvent(EventType.RECOIL, side, user.name() + how, dealt));
        if (user.isFainted()) events.add(faintEvent(side, user));
    }

    /** Extra effects of a damaging move. Effects on the user still happen if the target fainted. */
    private void applySecondaryEffects(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        MoveEffects effects = move.effects();
        boolean onTarget = !target.isFainted() && !target.ability().blocksSecondaryEffects();
        int factor = user.ability().secondaryChancePercent();
        if (onTarget && rules.canBeAfflicted(target, move.ailment()) && happens(move.ailmentChance() * factor / 100)) {
            inflict(battle, userSide.opponent(), move.ailment(), events);
        }
        if (!effects.statChanges().isEmpty() && effects.charge() == null && (effects.onUser() || onTarget) && happens(effects.statChance() * factor / 100)) {
            changeStats(effects.onUser() ? userSide : userSide.opponent(), effects.onUser() ? user : target, effects.statChanges(),
                    !effects.onUser(), events);
        }
        if (onTarget && canBeConfused(target) && happens(effects.confusionChance() * factor / 100)) confuse(userSide.opponent(), target, events);
        if (onTarget && !target.ability().blocksFlinching() && happens(effects.flinchChance() * factor / 100)) {
            target.setFlinched(true);   // no effect if it already moved
        }
    }

    private static boolean canBeConfused(BattlePokemon p) { return !p.isConfused() && !p.ability().blocksConfusion(); }

    /** Draws no random number for 0% and 100%. */
    private boolean happens(int percent) {
        return percent >= 100 || (percent > 0 && rng.nextInt(100) < percent);
    }

    /** A status move fails only if none of its effects could happen. */
    private void applyStatusMove(Battle battle, Side userSide, BattlePokemon user, BattlePokemon target, Move move, List<BattleEvent> events) {
        Side targetSide = userSide.opponent();
        MoveEffects effects = move.effects();
        boolean worked = false;
        if (effects.healPercent() > 0) worked = heal(userSide, user, user.maxHp() * effects.healPercent() / 100, events);
        if (!effects.statChanges().isEmpty()) {
            worked |= changeStats(effects.onUser() ? userSide : targetSide, effects.onUser() ? user : target, effects.statChanges(),
                    !effects.onUser(), events);
        }
        if (move.ailment() != StatusCondition.NONE && rules.canBeAfflicted(target, move.ailment())) {
            inflict(battle, targetSide, move.ailment(), events);
            worked = true;
        }
        if (effects.confusionChance() > 0 && canBeConfused(target)) {
            confuse(targetSide, target, events);
            worked = true;
        }
        if (!worked) events.add(new BattleEvent(EventType.FAILED, targetSide, "But it failed!", 0));
    }

    /** @return true if at least one stat moved */
    private boolean changeStats(Side side, BattlePokemon p, List<StatChange> changes, boolean byFoe, List<BattleEvent> events) {
        boolean changed = false;
        for (StatChange c : changes) {
            if (byFoe && c.stages() < 0 && p.ability().blocksStatDrop(c.stat())) continue;
            int by = p.changeStage(c.stat(), c.stages());
            if (by == 0) continue;
            changed = true;
            events.add(new BattleEvent(EventType.STAT_CHANGED, side, p.name() + "'s " + c.stat().label()
                    + (Math.abs(by) > 1 ? " sharply" : "") + (by > 0 ? " rose!" : " fell!"), by));
        }
        return changed;
    }

    private void confuse(Side side, BattlePokemon p, List<BattleEvent> events) {
        p.setConfusionTurns(rules.minConfusionTurns() + rng.nextInt(rules.maxConfusionTurns() - rules.minConfusionTurns() + 1));
        events.add(new BattleEvent(EventType.CONFUSED, side, p.name() + " became confused!", 0));
    }

    private boolean heal(Side side, BattlePokemon p, int amount, List<BattleEvent> events) {
        int restored = p.heal(amount);
        if (restored > 0) events.add(new BattleEvent(EventType.HEALED, side, p.name() + " regained " + restored + " HP.", restored));
        return restored > 0;
    }

    /** The opponent of {@code side} gives its active Pokemon a status condition. */
    private void inflict(Battle battle, Side side, StatusCondition status, List<BattleEvent> events) {
        BattlePokemon target = battle.side(side).active();
        target.setStatus(status);
        if (status == StatusCondition.SLEEP) {
            int range = rules.maxSleepTurns() - rules.minSleepTurns() + 1;
            target.setSleepTurns(rules.minSleepTurns() + rng.nextInt(range));
        }
        events.add(new BattleEvent(EventType.STATUS_INFLICTED, side, target.name() + " was afflicted: " + status + ".", 0));
        target.ability().onAfflicted(new Context(battle, side, target.ability(), events), status);
    }

    // ------------------------------------------------------------------ end of turn

    private void applyResidualDamage(Battle battle, List<BattleEvent> events) {
        List<Side> affected = new ArrayList<>();
        for (Side s : Side.values()) {
            BattlePokemon p = battle.side(s).active();
            if (!p.isFainted() && switch (p.status()) {
                case BURN, POISON, BADLY_POISONED -> true;
                default -> false;
            }) affected.add(s);
        }
        if (affected.size() == 2 && !goesFirst(battle.side(Side.P1).active(), battle.side(Side.P2).active())) {
            Collections.reverse(affected);
        }
        for (Side s : affected) {
            BattlePokemon p = battle.side(s).active();
            if (p.status() == StatusCondition.BADLY_POISONED) p.incrementToxic();
            int dealt = p.takeDamage(rules.residualDamage(p));
            events.add(new BattleEvent(EventType.RESIDUAL_DAMAGE, s, p.name() + " is hurt by its " + p.status() + "!", dealt));
            if (p.isFainted()) events.add(faintEvent(s, p));
        }
    }

    private boolean goesFirst(BattlePokemon a, BattlePokemon b) {
        int sa = effectiveSpeed(a), sb = effectiveSpeed(b);
        return sa != sb ? sa > sb : rng.nextInt(2) == 0;
    }

    private BattleEvent faintEvent(Side side, BattlePokemon p) {
        return new BattleEvent(EventType.FAINTED, side, p.name() + " fainted!", 0);
    }

    /** Decide what happens next: battle over, replacements needed, or a fresh turn. */
    private void settle(Battle battle, List<BattleEvent> events) {
        boolean p1Out = !battle.side(Side.P1).hasUsablePokemon();
        boolean p2Out = !battle.side(Side.P2).hasUsablePokemon();
        if (p1Out || p2Out) {
            Side winner = p1Out && p2Out ? null : (p1Out ? Side.P2 : Side.P1);
            battle.finish(winner);
            events.add(new BattleEvent(EventType.BATTLE_END, winner,
                    winner == null ? "The battle ended in a draw." : winner + " wins the battle!", 0));
            return;
        }
        for (Side s : Side.values()) {
            if (battle.side(s).active().isFainted()) battle.pendingReplacements().add(s);
        }
        battle.setStatus(battle.pendingReplacements().isEmpty()
                ? BattleStatus.AWAITING_ACTIONS : BattleStatus.AWAITING_REPLACEMENT);
    }
}
