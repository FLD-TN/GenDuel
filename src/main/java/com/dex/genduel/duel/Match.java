package com.dex.genduel.duel;

import com.dex.genduel.arena.Arena;
import net.kyori.adventure.bossbar.BossBar;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** One duel: countdown, fight, then a short end before everyone goes back. */
public final class Match {

    public enum State { COUNTDOWN, FIGHT, ENDED }

    final String id;
    final Arena arena;
    final UUID a;
    final UUID b;
    final String nameA;
    final String nameB;
    State state = State.COUNTDOWN;
    int countdown;
    long fightStart;
    long fightEnd;
    final Set<UUID> spectators = new LinkedHashSet<>();
    BossBar bar;

    Match(String id, Arena arena, UUID a, String nameA, UUID b, String nameB) {
        this.id = id;
        this.arena = arena;
        this.a = a;
        this.b = b;
        this.nameA = nameA;
        this.nameB = nameB;
    }

    public Arena arena() {
        return arena;
    }

    public State state() {
        return state;
    }

    public boolean fighter(UUID id) {
        return a.equals(id) || b.equals(id);
    }

    public UUID other(UUID id) {
        return a.equals(id) ? b : a;
    }

    public String nameOf(UUID id) {
        return a.equals(id) ? nameA : nameB;
    }

    public String id() {
        return id;
    }

    public String nameA() {
        return nameA;
    }

    public String nameB() {
        return nameB;
    }

    /** Seconds left of the fight (0 before / after). */
    public long secondsLeft() {
        if (state != State.FIGHT) return 0;
        return Math.max(0, (fightEnd - System.currentTimeMillis() + 999) / 1000);
    }
}
