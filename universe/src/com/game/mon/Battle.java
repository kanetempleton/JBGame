package com.game.mon;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.game.entity.player.Player;

/**
 * One battle: a player against a wild ByteMon, or a player against a player.
 *
 * <p>First everyone picks a ByteMon, then they take turns using one of its
 * four moves until one side's health reaches 0.</p>
 *
 * <p>Against a wild ByteMon the player moves first. Once the wild one is down
 * to a quarter of its health it can be caught with CATCH; it knows it, and
 * stops fighting and begs instead. Knock it to 0 and it is deleted, and there
 * is nothing to catch. Lose, and the ByteMon you fought with is deleted,
 * unless it was your BitChu.</p>
 *
 * <p>Between players a coin decides who moves first, and the winner takes the
 * loser's ByteMon, unless it was their BitChu.</p>
 *
 * <p>Everything here is called with the engine's lock held.</p>
 */
public class Battle {

    public enum Phase { PICK, FIGHT, OVER }

    public static final long PICK_MS = 30000, TURN_MS = 30000, WILD_TURN_MS = 60000, AI_MS = 1300;
    /** A battle nobody can finish is a draw after this many rounds. */
    public static final int MAX_ROUNDS = 25;

    /* what a wild Floppit says when it is one hit from deletion and you keep hitting it */
    private static final String[] PLEAS = {
        "W-wait! Stop! I give up!",
        "Please. I'm only 1.44 megabytes. I never hurt anybody.",
        "I have three files on me. They're baby pictures. PLEASE.",
        "Abort, Retry, Fail? ...please pick Abort.",
        "I'll hold your saves forever. Not one bad sector. I promise.",
        "Don't format me. I don't want to be blank.",
        "Just press CATCH. Please. I'm begging you.",
    };

    private static final Random random = new Random();

    private final Mons mons;
    public final Player a, b;           // b is null against a wild ByteMon
    public final WildMon wild;          // null between players
    private ByteMon monA, monB;
    private Fighter fa, fb;
    private Phase phase = Phase.PICK;
    private int turn, first;            // 0: a's move, 1: b's (or the wild one's)
    private int round = 1;
    private long deadline, aiAt;
    private boolean begging;
    private int pleas;
    private String say = "";
    private int seq;                    // counts moves, so clients can animate each one once
    private int lastWho = -1;
    private String lastMove = "";
    private final String[] result = {"", ""}, text = {"", ""};

    Battle(Mons mons, Player a, WildMon wild) {
        this.mons = mons;
        this.a = a;
        this.b = null;
        this.wild = wild;
        deadline = System.currentTimeMillis() + PICK_MS;
    }

    Battle(Mons mons, Player a, Player b) {
        this.mons = mons;
        this.a = a;
        this.b = b;
        this.wild = null;
        deadline = System.currentTimeMillis() + PICK_MS;
    }

    public boolean over() { return phase == Phase.OVER; }
    private boolean pvp() { return b != null; }
    private Player player(int side) { return side == 0 ? a : b; }
    private Fighter fighter(int side) { return side == 0 ? fa : fb; }
    private int side(Player p) { return p == a ? 0 : 1; }

    // ------------------------------------------------------------ picking

    /** A player picks which of their ByteMon fights. */
    void choose(Player p, long id) {
        if (phase != Phase.PICK || (p != a && p != b))
            return;
        ByteMon m = p.mon(id);
        if (m == null)
            return;
        if (p == a) {
            if (monA != null)
                return;
            monA = m;
        } else {
            if (monB != null)
                return;
            monB = m;
        }
        if (monA != null && (!pvp() || monB != null))
            begin();
        else
            sendAll();
    }

    private void begin() {
        long now = System.currentTimeMillis();
        if (pvp()) {
            fa = new Fighter(monA.species, a.getUsername() + "'s " + monA.name());
            fb = new Fighter(monB.species, b.getUsername() + "'s " + monB.name());
            first = turn = random.nextInt(2);
            deadline = now + TURN_MS;
            log(fa.label + " against " + fb.label + ". The coin says " + player(turn).getUsername() + " moves first.");
        } else {
            fa = new Fighter(monA.species, monA.name());
            fb = new Fighter(wild.species, "Wild " + wild.species.title);
            first = turn = 0;
            deadline = now + WILD_TURN_MS;
            log("A wild " + wild.species.title + " appears! You send out " + monA.name() + ".");
        }
        phase = Phase.FIGHT;
        sendAll();
    }

    // ------------------------------------------------------------ fighting

    /** A player uses one of their ByteMon's four moves. */
    void move(Player p, int m) {
        if (phase != Phase.FIGHT || player(turn) != p)
            return;
        Fighter me = fighter(turn), foe = fighter(1 - turn);
        if (me.refused(m) != null)
            return;
        act(turn, m);
    }

    private void act(int who, int m) {
        Fighter me = fighter(who), foe = fighter(1 - who);
        lastWho = who;
        lastMove = me.species.moves[m];
        seq++;
        log(me.use(m, foe));
        if (foe.hp <= 0) {
            knockedOut(1 - who);
            return;
        }
        next();
    }

    /* the other side's turn */
    private void next() {
        long now = System.currentTimeMillis();
        turn = 1 - turn;
        if (turn == first && ++round > MAX_ROUNDS) {
            draw();
            return;
        }
        deadline = now + (pvp() ? TURN_MS : WILD_TURN_MS);
        if (!pvp() && turn == 1)
            aiAt = now + AI_MS;
        sendAll();
    }

    /** CATCH: a wild ByteMon at a quarter of its health or less joins you. */
    void tryCatch(Player p) {
        if (phase != Phase.FIGHT || pvp() || p != a || turn != 0 || !fb.catchable())
            return;
        if (p.mons.size() >= Mons.MAX_OWNED) {
            log("Your storage is full: " + Mons.MAX_OWNED + " ByteMon is all you can carry.");
            sendAll();
            return;
        }
        ByteMon caught = mons.newMon(wild.species);
        mons.give(p, caught);
        seq++;
        lastWho = 0;
        lastMove = "CATCH";
        end("caught", "You caught the wild " + wild.species.title + "! It's yours now: " + caught.name() + ".", "", "");
        mons.removeWild(wild);
    }

    /** RUN: get away from a wild ByteMon. Half the time it doesn't work, and you lose your turn. */
    void run(Player p) {
        if (phase != Phase.FIGHT || pvp() || p != a || turn != 0)
            return;
        if (begging || random.nextBoolean()) {
            end("ran", "You got away.", "", "");
            return;
        }
        lastWho = 0;
        lastMove = "RUN";
        seq++;
        log("You couldn't get away!");
        next();
    }

    /* the wild ByteMon's turn */
    private void wildTurn() {
        if (fb.catchable()) {
            if (fb.species == Species.FLOPPIT && fb.saved > fb.hp && !fb.corrupted) {   // one way out: its save
                begging = false;
                say = "";
                act(1, 1);
                return;
            }
            // it knows it's beaten: no more fighting, only pleading
            if (!begging) {
                begging = true;
                log(fb.label + " stops fighting. It is begging for mercy.");
            }
            say = PLEAS[Math.min(pleas++, PLEAS.length - 1)];
            if (pleas > PLEAS.length)
                say = PLEAS[1 + random.nextInt(PLEAS.length - 1)];
            fb.corrupted = false;
            lastWho = 1;
            lastMove = "BEG";
            seq++;
            next();
            return;
        }
        begging = false;
        say = "";
        act(1, wildMove(fb, fa));
    }

    /**
     * What a wild ByteMon does. Wild ones are not good at this, which is what
     * makes them catchable: with these chances a BitChu that multiplies first
     * and then subtracts catches a wild Floppit about three times in four, and
     * one that only subtracts, about one time in ten.
     */
    static final int[] AI = {50, 20, 45, 8};   // chances, in 100: LOAD when hurt, CORRUPT a crowd, WRITE, CORRUPT otherwise

    static int wildMove(Fighter me, Fighter foe) {
        List<Integer> ok = new ArrayList<>();
        for (int m = 0; m < me.species.moves.length; m++)
            if (me.refused(m) == null)
                ok.add(m);
        if (me.species == Species.FLOPPIT) {
            if (me.saved >= 0 && me.hp <= me.saved - 6 && random.nextInt(100) < AI[0])
                return 1;                                   // hurt, with a good save: LOAD
            if (me.recharge == 0 && foe.copies >= 4 && !foe.corrupted && random.nextInt(100) < AI[1])
                return 3;                                   // a crowd of BitChus: CORRUPT
            int roll = random.nextInt(100);
            if (roll < AI[2])
                return 2;                                   // WRITE
            if (roll < AI[2] + AI[3] && me.recharge == 0)
                return 3;
            return 0;                                       // fuss with its save
        }
        // a wild BitChu: multiply a couple of times, top up when hurt, otherwise subtract
        if (me.copies < 4 && random.nextInt(10) < 6)
            return 2;
        if (me.hp <= me.max / 2 && random.nextInt(10) < 4)
            return 0;
        if (foe.hp > me.hp + 4 && random.nextInt(10) < 3)
            return 3;
        return random.nextInt(10) < 8 ? 1 : ok.get(random.nextInt(ok.size()));
    }

    // ------------------------------------------------------------ the clock

    void tick(long now) {
        if (phase == Phase.PICK && now >= deadline) {       // too slow: BitChu it is
            if (monA == null)
                monA = a.mon(ByteMon.BITCHU_ID);
            if (pvp() && monB == null)
                monB = b.mon(ByteMon.BITCHU_ID);
            begin();
        } else if (phase == Phase.FIGHT && !pvp() && turn == 1 && now >= aiAt) {
            wildTurn();
        } else if (phase == Phase.FIGHT && now >= deadline) {
            if (!pvp()) {
                end("ran", "You took too long. The wild " + wild.species.title + " wandered off.", "", "");
                return;
            }
            Fighter me = fighter(turn);                     // out of time: a move is made for them
            List<Integer> ok = new ArrayList<>();
            for (int m = 0; m < me.species.moves.length; m++)
                if (me.refused(m) == null)
                    ok.add(m);
            log(player(turn).getUsername() + " ran out of time.");
            act(turn, ok.get(random.nextInt(ok.size())));
        }
    }

    // ------------------------------------------------------------ endings

    private void knockedOut(int loser) {
        if (!pvp()) {
            if (loser == 1) {
                String t = "The wild " + wild.species.title + " was deleted. There is nothing left to catch.";
                if (begging) {
                    t = "The wild " + wild.species.title + " was deleted while it begged. There is nothing left to catch.";
                    mons.notice(a.getUsername() + " deleted a wild " + wild.species.title + " that was begging for its life.");
                }
                end("deleted", t, "", "");
                mons.removeWild(wild);
            } else if (monA.permanent()) {
                end("lost", "BitChu crashed! It reboots, good as new: BitChu can never be lost.", "", "");
            } else {
                mons.take(a, monA);
                end("lost", monA.name() + " was deleted by the wild " + wild.species.title + ". It's gone for good.", "", "");
            }
            return;
        }
        won(1 - loser, loser, false);
    }

    /* between players: the winner takes the loser's ByteMon, unless it's their BitChu */
    private void won(int w, int l, boolean forfeit) {
        Player winner = player(w), loser = player(l);
        ByteMon prize = l == 0 ? monA : monB;
        String how = forfeit ? loser.getUsername() + " left the battle. " : "";
        String tw, tl;
        if (prize == null || prize.permanent()) {
            tw = how + "You beat " + loser.getUsername() + "! A BitChu can't be taken, so nothing changes hands.";
            tl = "You lost to " + winner.getUsername() + ". BitChu can never be lost, so you keep it.";
        } else {
            mons.take(loser, prize);
            if (winner.mons.size() < Mons.MAX_OWNED) {
                mons.give(winner, prize);
                tw = how + "You beat " + loser.getUsername() + " and won their " + prize.name() + "!";
            } else
                tw = how + "You beat " + loser.getUsername() + ", but your storage is full, so their " + prize.name() + " was deleted.";
            tl = "You lost. " + prize.name() + " belongs to " + winner.getUsername() + " now.";
        }
        mons.notice(winner.getUsername() + " beat " + loser.getUsername() + " in a ByteMon battle"
                + (prize != null && !prize.permanent() ? " and took their " + prize.species.title + "." : "."));
        String[] r = new String[2], t = new String[2];
        r[w] = "won"; r[l] = "lost";
        t[w] = tw; t[l] = tl;
        end(r[0], t[0], r[1], t[1]);
    }

    private void draw() {
        if (pvp())
            end("draw", "Neither ByteMon could finish it in " + MAX_ROUNDS + " rounds. A draw: nothing changes hands.",
                    "draw", "Neither ByteMon could finish it in " + MAX_ROUNDS + " rounds. A draw: nothing changes hands.");
        else
            end("draw", "This is going nowhere. The wild " + wild.species.title + " wandered off.", "", "");
    }

    /** A player logged out or dropped. Against a wild ByteMon that's all; against a player it's a loss. */
    void forfeit(Player p) {
        if (phase == Phase.OVER)
            return;
        if (!pvp() || phase == Phase.PICK) {
            String t = p.getUsername() + " left before the battle began.";
            end("ran", t, "ran", t);
            return;
        }
        won(1 - side(p), side(p), true);
    }

    private void end(String ra, String ta, String rb, String tb) {
        phase = Phase.OVER;
        result[0] = ra; text[0] = ta;
        result[1] = rb; text[1] = tb;
        sendAll();
        mons.finished(this);
    }

    // ------------------------------------------------------------ telling the players

    private void log(String line) {
        a.send("battlelog:" + line);
        if (pvp())
            b.send("battlelog:" + line);
    }

    void sendAll() {
        a.send("battle:" + snapshot(0));
        if (pvp())
            b.send("battle:" + snapshot(1));
    }

    private static String fighterJson(Fighter f) {
        if (f == null)
            return "null";
        return "{\"sp\":\"" + f.species.id + "\",\"name\":" + Mons.quote(f.label) + ",\"hp\":" + f.hp + ",\"max\":" + f.max
                + ",\"copies\":" + f.copies + ",\"saved\":" + f.saved + ",\"corrupted\":" + f.corrupted + "}";
    }

    /* the battle as one side sees it */
    private String snapshot(int me) {
        long left = Math.max(0, deadline - System.currentTimeMillis());
        Fighter mine = fighter(me), theirs = fighter(1 - me);
        boolean myTurn = phase == Phase.FIGHT && turn == me;
        StringBuilder s = new StringBuilder("{");
        s.append("\"kind\":\"").append(pvp() ? "pvp" : "wild").append('"');
        s.append(",\"phase\":\"").append(phase.name().toLowerCase()).append('"');
        s.append(",\"round\":").append(round);
        s.append(",\"foeName\":").append(Mons.quote(pvp() ? player(1 - me).getUsername() : "Wild " + wild.species.title));
        s.append(",\"picked\":").append((me == 0 ? monA : monB) != null);
        s.append(",\"you\":").append(fighterJson(mine));
        s.append(",\"foe\":").append(fighterJson(theirs));
        s.append(",\"yourTurn\":").append(myTurn);
        s.append(",\"ms\":").append(left);
        s.append(",\"moves\":[");
        if (mine != null)
            for (int m = 0; m < mine.species.moves.length; m++) {
                String why = mine.refused(m);
                s.append(m == 0 ? "" : ",").append("{\"n\":\"").append(mine.species.moves[m]).append("\",\"i\":").append(Mons.quote(mine.species.info[m]))
                        .append(",\"ok\":").append(why == null).append(",\"why\":").append(Mons.quote(why == null ? "" : why)).append('}');
            }
        s.append(']');
        s.append(",\"catch\":").append(!pvp() && myTurn && fb != null && fb.catchable());
        s.append(",\"run\":").append(!pvp() && myTurn);
        s.append(",\"begging\":").append(begging);
        s.append(",\"say\":").append(Mons.quote(say));
        s.append(",\"seq\":").append(seq);
        s.append(",\"lastWho\":\"").append(lastWho < 0 ? "" : lastWho == me ? "you" : "foe").append('"');
        s.append(",\"lastMove\":\"").append(lastMove).append('"');
        s.append(",\"result\":\"").append(result[me]).append('"');
        s.append(",\"text\":").append(Mons.quote(text[me]));
        return s.append('}').toString();
    }
}
