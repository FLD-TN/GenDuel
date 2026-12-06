package com.dex.genduel.arena;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/** arenas.yml: the duel areas (shipped pre-scanned from the Duel map), edited with /genduel arena. */
public final class Arenas {

    private final JavaPlugin plugin;
    private final Map<String, Arena> arenas = new LinkedHashMap<>();

    public Arenas(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    private File file() {
        return new File(plugin.getDataFolder(), "arenas.yml");
    }

    public void load() {
        if (!file().exists()) plugin.saveResource("arenas.yml", false);
        arenas.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file());
        ConfigurationSection root = y.getConfigurationSection("arenas");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            Arena a = new Arena(id.toLowerCase(Locale.ROOT));
            a.name = s.getString("name", id);
            a.world = s.getString("world", plugin.getConfig().getString("world", "Duel"));
            a.enabled = s.getBoolean("enabled", true);
            a.min = ints(s.getDoubleList("min"));
            a.max = ints(s.getDoubleList("max"));
            if (a.min != null && a.max != null) sort(a.min, a.max);
            a.spawn1 = point(s.getDoubleList("spawn1"));
            a.spawn2 = point(s.getDoubleList("spawn2"));
            a.spec = point(s.getDoubleList("spec"));
            arenas.put(a.id, a);
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of(
                "GenDuel - khu đấu. Mỗi khu = 1 trận. Sửa bằng /genduel arena ... trong game.",
                "min / max: 2 góc vùng khu (block). spawn1 / spawn2 / spec: x y z yaw pitch"));
        for (Arena a : arenas.values()) {
            String p = "arenas." + a.id + ".";
            y.set(p + "name", a.name);
            y.set(p + "world", a.world);
            y.set(p + "enabled", a.enabled);
            if (a.min != null) y.set(p + "min", List.of(a.min[0], a.min[1], a.min[2]));
            if (a.max != null) y.set(p + "max", List.of(a.max[0], a.max[1], a.max[2]));
            if (a.spawn1 != null) y.set(p + "spawn1", list(a.spawn1));
            if (a.spawn2 != null) y.set(p + "spawn2", list(a.spawn2));
            if (a.spec != null) y.set(p + "spec", list(a.spec));
        }
        try {
            y.save(file());
        } catch (IOException e) {
            plugin.getLogger().warning("Cannot save arenas.yml: " + e.getMessage());
        }
    }

    private static int[] ints(List<Double> l) {
        if (l == null || l.size() < 3) return null;
        return new int[]{(int) Math.floor(l.get(0)), (int) Math.floor(l.get(1)), (int) Math.floor(l.get(2))};
    }

    private static double[] point(List<Double> l) {
        if (l == null || l.size() < 3) return null;
        return new double[]{l.get(0), l.get(1), l.get(2), l.size() > 3 ? l.get(3) : 0, l.size() > 4 ? l.get(4) : 0};
    }

    private static List<Double> list(double[] d) {
        List<Double> out = new ArrayList<>();
        for (double v : d) out.add(Math.round(v * 100) / 100.0);
        return out;
    }

    private static void sort(int[] a, int[] b) {
        for (int i = 0; i < 3; i++) {
            if (a[i] > b[i]) {
                int t = a[i];
                a[i] = b[i];
                b[i] = t;
            }
        }
    }

    public Collection<Arena> all() {
        return arenas.values();
    }

    public Arena get(String id) {
        return id == null ? null : arenas.get(id.toLowerCase(Locale.ROOT));
    }

    /** First enabled, ready arena the test accepts (free). */
    public Arena pick(Predicate<Arena> free) {
        for (Arena a : arenas.values()) {
            if (a.enabled && a.ready() && free.test(a)) return a;
        }
        return null;
    }

    /** The arena whose box holds this location. */
    public Arena at(Location l) {
        for (Arena a : arenas.values()) {
            if (a.contains(l)) return a;
        }
        return null;
    }

    // ------------------------------------------------------------------ editing

    public Arena create(String id, String world) {
        Arena a = new Arena(id.toLowerCase(Locale.ROOT));
        a.world = world;
        arenas.put(a.id, a);
        save();
        return a;
    }

    public void delete(Arena a) {
        arenas.remove(a.id);
        save();
    }

    public void setCorner(Arena a, boolean first, Location l) {
        int[] c = {l.getBlockX(), l.getBlockY(), l.getBlockZ()};
        a.world = l.getWorld().getName();
        // the other corner as the admin set it (min / max are sorted copies)
        int[] other = first ? (a.pos2 != null ? a.pos2 : a.max) : (a.pos1 != null ? a.pos1 : a.min);
        if (first) a.pos1 = c;
        else a.pos2 = c;
        if (other == null) {
            a.min = c.clone();
            a.max = c.clone();
        } else {
            a.min = c.clone();
            a.max = other.clone();
            sort(a.min, a.max);
        }
        save();
    }

    public void setPoint(Arena a, String which, Location l) {
        double[] d = {l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()};
        a.world = l.getWorld().getName();
        switch (which) {
            case "spawn1" -> a.spawn1 = d;
            case "spawn2" -> a.spawn2 = d;
            default -> a.spec = d;
        }
        save();
    }

    public void setEnabled(Arena a, boolean on) {
        a.enabled = on;
        save();
    }

    public void rename(Arena a, String name) {
        a.name = name;
        save();
    }
}
