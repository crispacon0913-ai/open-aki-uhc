package com.akipvp.uhc.api;

import org.bukkit.World;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only view of the current UHC game. Every method is safe to call from the main thread at any phase;
 * when no game exists the collections are empty and numbers are zero.
 */
public interface UhcGame {

    GamePhase phase();

    /** Player who opened the game, or null. */
    @Nullable UUID host();

    /** The game world, only while {@link GamePhase#SCATTERING}, {@link GamePhase#PLAYING} or {@link GamePhase#ENDING}. */
    @Nullable World world();

    /** Players signed up (lobby) or taking part (in game, including eliminated players still watching). */
    Set<UUID> participants();

    /** Players still alive (disconnected players inside their reconnect window count as alive). */
    Set<UUID> alive();

    boolean isAlive(UUID player);

    /** Players per team. 1 means free for all. */
    int teamSize();

    default boolean isSolo() { return teamSize() <= 1; }

    /** Team number (0-based) of a player in game, or -1. */
    int teamOf(UUID player);

    /** Members (alive or not) of a team. */
    List<UUID> teamMembers(int team);

    /** Teams that still have at least one alive player. */
    Set<Integer> aliveTeams();

    int kills(UUID player);

    /** Kills of everyone in this game. */
    Map<UUID, Integer> allKills();

    /** Seconds since the players were released. */
    long elapsedSeconds();

    boolean isPvpEnabled();

    /** Side length of the world border, in blocks. */
    double borderSize();

    /** Numeric setting (team, border, duration, final-heal, grace, final-border, extra-ores). */
    int setting(String key);

    /** Whether a scenario or rule is on (cutclean, timber, hasty, fireless, nofall, double-ores, no-diamonds...). */
    boolean scenario(String key);
}
