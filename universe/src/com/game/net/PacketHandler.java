package com.game.net;

import com.game.Engine;
import com.game.entity.player.Player;
import com.game.map.Map;
import com.server.entity.ServerConnection;

/**
 * Reads what clients send. Every message is {@code game::<length>::<payload>}
 * and the payload is one of:
 *
 * <pre>
 * join:&lt;user&gt;&amp;&lt;pass&gt;        log in (user "guest" needs no password)
 * key:&lt;left|right|up|down&gt;   start moving
 * keyup:&lt;direction&gt;          stop moving
 * walk:&lt;x&gt;,&lt;y&gt;              walk to that tile, around anything in the way (click or tap to walk)
 * request:map;&lt;slot&gt;;&lt;x&gt;;&lt;y&gt; ask for the map section containing tile (x, y)
 * chat:&lt;text&gt;                say something to everyone
 * mon:...                    ByteMon: battles, catching, challenges (see Mons.java)
 * logoutgame                 leave
 * </pre>
 */
public class PacketHandler {

    public static final int MAX_CHAT = 120;
    /** How far away a click-to-walk target may be, in tiles. The screen shows 7 in each direction. */
    public static final int WALK_RANGE = 12;
    private final Engine game;

    public PacketHandler(Engine e) {
        game = e;
    }

    public void handleNetworkPacket(ServerConnection c, int len, String raw) {
        String[] parts = raw.split("::", 3);
        if (parts.length != 3 || !parts[0].equals("game"))
            return;
        String s = parts[2];

        if (s.startsWith("join:")) {
            String body = s.substring(5);
            int amp = body.indexOf('&');
            String user = amp >= 0 ? body.substring(0, amp) : body;
            String pass = amp >= 0 ? body.substring(amp + 1) : "";
            game.controller().attemptLogin(c, user.trim(), pass);
            return;
        }

        synchronized (game.lock) {
            Player p = game.entityManager().getPlayerForConnection(c);
            if (p == null) // everything else needs a logged-in player
                return;
            if (s.equals("logoutgame")) {
                game.controller().leave(p, true);
            } else if (s.startsWith("mon:")) {
                game.mons().handle(p, s.substring(4));
            } else if (p.battle != null && (s.startsWith("walk:") || s.startsWith("key:"))) {
                // no walking away from a battle
            } else if (s.startsWith("walk:")) {
                String[] xy = s.substring(5).split(",");
                if (xy.length != 2)
                    return;
                try {
                    int x = Integer.parseInt(xy[0].trim()), y = Integer.parseInt(xy[1].trim());
                    // only somewhere the player can see: no pathfinding across the whole world
                    if (Math.abs(x - p.getX()) > WALK_RANGE || Math.abs(y - p.getY()) > WALK_RANGE)
                        return;
                    p.velocity().setData(0, 0, 0);
                    p.setPath(game.map().path(p.getX(), p.getY(), x, y, WALK_RANGE + 4));
                } catch (NumberFormatException e) { /* not a walk we understand */ }
            } else if (s.startsWith("key:")) {
                move(p, s.substring(4), 1);
            } else if (s.startsWith("keyup:")) {
                move(p, s.substring(6), 0);
            } else if (s.startsWith("request:map;")) {
                String[] d = s.substring(8).split(";");
                if (d.length != 4)
                    return;
                try {
                    int slot = Integer.parseInt(d[1]), x = Integer.parseInt(d[2]), y = Integer.parseInt(d[3]);
                    // only hand out sections near the player who is asking
                    if (x < 0 || y < 0 || Math.abs(x - p.getX()) > 3 * Map.SECTION || Math.abs(y - p.getY()) > 3 * Map.SECTION)
                        return;
                    game.map().mapDump(c, slot, Map.mapcode(x / Map.SECTION, y / Map.SECTION));
                } catch (NumberFormatException e) { /* not a map request we understand */ }
            } else if (s.startsWith("chat:")) {
                String text = s.substring(5).replaceAll("[\\p{Cntrl}]", " ").trim();
                if (text.isEmpty() || !p.mayChat())
                    return;
                if (text.length() > MAX_CHAT)
                    text = text.substring(0, MAX_CHAT);
                String line = "chat:" + p.getUsername() + ":" + text;
                for (Player other : game.entityManager().players())
                    other.send(line);
            }
        }
    }

    private void move(Player p, String dir, int on) {
        if (on == 1)
            p.clearPath(); // a key press takes over from a click-to-walk
        switch (dir) {
            case "right": if (on == 1 || p.velocity().x() > 0) p.velocity().setX(on); break;
            case "left":  if (on == 1 || p.velocity().x() < 0) p.velocity().setX(-on); break;
            case "down":  if (on == 1 || p.velocity().y() > 0) p.velocity().setY(on); break;
            case "up":    if (on == 1 || p.velocity().y() < 0) p.velocity().setY(-on); break;
            default:
        }
    }
}
