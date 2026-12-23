package com.pokesim.engine;

/** Everything that can be raised or lowered in battle, from -6 to +6 stages. */
public enum Stat {
    ATTACK("Attack"), DEFENSE("Defense"), SP_ATTACK("Sp. Atk"), SP_DEFENSE("Sp. Def"), SPEED("Speed"),
    ACCURACY("accuracy"), EVASION("evasiveness");

    private final String label;

    Stat(String label) { this.label = label; }

    public String label() { return label; }
}
