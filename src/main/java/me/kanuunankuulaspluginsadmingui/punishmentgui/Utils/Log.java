package me.kanuunankuulaspluginsadmingui.punishmentgui.Utils;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.discord.Discord.*;

public class Log {
    public static void logPunishment(String playerName, String punishmentType, String reason, String duration, String staffMember) {
        logPunishment(playerName, punishmentType, reason, duration, staffMember, false);
    }

    /**
     * @param blocking if true the database save runs on the CALLING thread (call this from an async thread)
     *                 and the returned record already carries its case ID. If false it behaves like before:
     *                 saving happens in the background and the returned record has no case ID yet.
     */
    public static PunishmentGuiPlugin.PunishmentRecord logPunishment(String playerName, String punishmentType, String reason, String duration, String staffMember, boolean blocking) {
        try {
            String staffUUID = "Console";
            Player staffPlayer = Bukkit.getPlayer(staffMember);
            if (staffPlayer != null) {
                staffUUID = staffPlayer.getUniqueId().toString();
            }

            String playerUUID = "Unknown";
            String playerIP = "Unknown";

            Player targetPlayer = Bukkit.getPlayer(playerName);
            if (targetPlayer != null) {
                playerUUID = targetPlayer.getUniqueId().toString();
                playerIP = cleanIP(targetPlayer.getAddress().getAddress().getHostAddress());
            } else {
                OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(playerName);
                if (offlinePlayer.hasPlayedBefore()) {
                    playerUUID = offlinePlayer.getUniqueId().toString();
                }
                // Try to get IP from database
                if (databaseManager != null) {
                    try {
                        playerIP = databaseManager.getLatestPlayerIP(playerName);
                    } catch (Exception e) {
                        playerIP = "Unknown";
                    }
                }
            }

            PunishmentGuiPlugin.PunishmentRecord record = new PunishmentGuiPlugin.PunishmentRecord(
                    playerName,
                    playerUUID,
                    punishmentType,
                    reason,
                    duration,
                    staffMember,
                    staffUUID,
                    playerIP
            );

            int points = PointsManager.calculatePoints(punishmentType, getInstance().getConfig());

            // Save to database
            Runnable saveTask = () -> {
                boolean savedToDatabase = false;

                try {
                    if (databaseManager != null && getInstance().getConfig().getBoolean("database.enabled", true)) {
                        databaseManager.savePunishment(record, points);
                        savedToDatabase = true;

                        int totalPoints = databaseManager.getPlayerPoints(playerName);
                        PointsManager.checkPointThresholds(playerName, totalPoints, getInstance().getConfig());

                        getPluginLogger().info(String.format("Logged %s for %s to database (+%d points, total: %d)",
                                punishmentType, playerName, points, totalPoints));
                    } else {
                        // Database is disabled, log error
                        getPluginLogger().severe("Cannot save punishment - database is disabled!");
                        logError("LogPunishment", "Database is disabled, punishment not saved: " + punishmentType + " for " + playerName);
                    }
                } catch (Exception e) {
                    getPluginLogger().severe("Failed to save punishment to database: " + e.getMessage());
                    logDatabaseError("SavePunishment", e);
                    savedToDatabase = false;
                }

                // Discord notification (if enabled)
                if (discordActive && discordEnabled) {
                    try {
                        sendDiscordNotification(record);
                    } catch (Exception e) {
                        getPluginLogger().warning("Failed to send Discord notification: " + e.getMessage());
                        logError("DiscordNotification", "Failed to send notification: " + e.getMessage());
                    }
                }

                // Log warning if save failed
                if (!savedToDatabase) {
                    getPluginLogger().severe("CRITICAL: Punishment was not saved to database!");
                    logError("SavePunishment", "Punishment not saved - " + punishmentType + " for " + playerName + " by " + staffMember);
                }
            };

            if (blocking) {
                saveTask.run();
            } else {
                FoliaUtils.runAsync(getInstance(), saveTask);
            }
            return record;

        } catch (Exception e) {
            getPluginLogger().severe("Error logging punishment: " + e.getMessage());
            logDatabaseError("LogPunishment", e);
            e.printStackTrace();
            return null;
        }
    }
}