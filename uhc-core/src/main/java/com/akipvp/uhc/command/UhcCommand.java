package com.akipvp.uhc.command;

import com.akipvp.uhc.OpenAkiUhcPlugin;
import com.akipvp.uhc.api.GamePhase;
import com.akipvp.uhc.game.Game;
import com.akipvp.uhc.game.Settings;
import com.akipvp.uhc.util.Lang;
import com.akipvp.uhc.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /uhc command. Everything a host or admin needs to run a game without menus. */
public final class UhcCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBS = List.of("join", "leave", "team", "info", "create", "start", "cancel", "set", "scenario",
            "add", "revive", "border", "setlobby", "templates", "reload");

    private final OpenAkiUhcPlugin plugin;

    public UhcCommand(OpenAkiUhcPlugin plugin) { this.plugin = plugin; }

    private Game game() { return plugin.game(); }

    /** Host of the current game or admin. */
    private boolean canManage(CommandSender s) {
        if (s.hasPermission(Game.PERM_ADMIN)) return true;
        return s instanceof Player p && p.getUniqueId().equals(game().host());
    }

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command cmd, @NotNull String label, String[] a) {
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        Player p = s instanceof Player pl ? pl : null;
        switch (sub) {
            case "join" -> { if (needPlayer(s)) game().join(p); }
            case "leave" -> { if (needPlayer(s)) game().leave(p); }
            case "team" -> {
                if (!needPlayer(s)) return true;
                if (a.length < 2) { listTeams(s); return true; }
                if (a[1].equalsIgnoreCase("random")) { game().pickTeam(p, -1); return true; }
                Integer n = number(s, a[1]);
                if (n != null) game().pickTeam(p, n - 1);
            }
            case "info" -> info(s);
            case "create" -> { if (needPlayer(s)) game().create(p); }
            case "start" -> { if (manage(s)) game().start(s); }
            case "cancel" -> { if (manage(s)) game().cancel(Lang.get("reason.by", "player", s.getName())); }
            case "set" -> set(s, a);
            case "scenario" -> scenario(s, a);
            case "add" -> {
                if (!manage(s)) return true;
                if (a.length < 2) { usage(s, "/uhc add <player> [team]"); return true; }
                Player o = target(s, a[1]);
                if (o == null) return true;
                int team = -1;
                if (a.length >= 3) { Integer n = number(s, a[2]); if (n == null) return true; team = n - 1; }
                game().add(s, o, team);
            }
            case "revive" -> {
                if (!manage(s)) return true;
                if (a.length < 2) { usage(s, "/uhc revive <player>"); return true; }
                Player o = target(s, a[1]);
                if (o != null) game().revive(s, o);
            }
            case "border" -> {
                if (!manage(s)) return true;
                if (a.length < 2) { s.sendMessage(Lang.msg("border.current", "size", (int) game().borderSize())); return true; }
                Integer side = number(s, a[1]);
                Integer secs = a.length >= 3 ? number(s, a[2]) : Integer.valueOf(0);
                if (side != null && secs != null) game().setBorder(s, side, secs);
            }
            case "setlobby" -> {
                if (!admin(s) || !needPlayer(s)) return true;
                plugin.setLobby(p.getLocation());
                s.sendMessage(Lang.msg("admin.lobby-set"));
            }
            case "templates" -> templates(s, a);
            case "reload" -> {
                if (!admin(s)) return true;
                plugin.reload();
                s.sendMessage(Lang.msg("admin.reloaded"));
            }
            default -> help(s);
        }
        return true;
    }

    private void help(CommandSender s) {
        for (String line : Lang.list("help.player")) s.sendMessage(Text.of(line));
        if (s.hasPermission(Game.PERM_HOST) || s.hasPermission(Game.PERM_ADMIN))
            for (String line : Lang.list("help.host")) s.sendMessage(Text.of(line));
        if (s.hasPermission(Game.PERM_ADMIN))
            for (String line : Lang.list("help.admin")) s.sendMessage(Text.of(line));
    }

    private void info(CommandSender s) {
        Game g = game();
        if (g.phase() == GamePhase.IDLE) { s.sendMessage(Lang.msg("game.none-open")); return; }
        String host = g.host() == null ? "-" : String.valueOf(Bukkit.getOfflinePlayer(g.host()).getName());
        s.sendMessage(Lang.msg("info.header", "phase", Lang.get("phase." + g.phase().name().toLowerCase(Locale.ROOT)), "host", host));
        s.sendMessage(Text.of(g.summary()));
        if (g.phase() == GamePhase.LOBBY) s.sendMessage(Lang.msg("info.registered", "count", g.registeredCount()));
        else s.sendMessage(Lang.msg("info.alive", "alive", g.alive().size(), "teams", g.aliveTeams().size()));
    }

    private void listTeams(CommandSender s) {
        Game g = game();
        if (g.phase() != GamePhase.LOBBY || g.isSolo()) { s.sendMessage(Lang.msg("team.only-lobby")); return; }
        s.sendMessage(Lang.msg("team.list-header", "size", g.teamSize()));
        for (int i = 0; i < g.teamsToPick(); i++) {
            List<String> m = g.pickedMembers(i);
            s.sendMessage(Text.of(Lang.get("team.list-line", "team", i + 1, "count", m.size(), "size", g.teamSize(),
                    "players", m.isEmpty() ? "-" : String.join(", ", m))));
        }
    }

    private void set(CommandSender s, String[] a) {
        if (!manage(s)) return;
        if (a.length < 3) {
            usage(s, "/uhc set <" + String.join("|", Settings.RANGES.keySet()) + "> <value>");
            s.sendMessage(Text.of(game().summary()));
            return;
        }
        if (game().phase() != GamePhase.LOBBY) { s.sendMessage(Lang.msg("settings.only-lobby")); return; }
        String key = a[1].toLowerCase(Locale.ROOT);
        Integer v = number(s, a[2]);
        if (v == null) return;
        if (!game().settings().set(key, v)) { s.sendMessage(Lang.msg("settings.unknown", "key", key)); return; }
        int[] r = Settings.RANGES.get(key);
        game().notifyGame(Lang.msg("settings.changed", "key", key, "value", game().settings().get(key), "min", r[0], "max", r[1]));
    }

    private void scenario(CommandSender s, String[] a) {
        if (!manage(s)) return;
        if (a.length < 2) {
            usage(s, "/uhc scenario <name> [on|off]");
            List<String> l = new ArrayList<>();
            for (String k : Settings.SCENARIOS.keySet()) l.add((game().settings().on(k) ? "&a" : "&7") + k);
            s.sendMessage(Text.of(String.join("&8, ", l)));
            return;
        }
        if (game().phase() != GamePhase.LOBBY) { s.sendMessage(Lang.msg("settings.only-lobby")); return; }
        String key = a[1].toLowerCase(Locale.ROOT);
        Boolean state;
        if (a.length >= 3) {
            boolean on = a[2].equalsIgnoreCase("on") || a[2].equalsIgnoreCase("true");
            state = game().settings().setScenario(key, on) ? on : null;
        } else state = game().settings().toggle(key);
        if (state == null) { s.sendMessage(Lang.msg("settings.unknown", "key", key)); return; }
        game().notifyGame(Lang.msg(state ? "settings.scenario-on" : "settings.scenario-off", "name", Lang.get("scenario-names." + key)));
    }

    private void templates(CommandSender s, String[] a) {
        if (!admin(s)) return;
        var t = plugin.templates();
        String op = a.length >= 2 ? a[1].toLowerCase(Locale.ROOT) : "list";
        switch (op) {
            case "create" -> {
                int n = plugin.getConfig().getInt("templates.amount", 5);
                if (a.length >= 3) { Integer v = number(s, a[2]); if (v == null) return; n = v; }
                t.create(s, Math.max(1, Math.min(50, n)));
            }
            case "stop" -> { t.stop(); s.sendMessage(Lang.msg("templates.stopping")); }
            default -> s.sendMessage(Lang.msg("templates.status", "count", t.list().size(),
                    "working", t.working() ? Lang.get("templates.working", "name", t.current()) : ""));
        }
    }

    // ------------------------------------------------------------------ helpers

    private boolean needPlayer(CommandSender s) {
        if (s instanceof Player) return true;
        s.sendMessage(Lang.msg("only-players"));
        return false;
    }

    private boolean manage(CommandSender s) {
        if (canManage(s)) return true;
        s.sendMessage(Lang.msg("no-permission"));
        return false;
    }

    private boolean admin(CommandSender s) {
        if (s.hasPermission(Game.PERM_ADMIN)) return true;
        s.sendMessage(Lang.msg("no-permission"));
        return false;
    }

    private Player target(CommandSender s, String name) {
        Player o = Bukkit.getPlayerExact(name);
        if (o == null) s.sendMessage(Lang.msg("player-not-found", "player", name));
        return o;
    }

    private Integer number(CommandSender s, String txt) {
        try { return Integer.parseInt(txt); }
        catch (NumberFormatException e) { s.sendMessage(Lang.msg("not-a-number", "value", txt)); return null; }
    }

    private void usage(CommandSender s, String u) { s.sendMessage(Lang.msg("usage", "usage", u)); }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command cmd, @NotNull String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) out.addAll(SUBS);
        else if (a.length == 2) {
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "set" -> out.addAll(Settings.RANGES.keySet());
                case "scenario" -> out.addAll(Settings.SCENARIOS.keySet());
                case "templates" -> out.addAll(List.of("list", "create", "stop"));
                case "team" -> out.add("random");
                case "add", "revive" -> { for (Player o : Bukkit.getOnlinePlayers()) out.add(o.getName()); }
                default -> { }
            }
        } else if (a.length == 3 && a[0].equalsIgnoreCase("scenario")) out.addAll(List.of("on", "off"));
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
