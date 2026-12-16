package com.akipvp.uhc.api.event;

import com.akipvp.uhc.api.UhcGame;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/** Fired when every team has been scattered and the game clock starts. */
public final class UhcGameStartEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UhcGame game;

    public UhcGameStartEvent(UhcGame game) { this.game = game; }

    public UhcGame game() { return game; }

    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
