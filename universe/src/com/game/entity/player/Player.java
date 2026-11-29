package com.game.entity.player;

import java.util.ArrayList;
import java.util.List;

import com.game.entity.Entity;
import com.game.mon.Battle;
import com.game.mon.ByteMon;
import com.game.mon.Species;
import com.server.entity.ServerConnection;

/** A connected player: an entity with a name and the socket it is played through. */
public class Player extends Entity {

    public static final int START_X = 110;
    public static final int START_Y = 815;
    public static final int START_Z = 0;

    private final String username;
    private final ServerConnection connection;
    private final boolean guest;
    private long lastChat;

    /** The ByteMon this player owns. The first is their BitChu, which can never be lost. */
    public final List<ByteMon> mons = new ArrayList<>();
    /** The battle they are in, or null. */
    public Battle battle;
    /** Who has challenged them to a battle and is waiting for an answer, or null. */
    public Player challenger;
    public long challengeExpires;

    public Player(ServerConnection c, String name, boolean guest) {
        setIsPlayer(true);
        connection = c;
        username = name;
        this.guest = guest;
        mons.add(new ByteMon(ByteMon.BITCHU_ID, Species.BITCHU));
        setCoordinates(START_X, START_Y, START_Z);
    }

    @Override
    public void tick() { }

    public void send(String message) { connection.sendMessage(message); }
    public String getUsername() { return username; }
    public ServerConnection getConnection() { return connection; }
    /** Guests are not saved to the database. */
    public boolean isGuest() { return guest; }

    /** True if this player may send a chat line now (one per 700 ms). */
    public boolean mayChat() {
        long now = System.currentTimeMillis();
        if (now - lastChat < 700)
            return false;
        lastChat = now;
        return true;
    }

    /** Their ByteMon with this id, or null. */
    public ByteMon mon(long id) {
        for (ByteMon m : mons)
            if (m.id == id)
                return m;
        return null;
    }

    public String coords() { return getX() + "," + getY() + "," + getZ(); }
}
