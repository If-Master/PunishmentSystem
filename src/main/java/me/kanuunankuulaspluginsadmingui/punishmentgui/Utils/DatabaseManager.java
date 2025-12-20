package me.kanuunankuulaspluginsadmingui.punishmentgui.Utils;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import org.bukkit.plugin.Plugin;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin.logDatabaseError;

public class DatabaseManager {
    private Connection connection;
    private final File dbFile;
    private final Plugin plugin;
    private final SecretKeySpec encryptionKey;
    private final SecureRandom secureRandom;

    public DatabaseManager(Plugin plugin) {
        this.plugin = plugin;
        this.dbFile = new File(plugin.getDataFolder(), "punishments.db");
        this.encryptionKey = generateOrLoadDatabaseKey();
        this.secureRandom = new SecureRandom();
    }

    private SecretKeySpec generateOrLoadDatabaseKey() {
        try {
            File keyFile = new File(plugin.getDataFolder(), "db_security.key");
            byte[] keyBytes;

            if (keyFile.exists()) {
                keyBytes = Files.readAllBytes(keyFile.toPath());
            } else {
                keyBytes = new byte[32];
                new java.security.SecureRandom().nextBytes(keyBytes);
                Files.write(keyFile.toPath(), keyBytes);
                keyFile.setReadOnly();
            }

            return new SecretKeySpec(keyBytes, "AES");
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize database encryption", e);
        }
    }

    private String encrypt(String data) throws Exception {
        if (data == null) return null;
        Cipher cipher = Cipher.getInstance("AES");
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey);
        byte[] encrypted = cipher.doFinal(data.getBytes());
        return Base64.getEncoder().encodeToString(encrypted);
    }

    private String decrypt(String encryptedData) throws Exception {
        if (encryptedData == null) return null;
        Cipher cipher = Cipher.getInstance("AES");
        cipher.init(Cipher.DECRYPT_MODE, encryptionKey);
        byte[] decoded = Base64.getDecoder().decode(encryptedData);
        byte[] decrypted = cipher.doFinal(decoded);
        return new String(decrypted);
    }

    public void connect() throws SQLException {
        if (connection != null && !connection.isClosed()) {
            return;
        }

        if (!dbFile.getParentFile().exists()) {
            dbFile.getParentFile().mkdirs();
        }

        String url = "jdbc:sqlite:" + dbFile.getAbsolutePath();
        connection = DriverManager.getConnection(url);

        try (Statement stmt = connection.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON");
            stmt.execute("PRAGMA journal_mode = WAL");
        }

        createTables();
        migrateDatabase();
    }

    private void createTables() throws SQLException {
        String playerIPsTable = """
        CREATE TABLE IF NOT EXISTS player_ips (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            player_name TEXT NOT NULL COLLATE NOCASE,
            player_uuid TEXT NOT NULL,
            ip_address TEXT NOT NULL,
            first_seen TEXT NOT NULL,
            last_seen TEXT NOT NULL,
            UNIQUE(player_name, ip_address)
        )
    """;

        String ipPlayersTable = """
        CREATE TABLE IF NOT EXISTS ip_players (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            ip_address TEXT NOT NULL,
            player_name TEXT NOT NULL COLLATE NOCASE,
            player_uuid TEXT NOT NULL,
            first_seen TEXT NOT NULL,
            last_seen TEXT NOT NULL,
            UNIQUE(ip_address, player_name)
        )
    """;

        // Note: case_id will be added by migrateDatabase() if table already exists
        String punishmentsTable = """
        CREATE TABLE IF NOT EXISTS punishments (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            player_name TEXT NOT NULL COLLATE NOCASE,
            player_uuid TEXT NOT NULL,
            punishment_type TEXT NOT NULL,
            reason_encrypted TEXT NOT NULL,
            duration TEXT,
            staff_member TEXT NOT NULL,
            staff_uuid TEXT NOT NULL,
            player_ip_encrypted TEXT,
            timestamp TEXT NOT NULL,
            active BOOLEAN DEFAULT 1,
            points INTEGER DEFAULT 0
        )
    """;

        String playerPointsTable = """
        CREATE TABLE IF NOT EXISTS player_points (
            player_name TEXT PRIMARY KEY COLLATE NOCASE,
            player_uuid TEXT NOT NULL,
            total_points INTEGER DEFAULT 0,
            last_updated TEXT NOT NULL
        )
    """;

        String pointHistoryTable = """
        CREATE TABLE IF NOT EXISTS point_history (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            player_name TEXT NOT NULL COLLATE NOCASE,
            points_change INTEGER NOT NULL,
            new_total INTEGER NOT NULL,
            reason_encrypted TEXT NOT NULL,
            timestamp TEXT NOT NULL
        )
    """;

        String ipBansTable = """
        CREATE TABLE IF NOT EXISTS ip_bans (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            ip_address TEXT UNIQUE NOT NULL,
            reason_encrypted TEXT NOT NULL,
            staff_member TEXT NOT NULL,
            staff_uuid TEXT NOT NULL,
            timestamp TEXT NOT NULL,
            expiry_time INTEGER DEFAULT 0,
            active BOOLEAN DEFAULT 1
        )
    """;

        String errorLogTable = """
        CREATE TABLE IF NOT EXISTS error_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            timestamp TEXT NOT NULL,
            log_level TEXT NOT NULL,
            source TEXT NOT NULL,
            message TEXT NOT NULL,
            stack_trace TEXT,
            additional_data TEXT
        )
    """;

        try (Statement stmt = connection.createStatement()) {
            // Create all tables first
            stmt.execute(playerIPsTable);
            stmt.execute(ipPlayersTable);
            stmt.execute(punishmentsTable);
            stmt.execute(playerPointsTable);
            stmt.execute(pointHistoryTable);
            stmt.execute(ipBansTable);
            stmt.execute(errorLogTable);

            // Create basic indexes (not case_id yet - that comes after migration)
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_player_name ON punishments(player_name)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_player_uuid ON punishments(player_uuid)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_timestamp ON punishments(timestamp)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_active ON punishments(active)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_total_points ON player_points(total_points)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_player_history ON point_history(player_name)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_history_timestamp ON point_history(timestamp)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ip_address ON ip_bans(ip_address)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_ban_active ON ip_bans(active)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_error_timestamp ON error_logs(timestamp)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_error_level ON error_logs(log_level)");
        }

        plugin.getLogger().info("Database tables created successfully");
    }

    private void migrateDatabase() throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            // Check what columns exist in the punishments table
            ResultSet rsPunishments = stmt.executeQuery("PRAGMA table_info(punishments)");
            boolean hasReasonEncrypted = false;
            boolean hasPlayerIPEncrypted = false;
            boolean hasCaseId = false;

            while (rsPunishments.next()) {
                String columnName = rsPunishments.getString("name");
                if ("reason_encrypted".equals(columnName)) {
                    hasReasonEncrypted = true;
                } else if ("player_ip_encrypted".equals(columnName)) {
                    hasPlayerIPEncrypted = true;
                } else if ("case_id".equals(columnName)) {
                    hasCaseId = true;
                }
            }
            rsPunishments.close();

            // Add case_id column if it doesn't exist
            if (!hasCaseId) {
                plugin.getLogger().info("Adding case_id column to punishments table...");
                try {
                    stmt.execute("ALTER TABLE punishments ADD COLUMN case_id TEXT");
                    plugin.getLogger().info("✓ case_id column added successfully");

                    // Now create the index and unique constraint
                    stmt.execute("CREATE INDEX IF NOT EXISTS idx_case_id ON punishments(case_id)");
                    // Note: Can't add UNIQUE constraint to existing column in SQLite easily
                    // But the index will help performance

                    plugin.getLogger().info("✓ case_id index created successfully");
                } catch (SQLException e) {
                    plugin.getLogger().warning("Could not add case_id column: " + e.getMessage());
                }
            } else {
                // case_id already exists, make sure index exists
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_case_id ON punishments(case_id)");
            }

            // Handle encryption migration if needed
            if (!hasReasonEncrypted || !hasPlayerIPEncrypted) {
                plugin.getLogger().info("Migrating punishments table to encrypted columns...");

                try {
                    // Check if old columns exist
                    boolean hasOldReason = false;
                    boolean hasOldIP = false;

                    ResultSet rsCheck = stmt.executeQuery("PRAGMA table_info(punishments)");
                    while (rsCheck.next()) {
                        String columnName = rsCheck.getString("name");
                        if ("reason".equals(columnName)) hasOldReason = true;
                        if ("player_ip".equals(columnName)) hasOldIP = true;
                    }
                    rsCheck.close();

                    if (!hasReasonEncrypted && hasOldReason) {
                        plugin.getLogger().info("Migrating reason column to encrypted...");
                        stmt.execute("ALTER TABLE punishments ADD COLUMN reason_encrypted TEXT");

                        // Copy and encrypt data
                        ResultSet rs = stmt.executeQuery("SELECT id, reason FROM punishments WHERE reason IS NOT NULL");
                        while (rs.next()) {
                            int id = rs.getInt("id");
                            String reason = rs.getString("reason");
                            if (reason != null) {
                                String encrypted = encrypt(reason);
                                try (java.sql.PreparedStatement pstmt = connection.prepareStatement(
                                        "UPDATE punishments SET reason_encrypted = ? WHERE id = ?")) {
                                    pstmt.setString(1, encrypted);
                                    pstmt.setInt(2, id);
                                    pstmt.executeUpdate();
                                }
                            }
                        }
                        rs.close();
                        plugin.getLogger().info("✓ Reason column migrated");
                    }

                    if (!hasPlayerIPEncrypted && hasOldIP) {
                        plugin.getLogger().info("Migrating player_ip column to encrypted...");
                        stmt.execute("ALTER TABLE punishments ADD COLUMN player_ip_encrypted TEXT");

                        // Copy and encrypt data
                        ResultSet rs = stmt.executeQuery("SELECT id, player_ip FROM punishments WHERE player_ip IS NOT NULL");
                        while (rs.next()) {
                            int id = rs.getInt("id");
                            String ip = rs.getString("player_ip");
                            if (ip != null) {
                                String encrypted = encrypt(ip);
                                try (java.sql.PreparedStatement pstmt = connection.prepareStatement(
                                        "UPDATE punishments SET player_ip_encrypted = ? WHERE id = ?")) {
                                    pstmt.setString(1, encrypted);
                                    pstmt.setInt(2, id);
                                    pstmt.executeUpdate();
                                }
                            }
                        }
                        rs.close();
                        plugin.getLogger().info("✓ Player IP column migrated");
                    }

                    plugin.getLogger().info("✓ Encryption migration completed");
                } catch (Exception e) {
                    plugin.getLogger().severe("Error during encryption migration: " + e.getMessage());
                    e.printStackTrace();
                }
            }
        }
    }
    // ==================== CASE ID SYSTEM ====================

    /**
     * Generates a unique case ID based on config settings
     * @return A unique case ID string
     */
    public String generateUniqueCaseId() throws SQLException {
        if (!plugin.getConfig().getBoolean("case-id-system.enabled", false)) {
            return null;
        }

        String prefix = plugin.getConfig().getString("case-id-system.prefix", "CASE");
        int length = plugin.getConfig().getInt("case-id-system.id-length", 6);
        String charSet = plugin.getConfig().getString("case-id-system.character-set", "ALPHANUMERIC");

        String characters;
        switch (charSet.toUpperCase()) {
            case "NUMERIC":
                characters = "0123456789";
                break;
            case "ALPHA":
                characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
                break;
            case "ALPHANUMERIC":
            default:
                characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
                break;
        }

        String caseId;
        int attempts = 0;
        int maxAttempts = 100;

        do {
            StringBuilder randomPart = new StringBuilder(length);
            for (int i = 0; i < length; i++) {
                randomPart.append(characters.charAt(secureRandom.nextInt(characters.length())));
            }
            caseId = prefix + "-" + randomPart.toString();
            attempts++;

            if (attempts > maxAttempts) {
                throw new SQLException("Failed to generate unique case ID after " + maxAttempts + " attempts");
            }
        } while (caseIdExists(caseId));

        return caseId;
    }

    /**
     * Checks if a case ID already exists in the database
     */
    private boolean caseIdExists(String caseId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM punishments WHERE case_id = ?";
        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, caseId);
            ResultSet rs = pstmt.executeQuery();
            return rs.next() && rs.getInt(1) > 0;
        }
    }

    /**
     * Retrieves a punishment record by case ID
     * This method can be called by other plugins
     */
    public PunishmentGuiPlugin.PunishmentRecord getPunishmentByCaseId(String caseId) throws Exception {
        String sql = "SELECT * FROM punishments WHERE case_id = ?";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, caseId);
            ResultSet rs = pstmt.executeQuery();

            if (rs.next()) {
                String decryptedReason = decrypt(rs.getString("reason_encrypted"));
                String decryptedIP = decrypt(rs.getString("player_ip_encrypted"));

                PunishmentGuiPlugin.PunishmentRecord record = new PunishmentGuiPlugin.PunishmentRecord(
                        rs.getString("player_name"),
                        rs.getString("player_uuid"),
                        rs.getString("punishment_type"),
                        decryptedReason,
                        rs.getString("duration"),
                        rs.getString("staff_member"),
                        rs.getString("staff_uuid"),
                        decryptedIP
                );
                record.timestamp = rs.getString("timestamp");
                record.active = rs.getBoolean("active");
                record.caseId = rs.getString("case_id");
                return record;
            }
        }
        return null;
    }

    /**
     * Gets all case IDs for a specific player
     */
    public List<String> getPlayerCaseIds(String playerName) throws SQLException {
        List<String> caseIds = new ArrayList<>();
        String sql = "SELECT case_id FROM punishments WHERE player_name = ? COLLATE NOCASE AND case_id IS NOT NULL ORDER BY timestamp DESC";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, playerName);
            ResultSet rs = pstmt.executeQuery();

            while (rs.next()) {
                caseIds.add(rs.getString("case_id"));
            }
        }
        return caseIds;
    }

    // ==================== ERROR LOGGING ====================

    public void logError(String level, String source, String message, String stackTrace, String additionalData) {
        String sql = """
            INSERT INTO error_logs (timestamp, log_level, source, message, stack_trace, additional_data)
            VALUES (?, ?, ?, ?, ?, ?)
        """;

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, LocalDateTime.now().toString());
            pstmt.setString(2, level);
            pstmt.setString(3, source);
            pstmt.setString(4, message);
            pstmt.setString(5, stackTrace);
            pstmt.setString(6, additionalData);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("CRITICAL: Failed to log error to database: " + e.getMessage());
            e.printStackTrace();
        }
    }

    public void logError(String level, String source, String message) {
        logError(level, source, message, null, null);
    }

    public void logErrorWithException(String source, String message, Exception exception) {
        StringBuilder stackTrace = new StringBuilder();
        stackTrace.append(exception.getClass().getName()).append(": ").append(exception.getMessage()).append("\n");
        for (StackTraceElement element : exception.getStackTrace()) {
            stackTrace.append("  at ").append(element.toString()).append("\n");
        }
        logError("ERROR", source, message, stackTrace.toString(), null);
    }

    public List<Map<String, String>> getRecentErrors(int limit) {
        List<Map<String, String>> errors = new ArrayList<>();
        String sql = "SELECT * FROM error_logs ORDER BY timestamp DESC LIMIT ?";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setInt(1, limit);
            ResultSet rs = pstmt.executeQuery();

            while (rs.next()) {
                Map<String, String> error = new HashMap<>();
                error.put("timestamp", rs.getString("timestamp"));
                error.put("level", rs.getString("log_level"));
                error.put("source", rs.getString("source"));
                error.put("message", rs.getString("message"));
                error.put("stack_trace", rs.getString("stack_trace"));
                errors.add(error);
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Error retrieving error logs: " + e.getMessage());
        }

        return errors;
    }

    public void cleanOldErrorLogs(int daysToKeep) {
        String sql = "DELETE FROM error_logs WHERE timestamp < datetime('now', '-' || ? || ' days')";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setInt(1, daysToKeep);
            int deleted = pstmt.executeUpdate();
            if (deleted > 0) {
                plugin.getLogger().info("Cleaned up " + deleted + " old error logs");
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("Error cleaning old error logs: " + e.getMessage());
        }
    }

    // ==================== DATABASE BACKUPS ====================

    public void createDailyBackup() {
        try {
            File backupDir = new File(plugin.getDataFolder(), "backups");
            if (!backupDir.exists()) {
                backupDir.mkdirs();
            }

            String dateStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
            File dailyBackup = new File(backupDir, "punishments_" + dateStr + ".bak_D");

            Files.copy(dbFile.toPath(), dailyBackup.toPath(), StandardCopyOption.REPLACE_EXISTING);

            plugin.getLogger().info("✓ Daily backup created: " + dailyBackup.getName());

            cleanOldBackups(backupDir, ".bak_D", 7);

        } catch (IOException e) {
            plugin.getLogger().severe("Failed to create daily backup: " + e.getMessage());
            logErrorWithException("DatabaseManager", "Failed to create daily backup", (Exception) e);
        }
    }

    public void createWeeklyBackup() {
        try {
            File backupDir = new File(plugin.getDataFolder(), "backups");
            if (!backupDir.exists()) {
                backupDir.mkdirs();
            }

            String dateStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
            File weeklyBackup = new File(backupDir, "punishments_" + dateStr + ".bak_W");

            Files.copy(dbFile.toPath(), weeklyBackup.toPath(), StandardCopyOption.REPLACE_EXISTING);

            plugin.getLogger().info("✓ Weekly backup created: " + weeklyBackup.getName());

            cleanOldBackups(backupDir, ".bak_W", 28);

        } catch (IOException e) {
            plugin.getLogger().severe("Failed to create weekly backup: " + e.getMessage());
            logErrorWithException("DatabaseManager", "Failed to create weekly backup", (Exception) e);
        }
    }

    private void cleanOldBackups(File backupDir, String extension, int daysToKeep) {
        File[] backups = backupDir.listFiles((dir, name) -> name.endsWith(extension));
        if (backups == null) return;

        long cutoffTime = System.currentTimeMillis() - (daysToKeep * 24L * 60L * 60L * 1000L);

        for (File backup : backups) {
            if (backup.lastModified() < cutoffTime) {
                if (backup.delete()) {
                    plugin.getLogger().info("Deleted old backup: " + backup.getName());
                }
            }
        }
    }

    public void restoreFromBackup(File backupFile) throws IOException, SQLException {
        if (!backupFile.exists()) {
            throw new IOException("Backup file does not exist: " + backupFile.getName());
        }

        if (connection != null && !connection.isClosed()) {
            connection.close();
        }

        File safetyBackup = new File(plugin.getDataFolder(), "punishments_before_restore.db");
        if (dbFile.exists()) {
            Files.copy(dbFile.toPath(), safetyBackup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }

        Files.copy(backupFile.toPath(), dbFile.toPath(), StandardCopyOption.REPLACE_EXISTING);

        connect();

        plugin.getLogger().info("✓ Database restored from: " + backupFile.getName());
        plugin.getLogger().info("Safety backup created at: " + safetyBackup.getName());
    }

    // ==================== ORIGINAL METHODS ====================

    public void savePunishment(PunishmentGuiPlugin.PunishmentRecord record, int points) throws Exception {
        String encryptedReason = encrypt(record.reason);
        String encryptedIP = encrypt(record.playerIP);
        String caseId = generateUniqueCaseId();

        String sql = """
            INSERT INTO punishments 
            (case_id, player_name, player_uuid, punishment_type, reason_encrypted, duration, 
             staff_member, staff_uuid, player_ip_encrypted, timestamp, active, points)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """;

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, caseId);
            pstmt.setString(2, record.playerName);
            pstmt.setString(3, record.playerUUID);
            pstmt.setString(4, record.punishmentType);
            pstmt.setString(5, encryptedReason);
            pstmt.setString(6, record.duration);
            pstmt.setString(7, record.staffMember);
            pstmt.setString(8, record.staffUUID);
            pstmt.setString(9, encryptedIP);
            pstmt.setString(10, record.timestamp);
            pstmt.setBoolean(11, record.active);
            pstmt.setInt(12, points);
            pstmt.executeUpdate();
        }

        // Store the case ID in the record for later use
        record.caseId = caseId;

        if (!record.playerIP.equals("Unknown")) {
            updateIPTracking(record.playerName, record.playerUUID, record.playerIP);
        }

        updatePlayerPoints(record.playerName, record.playerUUID, points, record.punishmentType);
    }

    public void updateIPTracking(String playerName, String playerUUID, String ipAddress) throws SQLException {
        String timestamp = LocalDateTime.now().toString();

        String upsertPlayerIP = """
            INSERT INTO player_ips (player_name, player_uuid, ip_address, first_seen, last_seen)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(player_name, ip_address) DO UPDATE SET
                last_seen = ?,
                player_uuid = ?
        """;

        try (PreparedStatement pstmt = connection.prepareStatement(upsertPlayerIP)) {
            pstmt.setString(1, playerName);
            pstmt.setString(2, playerUUID);
            pstmt.setString(3, ipAddress);
            pstmt.setString(4, timestamp);
            pstmt.setString(5, timestamp);
            pstmt.setString(6, timestamp);
            pstmt.setString(7, playerUUID);
            pstmt.executeUpdate();
        }

        String upsertIPPlayer = """
            INSERT INTO ip_players (ip_address, player_name, player_uuid, first_seen, last_seen)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(ip_address, player_name) DO UPDATE SET
                last_seen = ?,
                player_uuid = ?
        """;

        try (PreparedStatement pstmt = connection.prepareStatement(upsertIPPlayer)) {
            pstmt.setString(1, ipAddress);
            pstmt.setString(2, playerName);
            pstmt.setString(3, playerUUID);
            pstmt.setString(4, timestamp);
            pstmt.setString(5, timestamp);
            pstmt.setString(6, timestamp);
            pstmt.setString(7, playerUUID);
            pstmt.executeUpdate();
        }
    }

    public void updatePlayerPoints(String playerName, String playerUUID, int points, String reason) throws Exception {
        int currentPoints = getPlayerPoints(playerName);
        int newTotal = currentPoints + points;

        String upsertSql = """
            INSERT INTO player_points (player_name, player_uuid, total_points, last_updated)
            VALUES (?, ?, ?, ?)
            ON CONFLICT(player_name) DO UPDATE SET
                total_points = ?,
                last_updated = ?,
                player_uuid = ?
        """;

        try (PreparedStatement pstmt = connection.prepareStatement(upsertSql)) {
            String timestamp = LocalDateTime.now().toString();
            pstmt.setString(1, playerName);
            pstmt.setString(2, playerUUID);
            pstmt.setInt(3, newTotal);
            pstmt.setString(4, timestamp);
            pstmt.setInt(5, newTotal);
            pstmt.setString(6, timestamp);
            pstmt.setString(7, playerUUID);
            pstmt.executeUpdate();
        }

        logPointChange(playerName, points, newTotal, reason);
    }

    private void logPointChange(String playerName, int pointsChange, int newTotal, String reason) throws Exception {
        String encryptedReason = encrypt(reason);

        String sql = """
            INSERT INTO point_history (player_name, points_change, new_total, reason_encrypted, timestamp)
            VALUES (?, ?, ?, ?, ?)
        """;

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, playerName);
            pstmt.setInt(2, pointsChange);
            pstmt.setInt(3, newTotal);
            pstmt.setString(4, encryptedReason);
            pstmt.setString(5, LocalDateTime.now().toString());
            pstmt.executeUpdate();
        }
    }

    public int getPlayerPoints(String playerName) throws SQLException {
        String sql = "SELECT total_points FROM player_points WHERE player_name = ? COLLATE NOCASE";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, playerName);
            ResultSet rs = pstmt.executeQuery();

            if (rs.next()) {
                return rs.getInt("total_points");
            }
        }
        return 0;
    }

    public List<PunishmentGuiPlugin.PunishmentRecord> getPlayerPunishments(String playerName) throws Exception {
        List<PunishmentGuiPlugin.PunishmentRecord> records = new ArrayList<>();
        String sql = "SELECT * FROM punishments WHERE player_name = ? COLLATE NOCASE ORDER BY timestamp DESC";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, playerName);
            ResultSet rs = pstmt.executeQuery();

            while (rs.next()) {
                String decryptedReason = decrypt(rs.getString("reason_encrypted"));
                String decryptedIP = decrypt(rs.getString("player_ip_encrypted"));

                PunishmentGuiPlugin.PunishmentRecord record = new PunishmentGuiPlugin.PunishmentRecord(
                        rs.getString("player_name"),
                        rs.getString("player_uuid"),
                        rs.getString("punishment_type"),
                        decryptedReason,
                        rs.getString("duration"),
                        rs.getString("staff_member"),
                        rs.getString("staff_uuid"),
                        decryptedIP
                );
                record.timestamp = rs.getString("timestamp");
                record.active = rs.getBoolean("active");
                record.caseId = rs.getString("case_id");
                records.add(record);
            }
        }
        return records;
    }

    public List<String> getPlayersOnIP(String ipAddress) throws SQLException {
        List<String> players = new ArrayList<>();
        String sql = "SELECT DISTINCT player_name FROM ip_players WHERE ip_address = ? ORDER BY last_seen DESC";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, ipAddress);
            ResultSet rs = pstmt.executeQuery();

            while (rs.next()) {
                players.add(rs.getString("player_name"));
            }
        }
        return players;
    }

    public List<String> getPlayerIPs(String playerName) throws SQLException {
        List<String> ips = new ArrayList<>();
        String sql = "SELECT DISTINCT ip_address FROM player_ips WHERE player_name = ? COLLATE NOCASE ORDER BY last_seen DESC";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, playerName);
            ResultSet rs = pstmt.executeQuery();

            while (rs.next()) {
                ips.add(rs.getString("ip_address"));
            }
        }
        return ips;
    }

    public String getLatestPlayerIP(String playerName) throws SQLException {
        String sql = "SELECT ip_address FROM player_ips WHERE player_name = ? COLLATE NOCASE ORDER BY last_seen DESC LIMIT 1";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, playerName);
            ResultSet rs = pstmt.executeQuery();

            if (rs.next()) {
                return rs.getString("ip_address");
            }
        }
        return "Unknown";
    }

    public void updatePunishmentStatus(int punishmentId, boolean active) throws SQLException {
        String sql = "UPDATE punishments SET active = ? WHERE id = ?";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setBoolean(1, active);
            pstmt.setInt(2, punishmentId);
            pstmt.executeUpdate();
        }
    }

    public void migrateFromFileSystem(Map<String, List<PunishmentGuiPlugin.PunishmentRecord>> punishmentHistory,
                                      Map<String, String> playerIPs) {
        int totalRecords = 0;
        int successCount = 0;
        int failCount = 0;

        plugin.getLogger().info("Starting migration from file system to database...");

        try {
            connection.setAutoCommit(false);

            for (Map.Entry<String, List<PunishmentGuiPlugin.PunishmentRecord>> entry : punishmentHistory.entrySet()) {
                for (PunishmentGuiPlugin.PunishmentRecord record : entry.getValue()) {
                    totalRecords++;
                    try {
                        int points = PointsManager.calculatePoints(record.punishmentType, plugin.getConfig());
                        savePunishment(record, points);
                        successCount++;

                        if (totalRecords % 100 == 0) {
                            connection.commit();
                            plugin.getLogger().info("Migrated " + totalRecords + " records...");
                        }
                    } catch (Exception e) {
                        failCount++;
                        plugin.getLogger().warning("Failed to migrate record for " + record.playerName +
                                ": " + e.getMessage());
                    }
                }
            }

            for (Map.Entry<String, String> entry : playerIPs.entrySet()) {
                try {
                    String playerName = entry.getKey();
                    String ipAddress = entry.getValue();

                    if (!ipAddress.equals("Unknown")) {
                        updateIPTracking(playerName, "migrated", ipAddress);
                    }
                } catch (Exception e) {
                    plugin.getLogger().warning("Failed to migrate IP for " + entry.getKey() +
                            ": " + e.getMessage());
                }
            }

            connection.commit();
            connection.setAutoCommit(true);

            plugin.getLogger().info("Migration completed successfully!");
            plugin.getLogger().info("Total records: " + totalRecords);
            plugin.getLogger().info("Successfully migrated: " + successCount);
            plugin.getLogger().info("Failed: " + failCount);

        } catch (Exception e) {
            try {
                connection.rollback();
                connection.setAutoCommit(true);
            } catch (SQLException rollbackEx) {
                plugin.getLogger().severe("Failed to rollback: " + rollbackEx.getMessage());
            }
            plugin.getLogger().severe("Migration failed: " + e.getMessage());
            e.printStackTrace();
        }
    }

    public Map<String, Integer> getTopOffenders(int limit) throws SQLException {
        Map<String, Integer> topOffenders = new LinkedHashMap<>();
        String sql = "SELECT player_name, total_points FROM player_points ORDER BY total_points DESC LIMIT ?";

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setInt(1, limit);
            ResultSet rs = pstmt.executeQuery();

            while (rs.next()) {
                topOffenders.put(rs.getString("player_name"), rs.getInt("total_points"));
            }
        }
        return topOffenders;
    }

    public void close() {
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("Error closing database: " + e.getMessage());
        }
    }

    public Connection getConnection() {
        return connection;
    }
}