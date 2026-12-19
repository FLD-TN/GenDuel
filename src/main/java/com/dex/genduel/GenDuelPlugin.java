package com.dex.genduel;

import com.dex.genduel.arena.Arenas;
import com.dex.genduel.command.AdminCommand;
import com.dex.genduel.command.DuelCommand;
import com.dex.genduel.config.Messages;
import com.dex.genduel.config.Yaml;
import com.dex.genduel.duel.DuelService;
import com.dex.genduel.listener.DuelListener;
import com.dex.genduel.listener.WorldProtect;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class GenDuelPlugin extends JavaPlugin {

    private Messages messages;
    private Arenas arenas;
    private DuelService duels;
    private com.dex.genduel.listener.ItemGuard itemGuard;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        loadWorld();
        messages = new Messages(Yaml.load(this, "messages.yml"));
        arenas = new Arenas(this);
        arenas.load();
        duels = new DuelService(this);
        duels.start();
        Bukkit.getPluginManager().registerEvents(new DuelListener(this), this);
        Bukkit.getPluginManager().registerEvents(new WorldProtect(this), this);
        itemGuard = new com.dex.genduel.listener.ItemGuard(this);
        Bukkit.getPluginManager().registerEvents(itemGuard, this);
        DuelCommand dc = new DuelCommand(this);
        Objects.requireNonNull(getCommand("duel")).setExecutor(dc);
        Objects.requireNonNull(getCommand("duel")).setTabCompleter(dc);
        AdminCommand ac = new AdminCommand(this);
        Objects.requireNonNull(getCommand("genduel")).setExecutor(ac);
        Objects.requireNonNull(getCommand("genduel")).setTabCompleter(ac);
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                new com.dex.genduel.hook.Expansion(this).register();
            } catch (LinkageError e) {
                getLogger().warning("PlaceholderAPI hook failed: " + e);
            }
        }
        // a reload while players stood in an arena (crash files): give it back now
        for (Player p : Bukkit.getOnlinePlayers()) duels.join(p);
        long ready = arenas.all().stream().filter(a -> a.enabled() && a.ready()).count();
        getLogger().info(ready + "/" + arenas.all().size() + " khu đấu sẵn sàng");
    }

    @Override
    public void onDisable() {
        if (duels != null) duels.shutdown();
    }

    /** The arena world (folder in the server root), loaded if no other plugin did. */
    private void loadWorld() {
        String name = getConfig().getString("world", "Duel");
        if (name == null || name.isBlank() || Bukkit.getWorld(name) != null) return;
        File folder = new File(Bukkit.getWorldContainer(), name);
        if (!new File(folder, "level.dat").exists()) {
            getLogger().warning("World " + name + " không có trong thư mục server: chép map Duel vào rồi khởi động lại");
            return;
        }
        World w = new WorldCreator(name).createWorld();
        if (w != null) getLogger().info("Đã load world " + name);
    }

    public void reloadAll() {
        reloadConfig();
        if (itemGuard != null) itemGuard.reload();
        loadWorld();
        messages = new Messages(Yaml.load(this, "messages.yml"));
        arenas.load();
    }

    public Messages messages() {
        return messages;
    }

    public Arenas arenas() {
        return arenas;
    }

    public DuelService duels() {
        return duels;
    }

    public String arenaWorld() {
        return getConfig().getString("world", "Duel");
    }

    // ------------------------------------------------------------------ data/data.yml

    private File dataFile() {
        return new File(getDataFolder(), "data/data.yml");
    }

    public Collection<UUID> dataIds(String key) {
        List<UUID> out = new ArrayList<>();
        for (String s : YamlConfiguration.loadConfiguration(dataFile()).getStringList(key)) {
            try {
                out.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return out;
    }

    public void saveDataIds(String key, Collection<UUID> ids) {
        File f = dataFile();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        y.set(key, ids.stream().map(UUID::toString).toList());
        f.getParentFile().mkdirs();
        try {
            y.save(f);
        } catch (IOException e) {
            getLogger().warning("Cannot save data.yml: " + e.getMessage());
        }
    }
}
