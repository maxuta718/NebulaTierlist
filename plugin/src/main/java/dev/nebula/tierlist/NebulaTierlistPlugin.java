package dev.nebula.tierlist;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class NebulaTierlistPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private static final List<String> PERIODS = List.of("current", "all-time");

    private final Map<String, UUID> waitingByMode = new HashMap<>();
    private final Map<UUID, PvpMode> queuedPlayers = new HashMap<>();
    private final Map<UUID, ActiveMatch> activeMatches = new HashMap<>();
    private final Map<PvpMode, String> arenaCommands = new EnumMap<>(PvpMode.class);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private NamespacedKey modeKey;
    private File statsFile;
    private YamlConfiguration stats;
    private ApiSettings apiSettings;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        modeKey = new NamespacedKey(this, "mode");
        statsFile = new File(getDataFolder(), "stats.yml");
        if (!loadStats()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        reloadArenaCommands();
        reloadApiSettings();
        getServer().getPluginManager().registerEvents(this, this);

        PluginCommand nebulaCommand = getCommand("nebula");
        if (nebulaCommand == null) {
            throw new IllegalStateException("The nebula command is missing from plugin.yml.");
        }
        nebulaCommand.setExecutor(this);
        getLogger().info("Enabled. Configure an arena command for each PvP mode in config.yml.");
    }

    @EventHandler
    public void onModeMenuClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof ModeMenuHolder)) {
            return;
        }
        event.setCancelled(true);

        if (event.getClickedInventory() != event.getView().getTopInventory()
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        ItemStack clickedItem = event.getCurrentItem();
        if (clickedItem == null || !clickedItem.hasItemMeta()) {
            return;
        }

        String modeId = clickedItem.getItemMeta()
                .getPersistentDataContainer()
                .get(modeKey, PersistentDataType.STRING);
        PvpMode mode = PvpMode.fromId(modeId);
        if (mode == null) {
            return;
        }

        player.closeInventory();
        joinQueue(player, mode);
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        ActiveMatch match = activeMatches.get(player.getUniqueId());
        if (match == null) {
            return;
        }

        UUID opponentId = match.opponentOf(player.getUniqueId());
        Player killer = player.getKiller();
        boolean opponentGotKill = killer != null && killer.getUniqueId().equals(opponentId);

        activeMatches.remove(player.getUniqueId());
        activeMatches.remove(opponentId);
        increment(player, match.mode(), "deaths");
        increment(player, match.mode(), "losses");
        Set<String> updatedPlayers = new LinkedHashSet<>();
        updatedPlayers.add(player.getName());
        if (opponentGotKill) {
            increment(killer, match.mode(), "kills");
            updatedPlayers.add(killer.getName());
        }

        player.sendMessage(ChatColor.RED + "Матч окончен. Ты проиграл.");
        Player opponent = Bukkit.getPlayer(opponentId);
        if (opponent != null) {
            increment(opponent, match.mode(), "wins");
            updatedPlayers.add(opponent.getName());
            opponent.sendMessage(opponentGotKill
                    ? ChatColor.GREEN + "Ты победил в режиме " + match.mode().displayName + "!"
                    : ChatColor.YELLOW + "Матч окончен.");
        }
        saveStats();
        syncLeaderboardPlayers(updatedPlayers);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        PvpMode queuedMode = queuedPlayers.remove(player.getUniqueId());
        if (queuedMode != null) {
            waitingByMode.remove(queuedMode.id, player.getUniqueId());
        }

        ActiveMatch match = activeMatches.remove(player.getUniqueId());
        if (match != null) {
            UUID opponentId = match.opponentOf(player.getUniqueId());
            activeMatches.remove(opponentId);
            increment(player, match.mode(), "losses");
            Set<String> updatedPlayers = new LinkedHashSet<>();
            updatedPlayers.add(player.getName());
            Player opponent = Bukkit.getPlayer(opponentId);
            if (opponent != null) {
                increment(opponent, match.mode(), "wins");
                updatedPlayers.add(opponent.getName());
                opponent.sendMessage(ChatColor.YELLOW + "Соперник вышел. Матч завершён.");
            }
            saveStats();
            syncLeaderboardPlayers(updatedPlayers);
        }
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args) {
        if (args.length == 0 || (args.length == 1 && args[0].equalsIgnoreCase("menu"))) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Only players can open the mode menu.");
                return true;
            }
            player.openInventory(createModeMenu());
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("status")) {
            sender.sendMessage(ChatColor.GREEN + "NebulaTierlist is running.");
            sender.sendMessage(ChatColor.GRAY + "Local stats file: " + statsFile.getPath());
            sender.sendMessage(ChatColor.GRAY + "Players waiting: " + queuedPlayers.size());
            sender.sendMessage(ChatColor.GRAY + "Active matches: " + activeMatches.size() / 2);
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("nebula.admin")) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to do that.");
                return true;
            }

            reloadConfig();
            reloadArenaCommands();
            reloadApiSettings();
            sender.sendMessage(ChatColor.GREEN + "Config reloaded.");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reset-current")) {
            if (!sender.hasPermission("nebula.admin")) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to do that.");
                return true;
            }

            resetCurrentStats();
            saveStats();
            syncAllLeaderboardPlayers();
            sender.sendMessage(ChatColor.GREEN + "Current-period statistics were reset. All-time stats were kept.");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("cancel")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Only players can leave a queue.");
                return true;
            }
            cancelQueue(player);
            return true;
        }

        sender.sendMessage(ChatColor.YELLOW
                + "Use /nebula menu, /nebula cancel, /nebula status, /nebula reload, or /nebula reset-current.");
        return true;
    }

    private Inventory createModeMenu() {
        ModeMenuHolder holder = new ModeMenuHolder();
        Inventory inventory = Bukkit.createInventory(holder, 27, ChatColor.DARK_GRAY + "Выбор PvP-режима");
        holder.inventory = inventory;

        for (PvpMode mode : PvpMode.values()) {
            ItemStack item = new ItemStack(mode.icon);
            ItemMeta meta = item.getItemMeta();
            meta.setDisplayName(ChatColor.GREEN + mode.displayName);
            meta.setLore(List.of(ChatColor.GRAY + "Нажми, чтобы встать в очередь"));
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(modeKey, PersistentDataType.STRING, mode.id);
            item.setItemMeta(meta);
            inventory.setItem(mode.slot, item);
        }
        return inventory;
    }

    private void joinQueue(Player player, PvpMode mode) {
        UUID playerId = player.getUniqueId();
        if (activeMatches.containsKey(playerId)) {
            player.sendMessage(ChatColor.RED + "Ты уже участвуешь в матче.");
            return;
        }

        PvpMode previousMode = queuedPlayers.get(playerId);
        if (previousMode == mode) {
            player.sendMessage(ChatColor.YELLOW + "Ты уже ждёшь соперника в этом режиме.");
            return;
        }
        if (previousMode != null) {
            waitingByMode.remove(previousMode.id, playerId);
            queuedPlayers.remove(playerId);
        }

        UUID waitingId = waitingByMode.remove(mode.id);
        Player opponent = waitingId == null ? null : Bukkit.getPlayer(waitingId);
        if (waitingId == null || waitingId.equals(playerId) || opponent == null || !opponent.isOnline()) {
            waitingByMode.put(mode.id, playerId);
            queuedPlayers.put(playerId, mode);
            player.sendMessage(ChatColor.YELLOW + "Ждём соперника в режиме " + mode.displayName + "…");
            return;
        }

        queuedPlayers.remove(waitingId);
        queuedPlayers.remove(playerId);

        String commandTemplate = arenaCommands.get(mode);
        if (commandTemplate == null || commandTemplate.isBlank()) {
            player.sendMessage(ChatColor.RED + "Для этого режима ещё не настроена команда арены.");
            opponent.sendMessage(ChatColor.RED + "Для этого режима ещё не настроена команда арены.");
            return;
        }
        if (!isSafeCommandName(player.getName()) || !isSafeCommandName(opponent.getName())) {
            getLogger().warning("A player name contains unsupported characters; arena command was not run.");
            player.sendMessage(ChatColor.RED + "Не удалось безопасно выполнить команду арены.");
            opponent.sendMessage(ChatColor.RED + "Не удалось безопасно выполнить команду арены.");
            return;
        }

        runArenaCommand(commandTemplate, player, opponent, mode);
        runArenaCommand(commandTemplate, opponent, player, mode);

        ActiveMatch match = new ActiveMatch(mode, playerId, waitingId);
        activeMatches.put(playerId, match);
        activeMatches.put(waitingId, match);
        player.sendMessage(ChatColor.GREEN + "Пара найдена! Режим: " + mode.displayName + ".");
        opponent.sendMessage(ChatColor.GREEN + "Пара найдена! Режим: " + mode.displayName + ".");
    }

    private void runArenaCommand(String template, Player player, Player opponent, PvpMode mode) {
        String command = template
                .replace("%player%", player.getName())
                .replace("%opponent%", opponent.getName())
                .replace("%mode%", mode.id)
                .trim();
        while (command.startsWith("/")) {
            command = command.substring(1);
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private void reloadApiSettings() {
        apiSettings = null;
        if (!getConfig().getBoolean("api.enabled")) {
            return;
        }

        String baseUrl = getConfig().getString("api.url", "");
        String serverKey = getConfig().getString("api.server-key", "");
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        serverKey = serverKey == null ? "" : serverKey.trim();
        if (baseUrl.isEmpty() || serverKey.isEmpty()) {
            getLogger().warning("Supabase sync is enabled, but api.url or api.server-key is empty.");
            return;
        }
        if (serverKey.contains("\r") || serverKey.contains("\n")) {
            getLogger().warning("Supabase sync is disabled because api.server-key contains invalid characters.");
            return;
        }

        try {
            URI baseUri = URI.create(baseUrl);
            if (!"https".equalsIgnoreCase(baseUri.getScheme())
                    || baseUri.getHost() == null
                    || baseUri.getUserInfo() != null
                    || baseUri.getQuery() != null
                    || baseUri.getFragment() != null) {
                getLogger().warning("Supabase sync is disabled because api.url must be a valid HTTPS base URL.");
                return;
            }

            String normalizedBaseUrl = baseUrl.replaceAll("/+$", "");
            URI endpoint = URI.create(
                    normalizedBaseUrl + "/rest/v1/leaderboard?on_conflict=nickname,period");
            apiSettings = new ApiSettings(endpoint, serverKey);
            getLogger().info("Supabase leaderboard sync is enabled.");
        } catch (IllegalArgumentException exception) {
            getLogger().log(Level.WARNING, "Supabase sync is disabled because api.url is invalid.", exception);
        }
    }

    private void syncLeaderboardPlayers(Iterable<String> nicknames) {
        ApiSettings settings = apiSettings;
        if (settings == null) {
            return;
        }

        String payload = createLeaderboardPayload(nicknames);
        if (payload.equals("[]")) {
            return;
        }

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(settings.endpoint())
                    .timeout(Duration.ofSeconds(10))
                    .header("apikey", settings.serverKey())
                    .header("Authorization", "Bearer " + settings.serverKey())
                    .header("Content-Type", "application/json")
                    .header("Prefer", "resolution=merge-duplicates")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
        } catch (IllegalArgumentException exception) {
            getLogger().log(Level.WARNING, "Could not create Supabase request; check the API key format.", exception);
            return;
        }

        httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .whenComplete((response, failure) -> {
                    if (failure != null) {
                        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                                ? failure.getCause()
                                : failure;
                        getLogger().log(Level.WARNING, "Supabase leaderboard sync failed.", cause);
                    } else if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        getLogger().warning(
                                "Supabase leaderboard sync returned HTTP " + response.statusCode() + ".");
                    }
                });
    }

    private void syncAllLeaderboardPlayers() {
        ConfigurationSection players = stats.getConfigurationSection("players");
        if (players == null) {
            return;
        }

        List<String> nicknames = new ArrayList<>();
        for (String playerId : players.getKeys(false)) {
            String nickname = stats.getString("players." + playerId + ".name", "");
            if (!nickname.isBlank()) {
                nicknames.add(nickname);
            }
        }
        syncLeaderboardPlayers(nicknames);
    }

    private String createLeaderboardPayload(Iterable<String> nicknames) {
        List<String> rows = new ArrayList<>();
        Set<String> uniqueNicknames = new LinkedHashSet<>();
        for (String nickname : nicknames) {
            uniqueNicknames.add(nickname);
        }
        for (String nickname : uniqueNicknames) {
            if (nickname == null || nickname.isBlank()) {
                continue;
            }
            rows.add(createLeaderboardRow(nickname, "now"));
            rows.add(createLeaderboardRow(nickname, "all"));
        }
        return "[" + String.join(",", rows) + "]";
    }

    private String createLeaderboardRow(String nickname, String period) {
        StringBuilder row = new StringBuilder("{")
                .append("\"nickname\":\"").append(escapeJson(nickname)).append("\",")
                .append("\"period\":\"").append(period).append("\",")
                .append("\"points\":0");
        for (PvpMode mode : PvpMode.values()) {
            row.append(",\"").append(mode.id).append("\":\"-\"");
        }
        return row.append('}').toString();
    }

    private String escapeJson(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (character < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) character));
                    } else {
                        escaped.append(character);
                    }
                }
            }
        }
        return escaped.toString();
    }

    private boolean isSafeCommandName(String name) {
        return name.matches("[A-Za-z0-9_]{1,16}");
    }

    private void cancelQueue(Player player) {
        PvpMode mode = queuedPlayers.remove(player.getUniqueId());
        if (mode == null) {
            player.sendMessage(ChatColor.YELLOW + "Ты сейчас не ждёшь соперника.");
            return;
        }

        waitingByMode.remove(mode.id, player.getUniqueId());
        player.sendMessage(ChatColor.GRAY + "Ты вышел из очереди.");
    }

    private boolean loadStats() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().severe("Could not create plugin data folder: " + getDataFolder().getPath());
            return false;
        }

        stats = new YamlConfiguration();
        if (!statsFile.exists()) {
            stats.set("schema-version", 1);
            return saveStats();
        }

        try {
            stats.load(statsFile);
            return true;
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException exception) {
            getLogger().log(Level.SEVERE, "Could not read " + statsFile.getPath() + ".", exception);
            return false;
        }
    }

    private boolean saveStats() {
        try {
            stats.save(statsFile);
            return true;
        } catch (IOException exception) {
            getLogger().log(Level.SEVERE, "Could not save player statistics to " + statsFile.getPath() + ".", exception);
            return false;
        }
    }

    private void reloadArenaCommands() {
        arenaCommands.clear();
        for (PvpMode mode : PvpMode.values()) {
            String configuredCommand = getConfig().getString("mode-commands." + mode.id, "");
            if (configuredCommand != null && !configuredCommand.isBlank()) {
                arenaCommands.put(mode, configuredCommand.trim());
            }
        }
    }

    private void increment(Player player, PvpMode mode, String statistic) {
        String playerPath = "players." + player.getUniqueId();
        stats.set(playerPath + ".name", player.getName());

        for (String period : PERIODS) {
            String periodPath = playerPath + "." + period;
            String modePath = periodPath + ".modes." + mode.id;
            stats.set(periodPath + "." + statistic, stats.getLong(periodPath + "." + statistic) + 1);
            stats.set(modePath + "." + statistic, stats.getLong(modePath + "." + statistic) + 1);
        }
    }

    private void resetCurrentStats() {
        ConfigurationSection players = stats.getConfigurationSection("players");
        if (players == null) {
            return;
        }

        for (String playerId : players.getKeys(false)) {
            String currentPath = "players." + playerId + ".current";
            stats.set(currentPath + ".kills", 0);
            stats.set(currentPath + ".deaths", 0);
            stats.set(currentPath + ".wins", 0);
            stats.set(currentPath + ".losses", 0);
            for (PvpMode mode : PvpMode.values()) {
                stats.set(currentPath + ".modes." + mode.id + ".kills", 0);
                stats.set(currentPath + ".modes." + mode.id + ".deaths", 0);
                stats.set(currentPath + ".modes." + mode.id + ".wins", 0);
                stats.set(currentPath + ".modes." + mode.id + ".losses", 0);
            }
        }
    }

    private enum PvpMode {
        CRYSTAL("crystal", "Crystal", Material.END_CRYSTAL, 10),
        SWORD("sword", "Sword", Material.DIAMOND_SWORD, 11),
        ANCHOR("anchor", "Anchor", Material.RESPAWN_ANCHOR, 12),
        POT("pot", "Pot", Material.SPLASH_POTION, 13),
        UHC("uhc", "UHC", Material.GOLDEN_APPLE, 14),
        SHIELD("shield", "Shield", Material.SHIELD, 15),
        PEARL("pearl", "Pearl", Material.ENDER_PEARL, 16),
        MACE("mace", "Mace", Material.MACE, 21),
        AXE("axe", "Axe", Material.DIAMOND_AXE, 22),
        SPEAR("spear", "Spear", Material.TRIDENT, 23);

        private final String id;
        private final String displayName;
        private final Material icon;
        private final int slot;

        PvpMode(String id, String displayName, Material icon, int slot) {
            this.id = id;
            this.displayName = displayName;
            this.icon = icon;
            this.slot = slot;
        }

        private static PvpMode fromId(String id) {
            if (id == null) {
                return null;
            }
            for (PvpMode mode : values()) {
                if (mode.id.equals(id.toLowerCase(Locale.ROOT))) {
                    return mode;
                }
            }
            return null;
        }
    }

    private record ActiveMatch(PvpMode mode, UUID firstPlayer, UUID secondPlayer) {
        private UUID opponentOf(UUID playerId) {
            return firstPlayer.equals(playerId) ? secondPlayer : firstPlayer;
        }
    }

    private record ApiSettings(URI endpoint, String serverKey) {
    }

    private final class ModeMenuHolder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
