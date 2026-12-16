package com.akipvp.uhc.api;

import org.jetbrains.annotations.ApiStatus;

/**
 * Entry point of the API. Example:
 * <pre>{@code
 * UhcGame game = OpenAkiUhc.game();
 * if (game.phase() == GamePhase.PLAYING) { ... }
 * }</pre>
 * Listen to the events in {@code com.akipvp.uhc.api.event} like any other Bukkit event.
 */
public final class OpenAkiUhc {

    private static UhcGame game;

    private OpenAkiUhc() {}

    /** The game of this server. Throws if OpenAkiUHC is not enabled (add it to {@code depend} or {@code softdepend}). */
    public static UhcGame game() {
        if (game == null) throw new IllegalStateException("OpenAkiUHC is not enabled");
        return game;
    }

    public static boolean isAvailable() { return game != null; }

    @ApiStatus.Internal
    public static void register(UhcGame instance) { game = instance; }
}
