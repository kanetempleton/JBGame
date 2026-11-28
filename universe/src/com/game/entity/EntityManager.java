package com.game.entity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import com.game.entity.player.Player;
import com.server.entity.ServerConnection;

/**
 * The set of entities in the world. Everything here is called with the
 * engine's lock held.
 */
public class EntityManager {

    public static final int MAX_ENTITIES = 2000;

    private final Entity[] entities = new Entity[MAX_ENTITIES];
    private final HashMap<ServerConnection, Player> connectedPlayers = new HashMap<>();
    private int numEntities;

    /** Add an entity, giving it the lowest free id. Returns false if the world is full. */
    public boolean add(Entity e) {
        for (int i = 0; i < MAX_ENTITIES; i++) {
            if (entities[i] == null) {
                entities[i] = e;
                e.setGameID(i);
                numEntities++;
                return true;
            }
        }
        return false;
    }

    public void remove(Entity e) {
        int id = e.getGameID();
        if (id >= 0 && id < MAX_ENTITIES && entities[id] == e) {
            entities[id] = null;
            numEntities--;
        }
    }

    public boolean addPlayer(Player p) {
        if (!add(p))
            return false;
        connectedPlayers.put(p.getConnection(), p);
        return true;
    }

    public void removePlayer(Player p) {
        connectedPlayers.remove(p.getConnection());
        remove(p);
    }

    public Entity get(int gameID) {
        return gameID >= 0 && gameID < MAX_ENTITIES ? entities[gameID] : null;
    }

    public Player getPlayerForConnection(ServerConnection c) { return connectedPlayers.get(c); }

    public Player getPlayerByName(String name) {
        for (Player p : connectedPlayers.values())
            if (p.getUsername().equalsIgnoreCase(name))
                return p;
        return null;
    }

    public List<Player> players() { return new ArrayList<>(connectedPlayers.values()); }
    public int numPlayers() { return connectedPlayers.size(); }
    public int numEntities() { return numEntities; }

    public void tick() {
        for (int i = 0; i < MAX_ENTITIES; i++)
            if (entities[i] != null)
                entities[i].tickEntity();
    }
}
