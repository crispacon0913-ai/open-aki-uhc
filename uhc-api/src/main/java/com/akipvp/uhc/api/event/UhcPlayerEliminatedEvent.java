package com.akipvp.uhc.api.event;

import com.akipvp.uhc.api.UhcGame;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Fired when a player stops being alive in the game. Use it for stats (deaths, kills) or rewards. */
public final class UhcPlayerEliminatedEvent extends Event {

    public enum Cause {
        /** Died in game. */
        DEATH,
        /** Left the server during combat. */
        COMBAT_LOG,
        /** Disconnected and did not come back in time. */
        DISCONNECT_TIMEOUT,
        /** Used the leave command or left the game world. */
        LEFT
    }

    private static final HandlerList HANDLERS = new HandlerList();
    private final UhcGame game;
    private final UUID victim;
    private final UUID killer;
    private final Cause cause;

    public UhcPlayerEliminatedEvent(UhcGame game, UUID victim, @Nullable UUID killer, Cause cause) {
        this.game = game;
        this.victim = victim;
        this.killer = killer;
        this.cause = cause;
    }

    public UhcGame game() { return game; }
    public UUID victim() { return victim; }
    /** Player credited with the kill (also for falls or lava shortly after a hit), or null. */
    public @Nullable UUID killer() { return killer; }
    public Cause cause() { return cause; }

    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
