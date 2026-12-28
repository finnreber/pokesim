package com.pokesim.engine;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** One player's team (up to 6) and which member is currently out. */
public final class BattleSide {
    private final Side id;
    private final List<BattlePokemon> team;
    private int activeIndex;
    private final Map<SideMark, Integer> marks = new EnumMap<>(SideMark.class);

    public BattleSide(Side id, List<BattlePokemon> team) {
        if (team.isEmpty() || team.size() > 6) throw new IllegalArgumentException("team must have 1-6 Pokemon");
        this.id = id;
        this.team = List.copyOf(team);
        this.team.forEach(p -> p.join(this));
    }

    public Side id() { return id; }
    public List<BattlePokemon> team() { return team; }
    public int activeIndex() { return activeIndex; }
    public BattlePokemon active() { return team.get(activeIndex); }
    public void setActive(int index) { this.activeIndex = index; }
    /** Only marks that are set. */
    public Map<SideMark, Integer> marks() { return Map.copyOf(marks); }
    int mark(SideMark mark) { return marks.getOrDefault(mark, 0); }
    boolean has(SideMark mark) { return marks.containsKey(mark); }
    void setMark(SideMark mark, int value) {
        if (value == 0) marks.remove(mark);
        else marks.put(mark, value);
    }
    /** Whether anyone could come in for the active Pokemon. */
    boolean hasReplacement() { return team.stream().anyMatch(p -> p != active() && !p.isFainted()); }
    public boolean hasUsablePokemon() { return team.stream().anyMatch(p -> !p.isFainted()); }
}
