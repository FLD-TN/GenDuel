package com.dex.genduel.listener;

import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.dex.genduel.GenDuelPlugin;
import com.dex.genduel.duel.DuelService;
import com.dex.genduel.duel.Match;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.PlayerInventory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Fights, deaths, quits and the arena walls for fighters and spectators. */
public final class DuelListener implements Listener {

    private final GenDuelPlugin plugin;
    /** fighters who really died (another plugin's damage): sent back on respawn */
    private final Set<UUID> diedForReal = new HashSet<>();
    private final Map<UUID, Long> boundMsg = new HashMap<>();

    public DuelListener(GenDuelPlugin plugin) {
        this.plugin = plugin;
    }

    private DuelService duels() {
        return plugin.duels();
    }

    /** The player behind a hit: causing entity, projectile shooter, owner of a tamed animal. */
    static Player attacker(EntityDamageByEntityEvent e) {
        DamageSource src = e.getDamageSource();
        if (src.getCausingEntity() instanceof Player p) return p;
        Entity d = e.getDamager();
        if (d instanceof Player p) return p;
        if (d instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        if (d instanceof Tameable t && t.getOwner() instanceof Player p) return p;
        return null;
    }

    // ------------------------------------------------------------------ damage

    /** Players of a fight hit only each other; nobody hits them from outside; nothing hurts after the end. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Player attacker = attacker(e);
        Match am = attacker == null ? null : duels().arenaOf(attacker.getUniqueId());
        if (e.getEntity() instanceof Player victim) {
            Match vm = duels().arenaOf(victim.getUniqueId());
            if (vm == null && am == null) return;
            if (vm != null && vm.state() != Match.State.FIGHT) {
                e.setCancelled(true);
                return;
            }
            if (attacker == null || attacker.equals(victim)) return;
            boolean same = vm != null && vm == am && vm.fighter(victim.getUniqueId()) && vm.fighter(attacker.getUniqueId());
            if (!same) e.setCancelled(true);
        } else if (am != null && !am.fighter(attacker.getUniqueId())) {
            // spectators touch nothing
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAnyDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Match m = duels().arenaOf(p.getUniqueId());
        if (m != null && (m.state() != Match.State.FIGHT || !m.fighter(p.getUniqueId()))) e.setCancelled(true);
    }

    /**
     * The killing blow of a fight is cancelled and counts as the death (no drops, no death screen, no kill rewards
     * or stats elsewhere). A totem in hand works as usual.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Match m = duels().fightOf(p.getUniqueId());
        if (m == null || m.state() != Match.State.FIGHT) return;
        if (e.getFinalDamage() < p.getHealth()) return;
        PlayerInventory inv = p.getInventory();
        if (inv.getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || inv.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) return;
        e.setCancelled(true);
        p.getWorld().playSound(p.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_DEATH, 1f, 1f);
        duels().lost(p, DuelService.End.KILL);
    }

    /** Died anyway (another plugin set health to 0...): keeps everything, no killer, back on respawn. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Match m = duels().fightOf(p.getUniqueId());
        if (m == null || m.state() == Match.State.COUNTDOWN) {
            if (m != null) duels().lost(p, DuelService.End.KILL);
            return;
        }
        p.setKiller(null);
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
        e.deathMessage(null);
        diedForReal.add(p.getUniqueId());
        duels().lost(p, DuelService.End.KILL);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && p.isDead()) p.spigot().respawn();
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!diedForReal.remove(p.getUniqueId())) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) duels().restoreFighter(p, true);
        });
    }

    // ------------------------------------------------------------------ join / quit

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        diedForReal.remove(e.getPlayer().getUniqueId());
        boundMsg.remove(e.getPlayer().getUniqueId());
        duels().quit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) duels().join(p);
        }, 2L);
    }

    // ------------------------------------------------------------------ arena walls

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location to = e.getTo();
        Location from = e.getFrom();
        if (to.getBlockX() == from.getBlockX() && to.getBlockY() == from.getBlockY() && to.getBlockZ() == from.getBlockZ()) {
            return;
        }
        Player p = e.getPlayer();
        Match m = duels().arenaOf(p.getUniqueId());
        if (m == null || m.arena().contains(to)) return;
        Location back = m.arena().contains(from) ? from : m.arena().clampInside(to, m.arena().spec());
        if (back == null) return;
        e.setTo(back.clone());
        boundWarn(p);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        if (duels().moving(p.getUniqueId())) return;
        Match m = duels().arenaOf(p.getUniqueId());
        if (m == null || m.arena().contains(e.getTo())) return;
        e.setCancelled(true);
        boundWarn(p);
    }

    /** Spectators look through the two fighters only (or anything else inside the arena). */
    @EventHandler(ignoreCancelled = true)
    public void onSpectate(PlayerStartSpectatingEntityEvent e) {
        Player p = e.getPlayer();
        Match m = duels().watchOf(p.getUniqueId());
        if (m == null) return;
        Entity t = e.getNewSpectatorTarget();
        boolean ok = t instanceof Player tp ? m.fighter(tp.getUniqueId()) : m.arena().contains(t.getLocation());
        if (!ok) {
            e.setCancelled(true);
            plugin.messages().send(p, "spec-target");
        }
    }

    private void boundWarn(Player p) {
        long now = System.currentTimeMillis();
        Long last = boundMsg.get(p.getUniqueId());
        if (last != null && now - last < 2000) return;
        boundMsg.put(p.getUniqueId(), now);
        plugin.messages().send(p, "spec-bound");
    }

    // ------------------------------------------------------------------ in the arena

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (duels().arenaOf(p.getUniqueId()) == null || p.hasPermission("genduel.bypass")) return;
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        if (colon >= 0) label = label.substring(colon + 1);
        List<String> allowed = plugin.getConfig().getStringList("allowed-commands");
        for (String a : allowed) if (a.equalsIgnoreCase(label)) return;
        e.setCancelled(true);
        plugin.messages().send(p, "command-blocked");
    }

    /** Things handed out of the inventory would be given back at the end too (duplicates). */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (duels().arenaOf(e.getPlayer().getUniqueId()) != null) e.setCancelled(true);
    }

    /** No trading / giving to another player from inside a fight. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractPlayer(PlayerInteractEntityEvent e) {
        if (e.getRightClicked() instanceof Player && duels().arenaOf(e.getPlayer().getUniqueId()) != null) {
            e.setCancelled(true);
        }
    }

    /**
     * Spectators stay in SPECTATOR and fighters in SURVIVAL while in the arena: world gamemode plugins (Multiverse
     * enforce, per-world modes) would put a member in survival/adventure (seen but untouchable) on entering world Duel.
     * Leaving clears the maps before the old mode comes back, so that change goes through.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        if (duels().watchOf(id) != null) {
            if (e.getNewGameMode() != GameMode.SPECTATOR) e.setCancelled(true);
            return;
        }
        Match m = duels().fightOf(id);
        if (m != null && m.state() != Match.State.COUNTDOWN && e.getNewGameMode() != GameMode.SURVIVAL) {
            e.setCancelled(true);
        }
    }
}
