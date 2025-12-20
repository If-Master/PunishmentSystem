package me.kanuunankuulaspluginsadmingui.punishmentgui;

import com.google.gson.*;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Checkers.*;
import me.kanuunankuulaspluginsadmingui.punishmentgui.EventListeners.*;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.*;
import me.kanuunankuulaspluginsadmingui.punishmentgui.discord.*;
import me.kanuunankuulaspluginsadmingui.punishmentgui.executers.*;
import me.kanuunankuulaspluginsadmingui.punishmentgui.gui.*;
import net.dv8tion.jda.api.JDA;

import org.bukkit.*;
import org.bukkit.command.CommandExecutor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.net.http.HttpClient;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Logger;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.Checkers.Bancheckers.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.Log.logPunishment;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.discord.Discord.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.discord.Discord.DiscordEventListener.shutdownDiscordSystem;

public class PunishmentGuiPlugin extends JavaPlugin implements Listener, CommandExecutor {
    // Files
    public static File dataFolder;

    // Strings
    public static String discordBotToken;
    public static String discordBotId;
    public static String discordChannelId;
    public static String ServerName;

    // Booleans
    public static boolean discordActive;
    public static boolean debugActive;
    public static boolean discordEnabled = false;
    public static volatile boolean discordInitializing = false;
    public static boolean experimentalPunishSystem = false;
    public static boolean builtInSystemActive = false;

    // Maps - Mostly for in-memory caching from database
    public static final Map<String, List<PunishmentRecord>> punishmentHistory = new ConcurrentHashMap<>();
    public static final Map<String, String> playerIPs = new ConcurrentHashMap<>();
    public static final Map<Player, BanSession> activeSessions = new ConcurrentHashMap<>();
    public static final Map<Player, String> chatInputWaiting = new ConcurrentHashMap<>();
    public static final Map<String, String> banReasonDurations = new ConcurrentHashMap<>();
    public static final Map<String, String> muteReasonDurations = new ConcurrentHashMap<>();
    public static final Map<String, Long> lastDiscordMessageTime = new ConcurrentHashMap<>();
    public static final Map<Player, HistoryPageInfo> historyPages = new ConcurrentHashMap<>();
    public static final Map<String, HistorySession> historySessions = new ConcurrentHashMap<>();
    public static final Map<String, Long> sessionExpiry = new ConcurrentHashMap<>();
    public static final Map<String, String> messageToSession = new ConcurrentHashMap<>();
    public static final Map<String, String> sessionIdMapping = new ConcurrentHashMap<>();
    public static final Map<String, ActiveBan> activeBans = new ConcurrentHashMap<>();
    public static final Map<String, ActiveMute> activeMutes = new ConcurrentHashMap<>();
    public static final Map<String, ActiveIPBan> activeIPBans = new ConcurrentHashMap<>();
    public static final Set<String> guiOriginatedCommands = ConcurrentHashMap.newKeySet();
    public static final Map<String, Long> discordRateLimits = new ConcurrentHashMap<>();
    public static final Map<Player, Integer> playerListPage = new ConcurrentHashMap<>();
    public static final Map<Player, Integer> reasonPage = new ConcurrentHashMap<>();

    public static final Object discordInitLock = new Object();

    // Other important stuff
    private static PunishmentGuiPlugin instance;
    private static Logger logger;
    public static Gson gson;
    public static HttpClient httpClient;
    public static ScheduledExecutorService discordScheduler;
    public static JDA jda;
    public static DiscordEventListener discordListener;
    public static DatabaseManager databaseManager;

    private ScheduledExecutorService cleanupScheduler;
    private ScheduledExecutorService backupScheduler;

    public static PunishmentGuiPlugin getInstance() {
        return instance;
    }

    public static Logger getPluginLogger() {
        return logger;
    }

    public static DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public static void loadBanReasons() {
        instance.banReasons = getInstance().getConfig().getStringList("Punishment-Reasons");
    }

    public static final int DISCORD_RATE_LIMIT_SECONDS = 3;
    public static List<String> banReasons;

    public static String getPlayerIP(String playerName) {
        try {
            if (databaseManager != null) {
                String ip = databaseManager.getLatestPlayerIP(playerName);
                if (ip != null && !ip.equals("Unknown")) {
                    return ip;
                }
            }
        } catch (Exception e) {
            logDatabaseError("getPlayerIP", e);
        }
        return playerIPs.getOrDefault(playerName.toLowerCase(), "Unknown");
    }

    // ==================== ERROR LOGGING ====================

    public static void logDatabaseError(String source, Exception e) {
        if (databaseManager != null) {
            try {
                databaseManager.logErrorWithException("Database." + source, e.getMessage(), e);
            } catch (Exception logError) {
                logger.severe("CRITICAL: Failed to log database error: " + logError.getMessage());
            }
        }
        logger.warning("Database error in " + source + ": " + e.getMessage());
    }

    public static void logError(String source, String message) {
        if (databaseManager != null) {
            try {
                databaseManager.logError("ERROR", source, message);
            } catch (Exception e) {
                logger.severe("Failed to log error to database: " + e.getMessage());
            }
        }
        logger.warning("[" + source + "] " + message);
    }

    public static void logWarning(String source, String message) {
        if (databaseManager != null) {
            try {
                databaseManager.logError("WARNING", source, message);
            } catch (Exception e) {
                logger.severe("Failed to log warning to database: " + e.getMessage());
            }
        }
        logger.warning("[" + source + "] " + message);
    }

    // ==================== CLASSES ====================

    public static class PunishmentRecord {
        public String playerName;
        public String playerUUID;
        public String punishmentType;
        public String reason;
        public String duration;
        public String staffMember;
        public String staffUUID;
        public String playerIP;
        public String timestamp;
        public boolean active;

        public String caseId;  

        public PunishmentRecord(String playerName, String playerUUID, String punishmentType,
                                String reason, String duration, String staffMember,
                                String staffUUID, String playerIP) {
            this.playerName = playerName;
            this.playerUUID = playerUUID;
            this.punishmentType = punishmentType;
            this.reason = reason;
            this.duration = duration;
            this.staffMember = staffMember;
            this.staffUUID = staffUUID;
            this.playerIP = playerIP;
            this.timestamp = LocalDateTime.now().toString();
            this.active = true;
            this.caseId = null;  
        }

        public String getCaseId() {
            return caseId;
        }

        public void setCaseId(String caseId) {
            this.caseId = caseId;
        }

        public boolean hasCaseId() {
            return caseId != null && !caseId.isEmpty();
        }
    }
    public static class DiscordEmbed {
        public String title;
        public String description;
        public int color;
        public String timestamp;
        public Footer footer;
        public Field[] fields;

        public static class Footer {
            public String text;
            public Footer(String text) { this.text = text; }
        }

        public static class Field {
            public String name;
            public String value;
            public boolean inline;
            public Field(String name, String value, boolean inline) {
                this.name = name;
                this.value = value;
                this.inline = inline;
            }
        }
    }

    public static class HistoryPageInfo {
        public String targetPlayer;
        public List<PunishmentRecord> records;
        public int currentPage;
        public int totalPages;

        public HistoryPageInfo(String targetPlayer, List<PunishmentRecord> records, int currentPage, int totalPages) {
            this.targetPlayer = targetPlayer;
            this.records = records;
            this.currentPage = currentPage;
            this.totalPages = totalPages;
        }
    }

    public static class BanSession {
        public String targetPlayer;
        public String punishmentType;
        public Set<String> selectedReasons = new HashSet<>();
        public String customReason;

        public BanSession(String targetPlayer) {
            this.targetPlayer = targetPlayer;
        }

        private String cachedDuration = null;
        private Set<String> lastReasons = new HashSet<>();
        private String lastCustomReason = null;

        public String getCalculatedDuration() {
            if (cachedDuration != null &&
                    selectedReasons.equals(lastReasons) &&
                    Objects.equals(customReason, lastCustomReason)) {
                return cachedDuration;
            }

            if (selectedReasons.isEmpty() && (customReason == null || customReason.isEmpty())) {
                cachedDuration = punishmentType.equals("MUTE") ? "1d" : "3d";
                return cachedDuration;
            }

            Map<String, String> currentDurations = punishmentType.equals("MUTE") ? muteReasonDurations : banReasonDurations;
            long totalMinutes = 0;

            for (String reason : selectedReasons) {
                String duration = currentDurations.get(reason);
                if (duration != null) {
                    totalMinutes += parseDuration(duration);
                }
            }

            if (customReason != null && !customReason.isEmpty()) {
                String defaultDuration = punishmentType.equals("MUTE") ? "1d" : "3d";
                totalMinutes += parseDuration(defaultDuration);
            }

            if (totalMinutes == 0) {
                cachedDuration = punishmentType.equals("MUTE") ? "1d" : "3d";
            } else {
                cachedDuration = formatDuration(totalMinutes);
            }

            lastReasons = new HashSet<>(selectedReasons);
            lastCustomReason = customReason;

            return cachedDuration;
        }

        public String getCombinedReasons() {
            if (selectedReasons.isEmpty() && (customReason == null || customReason.isEmpty())) {
                return "No reason specified";
            }

            StringBuilder sb = new StringBuilder();
            for (String reason : selectedReasons) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(reason);
            }

            if (customReason != null && !customReason.isEmpty()) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(customReason);
            }

            return sb.toString();
        }
    }

    public static class ActiveBan {
        public String playerName;
        public String reason;
        public String staffMember;
        public long expiryTime;
        public boolean isPermanent;

        public ActiveBan(String playerName, String reason, String staffMember, long expiryTime) {
            this.playerName = playerName;
            this.reason = reason;
            this.staffMember = staffMember;
            this.expiryTime = expiryTime;
            this.isPermanent = expiryTime == 0;
        }

        public boolean isExpired() {
            return !isPermanent && System.currentTimeMillis() > expiryTime;
        }
    }

    public static class ActiveMute {
        public String playerName;
        public String reason;
        public String staffMember;
        public long expiryTime;
        public boolean isPermanent;

        public ActiveMute(String playerName, String reason, String staffMember, long expiryTime) {
            this.playerName = playerName;
            this.reason = reason;
            this.staffMember = staffMember;
            this.expiryTime = expiryTime;
            this.isPermanent = expiryTime == 0;
        }

        public boolean isExpired() {
            return !isPermanent && System.currentTimeMillis() > expiryTime;
        }
    }

    public static class ActiveIPBan {
        public String ipAddress;
        public String reason;
        public String staffMember;
        public long expiryTime;
        public boolean isPermanent;

        public ActiveIPBan(String ipAddress, String reason, String staffMember, long expiryTime) {
            this.ipAddress = ipAddress;
            this.reason = reason;
            this.staffMember = staffMember;
            this.expiryTime = expiryTime;
            this.isPermanent = expiryTime == 0;
        }

        public boolean isExpired() {
            return !isPermanent && System.currentTimeMillis() > expiryTime;
        }
    }

    // ==================== INITIALIZATION ====================

    private static void initializeDataSystem() {
        try {
            dataFolder = instance.getDataFolder();

            if (!dataFolder.exists()) {
                dataFolder.mkdirs();
            }

            gson = new GsonBuilder()
                    .setPrettyPrinting()
                    .create();

            httpClient = HttpClient.newHttpClient();
            discordScheduler = Executors.newScheduledThreadPool(2);

            discordActive = getInstance().getConfig().getBoolean("discord.active", false);
            discordBotToken = getInstance().getConfig().getString("discord.bot-token", "");
            discordChannelId = getInstance().getConfig().getString("discord.channel-id", "");
            discordBotId = getInstance().getConfig().getString("discord.bot-id", "");

            if (!getInstance().getConfig().contains("discord.active")) {
                getInstance().getConfig().set("discord.active", false);
            }
            if (!getInstance().getConfig().contains("discord.bot-token")) {
                getInstance().getConfig().set("discord.bot-token", "YOUR_BOT_TOKEN_HERE");
            }
            if (!getInstance().getConfig().contains("discord.channel-id")) {
                getInstance().getConfig().set("discord.channel-id", "YOUR_CHANNEL_ID_HERE");
            }
            if (!getInstance().getConfig().contains("discord.bot-id")) {
                getInstance().getConfig().set("discord.bot-id", "YOUR_BOT_ID_HERE");
            }
            getInstance().saveConfig();

            if (discordActive) {
                if (discordBotToken.isEmpty() || discordBotToken.contains("YOUR_BOT_TOKEN_HERE") ||
                        discordChannelId.isEmpty() || discordChannelId.contains("YOUR_CHANNEL_ID_HERE")) {
                    logger.warning("Discord integration is enabled but not configured properly!");
                    discordActive = false;
                } else {
                    logger.info("Discord integration is enabled and configured");
                    startDiscordMessagePolling();
                }
            }

            loadPunishmentDataFromDatabase();

            logger.info("Punishment logging system initialized successfully!");

        } catch (Exception e) {
            logger.severe("Failed to initialize punishment logging system: " + e.getMessage());
            logDatabaseError("initializeDataSystem", e);
            e.printStackTrace();
        }
    }

    private void initializePunishmentSystem() {
        experimentalPunishSystem = getConfig().getBoolean("BuiltinSystems.EnforcementModule", false);

        if (experimentalPunishSystem && !hasExistingPunishmentPlugins()) {
            builtInSystemActive = true;
            logger.info("Built-in punishment system activated!");

            loadActivePunishments();
            startPunishmentCleanupTask();
            registerBuiltInCommands();
            startPunishmentStatusValidation();

            getServer().getPluginManager().registerEvents(new MuteListener(), this);
        }
    }

    private void startMemoryCleanup() {
        cleanupScheduler = Executors.newScheduledThreadPool(1);

        cleanupScheduler.scheduleAtFixedRate(() -> {
            try {
                long now = System.currentTimeMillis();

                sessionExpiry.entrySet().removeIf(entry -> entry.getValue() < now);
                historySessions.keySet().removeIf(key -> !sessionExpiry.containsKey(key));

                discordRateLimits.entrySet().removeIf(entry ->
                        (now - entry.getValue()) > 3600000);

                activeSessions.keySet().removeIf(player -> !player.isOnline());
                chatInputWaiting.keySet().removeIf(player -> !player.isOnline());
                historyPages.keySet().removeIf(player -> !player.isOnline());
                playerListPage.keySet().removeIf(player -> !player.isOnline());
                reasonPage.keySet().removeIf(player -> !player.isOnline());

                logger.fine("Memory cleanup completed");
            } catch (Exception e) {
                logError("MemoryCleanup", "Error during memory cleanup: " + e.getMessage());
            }
        }, 5, 5, TimeUnit.MINUTES);
    }

    // ==================== DATABASE BACKUP SCHEDULER ====================

    private void startDatabaseBackups() {
        backupScheduler = Executors.newScheduledThreadPool(1);

        // Daily backup at 3 AM server time
        long initialDelay = calculateNextBackupDelay(3, 0);
        backupScheduler.scheduleAtFixedRate(() -> {
            try {
                logger.info("Starting daily database backup...");
                if (databaseManager != null) {
                    databaseManager.createDailyBackup();
                }
            } catch (Exception e) {
                logDatabaseError("DailyBackup", e);
            }
        }, initialDelay, TimeUnit.DAYS.toSeconds(1), TimeUnit.SECONDS);

        // Weekly backup on Sunday at 4 AM
        long weeklyDelay = calculateNextWeeklyBackupDelay();
        backupScheduler.scheduleAtFixedRate(() -> {
            try {
                logger.info("Starting weekly database backup...");
                if (databaseManager != null) {
                    databaseManager.createWeeklyBackup();
                }
            } catch (Exception e) {
                logDatabaseError("WeeklyBackup", e);
            }
        }, weeklyDelay, TimeUnit.DAYS.toSeconds(7), TimeUnit.SECONDS);

        // Clean old error logs daily
        backupScheduler.scheduleAtFixedRate(() -> {
            try {
                if (databaseManager != null) {
                    int daysToKeep = getConfig().getInt("database.error-log-retention-days", 30);
                    databaseManager.cleanOldErrorLogs(daysToKeep);
                }
            } catch (Exception e) {
                logDatabaseError("ErrorLogCleanup", e);
            }
        }, 1, 1, TimeUnit.DAYS);

        logger.info("Database backup scheduler initialized");
        logger.info("Daily backups: Every day at 3:00 AM");
        logger.info("Weekly backups: Every Sunday at 4:00 AM");
    }

    private long calculateNextBackupDelay(int targetHour, int targetMinute) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime nextRun = now.withHour(targetHour).withMinute(targetMinute).withSecond(0);

        if (now.compareTo(nextRun) >= 0) {
            nextRun = nextRun.plusDays(1);
        }

        return java.time.Duration.between(now, nextRun).getSeconds();
    }

    private long calculateNextWeeklyBackupDelay() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime nextSunday = now.withHour(4).withMinute(0).withSecond(0);

        while (nextSunday.getDayOfWeek() != java.time.DayOfWeek.SUNDAY || now.compareTo(nextSunday) >= 0) {
            nextSunday = nextSunday.plusDays(1);
        }

        return java.time.Duration.between(now, nextSunday).getSeconds();
    }

    // ==================== DATABASE LOADING ====================

    private static void loadPunishmentDataFromDatabase() {
        if (databaseManager == null) {
            logger.warning("Database manager not initialized, cannot load punishment data");
            return;
        }

        try {

            logger.info("Loading punishment data from database...");

            punishmentHistory.clear();
            playerIPs.clear();

            // We don't need to load everything into memory anymore
            // The database handles storage and retrieval

            logger.info("Punishment data loaded from database successfully");

        } catch (Exception e) {
            logger.severe("Error loading punishment data from database: " + e.getMessage());
            logDatabaseError("loadPunishmentDataFromDatabase", e);
            e.printStackTrace();
        }
    }

    private void startPunishmentCleanupTask() {
        FoliaUtils.runAsyncTimer(this, () -> {
            cleanupExpiredPunishments();
        }, 20L, 20L * 60, java.util.concurrent.TimeUnit.SECONDS);
    }

    private void cleanupExpiredPunishments() {
        try {
            boolean hasChanges = false;
            int totalExpired = 0;

            int expiredBans = activeBans.size();
            activeBans.entrySet().removeIf(entry -> entry.getValue().isExpired());
            expiredBans -= activeBans.size();

            int expiredMutes = activeMutes.size();
            activeMutes.entrySet().removeIf(entry -> entry.getValue().isExpired());
            expiredMutes -= activeMutes.size();

            int expiredIPBans = activeIPBans.size();
            activeIPBans.entrySet().removeIf(entry -> entry.getValue().isExpired());
            expiredIPBans -= activeIPBans.size();

            totalExpired = expiredBans + expiredMutes + expiredIPBans;

            if (totalExpired > 0) {
                saveActivePunishments();
                logger.info(String.format("Cleaned up %d expired punishments (%d bans, %d mutes, %d IP bans)",
                        totalExpired, expiredBans, expiredMutes, expiredIPBans));
            }

        } catch (Exception e) {
            logError("PunishmentCleanup", "Error cleaning up expired punishments: " + e.getMessage());
        }
    }

    private void registerBuiltInCommands() {
        if (!builtInSystemActive) return;

        try {
            BuiltInCommands commandHandler = new BuiltInCommands();
            String[] commands = {"ban", "tempban", "unban", "mute", "tempmute", "unmute",
                    "kick", "banip", "ban-ip", "unbanip", "pardon-ip", "banlist", "mutelist"};

            int registered = 0;
            for (String cmd : commands) {
                if (getCommand(cmd) != null) {
                    getCommand(cmd).setExecutor(commandHandler);
                    registered++;
                }
            }

            logger.info("Registered " + registered + " built-in punishment commands");

        } catch (Exception e) {
            logError("CommandRegistration", "Error registering built-in commands: " + e.getMessage());
        }
    }

    public static void saveActivePunishments() {
        if (!builtInSystemActive || databaseManager == null) return;

        try {
            // Active punishments are now stored in the database
            // This method is kept for compatibility but doesn't need to do file operations
            logger.fine("Active punishments saved to database");

        } catch (Exception e) {
            logError("SaveActivePunishments", "Error saving active punishments: " + e.getMessage());
        }
    }

    private boolean hasExistingPunishmentPlugins() {
        String[] punishmentPlugins = {"EssentialsX", "Essentials", "LiteBans", "AdvancedBan", "BanManager"};
        for (String plugin : punishmentPlugins) {
            if (getServer().getPluginManager().getPlugin(plugin) != null) {
                return true;
            }
        }
        return false;
    }

    private void loadActivePunishments() {
        // Active punishments are now loaded from database on-demand
        // No need to load .dat files
        try {
            logger.info("Active punishments system initialized (database-backed)");
        } catch (Exception e) {
            logError("LoadActivePunishments", "Error initializing active punishments: " + e.getMessage());
        }
    }

    public static void loadReasonDurations() {
        FileConfiguration config = getInstance().getConfig();

        for (String reason : banReasons) {
            String path = "ban-reason-durations." + reason.replace(" ", "_").replace("/", "_");
            if (!config.contains(path)) {
                config.set(path, "3d");
            }
            banReasonDurations.put(reason, config.getString(path));
        }

        Map<String, String> muteDefaults = new HashMap<>();
        muteDefaults.put("Inappropriate Behavior", "6h");
        muteDefaults.put("Spam", "30m");
        muteDefaults.put("Advertising", "2d");

        for (String reason : banReasons) {
            String path = "mute-reason-durations." + reason.replace(" ", "_").replace("/", "_");
            if (!config.contains(path)) {
                config.set(path, muteDefaults.getOrDefault(reason, "1d"));
            }
            muteReasonDurations.put(reason, config.getString(path));
        }

        getInstance().saveConfig();
    }

    public static void validateAndUpdatePunishmentStatus() {
        try {
            if (databaseManager != null) {
                // Database automatically maintains punishment status
                logger.fine("Punishment status validation completed");
            }
        } catch (Exception e) {
            logError("ValidatePunishmentStatus", "Error validating punishment status: " + e.getMessage());
        }
    }

    private void startPunishmentStatusValidation() {
        FoliaUtils.runAsyncTimer(this, () -> {
            validateAndUpdatePunishmentStatus();
        }, 20L * 60 * 5, 20L * 60 * 5, java.util.concurrent.TimeUnit.SECONDS);

        logger.info("Started punishment status validation task (runs every 5 minutes)");
    }

    // ==================== LIFECYCLE METHODS ====================

    @Override
    public void onEnable() {
        instance = this;
        logger = getLogger();
        getServer().getPluginManager().registerEvents(this, this);

        getLogger().info("Punishmentsystem has been updated a lot, so please check this website for the config.yml");
        getLogger().info("https://sites.google.com/view/ifmasters-plugins/mc-plugins/configs/punishment-system");
        CommandsEvents commandEvents = new CommandsEvents();
        getServer().getPluginManager().registerEvents(commandEvents, this);
        getServer().getPluginManager().registerEvents(new Gui(), this);
        getCommand("punish").setExecutor(commandEvents);

        databaseManager = new DatabaseManager(this);

        PointsManager.ensureConfigDefaults(getConfig());
        saveDefaultConfig();
        loadBanReasons();
        loadReasonDurations();
        try {
            databaseManager.connect();
            getLogger().info("✓ Database connected successfully");
        } catch (SQLException e) {
            getLogger().severe("✗ This plugin requires a database to work, it will automaticly create .db file which will be the database");
            getLogger().severe("✗ Failed to connect to database: " + e.getMessage());
            e.printStackTrace();
            getServer().getPluginManager().disablePlugin(this);
        }

        if (!getConfig().contains("BuiltinSystems.EnforcementModule")) {
            getConfig().set("BuiltinSystems.EnforcementModule", false);
            saveConfig();
        }

        if (!getConfig().contains("database.error-log-retention-days")) {
            getConfig().set("database.error-log-retention-days", 30);
            saveConfig();
        }

        DatabaseInitialization.initializeDatabase(this);
        DatabaseInitialization.initializePointsSystem(this);
        DatabaseInitialization.addPointsCommands(this);

        initializeDataSystem();
        initializeDiscordAsync();
        initializePunishmentSystem();

        startMemoryCleanup();
        startDatabaseBackups();

        getLogger().info("PunishmentSystem has been enabled!");
        logger.info("Punishment GUI Plugin enabled with database storage!");
        getLogger().info("If you see any errors by discord token please disable it from the config, for the commands to work!");

    }

    @Override
    public void onDisable() {
        if (cleanupScheduler != null && !cleanupScheduler.isShutdown()) {
            cleanupScheduler.shutdown();
            try {
                if (!cleanupScheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                    cleanupScheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                cleanupScheduler.shutdownNow();
            }
        }

        if (backupScheduler != null && !backupScheduler.isShutdown()) {
            backupScheduler.shutdown();
            try {
                if (!backupScheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                    backupScheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                backupScheduler.shutdownNow();
            }
        }


        if (discordActive && jda != null) {
            shutdownDiscordIntegration();
            shutdownDiscordSystem();
        }
        DatabaseInitialization.shutdownDatabase(this);

        chatInputWaiting.clear();
        activeSessions.clear();
        historyPages.clear();
        lastDiscordMessageTime.clear();
        playerListPage.clear();
        reasonPage.clear();
        discordRateLimits.clear();

        if (discordScheduler != null && !discordScheduler.isShutdown()) {
            discordScheduler.shutdown();
        }


        if (builtInSystemActive) {
            saveActivePunishments();
        }

        logger.info("Plugin disabled and cleaned up");
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String playerName = player.getName();
        String rawIP = player.getAddress().getAddress().getHostAddress();
        String currentIP = cleanIP(rawIP);

        String playerKey = playerName.toLowerCase();
        playerIPs.put(playerKey, currentIP);

        if (databaseManager != null) {
            try {
                String uuid = player.getUniqueId().toString();
                databaseManager.updateIPTracking(playerName, uuid, currentIP);
            } catch (Exception e) {
                logDatabaseError("PlayerJoin", e);
            }
        }

        checkBanEvasion(player, currentIP);
    }

    public static void alertStaffBanEvasion(String playerName, String ip, List<String> suspiciousPlayers) {
        if (Bukkit.getPlayer(playerName).hasPermission("punishmentsystem.warnbypass")) {
            return;
        }

        StringBuilder alertMsg = new StringBuilder()
                .append(ChatColor.RED).append("⚠  POSSIBLE BAN EVASION DETECTED ⚠ \n")
                .append(ChatColor.YELLOW).append("Player: ").append(ChatColor.WHITE).append(playerName).append("\n")
                .append(ChatColor.YELLOW).append("Matches banned players: ").append(ChatColor.RED)
                .append(String.join(", ", suspiciousPlayers));

        String message = alertMsg.toString();

        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("punishmentsystem.warn")) {
                staff.sendMessage(message);
            }
        }

        String reasonString = "Ban Evader. Data Matches " + suspiciousPlayers + " user.";
        logPunishment(playerName, "BanEvading", reasonString,
                "View " + suspiciousPlayers + " For the length", "Server");

        logger.warning("BAN EVASION: " + playerName + " matches: " +
                String.join(", ", suspiciousPlayers));
    }

    // ==================== UTILITY METHODS ====================

    public static long parseDuration(String duration) {
        if (duration == null || duration.isEmpty()) return 0;

        try {
            String unit = duration.substring(duration.length() - 1).toLowerCase();
            long value = Long.parseLong(duration.substring(0, duration.length() - 1));

            switch (unit) {
                case "s": return value / 60;
                case "m": return value;
                case "h": return value * 60;
                case "d": return value * 60 * 24;
                case "w": return value * 60 * 24 * 7;
                case "y": return value * 60 * 24 * 365;
                default: return value;
            }
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static String formatDuration(long totalMinutes) {
        if (totalMinutes < 60) {
            return totalMinutes + "m";
        } else if (totalMinutes < 60 * 24) {
            long hours = totalMinutes / 60;
            long remainingMinutes = totalMinutes % 60;
            return remainingMinutes > 0 ? hours + "h" + remainingMinutes + "m" : hours + "h";
        } else {
            long days = totalMinutes / (60 * 24);
            long remainingHours = (totalMinutes % (60 * 24)) / 60;
            long remainingMinutes = totalMinutes % 60;

            StringBuilder result = new StringBuilder().append(days).append("d");
            if (remainingHours > 0) result.append(remainingHours).append("h");
            if (remainingMinutes > 0) result.append(remainingMinutes).append("m");
            return result.toString();
        }
    }

    public static String sanitizeFileName(String fileName) {
        if (fileName == null) return "unknown";
        return fileName.toLowerCase()
                .replaceAll("[^a-z0-9._-]", "_")
                .replaceAll("_{2,}", "_")
                .replaceAll("^_|_$", "");
    }

    public static String cleanIP(String ipAddress) {
        if (ipAddress == null || ipAddress.isEmpty()) {
            return "Unknown";
        }

        int colonIndex = ipAddress.indexOf(':');
        if (colonIndex > 0) {
            return ipAddress.substring(0, colonIndex);
        }

        if (ipAddress.startsWith("/")) {
            return ipAddress.substring(1);
        }

        return ipAddress;
    }

    public static boolean isValidPlayer(String username) {
        if (username == null || username.isEmpty()) {
            return false;
        }

        if (username.startsWith(".")) {
            if (username.length() < 2) return false;
            String withoutPrefix = username.substring(1);
            return withoutPrefix.matches("^[a-zA-Z0-9_]{1,16}$");
        }

        return username.matches("^[a-zA-Z0-9_]{3,16}$");
    }

    public void reloadConfigData() {
        reloadConfig();
        PointsManager.ensureConfigDefaults(getConfig());
        saveConfig();
        loadBanReasons();
        loadReasonDurations();

        getLogger().info("Configuration reloaded with points system");
    }

    public static void reloadPunishmentData(Player player) {
        player.sendMessage(ChatColor.YELLOW + "Reloading punishment data from database...");

        punishmentHistory.clear();
        playerIPs.clear();

        loadPunishmentDataFromDatabase();

        player.sendMessage(ChatColor.GREEN + "Punishment data reloaded from database!");
        player.sendMessage(ChatColor.GRAY + "All data is now stored in SQL database");
    }


}