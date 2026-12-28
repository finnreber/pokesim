package com.pokesim.engine;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** One Pokemon in a battle: species + level + computed stats + mutable battle state. */
public final class BattlePokemon {
    public static final int MAX_STAGE = 6;
    private static final List<Mark> PASSED_ON = List.of(Mark.FOCUSED, Mark.INGRAINED, Mark.CURSED, Mark.PERISHING, Mark.LOCKED_ON,
            Mark.EMBARGOED, Mark.HEAL_BLOCKED, Mark.AQUA_RING, Mark.LEVITATING, Mark.TELEKINESIS);

    private final Species ownSpecies;
    private final StatBlock ownStats;
    private final List<MoveSlot> ownMoves;
    /** These differ from its own only after Transform or Mimic, until it leaves battle. */
    private Species species;
    private StatBlock stats;
    private List<MoveSlot> moves;
    private final int level;
    private final Gender gender;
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
    /** Differs from its own only after Trace, Transform and the like, until it leaves battle. */
    private Ability ability;
    /** Whether its entry effect was handled since it came in. */
    private boolean entered;
    /** Flash Fire was set off. */
    private boolean fired;
    /** NONE once used up, taken or knocked off. */
    private Item item;
    /** The last item it used up, for Recycle, Harvest and Pickup. */
    private Item usedItem = Item.NONE;
    /** The opponent ignores its ability during the current move. Never saved. */
    private boolean abilityIgnored;
    /** It already acted this turn, or it is on its way out. Never saved. */
    private boolean acted;
    private boolean leaving;
    /** The move it chose this turn, for Sucker Punch and Me First. Never saved. */
    private Move planned;
    private Disguise disguise;
    /** The team it belongs to, null until it has one. */
    private BattleSide team;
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
        this(species, level, stats, moves, ability, item, Gender.NONE);
    }

    public BattlePokemon(Species species, int level, StatBlock stats, List<Move> moves, Ability ability, Item item, Gender gender) {
        if (level < 1 || level > 100) throw new IllegalArgumentException("level must be 1-100");
        if (moves.isEmpty() || moves.size() > 4) throw new IllegalArgumentException("1-4 moves required");
        this.species = this.ownSpecies = species;
        this.level = level;
        this.gender = gender;
        this.stats = this.ownStats = stats;
        this.ownAbility = ability;
        this.ability = ability;
        this.item = item;
        this.moves = this.ownMoves = moves.stream().map(MoveSlot::new).toList();
        this.currentHp = stats.hp();
    }

    /** Normal way to build one: stats are derived from the species by the active ruleset. */
    public static BattlePokemon create(Species species, int level, List<Move> moves, Ability ability, Item item, Ruleset rules) {
        return create(species, level, moves, ability, item, Gender.NONE, rules);
    }

    public static BattlePokemon create(Species species, int level, List<Move> moves, Ability ability, Item item, Gender gender, Ruleset rules) {
        return new BattlePokemon(species, level, rules.computeStats(species.baseStats(), level), moves, ability, item, gender);
    }

    public Species species() { return species; }
    /** What everyone believes it is called. For what it really is, ask {@link #species}. */
    public String name() { return disguise != null ? disguise.name() : species.name(); }
    Disguise disguise() { return disguise; }
    void setDisguise(Disguise disguise) { this.disguise = disguise; }
    void join(BattleSide team) { this.team = team; }
    /** Whether something covers its half of the field. */
    boolean under(SideMark mark) { return team != null && team.has(mark); }
    /** Retaliate avenges it. */
    void fallen() { if (team != null) team.setMark(SideMark.FALLEN, 2); }
    Move planned() { return planned; }
    void setPlanned(Move planned) { this.planned = planned; }
    public List<PokemonType> types() {
        List<PokemonType> types = conditions.changedType() == null ? species.types() : List.of(conditions.changedType());
        if (!has(Mark.ROOSTING) || !types.contains(PokemonType.FLYING)) return types;
        return types.size() == 1 ? List.of(PokemonType.NORMAL) : types.stream().filter(t -> t != PokemonType.FLYING).toList();
    }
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
    /** NONE while an opponent with Mold Breaker attacks it, if that ability can be ignored. */
    public Ability ability() { return abilityIgnored && ability.canBeIgnored() ? Ability.NONE : ability; }
    /** Even while it is ignored. */
    Ability trueAbility() { return ability; }
    void setAbilityIgnored(boolean ignored) { this.abilityIgnored = ignored; }
    Ability ownAbility() { return ownAbility; }
    public Item item() { return item; }
    /** NONE while something keeps its item from working. */
    public Item activeItem() { return ability().disablesItem() || has(Mark.EMBARGOED) || under(SideMark.MAGIC_ROOM) ? Item.NONE : item; }
    /** Nobody can take or replace its item. */
    boolean keepsItem() { return ability().keepsItem() || isBoundTo(item); }
    /** Without it, it would be another Pokemon. */
    boolean isBoundTo(Item item) {
        return item.plate() && species.name().equals("arceus") || item.drive() && species.name().equals("genesect")
                || item == Item.GRISEOUS_ORB && species.name().startsWith("giratina");
    }
    Item usedItem() { return usedItem; }
    void setUsedItem(Item item) { this.usedItem = item; }
    public Gender gender() { return gender; }
    boolean hasActed() { return acted; }
    void setActed(boolean acted) { this.acted = acted; }
    boolean isLeaving() { return leaving; }
    void setLeaving(boolean leaving) { this.leaving = leaving; }
    /** 0 when it does not have the mark. */
    public int mark(Mark mark) { return conditions.marks().getOrDefault(mark, 0); }
    public boolean has(Mark mark) { return conditions.marks().containsKey(mark); }
    void setMark(Mark mark, int value) { conditions = conditions.with(mark, value); }
    boolean immuneTo(Move move) {
        boolean ground = move.type() == PokemonType.GROUND;
        if (ground && isPulledDown()) return false;
        return (ground && move.isDamaging() && isLifted()) || hooks().stream().anyMatch(h -> h.immuneTo(move));
    }
    private boolean isLifted() { return has(Mark.LEVITATING) || has(Mark.TELEKINESIS); }
    /** Even if it can fly. */
    boolean isPulledDown() { return has(Mark.INGRAINED) || has(Mark.GROUNDED) || under(SideMark.GRAVITY) || activeItem() == Item.IRON_BALL; }
    /** In tenths of a kilogram. */
    int weight() {
        int weight = Math.max(1, species.weight() - 1000 * mark(Mark.LIGHTER));
        for (BattleHooks h : hooks()) weight = weight * h.weightPercent() / 100;
        return weight;
    }
    /** Whether it holds the opponent up in the sky. */
    boolean isCarrying() { return committedMove != null && !recharging && moves.get(committedMove).move().is(Special.SKY_DROP); }
    /** Spikes and Arena Trap do not reach the others. */
    boolean isGrounded() { return isPulledDown() || (!types().contains(PokemonType.FLYING) && ability != Ability.LEVITATE && !isLifted() && activeItem() != Item.AIR_BALLOON); }
    /** Everything it has that can take part in a battle. */
    List<BattleHooks> hooks() { return List.of(ability(), activeItem()); }
    Integer committedMove() { return committedMove; }
    boolean isRecharging() { return recharging; }
    Integer choiceMove() { return choiceMove; }
    public Conditions conditions() { return conditions; }
    void setConditions(Conditions conditions) { this.conditions = conditions; }
    public boolean hasSubstitute() { return conditions.substituteHp() > 0; }
    Special guard() { return guard; }
    void setGuard(Special guard) { this.guard = guard; }
    boolean wasHit() { return hitCategory != null; }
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
        return choiceMove != null ? MoveLock.CHOICE : has(Mark.ENCORED) ? MoveLock.ENCORE : null;
    }

    /** Indexes of the moves that nothing about itself keeps it from picking. See {@link BattleEngine#usableMoves}. */
    public List<Integer> usableMoves() {
        if (committedMove != null) return List.of(committedMove);
        return IntStream.range(0, moves.size()).filter(i -> moves.get(i).pp() > 0 && (choiceMove == null || choiceMove == i)
                && (!has(Mark.ENCORED) || mark(Mark.ENCORE_MOVE) == i + 1) && !isKeptFrom(i)).boxed().toList();
    }

    /** By Disable, Torment or Taunt. */
    boolean isKeptFrom(int move) {
        return (has(Mark.DISABLED) && mark(Mark.DISABLED_MOVE) == move + 1) || (has(Mark.TORMENTED) && mark(Mark.LAST_MOVE) == move + 1)
                || (has(Mark.TAUNTED) && moves.get(move).move().isStatus());
    }

    /** The last move it chose since it came in, or null. */
    MoveSlot lastMove() { return has(Mark.LAST_MOVE) ? moves.get(mark(Mark.LAST_MOVE) - 1) : null; }

    /** Transform. It keeps its name, HP and item. */
    void copyForm(BattlePokemon target) {
        Species seen = target.species;
        takeForm(new Species(seen.dexNumber(), species.name(), seen.types(), seen.baseStats(), seen.weight(), species.evolves()),
                new StatBlock(maxHp(), target.stats.attack(), target.stats.defense(), target.stats.spAttack(), target.stats.spDefense(), target.stats.speed()),
                target.moves.stream().map(m -> new MoveSlot(m.move().withPp(Math.min(5, m.move().pp())))).toList());
        conditions = conditions.withType(target.conditions.changedType()).with(Mark.TRANSFORMED, 1)
                .with(Mark.LAST_MOVE, 0).with(Mark.ENCORED, 0).with(Mark.DISABLED, 0);
        choiceMove = null;
        ability = target.ability;
        copyStages(target);
    }

    void clearStages() { stages.clear(); }

    /** Baton Pass, before the other one leaves battle. */
    void inherit(BattlePokemon from) {
        copyStages(from);
        confusionTurns = from.confusionTurns;
        Conditions c = from.conditions;
        conditions = new Conditions(c.substituteHp(), c.seeded(), 0, null, c.cannotEscape(), 0, null, false, Map.of());
        for (Mark m : PASSED_ON) setMark(m, from.mark(m));
    }

    void copyStages(BattlePokemon other) {
        stages.clear();
        stages.putAll(other.stages);
    }

    void takeForm(Species species, StatBlock stats, List<MoveSlot> moves) {
        this.species = species;
        this.stats = stats;
        this.moves = moves;
    }

    /** Keeps its moves, and as much HP as its species would have. */
    void changeForm(Form form, Ruleset rules) {
        if (form == null) {
            takeForm(ownSpecies, ownStats, moves);
            return;
        }
        StatBlock s = rules.computeStats(form.baseStats, level);
        takeForm(new Species(form.dexNumber, species.name(), form.types, form.baseStats, species.weight(), species.evolves()),
                new StatBlock(maxHp(), s.attack(), s.defense(), s.spAttack(), s.spDefense(), s.speed()), moves);
    }

    void setStats(StatBlock stats) { this.stats = stats; }

    /** Reflect Type. */
    void setTypes(List<PokemonType> types) {
        species = new Species(species.dexNumber(), species.name(), types, species.baseStats(), species.weight(), species.evolves());
        conditions = conditions.withType(null);
    }

    /** Mimic: the new move takes this position. */
    void learn(int position, Move move) {
        List<MoveSlot> changed = new ArrayList<>(moves);
        changed.set(position, new MoveSlot(move));
        moves = List.copyOf(changed);
    }

    /** Null while it is in its own form. */
    OwnForm ownForm() {
        if (moves == ownMoves && stats == ownStats && species == ownSpecies) return null;
        return new OwnForm(ownSpecies.dexNumber(), ownSpecies.types(), ownSpecies.baseStats(), ownSpecies.weight(), ownStats,
                ownMoves.stream().map(MoveState::of).toList());
    }

    /** PP spent on its own moves stay spent. */
    private void returnToOwnForm() {
        if (!has(Mark.TRANSFORMED) && moves != ownMoves) {
            for (int i = 0; i < moves.size(); i++) {
                if (moves.get(i).move().equals(ownMoves.get(i).move())) ownMoves.get(i).setPp(moves.get(i).pp());
            }
        }
        takeForm(ownSpecies, ownStats, ownMoves);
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
        if (!isFainted()) ability.onLeave(this);
        returnToOwnForm();
        acted = false;
        leaving = false;
        planned = null;
        disguise = null;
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
        if (status != StatusCondition.SLEEP) {
            sleepTurns = 0;
            setMark(Mark.NIGHTMARE, 0);
        }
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
        if (item == Item.NONE && this.item != Item.NONE) setMark(Mark.UNBURDENED, 1);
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
