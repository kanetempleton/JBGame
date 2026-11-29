package com.game.mon;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * How a ByteMon picks its move when nobody is playing it: try each move
 * many times, finishing each try with random moves from both sides, and
 * pick the one that wins most often. It knows nothing about any particular
 * ByteMon, so a new kind needs no new code here.
 *
 * <p>Wild ByteMon only think some of the time (their species' skill) and
 * otherwise do something random, which is what makes them catchable.</p>
 */
public final class Ai {

    private Ai() {}

    /** The best move it can find for the side whose turn it is, from this many tries per move. */
    public static int best(Duel d, int tries) {
        int side = d.turn;
        Fighter me = d.f[side], foe = d.f[1 - side];
        List<Integer> ok = me.allowed(foe);
        if (ok.size() == 1)
            return ok.get(0);
        int best = ok.get(0);
        double bestScore = -1;
        for (int m : ok) {
            double score = 0;
            for (int i = 0; i < tries; i++) {
                Duel c = d.copy();
                c.act(m);
                if (c.loser() < 0)
                    c.advance();
                score += playout(c, side);
            }
            if (score > bestScore) {
                bestScore = score;
                best = m;
            }
        }
        return best;
    }

    /** A random move. */
    public static int any(Duel d) {
        List<Integer> ok = d.f[d.turn].allowed(d.f[1 - d.turn]);
        return ok.get(ThreadLocalRandom.current().nextInt(ok.size()));
    }

    /** A wild ByteMon's move: a good one as often as its species' skill says, otherwise a random one. */
    public static int wild(Duel d) {
        int skill = d.f[d.turn].species.skill;
        return ThreadLocalRandom.current().nextInt(100) < skill ? best(d, 12) : any(d);
    }

    /* random moves until somebody loses: 1 for a win for side, 0 for a loss, in between if it runs long */
    private static double playout(Duel c, int side) {
        for (int ply = 0; ply < 40; ply++) {
            int l = c.loser();
            if (l >= 0)
                return l == side ? 0 : 1;
            c.act(any(c));
            if (c.loser() < 0)
                c.advance();
        }
        int l = c.loser();
        if (l >= 0)
            return l == side ? 0 : 1;
        double mine = (double) c.f[side].hp / c.f[side].max, theirs = (double) c.f[1 - side].hp / c.f[1 - side].max;
        return 0.5 + (mine - theirs) / 4;
    }
}
