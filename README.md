# OpenAkiUHC

The open-source UHC plugin for Paper. Pregenerated worlds with no lag on start, team games, scenarios, golden heads,
reconnects and a public API so you can build your own scoreboards, stats and rewards on top of it.

> **Status: early development (0.1.0).** The core game loop works; kits, Meetup, credits, menus and stats storage
> are on the roadmap below. Feedback and pull requests are welcome.

## Features

- **One game at a time in its own world**, deleted when the game ends.
- **Pregenerated template maps**: `/uhc templates create 5` makes maps slowly in the background (it pauses while a game
  runs or the TPS drops), choosing seeds with no ocean near the centre. A game copies one at random, so starting a
  game only loads a finished world.
- **Staged scatter**: teams are teleported one at a time, nobody can move or take damage until everyone has arrived.
- **Teams of 1 to 10**: players pick a team in the lobby (`/uhc team 3`) or are placed at random; random-only mode.
  Team colours above heads, no friendly fire, hearts below names.
- **Border phases**: the border starts closing at half time and goes through configurable sizes. It never kills:
  players caught by it (even in caves) are lifted to the surface inside.
- **Grace period, Final Heal, no natural regeneration** (all configurable).
- **Reconnects**: a player who disconnects keeps their spot and items for 3 minutes. Leaving during combat counts as a death.
- **Death chests** with the player head on top, and **golden heads** (8 gold around a head).
- **Scenarios**: CutClean, Timber, Hasty Boys, Fireless, NoFall, Double Ores, No Diamonds, limited potions.
- **Better UHC worlds**: extra ores on cave walls, sugar cane near water, faster leaf decay and apples, fewer mobs.
- **Host tools**: add or revive players during the game, move the border by hand.
- **English and Spanish messages**, fully editable in `lang/`.

## Requirements

- Paper 1.21.4 or newer (tested on the 1.21.x and 26.x lines)
- Java 21

## Install

1. Download `OpenAkiUHC-x.y.z.jar` from [Releases](../../releases) (or the latest build in [Actions](../../actions)).
2. Put it in `plugins/` and restart.
3. Edit `plugins/OpenAkiUHC/config.yml` (language, lobby, defaults) and run `/uhc reload`.
4. Recommended: make a few maps with `/uhc templates create 5` while the server is empty.

## Commands

| Command | Who | What it does |
| --- | --- | --- |
| `/uhc join` / `/uhc leave` | everyone | Join the open game (or watch the running one), leave it |
| `/uhc team [n\|random]` | everyone | Pick a team in the lobby, or list teams |
| `/uhc info` | everyone | Current phase and settings |
| `/uhc create` | `openuhc.host` | Open a game; you become its host |
| `/uhc set <setting> <value>` | host | `team`, `border`, `duration`, `final-heal`, `grace`, `final-border`, `extra-ores` |
| `/uhc scenario <name> [on\|off]` | host | `cutclean`, `timber`, `hasty`, `fireless`, `nofall`, `double-ores`, `no-diamonds`, `natural-regen`, `potions`, `random-teams` |
| `/uhc start` / `/uhc cancel` | host | Start or cancel the game |
| `/uhc add <player> [team]` | host | Sign up a player, or put them into the running game |
| `/uhc revive <player>` | host | Bring an eliminated player back |
| `/uhc border <size> [seconds]` | host | Move the border now (automatic phases stop) |
| `/uhc templates [list\|create <n>\|stop]` | `openuhc.admin` | Pregenerated maps |
| `/uhc setlobby` / `/uhc reload` | `openuhc.admin` | Lobby position, reload config and messages |

## API

The API module (`uhc-api`) is MIT licensed, so your addons can use any license.

```java
UhcGame game = OpenAkiUhc.game();
if (game.phase() == GamePhase.PLAYING) {
    int kills = game.kills(player.getUniqueId());
}
```

Events (normal Bukkit listeners):

| Event | When |
| --- | --- |
| `UhcPhaseChangeEvent` | Every phase change (`IDLE`, `LOBBY`, `GENERATING`, `SCATTERING`, `PLAYING`, `ENDING`) |
| `UhcGameStartEvent` | Everyone was scattered and the clock starts |
| `UhcPlayerEliminatedEvent` | A player is out (death, combat log, timeout, left), with the killer |
| `UhcGameEndEvent` | The game ended: winners, participants, kills, or cancelled |
| `UhcSidebarEvent` | Every second per viewer: edit the lines/title, or cancel to draw your own |

Add OpenAkiUHC to `depend` or `softdepend` in your `plugin.yml`. Until the API is published to a Maven repository you
can use [JitPack](https://jitpack.io) with the module `com.github.crispacon0913-ai.open-aki-uhc:uhc-api:<tag>`.

## Building

```bash
mvn package
```

The plugin jar is `uhc-core/target/OpenAkiUHC-<version>.jar`. Every push is built by GitHub Actions; tags `v*` attach
the jar to a release.

## Roadmap

- [x] Core game loop: scatter, teams, border phases, reconnects, death chests, golden heads, scenarios, templates
- [ ] Kits (starting items per game)
- [ ] Meetup mode (small map, kit, quick fights)
- [ ] Forbidden regions (no build / no entry zones)
- [ ] Menus for hosts and players
- [ ] Stats storage (SQLite / MySQL) and a credits addon
- [ ] Example addon module
- [ ] Publish on Modrinth and Hangar

## License

- `uhc-core` (the plugin): [GPL-3.0](LICENSE). If you distribute a modified version, share its source.
- `uhc-api`: [MIT](uhc-api/LICENSE). Addons that only use the API can be closed source.
