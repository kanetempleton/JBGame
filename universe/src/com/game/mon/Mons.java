package com.game.mon;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.console.Console;
import com.db.DatabaseUtility;
import com.db.ServerQuery;
import com.game.Engine;
import com.game.entity.player.Player;
import com.game.map.Map;

/**
 * ByteMon in the world: the wild ones roaming the map, who owns which, the
 * battles going on, and players challenging each other.
 *
 * <p>What clients send (after {@code mon:}):</p>
 * <pre>
 * list                 send me my ByteMon
 * challenge:&lt;player id&gt; challenge a player within 3 tiles to a battle
 * accept | decline     answer a challenge
 * choose:&lt;bytemon id&gt;   in a battle: which of mine fights (0 is BitChu)
 * move:&lt;0-3&gt;           in a battle: use a move
 * catch | run          against a wild ByteMon
 * </pre>
 *
 * <p>What the server sends:</p>
 * <pre>
 * species:[{"id","title","health","rarity","about","moves":[{"n","i"}]}]  the kinds of ByteMon and their moves, when you join
 * mons:[{"id":"0","sp":"bitchu","name":"BitChu"},...]     your ByteMon
 * wild:&lt;id&gt;,&lt;species&gt;,&lt;x&gt;,&lt;y&gt;,&lt;1 if in a battle&gt;;...   the wild ByteMon near you, once a second
 * busy:&lt;player id&gt;:&lt;1|0&gt;                                that player is in a battle, or no longer
 * challenge:&lt;player id&gt;:&lt;ms&gt;:&lt;name&gt;                    you have been challenged
 * challengeoff                                         the challenge is gone
 * battle:{...}                                         the battle as you see it (Battle.snapshot)
 * battlelog:&lt;text&gt;                                     a line for the battle log
 * </pre>
 *
 * <p>Everything is called with the engine's lock held, except where noted.</p>
 */
public class Mons extends DatabaseUtility {

    public static final int WORLD_WILD = 60, SPAWN_WILD = 6, MAX_OWNED = 64;
    public static final int CHALLENGE_RANGE = 3;
    public static final long CHALLENGE_MS = 20000, RESPAWN_MS = 15000;

    private final Engine game;
    private final List<WildMon> wild = new ArrayList<>();
    private final List<Battle> battles = new ArrayList<>();
    private final Random random = new Random();
    private String table = "jbgame_bytemon";
    private long lastId;
    private long respawnAt;
    private long sudoAt;                 // when sudo may appear again, after it was caught or deleted
    public static final long SUDO_RESPAWN_MS = 10 * 60 * 1000;
    private boolean filled;

    public Mons(Engine game) {
        this.game = game;
    }

    public void init(String tableName) {
        table = tableName;
        new ServerQuery(this, "CREATE TABLE IF NOT EXISTS " + table
                + " (id BIGINT PRIMARY KEY, owner VARCHAR(32) NOT NULL, species VARCHAR(16) NOT NULL, INDEX (owner))");
    }

    // ------------------------------------------------------------ the clock

    public void tick(long ticks) {
        long now = System.currentTimeMillis();
        if (!filled) {                                       // the world starts full of wild ByteMon
            filled = true;
            for (int i = 0; i < SPAWN_WILD; i++)
                spawn(pick(true), true);
            for (int i = 0; i < WORLD_WILD; i++)
                spawn(pick(false), false);
            // for testing: -Dbytemon.near=sudo,windows puts those kinds right by the start
            for (String id : System.getProperty("bytemon.near", "").split(",")) {
                Species s = Species.of(id.trim());
                WildMon w = s == null ? null : spawn(s, true);
                if (w != null && s == Species.SUDO)
                    sudoAt = Long.MAX_VALUE;
            }
            Console.output("ByteMon", wild.size() + " wild ByteMon are roaming the map.");
        }
        if (ticks % 10 == 0 && now >= respawnAt) {           // caught or deleted ones are replaced, one at a time
            int near = 0, far = 0;
            boolean sudo = false;
            for (WildMon w : wild) {
                if (w.species == Species.SUDO) sudo = true;
                else if (w.nearSpawn) near++;
                else far++;
            }
            if (near < SPAWN_WILD)
                spawn(pick(true), true);
            else if (far < WORLD_WILD)
                spawn(pick(false), false);
            else if (!sudo && now >= sudoAt && spawn(Species.SUDO, false) != null)   // only ever one sudo
                notice("A wild sudo has appeared somewhere on the island.");
        }
        List<Player> players = game.entityManager().players();
        // walking onto a wild ByteMon starts a battle with it
        for (Player p : players) {
            if (!p.updateRequired() || p.battle != null)
                continue;
            for (WildMon w : wild)
                if (!w.busy && now >= w.restUntil && w.getX() == p.getX() && w.getY() == p.getY()) {
                    startWild(p, w);
                    break;
                }
        }
        for (Battle b : new ArrayList<>(battles))
            b.tick(now);
        for (Player p : players)                              // challenges nobody answered
            if (p.challenger != null && now >= p.challengeExpires) {
                Player from = p.challenger;
                clearChallenge(p);
                from.send("chat::" + p.getUsername() + " didn't answer your challenge.");
            }
        if (ticks % 5 == 0)
            for (Player p : players)
                sendWild(p);
    }

    // ------------------------------------------------------------ wild ByteMon

    private static final int[] GROUND = {Map.GRASS, Map.SAND, Map.DIRT, Map.DARK_GRASS, Map.LIGHT_GRASS};

    /* a kind of ByteMon for the wild, by how common each is. Only the common ones live near the spawn */
    private Species pick(boolean nearSpawn) {
        int total = 0;
        for (Species s : Species.values())
            if (s.weight > 0 && (!nearSpawn || s.rarity.equals("Common")))
                total += s.weight;
        int r = random.nextInt(total);
        for (Species s : Species.values())
            if (s.weight > 0 && (!nearSpawn || s.rarity.equals("Common")) && (r -= s.weight) < 0)
                return s;
        return Species.FLOPPIT;
    }

    private WildMon spawn(Species species, boolean nearSpawn) {
        for (int tries = 0; tries < 60; tries++) {
            int x, y;
            if (nearSpawn) {
                double angle = random.nextDouble() * Math.PI * 2, r = 4 + random.nextDouble() * 9;
                x = Player.START_X + (int) Math.round(Math.cos(angle) * r);
                y = Player.START_Y + (int) Math.round(Math.sin(angle) * r);
            } else {
                x = Map.MAP_BOUND_DIM[0] + random.nextInt(Map.MAP_BOUND_DIM[2] - Map.MAP_BOUND_DIM[0] + 1);
                y = Map.MAP_BOUND_DIM[1] + random.nextInt(Map.MAP_BOUND_DIM[3] - Map.MAP_BOUND_DIM[1] + 1);
                if (Math.abs(x - Player.START_X) < 15 && Math.abs(y - Player.START_Y) < 15)
                    continue;
            }
            if (!Map.inBounds(x, y))
                continue;
            int tile = game.map().tileAt(x, y);
            boolean ground = false;
            for (int g : GROUND)
                ground |= g == tile;
            if (!ground)
                continue;
            boolean crowded = false;
            for (WildMon w : wild)
                crowded |= Math.abs(w.getX() - x) <= 2 && Math.abs(w.getY() - y) <= 2;
            for (Player p : game.entityManager().players())
                crowded |= Math.abs(p.getX() - x) <= 2 && Math.abs(p.getY() - y) <= 2;
            if (crowded)
                continue;
            if (species == Species.SUDO && !nearSpawn && Math.abs(x - Player.START_X) + Math.abs(y - Player.START_Y) < 60)
                continue;                                    // sudo lives far from where people start
            WildMon w = new WildMon(species, x, y, nearSpawn);
            if (!game.entityManager().add(w))
                return null;
            wild.add(w);
            return w;
        }
        return null;
    }

    void removeWild(WildMon w) {
        wild.remove(w);
        game.entityManager().remove(w);
        respawnAt = System.currentTimeMillis() + RESPAWN_MS;
        if (w.species == Species.SUDO)
            sudoAt = System.currentTimeMillis() + SUDO_RESPAWN_MS;
    }

    private void sendWild(Player p) {
        StringBuilder b = new StringBuilder("wild:");
        int range = Engine.VIEW_DISTANCE + 2;
        for (WildMon w : wild)
            if (Math.abs(w.getX() - p.getX()) <= range && Math.abs(w.getY() - p.getY()) <= range)
                b.append(b.length() > 5 ? ";" : "").append(w.getGameID()).append(',').append(w.species.id).append(',')
                        .append(w.getX()).append(',').append(w.getY()).append(',').append(w.busy ? 1 : 0);
        p.send(b.toString());
    }

    private void startWild(Player p, WildMon w) {
        w.busy = true;
        stop(p);
        Battle b = new Battle(this, p, w);
        p.battle = b;
        battles.add(b);
        busy(p, true);
        if (p.mons.size() == 1)
            b.choose(p, ByteMon.BITCHU_ID);                  // only a BitChu: nothing to pick
        else
            b.sendAll();
    }

    // ------------------------------------------------------------ who owns what

    /** A new ByteMon, with an id nothing else has. */
    ByteMon newMon(Species s) {
        lastId = Math.max(lastId + 1, System.currentTimeMillis() * 1000);
        return new ByteMon(lastId, s);
    }

    void give(Player p, ByteMon m) {
        p.mons.add(m);
        if (!p.isGuest())
            new ServerQuery(this, "REPLACE INTO " + table + " (id, owner, species) VALUES (?, ?, ?)", m.id, p.getUsername(), m.species.id);
        sendMons(p);
    }

    void take(Player p, ByteMon m) {
        if (m.permanent())
            return;
        p.mons.remove(m);
        if (!p.isGuest())
            new ServerQuery(this, "DELETE FROM " + table + " WHERE id = ? AND owner = ?", m.id, p.getUsername());
        sendMons(p);
    }

    public void sendMons(Player p) {
        StringBuilder b = new StringBuilder("mons:[");
        for (ByteMon m : p.mons)
            b.append(b.length() > 6 ? "," : "").append("{\"id\":\"").append(m.id).append("\",\"sp\":\"").append(m.species.id)
                    .append("\",\"name\":").append(quote(m.name())).append('}');
        p.send(b.append(']').toString());
    }

    // ------------------------------------------------------------ players coming and going

    /** A player entered the world: load what they own. */
    public void joined(final Player p) {
        for (Player other : game.entityManager().players())
            if (other != p && other.battle != null)
                p.send("busy:" + other.getGameID() + ":1");
        sendWild(p);
        StringBuilder kinds = new StringBuilder("species:[");   // what each kind of ByteMon can do, for the client to show
        for (Species sp : Species.values()) {
            kinds.append(kinds.length() > 9 ? "," : "").append("{\"id\":\"").append(sp.id).append("\",\"title\":").append(quote(sp.title))
                    .append(",\"health\":").append(sp.health).append(",\"rarity\":").append(quote(sp.rarity))
                    .append(",\"about\":").append(quote(sp.about)).append(",\"moves\":[");
            for (int m = 0; m < sp.moves.length; m++)
                kinds.append(m == 0 ? "" : ",").append("{\"n\":").append(quote(sp.moves[m].name)).append(",\"i\":").append(quote(sp.moves[m].info)).append('}');
            kinds.append("]}");
        }
        p.send(kinds.append(']').toString());
        if (p.isGuest()) {
            sendMons(p);
            p.send("chat::You have a BitChu. Walk into a wild ByteMon to battle it.");
            return;
        }
        new ServerQuery(this, "SELECT id, species FROM " + table + " WHERE owner = ? ORDER BY id", p.getUsername()) {
            public void done() {
                synchronized (game.lock) {
                    if (!failed())
                        for (int i = 0; i < responseSize(); i++) {
                            Species s = Species.of(value(i, "species"));
                            try {
                                long id = Long.parseLong(value(i, "id"));
                                if (s != null && p.mon(id) == null && p.mons.size() < MAX_OWNED)
                                    p.mons.add(new ByteMon(id, s));
                            } catch (NumberFormatException e) { /* skip a bad row */ }
                        }
                    sendMons(p);
                    p.send("chat::You have " + p.mons.size() + " ByteMon. Walk into a wild one to battle it.");
                }
            }
        };
    }

    /** A player is leaving the world: a battle with another player is forfeited. */
    public void left(Player p) {
        if (p.battle != null)
            p.battle.forfeit(p);
        if (p.challenger != null)
            clearChallenge(p);
        for (Player other : game.entityManager().players())
            if (other.challenger == p)
                clearChallenge(other);
    }

    // ------------------------------------------------------------ challenges

    private void challenge(Player p, int targetId) {
        if (!(game.entityManager().get(targetId) instanceof Player))
            return;
        Player t = (Player) game.entityManager().get(targetId);
        if (t == p || p.battle != null)
            return;
        if (Math.abs(t.getX() - p.getX()) > CHALLENGE_RANGE || Math.abs(t.getY() - p.getY()) > CHALLENGE_RANGE) {
            p.send("chat::Get closer to " + t.getUsername() + " to challenge them.");
            return;
        }
        if (t.battle != null) {
            p.send("chat::" + t.getUsername() + " is in a battle.");
            return;
        }
        if (t.challenger != null || p.challenger != null) {
            p.send("chat::" + (t.challenger == p ? "You already challenged " + t.getUsername() + "." : "One challenge at a time."));
            return;
        }
        for (Player other : game.entityManager().players())
            if (other.challenger == p) {
                p.send("chat::You're still waiting for " + other.getUsername() + " to answer.");
                return;
            }
        t.challenger = p;
        t.challengeExpires = System.currentTimeMillis() + CHALLENGE_MS;
        t.send("challenge:" + p.getGameID() + ":" + CHALLENGE_MS + ":" + p.getUsername());
        p.send("chat::You challenged " + t.getUsername() + " to a ByteMon battle. Waiting for an answer...");
    }

    private void clearChallenge(Player t) {
        t.challenger = null;
        t.send("challengeoff");
    }

    private void answer(Player t, boolean yes) {
        Player from = t.challenger;
        if (from == null)
            return;
        clearChallenge(t);
        if (!yes) {
            from.send("chat::" + t.getUsername() + " turned down your challenge.");
            return;
        }
        if (from.battle != null || t.battle != null || game.entityManager().getPlayerByName(from.getUsername()) != from)
            return;
        stop(from);
        stop(t);
        Battle b = new Battle(this, from, t);
        from.battle = t.battle = b;
        battles.add(b);
        busy(from, true);
        busy(t, true);
        b.sendAll();
    }

    // ------------------------------------------------------------ packets

    public void handle(Player p, String cmd) {
        String[] w = cmd.split(":");
        try {
            switch (w[0]) {
                case "list": sendMons(p); break;
                case "challenge": challenge(p, Integer.parseInt(w[1])); break;
                case "accept": answer(p, true); break;
                case "decline": answer(p, false); break;
                case "choose": if (p.battle != null) p.battle.choose(p, Long.parseLong(w[1])); break;
                case "move": if (p.battle != null) p.battle.move(p, Integer.parseInt(w[1])); break;
                case "catch": if (p.battle != null) p.battle.tryCatch(p); break;
                case "run": if (p.battle != null) p.battle.run(p); break;
                default:
            }
        } catch (RuntimeException e) { /* not something we understand */ }
    }

    // ------------------------------------------------------------ helpers for Battle

    void finished(Battle b) {
        battles.remove(b);
        for (Player p : new Player[]{b.a, b.b})
            if (p != null && p.battle == b) {
                p.battle = null;
                busy(p, false);
            }
        if (b.wild != null) {
            b.wild.busy = false;
            b.wild.restUntil = System.currentTimeMillis() + 4000;
        }
    }

    /** A line in everybody's chat. */
    void notice(String text) {
        for (Player p : game.entityManager().players())
            p.send("chat::" + text);
    }

    private void busy(Player p, boolean on) {
        for (Player other : game.entityManager().players())
            if (other != p)
                other.send("busy:" + p.getGameID() + ":" + (on ? 1 : 0));
    }

    private static void stop(Player p) {
        p.velocity().setData(0, 0, 0);
        p.clearPath();
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\')
                b.append('\\').append(c);
            else if (c < 32)
                b.append(' ');
            else
                b.append(c);
        }
        return b.append('"').toString();
    }

    public int wildCount() { return wild.size(); }

    public void serverAction(ServerQuery q) { }
}
