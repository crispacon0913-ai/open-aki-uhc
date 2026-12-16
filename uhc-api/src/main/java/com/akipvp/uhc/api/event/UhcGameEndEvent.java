package com.akipvp.uhc.api.event;

import com.akipvp.uhc.api.UhcGame;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fired once when a game ends. {@link #winners()} is empty when nobody won (everybody died or the game was
 * cancelled). Good place to save wins/losses or give rewards.
 */
public final class UhcGameEndEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UhcGame game;
    private final int winningTeam;
    private final List<UUID> winners;
    private final List<UUID> participants;
    private final Map<UUID, Integer> kills;
    private final boolean cancelled;

    public UhcGameEndEvent(UhcGame game, int winningTeam, List<UUID> winners, List<UUID> participants,
                           Map<UUID, Integer> kills, boolean cancelled) {
        this.game = game;
        this.winningTeam = winningTeam;
        this.winners = List.copyOf(winners);
        this.participants = List.copyOf(participants);
        this.kills = Map.copyOf(kills);
        this.cancelled = cancelled;
    }

    public UhcGame game() { return game; }
    /** Winning team number, or -1. */
    public int winningTeam() { return winningTeam; }
    /** Every member of the winning team (alive or not). */
    public List<UUID> winners() { return winners; }
    /** Everyone who played. */
    public List<UUID> participants() { return participants; }
    public Map<UUID, Integer> kills() { return kills; }
    /** True when a host or admin cancelled the game. */
    public boolean wasCancelled() { return cancelled; }

    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
