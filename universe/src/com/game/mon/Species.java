package com.game.mon;

/**
 * The kinds of ByteMon. Every ByteMon is a piece of old computer hardware with
 * four moves (BitChu has five). The numbers were chosen by solving the game: with 16 health each
 * and WRITE at 5, BitChu against Floppit is won by whoever moves first when
 * both play perfectly, so neither is simply the better one.
 */
public enum Species {

    /** A pocket calculator. Slow to start, frightening once it has multiplied. */
    BITCHU("bitchu", "BitChu", 16,
            new String[]{"ADD", "SUBTRACT", "MULTIPLY", "DIVIDE", "CLEAR"},
            new String[]{"+1 health each", "-1 enemy health each", "Double the BitChus", "Halve both healths", "Back to one BitChu"}),

    /** A 3.5 inch floppy disk. Hits hard from the first turn, and can undo damage by loading its save. */
    FLOPPIT("floppit", "Floppit", 16,
            new String[]{"SAVE", "LOAD", "WRITE", "CORRUPT"},
            new String[]{"Remember its health", "Go back to the saved health", "-5 enemy health", "Enemy's next move misfires"});

    public static final int MAX_COPIES = 8;     // 8 bits make a byte
    public static final int WRITE_DAMAGE = 5;

    public final String id, title;
    public final int health;
    public final String[] moves, info;

    Species(String id, String title, int health, String[] moves, String[] info) {
        this.id = id;
        this.title = title;
        this.health = health;
        this.moves = moves;
        this.info = info;
    }

    public static Species of(String id) {
        for (Species s : values())
            if (s.id.equals(id))
                return s;
        return null;
    }
}
