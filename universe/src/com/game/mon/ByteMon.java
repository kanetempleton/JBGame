package com.game.mon;

/**
 * One ByteMon somebody owns. Every player has a BitChu, id 0, which is never
 * stored and can never be lost; the rest were caught or won, and are rows in
 * the bytemon table (guests' are only kept while they are online).
 */
public class ByteMon {

    public static final long BITCHU_ID = 0;

    public final long id;
    public final Species species;

    public ByteMon(long id, Species species) {
        this.id = id;
        this.species = species;
    }

    public boolean permanent() { return id == BITCHU_ID; }

    /** "BitChu", or "Floppit #3FA2": the kind and a serial number, so two of a kind can be told apart. */
    public String name() {
        if (permanent())
            return species.title;
        return species.title + " #" + String.format("%04X", (int) ((id * 2654435761L >>> 7) & 0xFFFF));
    }
}
