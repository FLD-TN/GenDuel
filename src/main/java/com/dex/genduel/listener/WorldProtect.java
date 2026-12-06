package com.dex.genduel.listener;

import com.dex.genduel.GenDuelPlugin;
import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.EnumSet;
import java.util.Set;

/**
 * GenCore-style guard of the duel world, on top of whatever region plugin the server uses: no building, breaking,
 * containers / doors / buttons, trampling, explosions or fire changing blocks, natural mobs, dropping or picking up.
 * {@code genduel.build} skips it (staff fixing the map). Each part can be turned off in config.yml protect.*.
 */
public final class WorldProtect implements Listener {

    private static final Set<CreatureSpawnEvent.SpawnReason> ALLOWED_SPAWNS = EnumSet.of(
            CreatureSpawnEvent.SpawnReason.CUSTOM, CreatureSpawnEvent.SpawnReason.COMMAND,
            CreatureSpawnEvent.SpawnReason.DEFAULT);

    private final GenDuelPlugin plugin;

    public WorldProtect(GenDuelPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean on(String part) {
        return plugin.getConfig().getBoolean("protect." + part, true);
    }

    private boolean guarded(World w) {
        return w != null && w.getName().equalsIgnoreCase(plugin.arenaWorld());
    }

    /** In the duel world and not staff with genduel.build. */
    private boolean deny(Player p, World w, String part) {
        return guarded(w) && on(part) && (p == null || !p.hasPermission("genduel.build"));
    }

    private void cancel(Cancellable c) {
        c.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (deny(e.getPlayer(), e.getBlock().getWorld(), "block-break")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (deny(e.getPlayer(), e.getBlock().getWorld(), "block-place")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (deny(e.getPlayer(), e.getBlock().getWorld(), "buckets")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucket(PlayerBucketFillEvent e) {
        if (deny(e.getPlayer(), e.getBlock().getWorld(), "buckets")) cancel(e);
    }

    /** Using a block (chest, door, lever...) and trampling; using the item in hand (food, pearls, potions) stays. */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        if (e.getAction() == Action.PHYSICAL) {
            if (deny(e.getPlayer(), b.getWorld(), "physical")) {
                e.setUseInteractedBlock(Event.Result.DENY);
                e.setCancelled(true);
            }
            return;
        }
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && b.getType().isInteractable()
                && deny(e.getPlayer(), b.getWorld(), "interact")) {
            e.setUseInteractedBlock(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent e) {
        Entity t = e.getRightClicked();
        if ((t instanceof Hanging || t instanceof ArmorStand) && deny(e.getPlayer(), t.getWorld(), "interact")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (deny(e.getPlayer(), e.getRightClicked().getWorld(), "interact")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFrame(PlayerItemFrameChangeEvent e) {
        if (deny(e.getPlayer(), e.getItemFrame().getWorld(), "interact")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakEvent e) {
        if (!guarded(e.getEntity().getWorld()) || !on("interact")) return;
        Player p = e instanceof org.bukkit.event.hanging.HangingBreakByEntityEvent be && be.getRemover() instanceof Player rp
                ? rp : null;
        if (p == null || !p.hasPermission("genduel.build")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        if (deny(e.getPlayer(), e.getEntity().getWorld(), "block-place")) cancel(e);
    }

    /** Hitting item frames / armor stands. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDecorHit(EntityDamageByEntityEvent e) {
        Entity t = e.getEntity();
        if (!(t instanceof Hanging || t instanceof ArmorStand)) return;
        Player p = DuelListener.attacker(e);
        if (deny(p, t.getWorld(), "interact")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (guarded(e.getLocation().getWorld()) && on("explosions")) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent e) {
        if (guarded(e.getBlock().getWorld()) && on("explosions")) e.blockList().clear();
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (guarded(e.getBlock().getWorld()) && on("fire")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (!guarded(e.getBlock().getWorld()) || !on("fire")) return;
        Player p = e.getPlayer();
        if (p == null || !p.hasPermission("genduel.build")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        if (guarded(e.getBlock().getWorld()) && on("fire")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFade(BlockFadeEvent e) {
        // grass / farmland / ice changing under the fight
        if (guarded(e.getBlock().getWorld()) && on("physical")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLeaves(LeavesDecayEvent e) {
        if (guarded(e.getBlock().getWorld()) && on("fire")) cancel(e);
    }

    /** Endermen, falling blocks, wither, trampling mobs. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent e) {
        if (!guarded(e.getBlock().getWorld()) || !on("block-break")) return;
        if (e.getEntity() instanceof Player p && p.hasPermission("genduel.build")) return;
        cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (guarded(e.getLocation().getWorld()) && on("mob-spawn") && !ALLOWED_SPAWNS.contains(e.getSpawnReason())) {
            cancel(e);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (deny(e.getPlayer(), e.getPlayer().getWorld(), "item-drop")) cancel(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        Player p = e.getEntity() instanceof Player pl ? pl : null;
        if (!guarded(e.getEntity().getWorld()) || !on("item-pickup")) return;
        if (p == null || !p.hasPermission("genduel.build")) cancel(e);
    }
}
