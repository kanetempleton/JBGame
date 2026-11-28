package com.game.entity;

/** An integer (x, y, z) triple: a position or a velocity, in tiles. */
public class Vector {

    private int x, y, z;

    public Vector() { }

    public Vector(int x, int y, int z) {
        setData(x, y, z);
    }

    public void setData(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public void add(Vector v) {
        x += v.x;
        y += v.y;
        z += v.z;
    }

    public Vector duplicate() { return new Vector(x, y, z); }
    public boolean equals(Vector v) { return v != null && x == v.x && y == v.y && z == v.z; }
    public boolean isZero() { return x == 0 && y == 0 && z == 0; }
    public int x() { return x; }
    public int y() { return y; }
    public int z() { return z; }
    public void setX(int v) { x = v; }
    public void setY(int v) { y = v; }
    public void setZ(int v) { z = v; }

    @Override
    public String toString() { return x + "," + y + "," + z; }
}
