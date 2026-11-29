package com.game.mon;

import java.util.ArrayList;
import java.util.List;

/**
 * Two ByteMon taking turns, and nothing else: no players, no clock, no
 * network. A {@link Battle} plays one for real; a wild ByteMon's thinking
 * ({@link Ai}) and the balance simulations play thousands of copies.
 */
public class Duel {

    public final Fighter[] f = new Fighter[2];
    public int turn, first, round = 1;
    /** What happened, for the battle log; null when nobody is reading (copies). */
    public final List<String> log;

    public Duel(Fighter a, Fighter b, int first, boolean keepLog) {
        f[0] = a;
        f[1] = b;
        this.first = turn = first;
        log = keepLog ? new ArrayList<>() : null;
    }

    public Duel copy() {
        Duel d = new Duel(f[0].copy(), f[1].copy(), first, false);
        d.turn = turn;
        d.round = round;
        return d;
    }

    /** The side that has lost (0 or 1), or -1. If both hit 0 together, the side that just moved wins. */
    public int loser() {
        boolean a = f[0].hp <= 0, b = f[1].hp <= 0;
        if (a && b)
            return turn == 0 ? 1 : 0;
        return a ? 0 : b ? 1 : -1;
    }

    /** The side whose turn it is uses move m. */
    public void act(int m) {
        add(f[turn].use(m, f[1 - turn]));
    }

    /**
     * The other side's turn: malware drains it, a gift goes off, and if it's
     * locked out, the turn passes straight back.
     */
    public void advance() {
        for (int guard = 0; guard < 4; guard++) {
            turn = 1 - turn;
            if (turn == first)
                round++;
            Fighter now = f[turn];
            add(now.startTurn());
            if (loser() >= 0)
                return;
            if (now.locked > 0) {
                now.locked--;
                add(List.of(now.label + " is locked out and loses its turn."));
                continue;
            }
            return;
        }
    }

    private void add(List<String> lines) {
        if (log != null)
            log.addAll(lines);
    }
}
