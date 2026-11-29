package com.game.map;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

import com.db.DatabaseUtility;
import com.db.ServerQuery;
import com.console.Console;
import com.game.Engine;
import com.server.entity.ServerConnection;

/**
 * The world's terrain. The world is cut into 50x50-tile sections, each named
 * by a map code. A section comes from the {@code maps} table if a hand-made
 * one is stored there; otherwise it is generated from the tile coordinates, so
 * the same place always looks the same and neighbouring sections line up.
 *
 * <p>Tile ids are positions on the client's 3x3 tile sheet, left to right
 * and top to bottom: 0 grass, 1 sand, 2 dirt, 3 dark grass, 4 ocean,
 * 5 stream, 6 light grass, 7 swamp water, 8 the void beyond the world.</p>
 */
public class Map extends DatabaseUtility {

    public static final int GRASS = 0, SAND = 1, DIRT = 2, DARK_GRASS = 3, OCEAN = 4, STREAM = 5, LIGHT_GRASS = 6, SWAMP = 7, VOID = 8;
    public static final int SECTION = 50;
    /** The playable world: min x, min y, max x, max y, in tiles. */
    public static final int[] MAP_BOUND_DIM = {100, 800, 349, 1149};

    private final HashMap<Integer, int[]> stored = new HashMap<>();    // sections from the database
    private final HashMap<Integer, String> wire = new HashMap<>();     // sections as sent to clients
    private String table = "jbgame_maps";

    /** Create the maps table if needed and load any hand-made sections from it. */
    public void load(String tableName) {
        table = tableName;
        new ServerQuery(this, "CREATE TABLE IF NOT EXISTS " + table + " (mapcode INT PRIMARY KEY, data MEDIUMTEXT NOT NULL)");
        new ServerQuery(this, "SELECT mapcode, data FROM " + table) {
            public void done() {
                int n = 0;
                synchronized (Engine.get().lock) {
                    for (int i = 0; i < responseSize(); i++) {
                        String[] parts = value(i, "data").trim().split("\\s+");
                        if (parts.length != SECTION * SECTION)
                            continue;
                        int[] tiles = new int[parts.length];
                        try {
                            for (int j = 0; j < parts.length; j++)
                                tiles[j] = Integer.parseInt(parts[j]);
                        } catch (NumberFormatException e) {
                            continue;
                        }
                        stored.put(Integer.parseInt(value(i, "mapcode")), tiles);
                        n++;
                    }
                }
                Console.output("ByteMon", "Map ready: " + n + " stored sections, the rest generated.");
            }
        };
    }

    /** Save a hand-made section, replacing the generated one. Data is 2500 tile ids, column by column. */
    public void storeMapData(int mapcode, int[] tiles) {
        StringBuilder b = new StringBuilder();
        for (int t : tiles)
            b.append(t).append(' ');
        synchronized (Engine.get().lock) {
            stored.put(mapcode, tiles);
            wire.remove(mapcode);
        }
        new ServerQuery(this, "REPLACE INTO " + table + " (mapcode, data) VALUES (?, ?)", mapcode, b.toString().trim());
    }

    public static int mapcode(int x_div50, int y_div50) {
        return 100000000 + x_div50 * 10000 + y_div50;
    }

    public static boolean inBounds(int x, int y) {
        return x >= MAP_BOUND_DIM[0] && x <= MAP_BOUND_DIM[2] && y >= MAP_BOUND_DIM[1] && y <= MAP_BOUND_DIM[3];
    }

    public static boolean walkable(int tile) {
        return tile != OCEAN && tile != SWAMP && tile != VOID;
    }

    /**
     * The shortest walk from (sx, sy) toward (tx, ty), searching at most
     * {@code radius} tiles from the start in each direction. If the target
     * can't be reached (you tapped the sea), the walk ends at the reachable
     * tile closest to it. Returns the tiles to step on, start excluded; empty
     * if there is nowhere better to go.
     */
    public List<int[]> path(int sx, int sy, int tx, int ty, int radius) {
        int size = radius * 2 + 1, ox = sx - radius, oy = sy - radius;
        int[] from = new int[size * size];
        java.util.Arrays.fill(from, -1);
        int start = radius * size + radius;
        from[start] = start;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(start);
        int best = start, bestDist = Math.abs(tx - sx) + Math.abs(ty - sy);
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int cur = queue.poll();
            int cx = cur % size, cy = cur / size;
            int d = Math.abs(tx - (cx + ox)) + Math.abs(ty - (cy + oy));
            if (d < bestDist) {
                best = cur;
                bestDist = d;
                if (d == 0)
                    break;
            }
            for (int[] dir : dirs) {
                int nx = cx + dir[0], ny = cy + dir[1];
                if (nx < 0 || ny < 0 || nx >= size || ny >= size)
                    continue;
                int n = ny * size + nx;
                if (from[n] != -1)
                    continue;
                int wx = nx + ox, wy = ny + oy;
                if (!inBounds(wx, wy) || !walkable(tileAt(wx, wy)))
                    continue;
                from[n] = cur;
                queue.add(n);
            }
        }
        List<int[]> out = new ArrayList<>();
        for (int at = best; at != start; at = from[at])
            out.add(new int[]{at % size + ox, at / size + oy});
        Collections.reverse(out);
        return out;
    }

    /** The tile at a world position. */
    public int tileAt(int x, int y) {
        int[] s = stored.get(mapcode(x / SECTION, y / SECTION));
        if (s != null)
            return s[(x % SECTION) * SECTION + (y % SECTION)];
        return generate(x, y);
    }

    /** Send one section to a client: {@code fillmap:<slot>;<mapcode>;<2500 tile ids>}. */
    public void mapDump(ServerConnection c, int localSection, int mapcode) {
        String data = wire.get(mapcode);
        if (data == null) {
            int sx = (mapcode - 100000000) / 10000, sy = (mapcode - 100000000) % 10000;
            if (sx < 0 || sx > 200 || sy < 0 || sy > 200)
                return;
            StringBuilder b = new StringBuilder(SECTION * SECTION * 2);
            for (int x = 0; x < SECTION; x++)
                for (int y = 0; y < SECTION; y++)
                    b.append(tileAt(sx * SECTION + x, sy * SECTION + y)).append(' ');
            data = b.toString().trim();
            wire.put(mapcode, data);
        }
        c.sendMessage("fillmap:" + localSection + ";" + mapcode + ";" + data);
    }

    // ---------------------------------------------------------- generator

    private static int hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1274126177;
        h = (h ^ (h >>> 13)) * 1274126177;
        return h ^ (h >>> 16);
    }

    private static double lattice(int x, int y, int seed) {
        return (hash(x, y, seed) & 0xFFFF) / 65535.0;
    }

    private static double smooth(double t) { return t * t * (3 - 2 * t); }

    /** Smooth value noise in [0,1]. */
    private static double noise(double x, double y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double fx = smooth(x - x0), fy = smooth(y - y0);
        double a = lattice(x0, y0, seed), b = lattice(x0 + 1, y0, seed), c = lattice(x0, y0 + 1, seed), d = lattice(x0 + 1, y0 + 1, seed);
        return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy;
    }

    private static double fbm(double x, double y, int seed) {
        return noise(x, y, seed) * 0.6 + noise(x * 2.1, y * 2.1, seed + 7) * 0.28 + noise(x * 4.3, y * 4.3, seed + 13) * 0.12;
    }

    /** The generated tile for a world position. */
    public static int generate(int x, int y) {
        if (!inBounds(x, y))
            return VOID;
        // a clearing with a dirt patch where new players appear
        int dx = x - 110, dy = y - 815;
        int spawn = dx * dx + dy * dy;
        if (spawn <= 4)
            return DIRT;
        if (spawn <= 36)
            return GRASS;
        // the world is an island: the sea closes in near the edges
        int edge = Math.min(Math.min(x - MAP_BOUND_DIM[0], MAP_BOUND_DIM[2] - x), Math.min(y - MAP_BOUND_DIM[1], MAP_BOUND_DIM[3] - y));
        double height = fbm(x / 26.0, y / 26.0, 1) - Math.max(0, (7 - edge)) * 0.07;
        double wet = fbm(x / 17.0 + 40, y / 17.0 + 40, 2);
        // a stream wanders west to east, with a dirt ford every so often
        double streamY = 880 + 22 * Math.sin(x / 19.0) + 9 * Math.sin(x / 7.0);
        if (height >= 0.34 && Math.abs(y - streamY) < 1.3)
            return (x % 37 == 5 || x % 37 == 6) ? DIRT : STREAM;
        if (height < 0.30)
            return OCEAN;
        if (height < 0.35)
            return SAND;
        if (wet > 0.74 && height < 0.47)
            return SWAMP;
        // a dirt road runs south from the spawn clearing
        if (Math.abs(x - (110 + (int) Math.round(3 * Math.sin(y / 11.0)))) <= 0 && y > 815 && y < 1100)
            return DIRT;
        if (wet < 0.36)
            return LIGHT_GRASS;
        if (wet < 0.60)
            return GRASS;
        return DARK_GRASS;
    }

    public void serverAction(ServerQuery q) { }
}
