package com.akipvp.uhc.api.event;

import com.akipvp.uhc.api.GamePhase;
import com.akipvp.uhc.api.UhcGame;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/** Fired every time the game moves to another phase. */
public final class UhcPhaseChangeEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UhcGame game;
    private final GamePhase from, to;

    public UhcPhaseChangeEvent(UhcGame game, GamePhase from, GamePhase to) {
        this.game = game;
        this.from = from;
        this.to = to;
    }

    public UhcGame game() { return game; }
    public GamePhase from() { return from; }
    public GamePhase to() { return to; }

    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
