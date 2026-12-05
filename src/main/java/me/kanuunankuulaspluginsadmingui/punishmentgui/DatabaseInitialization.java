package me.kanuunankuulaspluginsadmingui.punishmentgui;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.DatabaseManager;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.PointsManager;
import org.bukkit.plugin.java.JavaPlugin;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.*;

public class DatabaseInitialization {

    private static SecretKey encryptionKey;
    private static final ThreadLocal<Cipher> decryptCipher = ThreadLocal.withInitial(() -> {
        try {
            Cipher cipher = Cipher.getInstance("AES");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey);
            return cipher;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    });

    public static void initializeDatabase(JavaPlugin plugin) {
        if (!plugin.getConfig().getBoolean("database.enabled", true)) {
            plugin.getLogger().info("Database system disabled in config - using file-based storage");
            return;
        }

        try {
            DatabaseManager dbManager = new DatabaseManager(plugin);
            dbManager.connect();

            PunishmentGuiPlugin.databaseManager = dbManager;

            plugin.getLogger().info("✓ Database connected successfully!");
            plugin.getLogger().info("Database location: " +
                    plugin.getDataFolder().getAbsolutePath() + "/punishments.db");
//            plugin.getLogger().info("Database encryption: ENABLED (AES-256)");

            // Auto-migrate from old .dat files if enabled
            if (plugin.getConfig().getBoolean("database.migration.auto-migrate-from-files", true)) {
                migrateOldData(plugin, dbManager);
            }

        } catch (SQLException e) {
//            plugin.getLogger().severe("Failed to initialize database: " + e.getMessage());
//            plugin.getLogger().severe("Falling back to file-based storage");
//            e.printStackTrace();
            PunishmentGuiPlugin.databaseManager = null;
        }
    }

    private static void migrateOldData(JavaPlugin plugin, DatabaseManager dbManager) {
        // Check if migration has already been completed
        File migrationMarker = new File(plugin.getDataFolder(), ".migration_completed");
        if (migrationMarker.exists()) {
            plugin.getLogger().info("Migration already completed (marker file exists)");
            return;
        }

        plugin.getLogger().info("========================================");
        plugin.getLogger().info("Checking for old .dat files to migrate...");
        plugin.getLogger().info("========================================");

        // Initialize encryption for reading old files
        try {
            initializeEncryption(plugin);
            plugin.getLogger().info("✓ Encryption key loaded for migration");
        } catch (Exception e) {
            plugin.getLogger().severe("Failed to initialize encryption for migration: " + e.getMessage());
            plugin.getLogger().severe("Cannot decrypt old .dat files without encryption key");
            e.printStackTrace();
            return;
        }

        // Load old data from .dat files
        Map<String, List<PunishmentGuiPlugin.PunishmentRecord>> loadedHistory = new HashMap<>();
        Map<String, String> loadedIPs = new HashMap<>();

        boolean foundOldData = loadOldDatFiles(plugin, loadedHistory, loadedIPs);

        if (!foundOldData) {
            plugin.getLogger().info("No old .dat files found to migrate");

            // Create marker file even if no data to migrate
            try {
                migrationMarker.createNewFile();
                plugin.getLogger().info("Created migration marker file");
            } catch (Exception e) {
                plugin.getLogger().warning("Could not create migration marker: " + e.getMessage());
            }
            return;
        }

        plugin.getLogger().info("========================================");
        plugin.getLogger().info("Starting data migration from .dat files to database...");
        plugin.getLogger().info("Players to migrate: " + loadedHistory.size());
        plugin.getLogger().info("IP records to migrate: " + loadedIPs.size());
        plugin.getLogger().info("========================================");

        try {
            dbManager.migrateFromFileSystem(loadedHistory, loadedIPs);

            plugin.getLogger().info("========================================");
            plugin.getLogger().info("Migration completed successfully!");
            plugin.getLogger().info("========================================");

            // Create migration marker file
            try {
                migrationMarker.createNewFile();
                plugin.getLogger().info("Created migration marker file");
            } catch (Exception e) {
                plugin.getLogger().warning("Could not create migration marker: " + e.getMessage());
            }

            // Handle old files based on config
            boolean keepOldFiles = plugin.getConfig().getBoolean("database.migration.keep-old-files", true);
            if (keepOldFiles) {
                plugin.getLogger().info("Old .dat files kept for backup");
                plugin.getLogger().info("Set 'database.migration.keep-old-files: false' to remove them");
            } else {
                archiveOldFiles(plugin);
            }

        } catch (Exception e) {
            plugin.getLogger().severe("Migration failed: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void initializeEncryption(JavaPlugin plugin) throws Exception {
        File keyFile = new File(plugin.getDataFolder(), "security.key");

        if (keyFile.exists()) {
            byte[] keyBytes = Files.readAllBytes(keyFile.toPath());
            encryptionKey = new SecretKeySpec(keyBytes, "AES");
            plugin.getLogger().info("Loaded existing encryption key from: " + keyFile.getName());
        } else {
            plugin.getLogger().severe("Security key file not found: " + keyFile.getAbsolutePath());
            plugin.getLogger().severe("Cannot decrypt old .dat files without the security.key file!");
            throw new Exception("Missing security.key file for decryption");
        }
    }

    private static String decryptData(String encryptedData) {
        try {
            byte[] decodedData = Base64.getDecoder().decode(encryptedData);
            byte[] decryptedData = decryptCipher.get().doFinal(decodedData);
            return new String(decryptedData, StandardCharsets.UTF_8);
        } catch (BadPaddingException e) {
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean loadOldDatFiles(JavaPlugin plugin,
                                           Map<String, List<PunishmentGuiPlugin.PunishmentRecord>> history,
                                           Map<String, String> ips) {
        boolean foundData = false;
        Gson gson = PunishmentGuiPlugin.gson;

        if (gson == null) {
            gson = new com.google.gson.GsonBuilder().setPrettyPrinting().create();
        }

        // 1. Load from main plugin folder (root .dat files)
        File pluginFolder = plugin.getDataFolder();
        File[] rootDatFiles = pluginFolder.listFiles((dir, name) ->
                name.endsWith(".dat") && !name.equals(".migration_completed"));

        if (rootDatFiles != null && rootDatFiles.length > 0) {
            plugin.getLogger().info("Found " + rootDatFiles.length + " .dat files in root folder");

            for (File datFile : rootDatFiles) {
                try {
                    String fileName = datFile.getName();
                    plugin.getLogger().info("Reading: " + fileName);

                    // Read and decrypt file content
                    String content = readAndDecryptFile(datFile, plugin);

                    if (content == null || content.trim().isEmpty()) {
                        plugin.getLogger().warning("  Failed to decrypt or file is empty: " + fileName);
                        continue;
                    }

                    // Determine file type and load accordingly
                    if (fileName.toLowerCase().contains("ip")) {
                        foundData |= loadIPFile(plugin, gson, fileName, content, ips);
                    } else if (fileName.toLowerCase().contains("ban") ||
                            fileName.toLowerCase().contains("mute")) {
                        foundData |= loadPunishmentListFile(plugin, gson, fileName, content, history);
                    } else {
                        // Try to auto-detect format
                        foundData |= autoDetectAndLoad(plugin, gson, fileName, content, history, ips);
                    }

                } catch (Exception e) {
                    plugin.getLogger().warning("Error processing " + datFile.getName() + ": " + e.getMessage());
                    e.printStackTrace();
                }
            }
        }

        // 2. Load from punishment_data subfolder
        File punishmentDataFolder = new File(pluginFolder, "punishment_data");
        if (punishmentDataFolder.exists() && punishmentDataFolder.isDirectory()) {
            File[] playerDatFiles = punishmentDataFolder.listFiles((dir, name) -> name.endsWith(".dat"));

            if (playerDatFiles != null && playerDatFiles.length > 0) {
                plugin.getLogger().info("Found " + playerDatFiles.length + " player .dat files in punishment_data/");

                for (File datFile : playerDatFiles) {
                    try {
                        String fileName = datFile.getName();
                        String playerName = fileName.replace(".dat", "");

                        plugin.getLogger().info("Reading: punishment_data/" + fileName);

                        // Read and decrypt file content
                        String content = readAndDecryptFile(datFile, plugin);

                        if (content == null || content.trim().isEmpty()) {
                            plugin.getLogger().warning("  Failed to decrypt: " + fileName);
                            continue;
                        }

                        Type type = new TypeToken<List<PunishmentGuiPlugin.PunishmentRecord>>(){}.getType();
                        List<PunishmentGuiPlugin.PunishmentRecord> records = gson.fromJson(content, type);

                        if (records != null && !records.isEmpty()) {
                            String key = playerName.toLowerCase();
                            if (history.containsKey(key)) {
                                history.get(key).addAll(records);
                                plugin.getLogger().info("  Merged " + records.size() + " records for " + playerName);
                            } else {
                                history.put(key, records);
                                plugin.getLogger().info("  Loaded " + records.size() + " records for " + playerName);
                            }
                            foundData = true;
                        }

                    } catch (JsonSyntaxException e) {
                        plugin.getLogger().warning("JSON error in " + datFile.getName() + ": " + e.getMessage());
                    } catch (Exception e) {
                        plugin.getLogger().warning("Error reading punishment_data/" + datFile.getName() + ": " + e.getMessage());
                        e.printStackTrace();
                    }
                }
            }
        } else {
            plugin.getLogger().info("No punishment_data/ folder found");
        }

        if (foundData) {
            plugin.getLogger().info("Successfully loaded old data:");
            plugin.getLogger().info("  Total players with history: " + history.size());
            plugin.getLogger().info("  Total IP records: " + ips.size());

            int totalRecords = 0;
            for (List<PunishmentGuiPlugin.PunishmentRecord> records : history.values()) {
                totalRecords += records.size();
            }
            plugin.getLogger().info("  Total punishment records: " + totalRecords);
        }

        return foundData;
    }

    private static String readAndDecryptFile(File file, JavaPlugin plugin) {
        try {
            // Read file as raw bytes
            byte[] fileBytes = Files.readAllBytes(file.toPath());
            String rawContent = new String(fileBytes, StandardCharsets.UTF_8);

            // Check if it looks like JSON (already decrypted/unencrypted)
            String trimmed = rawContent.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                plugin.getLogger().info("  File appears to be unencrypted JSON");
                return rawContent;
            }

            // Try to decrypt
            plugin.getLogger().info("  Attempting to decrypt...");
            String decrypted = decryptData(rawContent);

            if (decrypted != null) {
                plugin.getLogger().info("  ✓ Successfully decrypted");
                return decrypted;
            } else {
                plugin.getLogger().warning("  Failed to decrypt - wrong key or corrupted data");
                return null;
            }

        } catch (IOException e) {
            plugin.getLogger().warning("  Error reading file: " + e.getMessage());
            return null;
        }
    }

    private static boolean loadIPFile(JavaPlugin plugin, Gson gson, String fileName,
                                      String content, Map<String, String> ips) {
        try {
            Type type = new TypeToken<Map<String, String>>(){}.getType();
            Map<String, String> loadedIPMap = gson.fromJson(content, type);

            if (loadedIPMap != null && !loadedIPMap.isEmpty()) {
                ips.putAll(loadedIPMap);
                plugin.getLogger().info("  ✓ Loaded " + loadedIPMap.size() + " IP records from " + fileName);
                return true;
            }
        } catch (JsonSyntaxException e) {
            plugin.getLogger().warning("  Failed to parse as IP map: " + e.getMessage());
        }
        return false;
    }

    private static boolean loadPunishmentListFile(JavaPlugin plugin, Gson gson, String fileName,
                                                  String content, Map<String, List<PunishmentGuiPlugin.PunishmentRecord>> history) {
        try {
            Type type = new TypeToken<List<PunishmentGuiPlugin.PunishmentRecord>>(){}.getType();
            List<PunishmentGuiPlugin.PunishmentRecord> records = gson.fromJson(content, type);

            if (records != null && !records.isEmpty()) {
                // Group by player name
                Map<String, List<PunishmentGuiPlugin.PunishmentRecord>> grouped = new HashMap<>();
                for (PunishmentGuiPlugin.PunishmentRecord record : records) {
                    String playerName = record.playerName != null ? record.playerName.toLowerCase() : "unknown";
                    grouped.computeIfAbsent(playerName, k -> new ArrayList<>()).add(record);
                }

                // Merge into history
                for (Map.Entry<String, List<PunishmentGuiPlugin.PunishmentRecord>> entry : grouped.entrySet()) {
                    if (history.containsKey(entry.getKey())) {
                        history.get(entry.getKey()).addAll(entry.getValue());
                    } else {
                        history.put(entry.getKey(), entry.getValue());
                    }
                }

                plugin.getLogger().info("  ✓ Loaded " + records.size() + " records from " + fileName);
                return true;
            }
        } catch (JsonSyntaxException e) {
            plugin.getLogger().warning("  Failed to parse as punishment list, Highest chance empty file");
        }
        return false;
    }

    private static boolean autoDetectAndLoad(JavaPlugin plugin, Gson gson, String fileName, String content,
                                             Map<String, List<PunishmentGuiPlugin.PunishmentRecord>> history,
                                             Map<String, String> ips) {
        // Try as array first
        if (content.trim().startsWith("[")) {
            return loadPunishmentListFile(plugin, gson, fileName, content, history);
        }
        // Try as object (IP map)
        else if (content.trim().startsWith("{")) {
            return loadIPFile(plugin, gson, fileName, content, ips);
        }

        plugin.getLogger().warning("  Unknown format for " + fileName);
        return false;
    }

    private static void archiveOldFiles(JavaPlugin plugin) {
        try {
            File dataFolder = plugin.getDataFolder();
            File archiveFolder = new File(dataFolder, "punishment_data_archive");

            if (!archiveFolder.exists()) {
                archiveFolder.mkdirs();
            }

            // Archive root .dat files (except security key)
            File[] rootDatFiles = dataFolder.listFiles((dir, name) ->
                    name.endsWith(".dat") && !name.equals(".migration_completed"));

            if (rootDatFiles != null) {
                for (File file : rootDatFiles) {
                    File archiveFile = new File(archiveFolder, file.getName());
                    java.nio.file.Files.move(file.toPath(), archiveFile.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                plugin.getLogger().info("Archived " + rootDatFiles.length + " root .dat files");
            }

            // Archive punishment_data folder
            File punishmentDataFolder = new File(dataFolder, "punishment_data");
            if (punishmentDataFolder.exists() && punishmentDataFolder.isDirectory()) {
                File[] datFiles = punishmentDataFolder.listFiles((dir, name) -> name.endsWith(".dat"));

                if (datFiles != null) {
                    File archivePunishmentData = new File(archiveFolder, "punishment_data");
                    if (!archivePunishmentData.exists()) {
                        archivePunishmentData.mkdirs();
                    }

                    for (File file : datFiles) {
                        File archiveFile = new File(archivePunishmentData, file.getName());
                        java.nio.file.Files.move(file.toPath(), archiveFile.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                    plugin.getLogger().info("Archived " + datFiles.length + " files from punishment_data/");
                }
            }

            plugin.getLogger().info("All .dat files archived to punishment_data_archive/");

        } catch (Exception e) {
            plugin.getLogger().warning("Error archiving old files: " + e.getMessage());
        }
    }

    public static void initializePointsSystem(JavaPlugin plugin) {
        PointsManager.ensureConfigDefaults(plugin.getConfig());
        plugin.saveConfig();

        if (plugin.getConfig().getBoolean("point-system.enabled", true)) {
            plugin.getLogger().info("✓ Points system enabled");
            plugin.getLogger().info("Configured thresholds: " +
                    plugin.getConfig().getMapList("point-system.thresholds").size());
        } else {
            plugin.getLogger().info("Points system disabled");
        }
    }

    public static void shutdownDatabase(JavaPlugin plugin) {
        if (PunishmentGuiPlugin.databaseManager != null) {
            plugin.getLogger().info("Closing database connection...");
            PunishmentGuiPlugin.databaseManager.close();
            plugin.getLogger().info("✓ Database connection closed");
        }
    }

    public static void addPointsCommands(JavaPlugin plugin) {
        plugin.getCommand("points").setExecutor((sender, command, label, args) -> {
            if (!sender.hasPermission("punishmentsystem.points")) {
                sender.sendMessage("§cYou don't have permission to use this command!");
                return true;
            }

            if (PunishmentGuiPlugin.databaseManager == null) {
                sender.sendMessage("§cDatabase is not enabled! Enable it in config.yml");
                return true;
            }

            if (args.length == 0) {
                sender.sendMessage("§6=== Points System Commands ===");
                sender.sendMessage("§e/punishpoints <player> §7- View player points");
                sender.sendMessage("§e/punishpoints top [limit] §7- View top offenders");
                sender.sendMessage("§e/punishpoints set <player> <points> §7- Set player points");
                sender.sendMessage("§e/punishpoints reset <player> §7- Reset player points");
                sender.sendMessage("§e/punishpoints ips <player> §7- View player's IPs");
                sender.sendMessage("§e/punishpoints players <ip> §7- View players on IP");
                sender.sendMessage("§e/punishpoints migrate §7- Force re-migrate from .dat files");
                return true;
            }

            String subCmd = args[0].toLowerCase();

            // Handle migration command
            if (subCmd.equals("migrate")) {
                if (!sender.hasPermission("punishmentsystem.points.admin")) {
                    sender.sendMessage("§cYou don't have permission to run migration!");
                    return true;
                }

                sender.sendMessage("§6Starting manual migration from .dat files...");
                sender.sendMessage("§7Check console for detailed progress.");

                plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
                    try {
                        // Delete migration marker to allow re-migration
                        File marker = new File(plugin.getDataFolder(), ".migration_completed");
                        if (marker.exists()) {
                            marker.delete();
                            plugin.getLogger().info("Removed existing migration marker");
                        }

                        // Run migration
                        migrateOldData(plugin, PunishmentGuiPlugin.databaseManager);

                        sender.sendMessage("§aMigration completed! Check console for details.");
                    } catch (Exception e) {
                        sender.sendMessage("§cMigration failed: " + e.getMessage());
                        e.printStackTrace();
                    }
                });

                return true;
            }

            try {
                if (subCmd.equals("top")) {
                    int limit = 10;
                    if (args.length > 1) {
                        try {
                            limit = Integer.parseInt(args[1]);
                            limit = Math.min(Math.max(limit, 1), 50);
                        } catch (NumberFormatException ignored) {}
                    }

                    var topOffenders = PunishmentGuiPlugin.databaseManager.getTopOffenders(limit);
                    sender.sendMessage("§6=== Top " + limit + " Offenders ===");
                    int rank = 1;
                    for (var entry : topOffenders.entrySet()) {
                        sender.sendMessage(String.format("§e%d. §f%s §7- §c%d points",
                                rank++, entry.getKey(), entry.getValue()));
                    }
                    return true;
                }

                if (args.length < 2) {
                    sender.sendMessage("§cUsage: /punishpoints <player>");
                    return true;
                }

                String playerName = args[1];

                if (subCmd.equals("ips")) {
                    var ips = PunishmentGuiPlugin.databaseManager.getPlayerIPs(playerName);
                    sender.sendMessage("§6=== IPs for " + playerName + " ===");
                    if (ips.isEmpty()) {
                        sender.sendMessage("§7No IP records found");
                    } else {
                        for (String ip : ips) {
                            sender.sendMessage("§e• §f" + ip);
                        }
                    }
                    return true;
                }

                if (subCmd.equals("players")) {
                    String ip = args[1];
                    var players = PunishmentGuiPlugin.databaseManager.getPlayersOnIP(ip);
                    sender.sendMessage("§6=== Players on IP " + ip + " ===");
                    if (players.isEmpty()) {
                        sender.sendMessage("§7No players found");
                    } else {
                        for (String player : players) {
                            int points = PunishmentGuiPlugin.databaseManager.getPlayerPoints(player);
                            sender.sendMessage("§e• §f" + player + " §7(" + points + " points)");
                        }
                    }
                    return true;
                }

                if (subCmd.equals("set") && args.length >= 3) {
                    if (!sender.hasPermission("punishmentsystem.points.admin")) {
                        sender.sendMessage("§cYou don't have permission to set points!");
                        return true;
                    }

                    int points = Integer.parseInt(args[2]);
                    int currentPoints = PunishmentGuiPlugin.databaseManager.getPlayerPoints(playerName);
                    int difference = points - currentPoints;

                    PunishmentGuiPlugin.databaseManager.updatePlayerPoints(
                            playerName, "manual", difference, "Manual adjustment by " + sender.getName());

                    sender.sendMessage(String.format("§aSet %s's points to %d (was %d)",
                            playerName, points, currentPoints));
                    return true;
                }

                if (subCmd.equals("reset")) {
                    if (!sender.hasPermission("punishmentsystem.points.admin")) {
                        sender.sendMessage("§cYou don't have permission to reset points!");
                        return true;
                    }

                    int currentPoints = PunishmentGuiPlugin.databaseManager.getPlayerPoints(playerName);
                    PunishmentGuiPlugin.databaseManager.updatePlayerPoints(
                            playerName, "manual", -currentPoints, "Points reset by " + sender.getName());

                    sender.sendMessage(String.format("§aReset %s's points (was %d)",
                            playerName, currentPoints));
                    return true;
                }

                int points = PunishmentGuiPlugin.databaseManager.getPlayerPoints(playerName);
                sender.sendMessage(String.format("§e%s §7has §c%d §7punishment points",
                        playerName, points));

            } catch (NumberFormatException e) {
                sender.sendMessage("§cInvalid number!");
            } catch (Exception e) {
                sender.sendMessage("§cError: " + e.getMessage());
                e.printStackTrace();
            }

            return true;
        });
    }
}