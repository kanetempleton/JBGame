package com.game.mon;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A ByteMon in a battle: its health, what its moves have set up, and what
 * the enemy has done to it. {@link #use} is the whole rulebook.
 *
 * <p>The status effects are shared, so that different ByteMon can do the same
 * kind of thing to each other:</p>
 * <ul>
 * <li>corrupted: its next move misfires (Floppit's CORRUPT)</li>
 * <li>locked: it loses its next turn (sudo's CHMOD 000, Qwerty's ALT+F4, a paper jam)</li>
 * <li>dodge: the next attack on it misses (SCROLL AWAY, EJECT, DISGUISE). sudo's attacks never miss.</li>
 * <li>weak: its next attack does half (JAM, INK BLOT); boost: its next attack does double (CAPS LOCK)</li>
 * <li>drain: it loses some health at the start of each of its next few turns (AUTORUN, GAS FEE)</li>
 * <li>payload: a Trojan Horse's gift, going off in a turn or two</li>
 * <li>confused: its next move is a random one (PC LOAD LETTER)</li>
 * <li>looped: its next move is the same as its last (INFINITE LOOP)</li>
 * </ul>
 * <p>sudo is immune to all of them: root doesn't ask permission.</p>
 */
public class Fighter implements Cloneable {

    public final Species species;
    /** How the battle log names it: "BitChu", "Wild Floppit", "kane's Floppit #3FA2". */
    public final String label;
    public final int max;
    public int hp;

    int[] cd;                       // per move: own turns left before it can be used again
    int lastMove = -1;
    int lastHit;                    // damage taken from the enemy's last move (Qwerty's CTRL+Z)
    boolean touched;                // the enemy did something to it this move (Windows OS gets a virus)

    // shared status effects
    public boolean corrupted, confused, looped, dodge, weak, boost;
    public int locked, drain, drainAmt, payload, payloadDmg;
    String drainName = "";

    // what each kind builds up
    public int copies = 1;          // BitChu
    public int saved = -1;          // Floppit: the saved health, -1 if none
    public int viruses, progress;   // Windows OS
    public int tries;               // USBee: plug-in attempts
    public int bars = 3;            // WiFido: signal
    public int blocks;              // Blockchain
    public int combo;               // Qwerty: CLACKs in a row
    public int depth;               // Recursaur: how deep the recursion is
    public int sinceAuth;           // sudo: moves since it last typed its password

    public Fighter(Species species, String label) {
        this.species = species;
        this.label = label;
        max = hp = species.health;
        cd = new int[species.moves.length];
    }

    /** A wild one, as it is when you find it: a wild Blockchain has been mining for a while. */
    public static Fighter wild(Species species) {
        Fighter f = new Fighter(species, "Wild " + species.title);
        if (species == Species.BLOCKCHAIN)
            f.blocks = 3;
        return f;
    }

    /** A copy to try moves out on (the wild ByteMon's thinking). */
    public Fighter copy() {
        try {
            Fighter f = (Fighter) super.clone();
            f.cd = cd.clone();
            return f;
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean chance(int inHundred) {
        return ThreadLocalRandom.current().nextInt(100) < inHundred;
    }

    private String name(int m) { return species.moves[m].name; }

    private String who() { return copies > 1 ? label + " x" + copies : label; }

    /** Why move m can't be used right now, or null if it can. */
    public String refused(int m, Fighter foe) {
        if (m < 0 || m >= species.moves.length)
            return "No such move.";
        if (cd[m] > 0)
            return "Recharging";
        switch (species) {
            case BITCHU:
                if (m == 2 && copies >= Species.MAX_COPIES) return "8 is a full byte";
                if (m == 4 && copies == 1) return "Only one BitChu";
                break;
            case FLOPPIT:
                if (m == 1 && saved < 0) return "Nothing saved";
                break;
            case WIFIDO:
                if (m == 1 && bars >= 4) return "Full bars";
                break;
            case BLOCKCHAIN:
                if (m == 0 && blocks >= 6) return "6 blocks is plenty";
                if ((m == 1 || m == 3) && blocks == 0) return "No blocks mined";
                break;
            case TROJAN:
                if (m == 0 && foe != null && foe.payload > 0) return "A gift is on its way";
                break;
            case QWERTY:
                if (m == 2 && lastHit == 0) return "Nothing to undo";
                break;
            case RECURSAUR:
                if (m == 1 && depth == 0) return "Already at the base";
                break;
            default:
        }
        return null;
    }

    /** The moves that can be used right now. */
    public List<Integer> allowed(Fighter foe) {
        List<Integer> ok = new ArrayList<>();
        for (int m = 0; m < species.moves.length; m++)
            if (refused(m, foe) == null)
                ok.add(m);
        return ok;
    }

    // ------------------------------------------------------------ helpers for moves

    /* hit the enemy for some damage: double if CAPS LOCK is on, half if it was jammed, nothing if it dodges */
    private String hit(Fighter foe, int amount) {
        if (boost) {
            amount *= 2;
            boost = false;
        }
        if (weak) {
            amount = Math.max(1, amount / 2);
            weak = false;
        }
        foe.touched = true;
        if (foe.dodge && species != Species.SUDO) {
            foe.dodge = false;
            return foe.label + " dodged it.";
        }
        if (foe.species == Species.BLOCKCHAIN && foe.blocks > 0 && species != Species.SUDO)   // every block is one more thing to rewrite (except for root)
            amount = Math.max(1, amount - Math.min(foe.blocks, 3));
        int d = Math.min(amount, foe.hp);
        foe.hp -= d;
        foe.lastHit += d;
        return "-" + d + " to " + foe.label + ".";
    }

    private static String healed(int g) {
        return g == 0 ? "Its health is already full." : "+" + g + " health.";
    }

    private int heal(int n) {
        int g = Math.max(0, Math.min(n, max - hp));
        hp += g;
        return g;
    }

    /* a status effect on the enemy: sudo shrugs them all off */
    private boolean affects(Fighter foe, List<String> out) {
        foe.touched = true;
        if (foe.species == Species.SUDO) {
            out.add(foe.label + " ignores it. Root doesn't ask permission.");
            return false;
        }
        return true;
    }

    private static final String[] WINDOWS_STUPID = {
        "Windows OS blue-screened. :( -3 health.",
        "Windows OS is restarting to install updates. Don't turn off your ByteMon.",
        "Windows OS opened Internet Explorer. It's still loading.",
        "Clippy: \"It looks like you're trying to battle. Would you like help?\" That took the whole turn.",
        "Windows OS (Not Responding)",
        "Windows OS ran a disk check. 0 problems found. That took the whole turn.",
        "Windows OS asked if you're sure. Then asked again.",
    };

    // ------------------------------------------------------------ the start of its turn

    /** Things that happen at the start of its turn: malware draining it, a Trojan's gift going off. */
    public List<String> startTurn() {
        List<String> out = new ArrayList<>();
        if (drain > 0) {
            drain--;
            int d = Math.min(drainAmt, hp);
            hp -= d;
            out.add(drainName + ": -" + d + " to " + label + ".");
        }
        if (payload > 0 && hp > 0 && --payload == 0) {
            int d = Math.min(payloadDmg, hp);
            hp -= d;
            out.add("The Trojan Horse's gift opens. It was malware! -" + d + " to " + label + ".");
        }
        return out;
    }

    // ------------------------------------------------------------ moves

    /** Use move m (which must not be refused) on the enemy. Returns the lines for the battle log. */
    public List<String> use(int m, Fighter foe) {
        List<String> out = new ArrayList<>();
        foe.lastHit = 0;
        foe.touched = false;
        if (looped) {                                       // INFINITE LOOP: the same again
            looped = false;
            if (lastMove >= 0 && lastMove != m && refused(lastMove, foe) == null) {
                out.add(label + " is stuck in an infinite loop and does " + name(lastMove) + " again.");
                m = lastMove;
            }
        }
        if (confused) {                                     // PC LOAD LETTER: something, anything
            confused = false;
            List<Integer> ok = allowed(foe);
            int r = ok.get(ThreadLocalRandom.current().nextInt(ok.size()));
            if (r != m) {
                out.add(label + " doesn't know what PC LOAD LETTER means either, and does " + name(r) + " instead.");
                m = r;
            }
        }
        for (int i = 0; i < cd.length; i++)
            if (cd[i] > 0)
                cd[i]--;
        cd[m] = species.moves[m].cooldown;
        lastMove = m;
        if (species == Species.QWERTY && m != 0)
            combo = 0;
        if (corrupted) {
            corrupted = false;
            out.add(who() + " tried " + name(m) + ", but its data was corrupted. Nothing happened.");
            return out;
        }
        if (species == Species.SUDO && ++sinceAuth > 2) {   // sudo's timeout: every third turn, the password again
            sinceAuth = 0;
            out.add("[sudo] password for sudo: ******** ...authenticated. That took the whole turn.");
            return out;
        }
        if (species == Species.WINDOWS && viruses > 0) {    // every virus is trouble
            if (chance(50)) {
                int d = Math.min(Math.min(viruses, 3), hp);
                hp -= d;
                out.add(label + " has " + viruses + (viruses == 1 ? " virus" : " viruses") + ". -" + d + " health.");
                if (hp == 0)
                    return out;
            } else {
                String s = WINDOWS_STUPID[ThreadLocalRandom.current().nextInt(WINDOWS_STUPID.length)];
                out.add(s.replace("Windows OS", label));
                if (s.contains("-3 health"))
                    hp -= Math.min(3, hp);
                return out;
            }
        }
        List<String> extra = new ArrayList<>();
        out.add(move(m, foe, extra));
        out.addAll(extra);
        if (foe.touched && foe.species == Species.WINDOWS && foe.hp > 0 && foe.viruses < 6) {
            foe.viruses++;
            out.add(foe.label + " caught a virus. (" + foe.viruses + ")");
        }
        if (species == Species.WIFIDO && bars > 1 && hp > 0 && chance(15)) {
            bars--;
            out.add("Interference! " + label + " dropped to " + bars + (bars == 1 ? " bar." : " bars."));
        }
        out.removeIf(s -> s.isEmpty());
        return out;
    }

    /* what move m does. Extra lines go in out; the main line is returned */
    private String move(int m, Fighter foe, List<String> out) {
        String w = who() + " used " + name(m) + ". ";
        switch (species) {
            case BITCHU:
                switch (m) {
                    case 0: { int g = heal(copies); return w + (g == 0 ? "Its health is already full." : "+" + g + " health."); }
                    case 1: return w + hit(foe, copies);
                    case 2: copies *= 2; return label + " used MULTIPLY. Now there are " + copies + " of them.";
                    case 3:
                        if (foe.species == Species.SUDO)
                            return w + "sudo: permission denied. Nothing was divided.";
                        hp = (hp + 1) / 2;
                        foe.hp = (foe.hp + 1) / 2;
                        foe.touched = true;
                        return w + "Both healths are cut in half.";
                    default: copies = 1; return label + " used CLEAR. Back to one BitChu.";
                }
            case FLOPPIT:
                switch (m) {
                    case 0: saved = hp; return w + "Health " + hp + " is written to disk.";
                    case 1: hp = saved; saved = -1; return w + "Its health is back to " + hp + ".";
                    case 2: return w + hit(foe, 5);
                    default:
                        if (affects(foe, out)) foe.corrupted = true;
                        return w + (foe.corrupted ? foe.label + "'s next move will misfire." : "");
                }
            case WINDOWS:
                switch (m) {
                    case 0:
                        progress += 25;
                        if (progress < 100)
                            return w + "Working on updates... " + progress + "%. Don't turn off your ByteMon.";
                        progress = 0;
                        viruses = 0;
                        int g = heal(4);
                        locked = 1;
                        return w + "Updates installed. +" + g + " health, viruses gone. Restarting... (it loses its next turn)";
                    case 1:
                        String r = viruses > 0 ? "It removed a virus." : "No threats found.";
                        if (viruses > 0) viruses--;
                        if (chance(30)) {
                            int d = Math.min(3, hp);
                            hp -= d;
                            r += " Then it quarantined part of Windows OS. -" + d + " health.";
                        }
                        return w + r;
                    case 2: return w + "\"Are you sure?\" " + hit(foe, 1);
                    default: {
                        String h = hit(foe, 3);
                        int d = Math.min(3, hp);
                        hp -= d;
                        return w + "Your ByteMon ran into a problem. " + h + " -" + d + " to itself.";
                    }
                }
            case CURSORY:
                switch (m) {
                    case 0: return w + hit(foe, 3);
                    case 1:
                        if (chance(33))
                            return w + "It only registered as one click. " + hit(foe, 2);
                        return w + hit(foe, 2) + " " + hit(foe, 2);
                    case 2: {
                        List<String> binned = new ArrayList<>();
                        if (foe.copies > 1) { binned.add(foe.copies + " BitChus"); foe.copies = 1; }
                        if (foe.saved >= 0) { binned.add("its save"); foe.saved = -1; }
                        if (foe.blocks > 0) { binned.add(foe.blocks + " blocks"); foe.blocks = 0; }
                        if (foe.combo > 0) { binned.add("its combo"); foe.combo = 0; }
                        if (foe.depth > 0) { binned.add("its call stack"); foe.depth = 0; }
                        if (foe.progress > 0) { binned.add("its update progress"); foe.progress = 0; }
                        if (foe.species == Species.WIFIDO && foe.bars > 1) { binned.add("its signal"); foe.bars = 1; }
                        if (foe.boost) { binned.add("its caps lock"); foe.boost = false; }
                        if (foe.dodge) { binned.add("its dodge"); foe.dodge = false; }
                        foe.touched = true;
                        return w + (binned.isEmpty() ? "There was nothing to drag." : "Dragged " + String.join(", ", binned) + " to the Recycle Bin.");
                    }
                    default: dodge = true; return w + "It's ready to dodge the next attack.";
                }
            case QWERTY:
                switch (m) {
                    case 0: {
                        String h = hit(foe, 2 + combo);
                        combo = Math.min(combo + 1, 4);
                        return w + h;
                    }
                    case 1: boost = true; return w + "ITS NEXT ATTACK DOES DOUBLE.";
                    case 2: {
                        int g = heal(lastHit);
                        lastHit = 0;
                        return w + "Undid the last hit: +" + g + " health.";
                    }
                    default:
                        if (affects(foe, out)) foe.locked = 1;
                        return w + (foe.locked > 0 ? foe.label + "'s window closed. It loses its next turn." : "");
                }
            case USBEE:
                switch (m) {
                    case 0:
                        tries++;
                        if (tries % 3 != 0)
                            return w + (tries % 3 == 1 ? "Wrong way up. It flips over." : "Still wrong way up?! It flips over again.");
                        return w + "Third try: it's in! " + hit(foe, 8);
                    case 1:
                        if (affects(foe, out)) { foe.drain = 3; foe.drainAmt = 2; foe.drainName = "AUTORUN malware"; }
                        return w + (foe.drain > 0 ? "Malware will drain " + foe.label + " for 3 turns." : "");
                    case 2: { String h = hit(foe, 2); int g = heal(2); return w + h + " +" + g + " to itself."; }
                    default: dodge = true; return w + "Safely removed: it will dodge the next attack.";
                }
            case WIFIDO:
                switch (m) {
                    case 0: return w + hit(foe, 2 * bars - 1);
                    case 1: bars++; return w + "Now " + bars + " bars.";
                    case 2: return w + healed(heal(4));
                    default:
                        if (affects(foe, out)) foe.weak = true;
                        return w + (foe.weak ? foe.label + "'s next attack does half." : "");
                }
            case PRINTERGEIST:
                switch (m) {
                    case 0:
                        if (chance(25)) {
                            locked = 1;
                            return w + "PAPER JAM. It loses its next turn clearing it.";
                        }
                        return w + hit(foe, 6);
                    case 1:
                        if (affects(foe, out)) foe.confused = true;
                        return w + (foe.confused ? foe.label + " is baffled. Its next move will be a random one." : "");
                    case 2:
                        if (affects(foe, out)) foe.weak = true;
                        return w + (foe.weak ? foe.label + "'s next attack does half." : "");
                    default: return w + healed(heal(4));
                }
            case TROJAN:
                switch (m) {
                    case 0: {
                        int g = foe.heal(2);
                        foe.touched = true;
                        if (foe.species == Species.SUDO)
                            return w + "sudo inspected the gift. It was malware. Into the trash.";
                        foe.payload = 2;
                        foe.payloadDmg = 6;
                        return w + "A free gift for " + foe.label + "!" + (g > 0 ? " +" + g + " health." : "") + " What could go wrong?";
                    }
                    case 1: { String h = hit(foe, 2); int g = heal(2); return w + h + " +" + g + " to itself."; }
                    case 2: return w + hit(foe, 4);
                    default: dodge = true; return w + "It looks like a bush now. It will dodge the next attack.";
                }
            case BLOCKCHAIN:
                switch (m) {
                    case 0: {
                        blocks++;
                        int d = hp > 1 ? 1 : 0;
                        hp -= d;
                        return w + "Block " + blocks + " mined. The electricity bill: -" + d + " health.";
                    }
                    case 1: {
                        String h = hit(foe, 3 * blocks);
                        blocks /= 2;
                        return w + h + " " + blocks + (blocks == 1 ? " block" : " blocks") + " left.";
                    }
                    case 2:
                        if (affects(foe, out)) { foe.drain = 3; foe.drainAmt = 2; foe.drainName = "Gas fees"; }
                        return w + (foe.drain > 0 ? "Every turn costs " + foe.label + " 2 health, for 3 turns." : "");
                    default: { int g = heal(blocks); return w + (g == 0 ? "Its health is already full." : "+" + g + " health from the ledger."); }
                }
            case RECURSAUR:
                switch (m) {
                    case 0:
                        if (depth >= 3) {
                            depth = 0;
                            int d = Math.min(10, hp);
                            hp -= d;
                            return w + "STACK OVERFLOW! -" + d + " to itself.";
                        }
                        String h = hit(foe, 2 << depth);
                        depth++;
                        return w + "Depth " + depth + ". " + h;
                    case 1: { int g = heal(2 * depth); depth = 0; return w + "It returns all the way up. +" + g + " health."; }
                    case 2:
                        if (affects(foe, out)) foe.looped = true;
                        return w + (foe.looped ? foe.label + " will repeat its last move." : "");
                    default: return w + "console.log(\"here\"). " + hit(foe, 1);
                }
            case SUDO:
                switch (m) {
                    case 0: return w + hit(foe, 9);
                    case 1:
                        if (foe.hp <= 10) {
                            foe.hp = 0;
                            foe.touched = true;
                            return w + foe.label + " was terminated.";
                        }
                        return w + "It's too big to kill outright. " + hit(foe, 3);
                    case 2:
                        if (affects(foe, out)) foe.locked = 1;
                        return w + (foe.locked > 0 ? foe.label + " loses its next turn: permission denied." : "");
                    default: {
                        int g = heal(8);
                        drain = 0;
                        payload = 0;
                        return w + "+" + g + " health, and any malware is gone.";
                    }
                }
            default:
                return "";
        }
    }

    /** A wild ByteMon this weak can be caught: a quarter of its health, or a third for sudo. */
    public boolean catchable() {
        if (species == Species.SUDO)            // legendary: a third, which is about where its own KILL -9 works
            return hp > 0 && hp * 3 <= max;
        return hp > 0 && hp * 4 <= max;
    }

    /** What it has going on, for the health box: "x4", "SAVE:8", "VIRUS x2", "LOCKED"... */
    public List<String> tags() {
        List<String> t = new ArrayList<>();
        if (copies > 1) t.add("x" + copies);
        if (saved >= 0) t.add("SAVE:" + saved);
        if (species == Species.WIFIDO) t.add(bars + (bars == 1 ? " BAR" : " BARS"));
        if (species == Species.USBEE) t.add("TRY " + (tries % 3 + 1) + "/3");
        if (species == Species.SUDO && sinceAuth == 2) t.add("PASSWORD NEXT");
        if (blocks > 0) t.add(blocks + " BLOCKS");
        if (combo > 0) t.add("COMBO " + combo);
        if (depth > 0) t.add("DEPTH " + depth);
        if (progress > 0) t.add("UPDATE " + progress + "%");
        if (viruses > 0) t.add("VIRUS x" + viruses);
        if (boost) t.add("CAPS");
        if (dodge) t.add("DODGE");
        if (weak) t.add("WEAK");
        if (locked > 0) t.add("LOCKED");
        if (corrupted) t.add("CORRUPTED");
        if (confused) t.add("BAFFLED");
        if (looped) t.add("LOOP");
        if (drain > 0) t.add("DRAIN " + drain);
        if (payload > 0) t.add("GIFT");
        return t;
    }
}
