package com.game;

import java.util.List;

import com.Main;
import com.console.Console;
import com.game.entity.EntityManager;
import com.game.entity.player.Player;
import com.game.map.Map;
import com.game.mon.Mons;
import com.game.net.PacketHandler;

/**
 * The game loop. Five times a second it moves every entity and tells each
 * player what changed near them.
 *
 * <p>Three threads touch the game: this one, the WebSocket server (packets
 * from players) and the database thread (logins and saves). All of them take
 * {@link #lock} before reading or changing game state.</p>
 *
 * <p>Started by JBend from an {@code app} block:</p>
 * <pre>
 * app:
 * class com.game.Engine
 * </pre>
 */
public class Engine implements Runnable {

    public static final int GAME_TICK_TIME_MS = 200;
    /** How far, in tiles, a player can see other players. */
    public static final int VIEW_DISTANCE = 9;
    public static final int MAX_PLAYERS = 100;

    private static Engine instance;

    /** Guards all game state. */
    public final Object lock = new Object();

    private final EntityManager entityManager = new EntityManager();
    private final PacketHandler packetHandler = new PacketHandler(this);
    private final GameController controller = new GameController(this);
    private final Map map = new Map();
    private final Mons mons = new Mons(this);
    private volatile boolean running = true;
    private long ticks;

    public Engine() {
        instance = this;
    }

    /** The running engine. */
    public static Engine get() { return instance; }

    @Override
    public void run() {
        String prefix = Main.launcher.setting("jbgame-table-prefix", "jbgame_");
        controller.init(prefix + "players");
        map.load(prefix + "maps");
        mons.init(prefix + "bytemon");
        Main.launcher.putStatus("jbgamePlayers", () -> String.valueOf(entityManager.numPlayers()));
        Console.register("players", "", "List the players in ByteMon", args -> {
            synchronized (lock) {
                Console.output("ByteMon", entityManager.numPlayers() + " online");
                for (Player p : entityManager.players())
                    Console.output("ByteMon", "  " + p.getUsername() + " at " + p.coords() + (p.isGuest() ? " (guest)" : ""));
            }
        });
        Console.output("ByteMon", "Engine running, " + (1000 / GAME_TICK_TIME_MS) + " ticks a second.");
        while (running) {
            long start = System.currentTimeMillis();
            try {
                tick();
            } catch (Exception e) {
                e.printStackTrace();
            }
            long left = GAME_TICK_TIME_MS - (System.currentTimeMillis() - start);
            try {
                Thread.sleep(Math.max(1, left));
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void tick() {
        synchronized (lock) {
            ticks++;
            entityManager.tick();
            mons.tick(ticks);   // wild ByteMon, battles, challenges
            List<Player> players = entityManager.players();
            for (Player p : players) {
                if (p.getConnection().isClosed()) {
                    controller.leave(p, false);
                    continue;
                }
                if (!p.updateRequired())
                    continue;
                p.send("updatepos:" + p.coords());
                String seen = "hereisplayer:" + p.getGameID() + ":" + p.coords();
                for (Player other : players)
                    if (other != p && near(p, other))
                        other.send(seen);
            }
            for (Player p : players)
                p.setUpdateRequired(false);
            if (ticks % 300 == 0) // autosave once a minute
                for (Player p : players)
                    controller.savePlayerToDatabase(p);
        }
    }

    public static boolean near(Player a, Player b) {
        return a.getZ() == b.getZ() && Math.abs(a.getX() - b.getX()) <= VIEW_DISTANCE && Math.abs(a.getY() - b.getY()) <= VIEW_DISTANCE;
    }

    public void stop() { running = false; }
    public PacketHandler getPacketHandler() { return packetHandler; }
    public EntityManager entityManager() { return entityManager; }
    public GameController controller() { return controller; }
    public Map map() { return map; }
    public Mons mons() { return mons; }
}
