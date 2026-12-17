package com.dex.genduel.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;

/**
 * A config file: the server's copy over the bundled one (a line missing on the server = the jar's default, so a jar
 * update needs no file edits).
 */
public final class Yaml {

    private final YamlConfiguration file;
    private final YamlConfiguration bundled;

    private Yaml(YamlConfiguration file, YamlConfiguration bundled) {
        this.file = file;
        this.bundled = bundled;
    }

    public static Yaml load(JavaPlugin plugin, String name) {
        File f = new File(plugin.getDataFolder(), name);
        if (!f.exists() && plugin.getResource(name) != null) plugin.saveResource(name, false);
        YamlConfiguration bundled = new YamlConfiguration();
        try (InputStream in = plugin.getResource(name)) {
            if (in != null) bundled.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "Bundled " + name + " is broken", e);
        }
        YamlConfiguration own = new YamlConfiguration();
        if (f.exists()) {
            try {
                own.load(f);
            } catch (IOException | InvalidConfigurationException e) {
                plugin.getLogger().log(Level.SEVERE, name + " is broken (YAML error), using the defaults: "
                        + e.getMessage());
                own = new YamlConfiguration();
            }
        }
        dropOldText(own, plugin.getResource("old-text/" + name));
        return new Yaml(own, bundled);
    }

    /**
     * The jar's {@code old-text/<file>}: texts a release replaced. A server line still holding one of them is cleared
     * in memory so the jar's new text applies; lines changed by hand stay.
     */
    static void dropOldText(YamlConfiguration own, InputStream old) {
        if (old == null) return;
        YamlConfiguration o = new YamlConfiguration();
        try (InputStream in = old) {
            o.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            return;
        }
        for (String ok : o.getKeys(true)) {
            if (o.isConfigurationSection(ok)) continue;
            // 'key@2', 'key@3'...: one more old text of the same key (a key replaced in two releases)
            String k = ok.replaceFirst("@\\d+$", "");
            if (!own.isSet(k)) continue;
            Object now = own.get(k);
            Object was = o.get(ok);
            boolean same = now instanceof java.util.List<?> l && was instanceof java.util.List<?> w
                    ? l.stream().map(String::valueOf).toList().equals(w.stream().map(String::valueOf).toList())
                    : String.valueOf(now).equals(String.valueOf(was));
            if (same) own.set(k, null);
        }
    }

    /** An empty file with no defaults (tests, sections built in code). */
    public static Yaml of(YamlConfiguration file) {
        return new Yaml(file, new YamlConfiguration());
    }

    private Object raw(String path) {
        if (file.contains(path, true)) return file.get(path);
        return bundled.get(path);
    }

    public boolean has(String path) {
        return file.contains(path, true) || bundled.contains(path, true);
    }

    public String str(String path, String def) {
        Object o = raw(path);
        return o == null || o instanceof ConfigurationSection ? def : String.valueOf(o);
    }

    public int num(String path, int def) {
        Object o = raw(path);
        if (o instanceof Number n) return n.intValue();
        if (o != null) {
            try {
                return Integer.parseInt(String.valueOf(o).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    public double dbl(String path, double def) {
        Object o = raw(path);
        if (o instanceof Number n) return n.doubleValue();
        return def;
    }

    public boolean bool(String path, boolean def) {
        Object o = raw(path);
        if (o instanceof Boolean b) return b;
        if (o != null) return Boolean.parseBoolean(String.valueOf(o));
        return def;
    }

    public List<String> list(String path) {
        Object o = raw(path);
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            for (Object x : l) out.add(String.valueOf(x));
        } else if (o != null && !(o instanceof ConfigurationSection)) {
            out.add(String.valueOf(o));
        }
        return out;
    }

    /** Keys of a section: the server's when it has the section, else the bundled one's. */
    public Set<String> keys(String path) {
        ConfigurationSection s = file.isConfigurationSection(path) ? file.getConfigurationSection(path)
                : bundled.getConfigurationSection(path);
        return s == null ? Set.of() : s.getKeys(false);
    }
}
