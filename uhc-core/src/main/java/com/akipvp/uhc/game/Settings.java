package com.akipvp.uhc.game;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Settings the host can change before starting: numeric values with limits and on/off scenarios.
 * Defaults come from config.yml (section {@code defaults}).
 */
public final class Settings {

    /** key -> {min, max, step, default} */
    public static final Map<String, int[]> RANGES;
    /** key -> default */
    public static final Map<String, Boolean> SCENARIOS;

    static {
        Map<String, int[]> r = new LinkedHashMap<>();
        r.put("team", new int[]{1, 10, 1, 1});                 // players per team (1 = free for all)
        r.put("border", new int[]{500, 6000, 250, 2000});      // world side at start
        r.put("duration", new int[]{20, 180, 10, 60});         // minutes until the border is fully closed
        r.put("final-heal", new int[]{0, 30, 5, 10});          // minute of the Final Heal (0 = none)
        r.put("grace", new int[]{0, 60, 5, 15});               // minutes without PvP
        r.put("final-border", new int[]{50, 500, 50, 200});    // border side at the end
        r.put("extra-ores", new int[]{0, 3, 1, 2});            // extra ore veins per chunk (0 = vanilla)
        RANGES = Collections.unmodifiableMap(r);

        Map<String, Boolean> s = new LinkedHashMap<>();
        s.put("cutclean", true);
        s.put("timber", false);
        s.put("hasty", false);
        s.put("fireless", false);
        s.put("nofall", false);
        s.put("double-ores", false);
        s.put("no-diamonds", false);
        s.put("natural-regen", false);
        s.put("potions", true);
        s.put("random-teams", false);
        SCENARIOS = Collections.unmodifiableMap(s);
    }

    private final Map<String, Integer> values = new HashMap<>();
    private final Map<String, Boolean> toggles = new HashMap<>();

    public void reset(ConfigurationSection defaults) {
        values.clear();
        toggles.clear();
        for (var e : RANGES.entrySet()) {
            int[] r = e.getValue();
            int v = defaults == null ? r[3] : defaults.getInt(e.getKey(), r[3]);
            values.put(e.getKey(), clamp(r, v));
        }
        for (var e : SCENARIOS.entrySet())
            toggles.put(e.getKey(), defaults == null ? e.getValue() : defaults.getBoolean(e.getKey(), e.getValue()));
    }

    public int get(String key) {
        int[] r = RANGES.get(key);
        return values.getOrDefault(key, r == null ? 0 : r[3]);
    }

    public boolean on(String key) { return toggles.getOrDefault(key, SCENARIOS.getOrDefault(key, false)); }

    /** Sets a value inside its limits. Returns false if the key does not exist. */
    public boolean set(String key, int value) {
        int[] r = RANGES.get(key);
        if (r == null) return false;
        values.put(key, clamp(r, value));
        return true;
    }

    /** Flips a scenario. Returns the new state, or null if it does not exist. */
    public Boolean toggle(String key) {
        if (!SCENARIOS.containsKey(key)) return null;
        boolean n = !on(key);
        toggles.put(key, n);
        return n;
    }

    public boolean setScenario(String key, boolean state) {
        if (!SCENARIOS.containsKey(key)) return false;
        toggles.put(key, state);
        return true;
    }

    private static int clamp(int[] r, int v) { return Math.max(r[0], Math.min(r[1], v)); }
}
