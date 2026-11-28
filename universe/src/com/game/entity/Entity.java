package com.game.entity;

import com.game.Engine;
import com.game.map.Map;

/**
 * Anything that exists in the world at a position. Each tick an entity moves
 * by its velocity, one axis at a time, if the tile it would enter is inside
 * the world and can be walked on.
 */
public abstract class Entity {

    private int gameID = -1;
    private final Vector pos = new Vector();
    private final Vector vel = new Vector();
    private boolean noclip;
    private boolean needsUpdate;
    private boolean isPlayer;

    public void tickEntity() {
        if (!vel.isZero()) {
            int nx = pos.x() + vel.x(), ny = pos.y() + vel.y();
            // try each axis on its own, so walking diagonally into a shoreline slides along it
            if (vel.x() != 0 && canEnter(nx, pos.y())) {
                pos.setX(nx);
                needsUpdate = true;
            }
            if (vel.y() != 0 && canEnter(pos.x(), ny)) {
                pos.setY(ny);
                needsUpdate = true;
            }
        }
        tick();
    }

    private boolean canEnter(int x, int y) {
        if (noclip)
            return true;
        if (!Map.inBounds(x, y))
            return false;
        return Map.walkable(Engine.get().map().tileAt(x, y));
    }

    /** Per-tick behaviour after movement. */
    public abstract void tick();

    public void setGameID(int id) { gameID = id; }
    public int getGameID() { return gameID; }
    public void setCoordinates(int x, int y, int z) { pos.setData(x, y, z); }
    public int getX() { return pos.x(); }
    public int getY() { return pos.y(); }
    public int getZ() { return pos.z(); }
    public Vector position() { return pos; }
    public Vector velocity() { return vel; }
    public boolean noclip() { return noclip; }
    public void setnoclip(boolean c) { noclip = c; }
    public void setUpdateRequired(boolean b) { needsUpdate = b; }
    public boolean updateRequired() { return needsUpdate; }
    public boolean isPlayer() { return isPlayer; }
    public void setIsPlayer(boolean b) { isPlayer = b; }

    @Override
    public String toString() { return "Entity " + gameID + " at " + pos; }
}
