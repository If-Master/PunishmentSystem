package me.kanuunankuulaspluginsadmingui.punishmentgui.Utils;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.discord.Discord.*;

public class Log {
    public static void logPunishment(String playerName, String punishmentType, String reason, String duration, String staffMember) {
        try {
            // getPluginLogger().info("=== LOG PUNISHMENT START ===");
            // getPluginLogger().info("Player: " + playerName);
            // getPluginLogger().info("Type: " + punishmentType);
            // getPluginLogger().info("Reason: " + reason);
            // getPluginLogger().info("Duration: " + duration);
            // getPluginLogger().info("Staff: " + staffMember);

            // Get staff UUID
            String staffUUID = "Console";
            Player staffPlayer = Bukkit.getPlayer(staffMember);
            if (staffPlayer != null) {
                staffUUID = staffPlayer.getUniqueId().toString();
            }

            // Get player info
            String playerUUID = "Unknown";
            String playerIP = "Unknown";

            Player targetPlayer = Bukkit.getPlayer(playerName);
            if (targetPlayer != null) {
                playerUUID = targetPlayer.getUniqueId().toString();
                playerIP = cleanIP(targetPlayer.getAddress().getAddress().getHostAddress());
                // getPluginLogger().info("Target player is ONLINE");
            } else {
                // Try to get offline player info
                OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(playerName);
                if (offlinePlayer.hasPlayedBefore()) {
                    playerUUID = offlinePlayer.getUniqueId().toString();
                }

                // Try to get cached IP
                playerIP = playerIPs.getOrDefault(playerName.toLowerCase(), "Unknown");
                // getPluginLogger().info("Target player is OFFLINE");
            }

            // getPluginLogger().info("Player UUID: " + playerUUID);
            // getPluginLogger().info("Player IP: " + playerIP);

            // Create punishment record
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

            // getPluginLogger().info("Created punishment record");

            // Save to file
            String playerKey = playerName.toLowerCase();
            savePunishmentRecord(playerKey, record);
            // getPluginLogger().info("Saved punishment record to file");

            // Send to Discord
            // getPluginLogger().info("Attempting Discord notification...");
            // getPluginLogger().info("Discord Active: " + discordActive);
            // getPluginLogger().info("Discord Enabled: " + discordEnabled);
            // getPluginLogger().info("JDA Status: " + (jda != null ? jda.getStatus() : "NULL"));

            if (discordActive && discordEnabled) {
                // getPluginLogger().info("Calling sendDiscordNotification()");
                sendDiscordNotification(record);
                // getPluginLogger().info("Discord notification sent successfully");
            } else {
                // getPluginLogger().warning("Discord notification SKIPPED");
                // getPluginLogger().warning("  - discordActive: " + discordActive);
                // getPluginLogger().warning("  - discordEnabled: " + discordEnabled);
                // getPluginLogger().warning("  - JDA: " + (jda != null ? "Connected" : "NULL"));
            }

            // getPluginLogger().info("=== LOG PUNISHMENT END ===");

        } catch (Exception e) {
            // getPluginLogger().severe("ERROR in logPunishment: " + e.getMessage());
            e.printStackTrace();
        }
    }
}