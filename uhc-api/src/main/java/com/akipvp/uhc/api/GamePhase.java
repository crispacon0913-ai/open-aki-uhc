package com.akipvp.uhc.api;

/** Life cycle of a UHC game. */
public enum GamePhase {
    /** No game exists. */
    IDLE,
    /** A host opened a game and players are joining. Settings can still change. */
    LOBBY,
    /** The map is being copied or generated. */
    GENERATING,
    /** Teams are being teleported to the map, one at a time. Nobody can move or take damage. */
    SCATTERING,
    /** The game is running. */
    PLAYING,
    /** A winner was decided; the world closes a few seconds later. */
    ENDING
}
