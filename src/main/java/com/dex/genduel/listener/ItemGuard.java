package com.dex.genduel.listener;

import com.dex.genduel.GenDuelPlugin;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Items that give something lasting (rank / title / trim / kit phiếu, lootboxes, crate keys, offline tokens...) cannot
 * be used by a player in an arena: the inventory is given back at the end of the duel, so a used phiếu would come back
 * (owner 19/12/2026). Golden apples, potions, buffs, bùa... stay usable and come back too.
 * <p>
 * Which items: config {@code blocked-items} / {@code allowed-items}, entries on the item's data container:
 * {@code plugin:key} (has the key), {@code plugin:key=value} (string value), {@code plugin:*} (any key of the plugin).
 * <p>
 * The phiếu plugins handle the right click whatever the cancel state (they ignore {@code ignoreCancelled}), so
 * cancelling is not enough: for the handlers in between the held stack is emptied (at LOWEST) and put back at
 * MONITOR of the same event. The clone put back is only used when the slot really became empty, never twice.
 */
public final class ItemGuard implements Listener {

    private record Rule(NamespacedKey key, String namespace, String value) {

        static Rule parse(String raw) {
            String s = raw.trim();
            if (s.isEmpty()) return null;
            String value = null;
            int eq = s.indexOf('=');
            if (eq >= 0) {
                value = s.substring(eq + 1).trim();
                s = s.substring(0, eq).trim();
            }
            s = s.toLowerCase(Locale.ROOT);
            int colon = s.indexOf(':');
            if (colon <= 0) return null;
            String ns = s.substring(0, colon);
            String k = s.substring(colon + 1);
            if (k.equals("*")) return new Rule(null, ns, null);
            NamespacedKey key = NamespacedKey.fromString(s);
            return key == null ? null : new Rule(key, ns, value);
        }

        boolean matches(PersistentDataContainer pdc) {
            if (key == null) {
                for (NamespacedKey k : pdc.getKeys()) if (k.getNamespace().equals(namespace)) return true;
                return false;
            }
            if (!pdc.has(key)) return false;
            if (value == null) return true;
            String v = pdc.has(key, PersistentDataType.STRING) ? pdc.get(key, PersistentDataType.STRING) : null;
            return v != null && v.equalsIgnoreCase(value);
        }
    }

    private record Held(int slot, ItemStack copy) {
    }

    private final GenDuelPlugin plugin;
    private final Map<UUID, Held> held = new HashMap<>();
    private final Map<UUID, Long> warned = new HashMap<>();
    private List<Rule> blocked = List.of();
    private List<Rule> allowed = List.of();

    public ItemGuard(GenDuelPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        blocked = rules("blocked-items");
        allowed = rules("allowed-items");
    }

    private List<Rule> rules(String path) {
        List<Rule> out = new ArrayList<>();
        for (String s : plugin.getConfig().getStringList(path)) {
            Rule r = Rule.parse(s);
            if (r == null) plugin.getLogger().warning("Bad entry in " + path + ": '" + s + "'");
            else out.add(r);
        }
        return out;
    }

    /** True when the item may not be used in an arena. */
    public boolean blocked(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (pdc.isEmpty()) return false;
        for (Rule r : allowed) if (r.matches(pdc)) return false;
        for (Rule r : blocked) if (r.matches(pdc)) return true;
        return false;
    }

    private boolean guarded(Player p) {
        return plugin.duels().arenaOf(p.getUniqueId()) != null && !p.hasPermission("genduel.bypass");
    }

    private void warn(Player p, String key) {
        long now = System.currentTimeMillis();
        Long last = warned.get(p.getUniqueId());
        if (last != null && now - last < 1000) return;
        warned.put(p.getUniqueId(), now);
        plugin.messages().send(p, key);
    }

    // ------------------------------------------------------------------ right click

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent e) {
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        ItemStack item = e.getItem();
        if (e.getHand() == null || !blocked(item) || !guarded(p)) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setUseInteractedBlock(Event.Result.DENY);
        e.setCancelled(true);
        warn(p, "item-blocked");
        int slot = e.getHand() == EquipmentSlot.OFF_HAND ? 40 : p.getInventory().getHeldItemSlot();
        Held h = new Held(slot, item.clone());
        // other plugins read event.getItem() even when cancelled: they see an empty hand until MONITOR
        item.setAmount(0);
        held.put(p.getUniqueId(), h);
        // safety net if MONITOR never runs (it always does, unless a plugin throws in between)
        Bukkit.getScheduler().runTask(plugin, () -> giveBack(p));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onUseDone(PlayerInteractEvent e) {
        giveBack(e.getPlayer());
    }

    private void giveBack(Player p) {
        Held h = held.remove(p.getUniqueId());
        if (h == null) return;
        PlayerInventory inv = p.getInventory();
        ItemStack now = inv.getItem(h.slot());
        if (now == null || now.getType().isAir()) {
            inv.setItem(h.slot(), h.copy());
        } else if (!now.isSimilar(h.copy())) {
            // the slot was filled by something else meanwhile: the phiếu goes elsewhere, never lost
            for (ItemStack left : inv.addItem(h.copy()).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        // same item still there (the event held a copy, not the stack itself): nothing was taken, nothing to add
        p.updateInventory();
    }

    // ------------------------------------------------------------------ eating / drinking a blocked item

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        if (!blocked(e.getItem()) || !guarded(e.getPlayer())) return;
        e.setCancelled(true);
        warn(e.getPlayer(), "item-blocked");
    }

    // ------------------------------------------------------------------ menus

    /**
     * No menu opens in an arena (shop, sell, vault, pet menus, quick-action key...): whatever is sold, sent or taken
     * there would be undone by the inventory coming back. Commands are already limited by allowed-commands.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p) || !plugin.getConfig().getBoolean("block-menus", true)) return;
        InventoryType t = e.getInventory().getType();
        if (t == InventoryType.PLAYER || t == InventoryType.CRAFTING) return;
        if (!guarded(p)) return;
        e.setCancelled(true);
        warn(p, "menu-blocked");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        warned.remove(e.getPlayer().getUniqueId());
    }
}
