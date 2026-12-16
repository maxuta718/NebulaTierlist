# NebulaTierlist Paper plugin

The plugin shows a chest menu of PvP modes. A player waits in the selected
mode's queue until another player selects the same mode. It then runs the
configured arena command for both players.

## Configure arena commands

After the first server start, edit
`plugins/NebulaTierlist/config.yml`. Set one command for each mode. Commands
run as the server console and support these placeholders:

- `%player%` — the player being sent to the arena
- `%opponent%` — their opponent
- `%mode%` — the mode id, such as `crystal`

For example, if your warp plugin accepts `/warp <player> <warp-name>`, set:

```yaml
mode-commands:
  crystal: "warp %player% crystal"
```

Configure the other modes the same way, then run `/nebula reload` as an
operator. Only use commands that you trust: they are run as console.

## Commands

- `/nebula menu` (or `/tiers`) — open the mode menu
- `/nebula cancel` — leave the waiting queue
- `/nebula status` — check plugin status and active queues
- `/nebula reload` — reload settings (operator only)
- `/nebula reset-current` — reset current-season counts but keep all-time
  counts (operator only)

The plugin saves kills, deaths, wins, and losses by mode in
`plugins/NebulaTierlist/stats.yml`. Leaving a live match counts as a loss.
The website is not connected yet, and LT/HT tiers are not automatically
assigned.

## Build and install

1. Install Java 21 and Gradle.
2. From this folder, run `gradle build`.
3. Copy `build/libs/NebulaTierlist-0.1.0.jar` to the Paper server's `plugins`
   folder and restart the server.

The repository also has a GitHub Actions build. After the plugin files are
sent to GitHub, open **Actions → Build Paper plugin**, select a successful run,
and download the `NebulaTierlist-plugin` artifact to get the JAR.

The `api` section in the generated config is only a placeholder; this version
does not send data. Later, an API address and a dedicated API key can be entered
there on the server. Do not put a GitHub personal access token in the config.
Never upload the server's generated config or `stats.yml` to the public
repository.
