package com.pokesim.engine;

/** A move a specific Pokemon knows, plus its remaining PP (mutable battle state). */
public final class MoveSlot {
    private final Move move;
    private int pp;

    public MoveSlot(Move move) {
        this.move = move;
        this.pp = move.pp();
    }

    MoveSlot(Move move, int pp) {
        this.move = move;
        this.pp = pp;
    }

    public Move move() { return move; }
    public int pp() { return pp; }
    void setPp(int pp) { this.pp = pp; }
    public void usePp() { usePp(1); }
    void restorePp(int amount) { pp = Math.min(move.pp(), pp + amount); }
    void usePp(int cost) { pp = Math.max(0, pp - cost); }
}
