package com.akipvp.uhc.api.event;

import com.akipvp.uhc.api.UhcGame;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Fired every second for each player that sees the UHC sidebar. Edit {@link #lines()} (max 15, colour codes
 * with &amp;) or the title to build your own scoreboard, or cancel it to leave that line update alone
 * (for example when another plugin draws the sidebar).
 */
public final class UhcSidebarEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final UhcGame game;
    private final Player viewer;
    private final List<String> lines;
    private String title;
    private boolean cancelled;

    public UhcSidebarEvent(UhcGame game, Player viewer, String title, List<String> lines) {
        this.game = game;
        this.viewer = viewer;
        this.title = title;
        this.lines = lines;
    }

    public UhcGame game() { return game; }
    public Player viewer() { return viewer; }
    /** Mutable list of lines, top to bottom. */
    public List<String> lines() { return lines; }
    public String title() { return title; }
    public void title(String title) { this.title = title; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public @NotNull HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
