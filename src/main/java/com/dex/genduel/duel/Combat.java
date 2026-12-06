package com.dex.genduel.duel;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * GenCombat, asked through GenCore's GenMenuApi (both optional): whether a player is in combat, and clearing the tag
 * two duel players gave each other when the match ends.
 */
public final class Combat {

    private Combat() {
    }

    /** Seconds of combat left, 0 = not in combat (or no combat plugin). */
    public static long secondsLeft(Player p) {
        if (!Bukkit.getPluginManager().isPluginEnabled("GenCore")) return 0;
        try {
            var cp = com.dex.gencore.api.GenMenuApi.combatProvider();
            if (cp == null || !cp.inCombat(p)) return 0;
            return Math.max(1, cp.secondsLeft(p));
        } catch (LinkageError | RuntimeException e) {
            return 0;
        }
    }

    /** Ends the combat tag (GenCombat's /gencombat untag): the duel's hits must not follow them back. */
    public static void untag(Player p) {
        if (!Bukkit.getPluginManager().isPluginEnabled("GenCombat") || secondsLeft(p) <= 0) return;
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "gencombat untag " + p.getName());
    }
}
