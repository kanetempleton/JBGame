package com.game.mon;

import java.util.Random;

import com.game.Engine;
import com.game.entity.Entity;
import com.game.map.Map;

/**
 * A wild ByteMon wandering the map. It stays within a few tiles of where it
 * appeared, and stands still while someone is battling it.
 */
public class WildMon extends Entity {

    public static final int LEASH = 5;
    private static final Random random = new Random();

    public final Species species;
    public final int homeX, homeY;
    /** Part of the group kept near where new players appear. */
    public final boolean nearSpawn;
    public boolean busy;            // in a battle
    public long restUntil;          // just got away from a battle: can't be fought again until then
    private int wait = 5 + random.nextInt(15);

    public WildMon(Species species, int x, int y, boolean nearSpawn) {
        this.species = species;
        this.nearSpawn = nearSpawn;
        homeX = x;
        homeY = y;
        setCoordinates(x, y, 0);
    }

    /* a step in a random direction every second or three */
    @Override
    public void tick() {
        if (busy || --wait > 0)
            return;
        wait = 6 + random.nextInt(12);
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int[] d = dirs[random.nextInt(4)];
        int x = getX() + d[0], y = getY() + d[1];
        if (Math.abs(x - homeX) > LEASH || Math.abs(y - homeY) > LEASH || !Map.inBounds(x, y) || !Map.walkable(Engine.get().map().tileAt(x, y)))
            return;
        setCoordinates(x, y, 0);
    }
}
