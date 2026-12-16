package com.akipvp.uhc.util;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Messages from {@code lang/<language>.yml}. Files are copied to the plugin folder so server owners can edit them;
 * missing keys fall back to the bundled English file. Placeholders look like {name}.
 */
public final class Lang {

    private static YamlConfiguration active = new YamlConfiguration();
    private static YamlConfiguration fallback = new YamlConfiguration();
    private static String prefix = "";

    private Lang() {}

    public static void load(JavaPlugin plugin, String language) {
        for (String code : List.of("en", "es")) {
            File f = new File(plugin.getDataFolder(), "lang/" + code + ".yml");
            if (!f.exists()) plugin.saveResource("lang/" + code + ".yml", false);
        }
        fallback = bundled(plugin, "en");
        File f = new File(plugin.getDataFolder(), "lang/" + language + ".yml");
        if (!f.exists()) {
            plugin.getLogger().warning("Language file lang/" + language + ".yml not found, using English.");
            f = new File(plugin.getDataFolder(), "lang/en.yml");
        }
        active = YamlConfiguration.loadConfiguration(f);
        YamlConfiguration def = bundled(plugin, language);
        if (def != null) active.setDefaults(def);
        prefix = plugin.getConfig().getString("prefix", "&6&lUHC &8» &r");
    }

    private static YamlConfiguration bundled(JavaPlugin plugin, String code) {
        InputStream in = plugin.getResource("lang/" + code + ".yml");
        if (in == null) return new YamlConfiguration();
        return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    /** Raw text of a key with placeholders filled: get("joined", "player", "Steve", "count", "3"). */
    public static String get(String key, Object... kv) {
        String s = active.getString(key);
        if (s == null) s = fallback.getString(key, key);
        for (int i = 0; i + 1 < kv.length; i += 2) s = s.replace("{" + kv[i] + "}", String.valueOf(kv[i + 1]));
        return s;
    }

    public static List<String> list(String key) {
        List<String> l = active.getStringList(key);
        return l.isEmpty() ? fallback.getStringList(key) : l;
    }

    /** Component of a key, without prefix. */
    public static Component text(String key, Object... kv) { return Text.of(get(key, kv)); }

    /** Chat message of a key, with the prefix. */
    public static Component msg(String key, Object... kv) { return Text.of(prefix + get(key, kv)); }

    public static String prefix() { return prefix; }
}
