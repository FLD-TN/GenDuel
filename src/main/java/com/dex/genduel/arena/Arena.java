package com.dex.genduel.arena;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * A duel area: a box (blocks min..max, both included) nobody in its match may leave, two fighter spawns and a
 * spectator spawn. One match at a time.
 */
public final class Arena {

    final String id;
    String name;
    String world;
    boolean enabled = true;
    int[] min;
    int[] max;
    /** corners as set with pos1 / pos2 this session (not saved) */
    int[] pos1;
    int[] pos2;
    double[] spawn1;
    double[] spawn2;
    double[] spec;

    Arena(String id) {
        this.id = id;
        this.name = id;
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public boolean enabled() {
        return enabled;
    }

    public String worldName() {
        return world;
    }

    public World world() {
        return world == null ? null : Bukkit.getWorld(world);
    }

    /** Ready to host a match: world loaded, box and all three points set. */
    public boolean ready() {
        return world() != null && min != null && max != null && spawn1 != null && spawn2 != null && spec != null;
    }

    public String missing() {
        if (world() == null) return "world " + world + " chưa load";
        if (min == null || max == null) return "chưa có pos1 / pos2";
        if (spawn1 == null || spawn2 == null) return "chưa có spawn1 / spawn2";
        if (spec == null) return "chưa có spec";
        return "";
    }

    public Location spawn1() {
        return loc(spawn1);
    }

    public Location spawn2() {
        return loc(spawn2);
    }

    public Location spec() {
        return loc(spec);
    }

    private Location loc(double[] d) {
        World w = world();
        if (w == null || d == null) return null;
        return new Location(w, d[0], d[1], d[2], (float) d[3], (float) d[4]);
    }

    /** Inside the box (block coordinates, both corners included). */
    public boolean contains(Location l) {
        if (l == null || l.getWorld() == null || min == null || max == null) return false;
        if (!l.getWorld().getName().equals(world)) return false;
        double x = l.getX(), y = l.getY(), z = l.getZ();
        return x >= min[0] && x < max[0] + 1 && y >= min[1] - 1 && y < max[1] + 1 && z >= min[2] && z < max[2] + 1;
    }

    /** Where to put back someone who stepped out: the nearest point inside, else the spectator spawn. */
    public Location clampInside(Location l, Location fallback) {
        if (l == null || min == null || max == null || l.getWorld() == null || !l.getWorld().getName().equals(world)) {
            return fallback;
        }
        Location c = l.clone();
        c.setX(Math.max(min[0] + 0.5, Math.min(max[0] + 0.5, c.getX())));
        c.setY(Math.max(min[1], Math.min(max[1], c.getY())));
        c.setZ(Math.max(min[2] + 0.5, Math.min(max[2] + 0.5, c.getZ())));
        return c;
    }
}
