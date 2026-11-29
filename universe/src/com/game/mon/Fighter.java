package com.game.mon;

/**
 * A ByteMon in a battle: its health, and whatever its moves have set up.
 * {@link #use} is the whole rulebook.
 */
public class Fighter {

    public final Species species;
    /** How the battle log names it: "BitChu", "Wild Floppit", "kane's Floppit #3FA2". */
    public final String label;
    public final int max;
    public int hp;
    public int copies = 1;          // BitChu: how many of them there are now
    public int saved = -1;          // Floppit: the health it saved, -1 if nothing is saved
    public int recharge;            // Floppit: turns until CORRUPT can be used again
    public boolean corrupted;       // its next move will misfire

    public Fighter(Species species, String label) {
        this.species = species;
        this.label = label;
        max = hp = species.health;
    }

    /** Why move m can't be used right now, or null if it can. */
    public String refused(int m) {
        if (m < 0 || m >= species.moves.length)
            return "No such move.";
        if (species == Species.BITCHU) {
            if (m == 2 && copies >= Species.MAX_COPIES)
                return "8 is a full byte";
            if (m == 4 && copies == 1)
                return "Only one BitChu";
        } else {
            if (m == 1 && saved < 0)
                return "Nothing is saved.";
            if (m == 3 && recharge > 0)
                return "CORRUPT is recharging.";
        }
        return null;
    }

    private String who() {
        return copies > 1 ? label + " x" + copies : label;
    }

    /** Use move m (which must not be refused) on the opponent. Returns the line for the battle log. */
    public String use(int m, Fighter foe) {
        String move = species.moves[m];
        boolean misfire = corrupted;
        corrupted = false;
        if (species == Species.FLOPPIT) {
            if (m == 3)
                recharge = 1;
            else if (recharge > 0)
                recharge--;
        }
        if (misfire)
            return who() + " tried " + move + ", but its data was corrupted. Nothing happened.";
        if (species == Species.BITCHU) {
            switch (m) {
                case 0: {
                    int gain = Math.min(copies, max - hp);
                    hp += gain;
                    return who() + " used ADD. " + (gain == 0 ? "Its health is already full." : "+" + gain + " health.");
                }
                case 1: {
                    int hit = Math.min(copies, foe.hp);
                    foe.hp -= hit;
                    return who() + " used SUBTRACT. -" + hit + " to " + foe.label + ".";
                }
                case 2:
                    copies *= 2;
                    return label + " used MULTIPLY. Now there are " + copies + " of them.";
                case 4:
                    copies = 1;
                    return label + " used CLEAR. Back to one BitChu.";
                default:
                    hp = (hp + 1) / 2;
                    foe.hp = (foe.hp + 1) / 2;
                    return who() + " used DIVIDE. Both healths are cut in half.";
            }
        }
        switch (m) {
            case 0:
                saved = hp;
                return who() + " used SAVE. Health " + hp + " is written to disk.";
            case 1: {
                hp = saved;
                saved = -1;
                return who() + " used LOAD. Its health is back to " + hp + ".";
            }
            case 2: {
                int hit = Math.min(Species.WRITE_DAMAGE, foe.hp);
                foe.hp -= hit;
                return who() + " used WRITE. -" + hit + " to " + foe.label + ".";
            }
            default:
                foe.corrupted = true;
                return who() + " used CORRUPT. " + foe.label + "'s next move will misfire.";
        }
    }

    /** A wild ByteMon this weak can be caught. */
    public boolean catchable() {
        return hp > 0 && hp * 4 <= max;
    }
}
