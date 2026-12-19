package com.dex.genduel.duel;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Where a player stood and what they had before a duel (fighter: everything; spectator: place + game mode only).
 * The inventory is given back too (owner 19/12/2026, undoes 0.1.4): golden apples, potions, buffs, bùa used in the
 * fight come back. Items that give something lasting (vouchers, rank / title / kit phiếu...) cannot be used in a duel
 * at all ({@link com.dex.genduel.listener.ItemGuard}), so nothing is duplicated.
 * Saved to data/restore/<uuid>.yml at once, so a crash / stop mid-duel still gives it back on the next join.
 */
public final class Snapshot {

    final boolean full;
    final String world;
    final double x, y, z;
    final float yaw, pitch;
    final GameMode mode;
    ItemStack[] contents;
    int level;
    float exp;
    double health;
    int food;
    float saturation;
    int fire;
    List<PotionEffect> effects = new ArrayList<>();

    private Snapshot(boolean full, Location l, GameMode mode) {
        this(full, l.getWorld() == null ? "" : l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(),
                l.getPitch(), mode);
    }

    private Snapshot(boolean full, String world, double x, double y, double z, float yaw, float pitch, GameMode mode) {
        this.full = full;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
        this.mode = mode;
    }

    public static Snapshot fighter(Player p) {
        Snapshot s = new Snapshot(true, p.getLocation(), p.getGameMode());
        ItemStack[] c = p.getInventory().getContents();
        s.contents = new ItemStack[c.length];
        for (int i = 0; i < c.length; i++) s.contents[i] = c[i] == null ? null : c[i].clone();
        s.level = p.getLevel();
        s.exp = p.getExp();
        s.health = p.getHealth();
        s.food = p.getFoodLevel();
        s.saturation = p.getSaturation();
        s.fire = Math.max(0, p.getFireTicks());
        s.effects = new ArrayList<>(p.getActivePotionEffects());
        return s;
    }

    public static Snapshot spectator(Player p) {
        return new Snapshot(false, p.getLocation(), p.getGameMode() == GameMode.SPECTATOR ? GameMode.SURVIVAL : p.getGameMode());
    }

    public Location location() {
        World w = Bukkit.getWorld(world);
        if (w == null) w = Bukkit.getWorlds().get(0);
        return new Location(w, x, y, z, yaw, pitch);
    }

    /** Puts the player back: state first, then the place. */
    public void restore(Player p) {
        // contents == null: file of 0.1.4 (inventory not saved) - leave the inventory as it is, never wipe it
        if (full && contents != null) {
            p.getInventory().clear();
            ItemStack[] c = new ItemStack[p.getInventory().getSize()];
            for (int i = 0; i < c.length && i < contents.length; i++) c[i] = contents[i];
            p.getInventory().setContents(c);
            p.setItemOnCursor(null);
            p.updateInventory();
        }
        if (full) {
            p.setLevel(level);
            p.setExp(exp);
            for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
            for (PotionEffect e : effects) p.addPotionEffect(e);
            AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
            double cap = max == null ? 20 : max.getValue();
            p.setHealth(Math.max(1, Math.min(cap, health)));
            p.setFoodLevel(food);
            p.setSaturation(saturation);
            p.setFireTicks(fire);
        }
        p.setFallDistance(0);
        p.teleport(location());
        if (p.getGameMode() != mode) p.setGameMode(mode);
        p.setFallDistance(0);
    }

    // ------------------------------------------------------------------ file

    public void save(File folder, UUID id) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("full", full);
        y.set("world", world);
        y.set("x", x);
        y.set("y", this.y);
        y.set("z", z);
        y.set("yaw", (double) yaw);
        y.set("pitch", (double) pitch);
        y.set("mode", mode.name());
        if (full && contents != null) {
            List<String> items = new ArrayList<>();
            for (ItemStack it : contents) {
                items.add(it == null || it.getType().isAir() ? "" : Base64.getEncoder().encodeToString(it.serializeAsBytes()));
            }
            y.set("items", items);
        }
        if (full) {
            y.set("level", level);
            y.set("exp", (double) exp);
            y.set("health", health);
            y.set("food", food);
            y.set("saturation", (double) saturation);
            y.set("fire", fire);
            y.set("effects", effects);
        }
        folder.mkdirs();
        try {
            y.save(new File(folder, id + ".yml"));
        } catch (IOException e) {
            Bukkit.getLogger().warning("[GenDuel] Cannot save restore file of " + id + ": " + e.getMessage());
        }
    }

    public static Snapshot load(File folder, UUID id) {
        File f = new File(folder, id + ".yml");
        if (!f.exists()) return null;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        GameMode mode;
        try {
            mode = GameMode.valueOf(y.getString("mode", "SURVIVAL"));
        } catch (IllegalArgumentException e) {
            mode = GameMode.SURVIVAL;
        }
        // world gone: location() falls back to the main world
        Snapshot s = new Snapshot(y.getBoolean("full"), y.getString("world", ""), y.getDouble("x"), y.getDouble("y"),
                y.getDouble("z"), (float) y.getDouble("yaw"), (float) y.getDouble("pitch"), mode);
        // no 'items' = file written by 0.1.4: contents stays null, restore does not touch the inventory
        if (s.full && y.isSet("items")) {
            List<String> items = y.getStringList("items");
            s.contents = new ItemStack[items.size()];
            for (int i = 0; i < items.size(); i++) {
                String b = items.get(i);
                if (b == null || b.isEmpty()) continue;
                try {
                    s.contents[i] = ItemStack.deserializeBytes(Base64.getDecoder().decode(b));
                } catch (RuntimeException e) {
                    Bukkit.getLogger().warning("[GenDuel] Broken item " + i + " in restore file of " + id);
                }
            }
        }
        if (s.full) {
            s.level = y.getInt("level");
            s.exp = (float) y.getDouble("exp");
            s.health = y.getDouble("health", 20);
            s.food = y.getInt("food", 20);
            s.saturation = (float) y.getDouble("saturation", 5);
            s.fire = y.getInt("fire");
            List<?> eff = y.getList("effects", List.of());
            for (Object o : eff) if (o instanceof PotionEffect e) s.effects.add(e);
        }
        return s;
    }

    public static void delete(File folder, UUID id) {
        File f = new File(folder, id + ".yml");
        if (f.exists() && !f.delete()) f.deleteOnExit();
    }

    public static Collection<UUID> pending(File folder) {
        List<UUID> out = new ArrayList<>();
        File[] files = folder.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return out;
        for (File f : files) {
            try {
                out.add(UUID.fromString(f.getName().substring(0, f.getName().length() - 4)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return out;
    }
}
