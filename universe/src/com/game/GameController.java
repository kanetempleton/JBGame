package com.game;

import com.Main;
import com.console.Console;
import com.db.DatabaseUtility;
import com.db.ServerQuery;
import com.game.entity.player.Player;
import com.game.map.Map;
import com.server.entity.ServerConnection;
import com.server.login.LoginHandler;

/**
 * Getting players in and out of the game: checking who they are, loading and
 * saving their character, and telling everyone else they arrived or left.
 */
public class GameController extends DatabaseUtility {

    private final Engine game;
    private String players = "jbgame_players";
    private int guestCounter;

    public GameController(Engine g) {
        game = g;
    }

    void init(String table) {
        players = table;
        new ServerQuery(this, "CREATE TABLE IF NOT EXISTS " + players + " (username VARCHAR(32) PRIMARY KEY, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL DEFAULT 0)");
    }

    /**
     * A connection asked to join. Three ways in:
     * the name {@code guest} plays without an account; a connection that
     * already carries a JBend session joins as that account; anything else is
     * checked as a username and password.
     */
    public void attemptLogin(final ServerConnection c, final String user, final String pass) {
        synchronized (game.lock) {
            if (game.entityManager().getPlayerForConnection(c) != null)
                return;
            if (game.entityManager().numPlayers() >= Engine.MAX_PLAYERS) {
                refuse(c, "loginfail:The world is full. Try again in a minute.");
                return;
            }
        }
        if (user.equalsIgnoreCase("guest")) {
            String name;
            synchronized (game.lock) {
                do {
                    name = "guest" + (100 + (guestCounter++ * 37 + (int) (Math.random() * 30)) % 900);
                } while (game.entityManager().getPlayerByName(name) != null);
            }
            joinPlayer(new Player(c, name, true));
            return;
        }
        if (c.getUser() != null && (user.isEmpty() || user.equalsIgnoreCase(c.getUser()))) {
            enter(c, c.getUser());
            return;
        }
        LoginHandler login = Main.launcher.getLoginHandler();
        if (login == null) {
            refuse(c, "loginfail:Accounts are not enabled on this server. Play as a guest.");
            return;
        }
        login.verify(user, pass, c.getClientIP(), new LoginHandler.Callback() {
            public void result(LoginHandler.Result r) {
                if (r.ok)
                    enter(c, r.username);
                else if (r.code.equals("invalid"))
                    refuse(c, "invalidpw");
                else
                    refuse(c, "loginfail:" + r.message);
            }
        });
    }

    private void refuse(ServerConnection c, String message) {
        c.sendMessage(message);
        c.disconnect();
    }

    /** An authenticated account enters: load its character, or make a new one. */
    private void enter(final ServerConnection c, final String username) {
        synchronized (game.lock) {
            Player already = game.entityManager().getPlayerByName(username);
            if (already != null) { // logging in again takes over from the old connection
                already.send("loginfail:You logged in from somewhere else.");
                leave(already, true);
            }
        }
        new ServerQuery(this, c, "SELECT x, y, z FROM " + players + " WHERE username = ?", username) {
            public void done() {
                final Player p = new Player(c, username, false);
                if (failed()) {
                    refuse(c, "loginfail:The game database is unavailable right now. Play as a guest.");
                    return;
                }
                if (responseSize() == 0) {
                    new ServerQuery(GameController.this, c, "INSERT INTO " + players + " (username, x, y, z) VALUES (?, ?, ?, ?)",
                            username, p.getX(), p.getY(), p.getZ()) {
                        public void done() {
                            Console.output("ByteMon", "New character for " + username);
                            joinPlayer(p);
                        }
                    };
                    return;
                }
                try {
                    int x = Integer.parseInt(value("x")), y = Integer.parseInt(value("y")), z = Integer.parseInt(value("z"));
                    if (Map.inBounds(x, y))
                        p.setCoordinates(x, y, z);
                } catch (NumberFormatException e) { /* keep the start position */ }
                joinPlayer(p);
            }
        };
    }

    /** Put a player into the world and introduce them to whoever is nearby. */
    public void joinPlayer(Player p) {
        synchronized (game.lock) {
            if (p.getConnection().isClosed())
                return;
            if (!game.entityManager().addPlayer(p)) {
                refuse(p.getConnection(), "loginfail:The world is full.");
                return;
            }
            p.send("welcome:" + p.getGameID() + ":" + p.getUsername());
            p.send("hereyouare:" + p.coords());
            game.map().mapDump(p.getConnection(), 1, Map.mapcode(p.getX() / Map.SECTION, p.getY() / Map.SECTION));
            for (Player other : game.entityManager().players()) {
                if (other == p)
                    continue;
                p.send("playername:" + other.getGameID() + ":" + other.getUsername());
                other.send("playername:" + p.getGameID() + ":" + p.getUsername());
                p.send("hereisplayer:" + other.getGameID() + ":" + other.coords());
                other.send("hereisplayer:" + p.getGameID() + ":" + p.coords());
                other.send("chat::" + p.getUsername() + " has entered the world.");
            }
            for (Player everyone : game.entityManager().players())
                everyone.send("online:" + game.entityManager().numPlayers());
            game.mons().joined(p);
            Console.output("ByteMon", p.getUsername() + " joined (" + game.entityManager().numPlayers() + " online)");
        }
    }

    /** Take a player out of the world, save them, and tell everyone. */
    public void leave(Player p, boolean closeConnection) {
        synchronized (game.lock) {
            if (game.entityManager().getPlayerForConnection(p.getConnection()) != p)
                return;
            game.mons().left(p);
            game.entityManager().removePlayer(p);
            savePlayerToDatabase(p);
            for (Player other : game.entityManager().players()) {
                other.send("hereisplayer:" + p.getGameID() + ":-2,-2,-2");
                other.send("chat::" + p.getUsername() + " has left.");
                other.send("online:" + game.entityManager().numPlayers());
            }
            Console.output("ByteMon", p.getUsername() + " left (" + game.entityManager().numPlayers() + " online)");
        }
        if (closeConnection) {
            p.send("goodbye");
            p.getConnection().disconnect();
        }
    }

    public void savePlayerToDatabase(Player p) {
        if (p.isGuest())
            return;
        new ServerQuery(this, "UPDATE " + players + " SET x = ?, y = ?, z = ? WHERE username = ?", p.getX(), p.getY(), p.getZ(), p.getUsername());
    }

    public void serverAction(ServerQuery q) { }
}
