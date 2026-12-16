package com.akipvp.uhc;

import com.akipvp.uhc.api.OpenAkiUhc;
import com.akipvp.uhc.api.UhcGame;
import com.akipvp.uhc.command.UhcCommand;
import com.akipvp.uhc.game.Game;
import com.akipvp.uhc.game.GoldenHeads;
import com.akipvp.uhc.scenario.Scenarios;
import com.akipvp.uhc.util.Lang;
import com.akipvp.uhc.world.WorldTemplates;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

public final class OpenAkiUhcPlugin extends JavaPlugin {

    private Game game;
    private Scenarios scenarios;
    private GoldenHeads goldenHeads;
    private WorldTemplates templates;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Lang.load(this, getConfig().getString("language", "en"));

        game = new Game(this);
        templates = new WorldTemplates(this, game::busy);
        scenarios = new Scenarios(this, game);
        goldenHeads = new GoldenHeads(this, game);
        game.attachGoldenHeads(goldenHeads);

        var pm = Bukkit.getPluginManager();
        pm.registerEvents(game, this);
        pm.registerEvents(scenarios, this);
        pm.registerEvents(goldenHeads, this);

        UhcCommand cmd = new UhcCommand(this);
        PluginCommand pc = getCommand("uhc");
        if (pc != null) {
            pc.setExecutor(cmd);
            pc.setTabCompleter(cmd);
        }

        OpenAkiUhc.register(game);
        Bukkit.getServicesManager().register(UhcGame.class, game, this, ServicePriority.Normal);

        // leftover game worlds from a crash: delete them once the server has loaded every world
        Bukkit.getScheduler().runTask(this, game::deleteLeftovers);
        getLogger().info("OpenAkiUHC " + getPluginMeta().getVersion() + " enabled. Templates ready: " + templates.list().size());
    }

    @Override
    public void onDisable() {
        if (game != null) {
            try { game.shutdown(); } catch (Throwable t) { getLogger().warning("Error while closing the game: " + t); }
        }
        if (templates != null) templates.stop();
        if (goldenHeads != null) goldenHeads.unregister();
        OpenAkiUhc.register(null);
        Bukkit.getServicesManager().unregisterAll(this);
    }

    public void reload() {
        reloadConfig();
        Lang.load(this, getConfig().getString("language", "en"));
    }

    public Game game() { return game; }
    public Scenarios scenarios() { return scenarios; }
    public WorldTemplates templates() { return templates; }

    /** Where players go when they leave a game: config "lobby", or the spawn of the main world. */
    public Location lobby() {
        ConfigurationSection c = getConfig().getConfigurationSection("lobby");
        if (c != null) {
            String wn = c.getString("world", "");
            World w = wn == null || wn.isEmpty() ? null : Bukkit.getWorld(wn);
            if (w != null) return new Location(w, c.getDouble("x"), c.getDouble("y"), c.getDouble("z"),
                    (float) c.getDouble("yaw"), (float) c.getDouble("pitch"));
        }
        return Bukkit.getWorlds().get(0).getSpawnLocation();
    }

    public void setLobby(Location l) {
        getConfig().set("lobby.world", l.getWorld().getName());
        getConfig().set("lobby.x", l.getX());
        getConfig().set("lobby.y", l.getY());
        getConfig().set("lobby.z", l.getZ());
        getConfig().set("lobby.yaw", (double) l.getYaw());
        getConfig().set("lobby.pitch", (double) l.getPitch());
        saveConfig();
    }

    public GameMode lobbyGameMode() {
        try { return GameMode.valueOf(getConfig().getString("lobby.gamemode", "ADVENTURE").toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException e) { return GameMode.ADVENTURE; }
    }
}
