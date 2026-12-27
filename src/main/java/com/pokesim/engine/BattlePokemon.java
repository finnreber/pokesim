package com.pokesim.engine;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** One Pokemon in a battle: species + level + computed stats + mutable battle state. */
public final class BattlePokemon {
    public static final int MAX_STAGE = 6;

    private final Species species;
    private final int level;
    private final StatBlock stats;
    private final List<MoveSlot> moves;
    private int currentHp;
    private StatusCondition status = StatusCondition.NONE;
    private int sleepTurns;
    /** How long it had to sleep in total: leaving battle starts the count again. */
    private int sleepLength;
    private int toxicCounter;
    /** Only stats that were changed; everything else is at stage 0. */
    private final Map<Stat, Integer> stages = new EnumMap<>(Stat.class);
    private int confusionTurns;
    /** Lasts until the end of the turn, so it is never saved. */
    private boolean flinched;
    private final Ability ownAbility;
    /** Differs from its own only after Trace, until it leaves battle. */
    private Ability ability;
    /** Whether its entry effect was handled since it came in. */
    private boolean entered;
    /** Flash Fire was set off. */
    private boolean fired;
    /** NONE once used up, taken or knocked off. */
    private Item item;
    /** Index of a two-turn move in progress, or of the move it must recover from. Null when free to choose. */
    private Integer committedMove;
    private boolean recharging;
    /** The only move that Choice Band still allows. */
    private Integer choiceMove;
    private Conditions conditions = Conditions.NONE;
    /** PROTECT or ENDURE until the end of the turn, else null. Never saved, like flinching. */
    private Special guard;
    /** The last hit it took this turn, for Counter and Mirror Coat. Never saved. */
    private int hitTaken;
    private MoveCategory hitCategory;

    public BattlePokemon(Species species, int level, StatBlock stats, List<Move> moves) {
        this(species, level, stats, moves, Ability.NONE, Item.NONE);
    }

    public BattlePokemon(Species species, int level, StatBlock stats, List<Move> moves, Ability ability, Item item) {
        if (level < 1 || level > 100) throw new IllegalArgumentException("level must be 1-100");
        if (moves.isEmpty() || moves.size() > 4) throw new IllegalArgumentException("1-4 moves required");
        this.species = species;
        this.level = level;
        this.stats = stats;
        this.ownAbility = ability;
        this.ability = ability;
        this.item = item;
        this.moves = moves.stream().map(MoveSlot::new).toList();
        this.currentHp = stats.hp();
    }

    /** Normal way to build one: stats are derived from the species by the active ruleset. */
    public static BattlePokemon create(Species species, int level, List<Move> moves, Ability ability, Item item, Ruleset rules) {
        return new BattlePokemon(species, level, rules.computeStats(species.baseStats(), level), moves, ability, item);
    }

    public Species species() { return species; }
    public String name() { return species.name(); }
    public List<PokemonType> types() { return conditions.changedType() == null ? species.types() : List.of(conditions.changedType()); }
    public int level() { return level; }
    public StatBlock stats() { return stats; }
    public List<MoveSlot> moves() { return moves; }
    public int currentHp() { return currentHp; }
    public int maxHp() { return stats.hp(); }
    public boolean isFainted() { return currentHp <= 0; }
    public StatusCondition status() { return status; }
    public int sleepTurns() { return sleepTurns; }
    int sleepLength() { return sleepLength; }
    public int toxicCounter() { return toxicCounter; }
    public Map<Stat, Integer> stages() { return Map.copyOf(stages); }
    public int stage(Stat stat) { return stages.getOrDefault(stat, 0); }
    public boolean isConfused() { return confusionTurns > 0; }
    public int confusionTurns() { return confusionTurns; }
    public boolean hasFlinched() { return flinched; }
    public Ability ability() { return ability; }
    Ability ownAbility() { return ownAbility; }
    public Item item() { return item; }
    /** Everything it has that can take part in a battle. */
    List<BattleHooks> hooks() { return List.of(ability, item); }
    Integer committedMove() { return committedMove; }
    boolean isRecharging() { return recharging; }
    Integer choiceMove() { return choiceMove; }
    public Conditions conditions() { return conditions; }
    void setConditions(Conditions conditions) { this.conditions = conditions; }
    public boolean hasSubstitute() { return conditions.substituteHp() > 0; }
    Special guard() { return guard; }
    void setGuard(Special guard) { this.guard = guard; }
    int hitTaken(MoveCategory category) { return hitCategory == category ? hitTaken : 0; }
    void rememberHit(int damage, MoveCategory category) {
        this.hitTaken = damage;
        this.hitCategory = category;
    }
    boolean hasEntered() { return entered; }
    boolean isFired() { return fired; }

    /** Null when it may pick any move with PP left. */
    public MoveLock moveLock() {
        if (committedMove != null) return recharging ? MoveLock.RECHARGING : MoveLock.CHARGING;
        return choiceMove != null ? MoveLock.CHOICE : null;
    }

    /** Indexes of the moves it may pick this turn. Empty means it can only Struggle. */
    public List<Integer> usableMoves() {
        if (committedMove != null) return List.of(committedMove);
        return IntStream.range(0, moves.size()).filter(i -> moves.get(i).pp() > 0 && (choiceMove == null || choiceMove == i)).boxed().toList();
    }

    /** How it is spending the first turn of a two-turn move, or null. */
    public Charge charge() {
        return committedMove == null || recharging ? null : moves.get(committedMove).move().effects().charge();
    }

    /** In the air, underground or underwater: most moves cannot reach it. */
    public boolean isHidden() { return charge() != null && charge() != Charge.IN_PLACE; }

    /** @return the HP actually removed (never more than the HP left) */
    public int takeDamage(int amount) {
        int dealt = Math.min(Math.max(amount, 0), currentHp);
        currentHp -= dealt;
        return dealt;
    }

    /** @return the HP actually restored (never above the maximum) */
    public int heal(int amount) {
        int restored = Math.min(Math.max(amount, 0), maxHp() - currentHp);
        currentHp += restored;
        return restored;
    }

    /** @return the stages actually gained or lost: 0 when the stat is already at its limit */
    public int changeStage(Stat stat, int by) {
        int before = stage(stat);
        int after = Math.clamp(before + by, -MAX_STAGE, MAX_STAGE);
        if (after == 0) stages.remove(stat);
        else stages.put(stat, after);
        return after - before;
    }

    /** Stat changes, confusion, a copied ability and the toxic counter only last while a Pokemon stays in battle. */
    public void leaveBattle() {
        ability.onLeave(this);
        if (status == StatusCondition.SLEEP) sleepTurns = Math.max(sleepTurns, sleepLength);
        ability = ownAbility;
        entered = false;
        fired = false;
        commitTo(null, false);
        choiceMove = null;
        conditions = Conditions.NONE;
        guard = null;
        rememberHit(0, null);
        stages.clear();
        confusionTurns = 0;
        flinched = false;
        toxicCounter = 0;
    }

    /** Used only when rebuilding a saved battle (see BattleSnapshots). */
    void restoreState(int currentHp, StatusCondition status, int sleepTurns, int sleepLength, int toxicCounter,
                      Map<Stat, Integer> stages, int confusionTurns, Ability ability, boolean entered, boolean fired) {
        this.currentHp = currentHp;
        this.status = status;
        this.sleepTurns = sleepTurns;
        this.sleepLength = sleepLength;
        this.toxicCounter = toxicCounter;
        this.stages.putAll(stages);
        this.confusionTurns = confusionTurns;
        this.ability = ability;
        this.entered = entered;
        this.fired = fired;
    }

    public void setStatus(StatusCondition status) {
        this.status = status;
        if (status != StatusCondition.BADLY_POISONED) toxicCounter = 0;
        if (status != StatusCondition.SLEEP) sleepTurns = 0;
    }

    public void setConfusionTurns(int turns) { this.confusionTurns = turns; }
    void restoreChoices(Integer committedMove, boolean recharging, Integer choiceMove) {
        commitTo(committedMove, recharging);
        this.choiceMove = choiceMove;
    }

    void commitTo(Integer move, boolean recharging) {
        this.committedMove = move;
        this.recharging = recharging;
    }

    void setChoiceMove(Integer move) { this.choiceMove = move; }

    /** Losing Choice Band also frees the choice of moves. */
    void setItem(Item item) {
        this.item = item;
        if (!item.locksMove()) choiceMove = null;
    }

    void setAbility(Ability ability) { this.ability = ability; }
    void setEntered(boolean entered) { this.entered = entered; }
    void setFired(boolean fired) { this.fired = fired; }
    public void setFlinched(boolean flinched) { this.flinched = flinched; }
    public void setSleepTurns(int turns) { this.sleepTurns = this.sleepLength = turns; }
    public void decrementSleep(int by) { sleepTurns = Math.max(0, sleepTurns - by); }
    public void incrementToxic() { toxicCounter++; }
}
