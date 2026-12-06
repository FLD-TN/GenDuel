package com.dex.genduel.hook;

import com.dex.genduel.GenDuelPlugin;
import com.dex.genduel.duel.Match;
import com.dex.genduel.util.Times;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

/**
 * %genduel_in_duel% (true/false), %genduel_opponent%, %genduel_time_left% (mm:ss), %genduel_arena%,
 * %genduel_spectating% (true/false).
 */
public final class Expansion extends PlaceholderExpansion {

    private final GenDuelPlugin plugin;

    public Expansion(GenDuelPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "genduel";
    }

    @Override
    public String getAuthor() {
        return "Dex";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer p, String id) {
        if (p == null) return "";
        // read-only lookups in plain maps: fine from TAB's thread for a display value
        Match m = plugin.duels().fightOf(p.getUniqueId());
        boolean fight = m != null && m.state() == Match.State.FIGHT;
        return switch (id.toLowerCase(java.util.Locale.ROOT)) {
            case "in_duel" -> String.valueOf(fight);
            case "opponent" -> fight ? m.nameOf(m.other(p.getUniqueId())) : "";
            case "time_left" -> fight ? Times.clock(m.secondsLeft()) : "";
            case "arena" -> fight ? m.arena().name() : "";
            case "spectating" -> String.valueOf(plugin.duels().watchOf(p.getUniqueId()) != null);
            default -> null;
        };
    }
}
