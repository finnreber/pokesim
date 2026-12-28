package com.pokesim.engine;

/** NONE for species without one, and in battles saved before this existed. */
public enum Gender {
    MALE, FEMALE, NONE;

    /** @param femaleEighths how many of 8 are female, or -1 for a species without gender (as in the games' data)
     *  @param random from 0 to 7 */
    public static Gender of(int femaleEighths, int random) {
        return femaleEighths < 0 ? NONE : random < femaleEighths ? FEMALE : MALE;
    }

    boolean attracts(Gender other) { return this != NONE && other != NONE && this != other; }
}
