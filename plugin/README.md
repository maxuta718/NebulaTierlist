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
When Supabase sync is enabled, match results asynchronously upsert one row for
each player and period (`now` and `all`) to `public.leaderboard`. Until a rating
formula is agreed, uploaded rows use `points: 0` and `-` for all mode tiers.

## Optional Supabase sync

The website's public publishable key is read-only. For writes, use the
server-side `service_role` key from Supabase, not the public `anon` or
publishable key. This key is highly privileged and bypasses row-level security:
keep it only in the Minecraft server's
`plugins/NebulaTierlist/config.yml`. Never paste it into this repository, the
website, chat, logs, or a public screenshot.

After the `leaderboard` table has the columns documented in the repository
root's `README.md`, set:

```yaml
api:
  enabled: true
  url: "https://YOUR-PROJECT.supabase.co"
  server-key: "YOUR_PRIVATE_SERVICE_ROLE_KEY"
```

Replace both example values on the server and run `/nebula reload`. The plugin
uses the table's `(nickname, period)` key to safely keep the `now` and `all`
rows separate. Local `stats.yml` remains available if Supabase is unreachable.
The key is never logged by the plugin.

## Build and install

1. Install Java 21 and Gradle.
2. From this folder, run `gradle build`.
3. Copy `build/libs/NebulaTierlist-0.1.0.jar` to the Paper server's `plugins`
   folder and restart the server.

The repository also has a GitHub Actions build. After the plugin files are
sent to GitHub, open **Actions → Build Paper plugin**, select a successful run,
and download the `NebulaTierlist-plugin` artifact to get the JAR.

Never put a GitHub personal access token in the config. Never upload the
server's generated config or `stats.yml` to the public repository.
