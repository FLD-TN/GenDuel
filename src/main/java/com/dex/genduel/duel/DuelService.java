package com.dex.genduel.duel;

import com.dex.genduel.GenDuelPlugin;
import com.dex.genduel.arena.Arena;
import com.dex.genduel.config.Messages;
import com.dex.genduel.util.Text;
import com.dex.genduel.util.Times;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Invites, matches and spectators. A fighter's level, health, food and effects (not the inventory) are saved when they enter
 * the arena and given back as they were when they leave it (dying costs nothing); cooldowns of other plugins (pets,
 * items, GenCombat) are not touched. Metadata {@value #META} (match id) marks fighters: GenCombat / GenClans let two
 * players of the same match hit each other and skip combat-log punishment, kill stats skip it.
 */
public final class DuelService {

    public static final String META = "genpvp-duel";

    public enum End { KILL, QUIT, SURRENDER, TIME, ADMIN }

    private final GenDuelPlugin plugin;
    /** target -> (sender -> expires at ms) */
    private final Map<UUID, Map<UUID, Long>> invites = new HashMap<>();
    private final Map<String, Match> matches = new LinkedHashMap<>();
    private final Map<UUID, Match> fighting = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Match> watching = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Snapshot> saved = new HashMap<>();
    /** players being teleported by this plugin (the teleport guard lets them through) */
    private final Set<UUID> moving = new HashSet<>();
    private final Set<UUID> invitesOff = new HashSet<>();
    private BukkitTask ticker;
    private int nextId = 1;

    public DuelService(GenDuelPlugin plugin) {
        this.plugin = plugin;
        invitesOff.addAll(plugin.dataIds("invites-off"));
    }

    private Messages msg() {
        return plugin.messages();
    }

    public File restoreFolder() {
        return new File(plugin.getDataFolder(), "data/restore");
    }

    public void start() {
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    // ------------------------------------------------------------------ queries

    public Match fightOf(UUID id) {
        return fighting.get(id);
    }

    public Match watchOf(UUID id) {
        return watching.get(id);
    }

    /** In a match (any state) or spectating. */
    public boolean busy(UUID id) {
        return fighting.containsKey(id) || watching.containsKey(id);
    }

    /** In an arena right now: fighting / ending, or spectating (the guards apply). */
    public Match arenaOf(UUID id) {
        Match m = fighting.get(id);
        if (m != null && m.state != Match.State.COUNTDOWN) return m;
        return watching.get(id);
    }

    public boolean moving(UUID id) {
        return moving.contains(id);
    }

    public boolean arenaBusy(Arena a) {
        for (Match m : matches.values()) if (m.arena == a) return true;
        return false;
    }

    public Iterable<Match> matches() {
        return new ArrayList<>(matches.values());
    }

    /** Spectating on (config spectate, off by default since 06/12/2026). */
    public boolean spectateOn() {
        return plugin.getConfig().getBoolean("spectate", false);
    }

    public boolean invitesOff(UUID id) {
        return invitesOff.contains(id);
    }

    private int cfg(String path, int def) {
        return plugin.getConfig().getInt(path, def);
    }

    // ------------------------------------------------------------------ invites

    public void invite(Player from, Player to) {
        if (from.equals(to)) {
            msg().send(from, "invite-self");
            return;
        }
        if (busy(from.getUniqueId())) {
            msg().send(from, "self-busy");
            return;
        }
        if (busy(to.getUniqueId())) {
            msg().send(from, "other-busy", "player", to.getName());
            return;
        }
        if (invitesOff.contains(to.getUniqueId()) && !from.hasPermission("genduel.admin")) {
            msg().send(from, "invite-off", "player", to.getName());
            return;
        }
        int secs = Math.max(10, cfg("invite-expire-seconds", 300));
        String time = Times.words(secs);
        Map<UUID, Long> mine = invites.computeIfAbsent(to.getUniqueId(), k -> new LinkedHashMap<>());
        boolean again = mine.containsKey(from.getUniqueId());
        mine.put(from.getUniqueId(), System.currentTimeMillis() + secs * 1000L);
        msg().send(from, again ? "invite-again" : "invite-sent", "player", to.getName(), "time", time);
        msg().send(to, "invite-received", "player", from.getName(), "time", time);
        Component buttons = Component.text("  ")
                .append(msg().button("invite-accept-button", "invite-accept-hover", "/duel accept " + from.getName(),
                        "player", from.getName()))
                .append(Component.text("  "))
                .append(msg().button("invite-deny-button", "invite-deny-hover", "/duel deny " + from.getName(),
                        "player", from.getName()));
        to.sendMessage(buttons);
        to.playSound(to.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.4f);
    }

    /** The sender of a live invite to {@code me} with this name, or null. */
    private UUID inviteFrom(Player me, String name) {
        Map<UUID, Long> mine = invites.get(me.getUniqueId());
        if (mine == null) return null;
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Long> e : mine.entrySet()) {
            if (e.getValue() < now) continue;
            String n = Bukkit.getOfflinePlayer(e.getKey()).getName();
            if (n != null && n.equalsIgnoreCase(name)) return e.getKey();
        }
        return null;
    }

    public List<String> inviterNames(Player me) {
        List<String> out = new ArrayList<>();
        Map<UUID, Long> mine = invites.get(me.getUniqueId());
        if (mine == null) return out;
        for (UUID u : mine.keySet()) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) out.add(p.getName());
        }
        return out;
    }

    public void accept(Player me, String name) {
        UUID from = inviteFrom(me, name);
        if (from == null) {
            msg().send(me, "invite-none", "player", name);
            return;
        }
        Player other = Bukkit.getPlayer(from);
        if (other == null) {
            msg().send(me, "other-offline", "player", name);
            return;
        }
        if (busy(me.getUniqueId())) {
            msg().send(me, "self-busy");
            return;
        }
        if (busy(from)) {
            msg().send(me, "other-busy", "player", other.getName());
            return;
        }
        if (me.isDead() || other.isDead()) {
            msg().send(me, "self-dead");
            return;
        }
        long c = Combat.secondsLeft(me);
        if (c > 0) {
            msg().send(me, "self-combat", "seconds", c);
            return;
        }
        if (Combat.secondsLeft(other) > 0) {
            msg().send(me, "other-combat", "player", other.getName());
            return;
        }
        Arena arena = plugin.arenas().pick(a -> !arenaBusy(a));
        if (arena == null) {
            // owner 06/12/2026: no queue - the invite stays, accept again later
            msg().send(me, "no-arena");
            msg().send(other, "no-arena");
            return;
        }
        clearInvites(me.getUniqueId());
        clearInvites(from);
        Match m = new Match("d" + (nextId++), arena, other.getUniqueId(), other.getName(), me.getUniqueId(), me.getName());
        m.countdown = Math.max(0, cfg("countdown-seconds", 10));
        matches.put(m.id, m);
        fighting.put(m.a, m);
        fighting.put(m.b, m);
        if (plugin.getConfig().getBoolean("bossbar", true)) {
            m.bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
            me.showBossBar(m.bar);
            other.showBossBar(m.bar);
        }
        for (Player p : List.of(other, me)) {
            msg().send(p, "countdown-start", "player", m.nameOf(m.other(p.getUniqueId())), "seconds", m.countdown,
                    "arena", arena.name());
        }
        countdownStep(m);
    }

    private void clearInvites(UUID id) {
        invites.remove(id);
        for (Map<UUID, Long> mine : invites.values()) mine.remove(id);
    }

    public void deny(Player me, String name) {
        UUID from = inviteFrom(me, name);
        if (from == null) {
            msg().send(me, "invite-none", "player", name);
            return;
        }
        invites.get(me.getUniqueId()).remove(from);
        msg().send(me, "invite-denied", "player", name);
        Player other = Bukkit.getPlayer(from);
        if (other != null) msg().send(other, "invite-denied-other", "player", me.getName());
    }

    public void cancel(Player me, Player target) {
        Map<UUID, Long> theirs = invites.get(target.getUniqueId());
        if (theirs == null || theirs.remove(me.getUniqueId()) == null) {
            msg().send(me, "invite-none-sent", "player", target.getName());
            return;
        }
        msg().send(me, "invite-cancelled", "player", target.getName());
        msg().send(target, "invite-cancelled-other", "player", me.getName());
    }

    public void toggle(Player me) {
        if (!invitesOff.remove(me.getUniqueId())) {
            invitesOff.add(me.getUniqueId());
            msg().send(me, "toggle-off");
        } else {
            msg().send(me, "toggle-on");
        }
        plugin.saveDataIds("invites-off", invitesOff);
    }

    // ------------------------------------------------------------------ ticking

    private void tick() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, Map<UUID, Long>>> it = invites.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Map<UUID, Long>> e = it.next();
            Player to = Bukkit.getPlayer(e.getKey());
            for (Iterator<Map.Entry<UUID, Long>> i2 = e.getValue().entrySet().iterator(); i2.hasNext(); ) {
                Map.Entry<UUID, Long> inv = i2.next();
                if (inv.getValue() > now) continue;
                i2.remove();
                Player from = Bukkit.getPlayer(inv.getKey());
                if (from != null && to != null) msg().send(from, "invite-expired", "player", to.getName());
                if (to != null && from != null) msg().send(to, "invite-expired-other", "player", from.getName());
            }
            if (e.getValue().isEmpty()) it.remove();
        }
        for (Match m : new ArrayList<>(matches.values())) {
            if (m.state == Match.State.COUNTDOWN) {
                m.countdown--;
                countdownStep(m);
            } else if (m.state == Match.State.FIGHT) {
                if (now >= m.fightEnd) end(m, null, End.TIME);
                else updateBar(m);
            }
        }
    }

    private void countdownStep(Match m) {
        Player a = Bukkit.getPlayer(m.a);
        Player b = Bukkit.getPlayer(m.b);
        if (a == null || b == null) {
            cancelCountdown(m, "cancel-reason-quit", a == null ? m.nameA : m.nameB);
            return;
        }
        for (Player p : List.of(a, b)) {
            if (p.isDead()) {
                cancelCountdown(m, "cancel-reason-dead", p.getName());
                return;
            }
            if (Combat.secondsLeft(p) > 0) {
                cancelCountdown(m, "cancel-reason-combat", p.getName());
                return;
            }
        }
        if (m.countdown <= 0) {
            begin(m, a, b);
            return;
        }
        if (m.bar != null) {
            m.bar.name(Text.component(msg().raw("bossbar-countdown", "seconds", m.countdown)));
            m.bar.progress(Math.max(0f, Math.min(1f, m.countdown / (float) Math.max(1, cfg("countdown-seconds", 10)))));
        }
        for (Player p : List.of(a, b)) {
            msg().title(p, "countdown-title", "seconds", m.countdown, "player", m.nameOf(m.other(p.getUniqueId())));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
        }
    }

    /** A countdown that cannot go on: nobody moved yet, nothing to give back. */
    public void cancelCountdown(Match m, String reasonKey, String who) {
        if (m.state != Match.State.COUNTDOWN) return;
        m.state = Match.State.ENDED;
        String reason = msg().raw(reasonKey, "player", who);
        for (UUID u : List.of(m.a, m.b)) {
            fighting.remove(u);
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            if (m.bar != null) p.hideBossBar(m.bar);
            msg().send(p, "countdown-cancel", "reason", reason);
        }
        matches.remove(m.id);
    }

    private void begin(Match m, Player a, Player b) {
        Arena arena = m.arena;
        Location s1 = arena.spawn1();
        Location s2 = arena.spawn2();
        if (!arena.ready() || s1 == null || s2 == null) {
            cancelCountdown(m, "cancel-reason-admin", "");
            return;
        }
        for (Player p : List.of(a, b)) {
            // closed first: the item on the cursor goes back into the inventory before it is saved
            p.closeInventory();
            if (p.isInsideVehicle()) p.leaveVehicle();
            Snapshot s = Snapshot.fighter(p);
            saved.put(p.getUniqueId(), s);
            s.save(restoreFolder(), p.getUniqueId());
            p.setMetadata(META, new FixedMetadataValue(plugin, m.id));
        }
        teleport(a, s1);
        teleport(b, s2);
        for (Player p : List.of(a, b)) {
            if (p.getGameMode() != GameMode.SURVIVAL) p.setGameMode(GameMode.SURVIVAL);
            AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
            p.setHealth(max == null ? 20 : max.getValue());
            p.setFoodLevel(20);
            p.setSaturation(5f);
            p.setFireTicks(0);
            p.setFallDistance(0);
        }
        m.state = Match.State.FIGHT;
        m.fightStart = System.currentTimeMillis();
        int max = Math.max(30, cfg("max-duration-seconds", 900));
        m.fightEnd = m.fightStart + max * 1000L;
        if (m.bar != null) m.bar.color(BossBar.Color.RED);
        updateBar(m);
        for (Player p : List.of(a, b)) {
            String opp = m.nameOf(m.other(p.getUniqueId()));
            msg().send(p, "fight-start", "player", opp, "time", Times.words(max));
            msg().title(p, "fight-start-title", "player", opp);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1.2f);
        }
        if (plugin.getConfig().getBoolean("broadcast.start", true)) {
            Component line = msg().line("broadcast-start", "player1", m.nameA, "player2", m.nameB, "arena", arena.name());
            if (spectateOn()) {
                line = line.append(Component.text(" "))
                        .append(msg().button("broadcast-spec-button", "broadcast-spec-hover", "/duel spec " + m.nameA,
                                "player1", m.nameA, "player2", m.nameB));
            }
            Bukkit.broadcast(line);
            String hint = spectateOn() ? msg().raw("broadcast-spec-hint") : "";
            if (!hint.isEmpty()) Bukkit.broadcast(Text.component(hint));
        }
    }

    private void updateBar(Match m) {
        if (m.bar == null) return;
        long left = m.secondsLeft();
        m.bar.name(Text.component(msg().raw("bossbar", "player1", m.nameA, "player2", m.nameB, "left", Times.clock(left))));
        long total = Math.max(1, (m.fightEnd - m.fightStart) / 1000);
        m.bar.progress(Math.max(0f, Math.min(1f, left / (float) total)));
    }

    private void teleport(Player p, Location to) {
        moving.add(p.getUniqueId());
        try {
            p.teleport(to);
        } finally {
            moving.remove(p.getUniqueId());
        }
    }

    // ------------------------------------------------------------------ ending

    /**
     * Ends a fight. {@code winner} null = draw (time) or admin stop. The loser of a kill goes back at once (the death
     * is faked: nothing drops); the winner and the spectators follow after end-return-delay-seconds.
     */
    public void end(Match m, UUID winner, End how) {
        if (m.state != Match.State.FIGHT) return;
        m.state = Match.State.ENDED;
        long secs = (System.currentTimeMillis() - m.fightStart) / 1000;
        String time = Times.words(secs);
        UUID loser = winner == null ? null : m.other(winner);
        boolean bc = plugin.getConfig().getBoolean("broadcast.end", true);
        if (how == End.ADMIN) {
            for (UUID u : List.of(m.a, m.b)) {
                Player p = Bukkit.getPlayer(u);
                if (p != null) msg().send(p, "admin-stopped");
            }
            finish(m);
            return;
        }
        if (winner == null) {
            if (bc) broadcast("broadcast-draw", "player1", m.nameA, "player2", m.nameB, "time", time);
            for (UUID u : List.of(m.a, m.b)) {
                Player p = Bukkit.getPlayer(u);
                if (p != null) msg().title(p, "draw-title");
            }
        } else {
            String w = m.nameOf(winner);
            String l = m.nameOf(loser);
            String key = switch (how) {
                case QUIT -> "broadcast-win-quit";
                case SURRENDER -> "broadcast-win-surrender";
                default -> "broadcast-win";
            };
            if (bc) broadcast(key, "winner", w, "loser", l,
                    "time", time, "arena", m.arena.name());
            Player wp = Bukkit.getPlayer(winner);
            if (wp != null) {
                msg().title(wp, "win-title", "player", l);
                wp.playSound(wp.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
            }
            Player lp = Bukkit.getPlayer(loser);
            if (lp != null && (how == End.KILL || how == End.SURRENDER)) {
                msg().title(lp, how == End.SURRENDER ? "surrender-title" : "lose-title", "player", w);
                // out of the damage event first
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (lp.isOnline() && !lp.isDead()) restoreFighter(lp, true);
                });
            }
        }
        int delay = Math.max(0, cfg("end-return-delay-seconds", 3));
        if (delay == 0) finish(m);
        else Bukkit.getScheduler().runTaskLater(plugin, () -> finish(m), delay * 20L);
    }

    private void broadcast(String key, Object... kv) {
        String s = msg().raw(key, kv);
        if (!s.isEmpty()) Bukkit.broadcast(Text.component(msg().prefix() + s));
    }

    /** Everyone still in the arena goes back; the match is gone. */
    private void finish(Match m) {
        if (!matches.containsKey(m.id)) return;
        // spectators first: one looking through a fighter's eyes must not be carried along
        for (UUID u : new ArrayList<>(m.spectators)) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) leaveSpec(p, false);
        }
        for (UUID u : List.of(m.a, m.b)) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && !p.isDead() && fighting.get(u) == m) restoreFighter(p, true);
        }
        matches.remove(m.id);
        for (UUID u : List.of(m.a, m.b)) if (fighting.get(u) == m && Bukkit.getPlayer(u) == null) fighting.remove(u);
    }

    /** Gives a fighter back what they had and where they stood (quit, kill, end). */
    public void restoreFighter(Player p, boolean message) {
        UUID id = p.getUniqueId();
        Match m = fighting.remove(id);
        if (m != null) {
            if (m.bar != null) p.hideBossBar(m.bar);
            for (UUID u : m.spectators) {
                Player sp = Bukkit.getPlayer(u);
                if (sp != null && p.equals(sp.getSpectatorTarget())) sp.setSpectatorTarget(null);
            }
        }
        p.removeMetadata(META, plugin);
        Combat.untag(p);
        Snapshot s = saved.remove(id);
        if (s == null) s = Snapshot.load(restoreFolder(), id);
        if (s != null) {
            moving.add(id);
            try {
                s.restore(p);
            } finally {
                moving.remove(id);
            }
            Snapshot.delete(restoreFolder(), id);
            if (message) msg().send(p, "returned");
        }
    }

    /** A fighter is out (faked death / real death / quit): the other one wins. */
    public void lost(Player p, End how) {
        Match m = fighting.get(p.getUniqueId());
        if (m == null) return;
        if (m.state == Match.State.COUNTDOWN) {
            cancelCountdown(m, how == End.QUIT ? "cancel-reason-quit" : "cancel-reason-dead", p.getName());
            return;
        }
        if (m.state == Match.State.FIGHT) end(m, m.other(p.getUniqueId()), how);
    }

    /** /duel surrender: the fight is lost (nothing is taken); during the countdown the match is called off. */
    public void surrender(Player p) {
        Match m = fighting.get(p.getUniqueId());
        if (m == null || m.state == Match.State.ENDED) {
            msg().send(p, "surrender-none");
            return;
        }
        if (m.state == Match.State.COUNTDOWN) {
            cancelCountdown(m, "cancel-reason-surrender", p.getName());
            return;
        }
        msg().send(p, "surrender-done", "player", m.nameOf(m.other(p.getUniqueId())));
        end(m, m.other(p.getUniqueId()), End.SURRENDER);
    }

    public void stop(Match m) {
        if (m.state == Match.State.COUNTDOWN) cancelCountdown(m, "cancel-reason-admin", "");
        else if (m.state == Match.State.FIGHT) end(m, null, End.ADMIN);
        else finish(m);
    }

    /**
     * Plugin off (stop / restart / plugman): a running fight ends as a draw and everyone goes back now, so nobody is
     * left in the arena or in spectator mode. A crash skips this: the restore files do it on the next join.
     */
    public void shutdown() {
        if (ticker != null) ticker.cancel();
        boolean bc = plugin.getConfig().getBoolean("broadcast.end", true);
        for (Match m : new ArrayList<>(matches.values())) {
            if (m.state == Match.State.COUNTDOWN) {
                cancelCountdown(m, "cancel-reason-stop", "");
                continue;
            }
            if (m.state == Match.State.FIGHT) {
                String time = Times.words((System.currentTimeMillis() - m.fightStart) / 1000);
                if (bc) broadcast("broadcast-draw-stop", "player1", m.nameA, "player2", m.nameB, "time", time);
                for (UUID u : List.of(m.a, m.b)) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null) msg().title(p, "draw-title");
                }
            }
            m.state = Match.State.ENDED;
            finish(m);
        }
        // a loser restored next tick never got that tick: give it back now
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (fighting.containsKey(p.getUniqueId()) && !p.isDead()) restoreFighter(p, false);
            if (watching.containsKey(p.getUniqueId())) leaveSpec(p, false);
        }
    }

    /** Server going down: a fighter kicked now did not run away. */
    private boolean stopping() {
        try {
            return Bukkit.isStopping();
        } catch (NoSuchMethodError e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ spectators

    public void spec(Player me, Player target) {
        if (!spectateOn()) {
            msg().send(me, "spec-disabled");
            return;
        }
        Match m = fighting.get(target.getUniqueId());
        if (m == null || m.state != Match.State.FIGHT) {
            msg().send(me, "spec-none", "player", target.getName());
            return;
        }
        if (fighting.containsKey(me.getUniqueId())) {
            msg().send(me, "self-busy");
            return;
        }
        long c = Combat.secondsLeft(me);
        if (c > 0) {
            msg().send(me, "self-combat", "seconds", c);
            return;
        }
        if (me.isDead()) {
            msg().send(me, "self-dead");
            return;
        }
        Location to = m.arena.spec();
        if (to == null) {
            msg().send(me, "spec-none", "player", target.getName());
            return;
        }
        Match was = watching.get(me.getUniqueId());
        if (was != null) {
            // switching matches: keep the first saved place
            was.spectators.remove(me.getUniqueId());
            if (was.bar != null) me.hideBossBar(was.bar);
        } else {
            Snapshot s = Snapshot.spectator(me);
            saved.put(me.getUniqueId(), s);
            s.save(restoreFolder(), me.getUniqueId());
        }
        watching.put(me.getUniqueId(), m);
        m.spectators.add(me.getUniqueId());
        if (me.isInsideVehicle()) me.leaveVehicle();
        me.closeInventory();
        teleport(me, to);
        me.setGameMode(GameMode.SPECTATOR);
        // world gamemode plugins (Multiverse...) set the mode a tick after a world change: set it again
        for (long t : new long[]{1L, 5L, 20L}) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (watching.get(me.getUniqueId()) == m && me.isOnline() && me.getGameMode() != GameMode.SPECTATOR) {
                    me.setGameMode(GameMode.SPECTATOR);
                }
            }, t);
        }
        if (m.bar != null) me.showBossBar(m.bar);
        msg().send(me, "spec-joined", "player1", m.nameA, "player2", m.nameB);
    }

    public void leaveSpec(Player me, boolean message) {
        Match m = watching.remove(me.getUniqueId());
        if (m == null) {
            if (message) msg().send(me, "spec-not");
            return;
        }
        m.spectators.remove(me.getUniqueId());
        if (m.bar != null) me.hideBossBar(m.bar);
        if (me.getSpectatorTarget() != null) me.setSpectatorTarget(null);
        Snapshot s = saved.remove(me.getUniqueId());
        if (s == null) s = Snapshot.load(restoreFolder(), me.getUniqueId());
        moving.add(me.getUniqueId());
        try {
            if (s != null) s.restore(me);
            else me.setGameMode(GameMode.SURVIVAL);
        } finally {
            moving.remove(me.getUniqueId());
        }
        Snapshot.delete(restoreFolder(), me.getUniqueId());
        if (message) msg().send(me, "spec-left");
    }

    // ------------------------------------------------------------------ join / quit

    public void quit(Player p) {
        UUID id = p.getUniqueId();
        if (watching.containsKey(id)) {
            leaveSpec(p, false);
            return;
        }
        Match m = fighting.get(id);
        if (m == null) return;
        if (m.state == Match.State.COUNTDOWN) {
            cancelCountdown(m, "cancel-reason-quit", p.getName());
            return;
        }
        if (m.state == Match.State.FIGHT) {
            if (stopping()) shutdown(m);
            else end(m, m.other(id), End.QUIT);
        }
        if (p.isDead()) {
            // died for real and left on the death screen: the restore file gives everything back on the next join
            fighting.remove(id);
            saved.remove(id);
            p.removeMetadata(META, plugin);
            if (m.bar != null) p.hideBossBar(m.bar);
            return;
        }
        // gone now: back to where they stood with their things, before the player file is written
        restoreFighter(p, false);
    }

    /** One fight ends as a draw because the server stops (players kicked before the plugin is disabled). */
    private void shutdown(Match m) {
        if (m.state != Match.State.FIGHT) return;
        m.state = Match.State.ENDED;
        if (plugin.getConfig().getBoolean("broadcast.end", true)) {
            broadcast("broadcast-draw-stop", "player1", m.nameA, "player2", m.nameB,
                    "time", Times.words((System.currentTimeMillis() - m.fightStart) / 1000));
        }
        finish(m);
    }

    /** A restore file left by a crash / stop: give it back. */
    public void join(Player p) {
        UUID id = p.getUniqueId();
        if (busy(id)) return;
        if (!new File(restoreFolder(), id + ".yml").exists()) {
            unstick(p);
            return;
        }
        Snapshot s = Snapshot.load(restoreFolder(), id);
        if (s == null) return;
        moving.add(id);
        try {
            s.restore(p);
        } finally {
            moving.remove(id);
        }
        p.removeMetadata(META, plugin);
        Snapshot.delete(restoreFolder(), id);
        msg().send(p, "restored-join");
    }

    /**
     * Last guard: someone joining in the arena world in spectator mode with nothing to give back (file lost) is not
     * left there - survival, at the main world's spawn. Staff with genduel.bypass are left alone.
     */
    private void unstick(Player p) {
        String world = plugin.getConfig().getString("world", "Duel");
        if (!p.getWorld().getName().equalsIgnoreCase(world) || p.getGameMode() != GameMode.SPECTATOR
                || p.hasPermission("genduel.bypass")) return;
        moving.add(p.getUniqueId());
        try {
            p.teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
        } finally {
            moving.remove(p.getUniqueId());
        }
        p.setGameMode(GameMode.SURVIVAL);
        msg().send(p, "restored-join");
    }
}
