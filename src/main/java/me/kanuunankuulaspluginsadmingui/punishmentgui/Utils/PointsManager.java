package me.kanuunankuulaspluginsadmingui.punishmentgui.Utils;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PointsManager {

    public static int calculatePoints(String punishmentType, FileConfiguration config) {
        String path = "point-system.punishment-points." + punishmentType.toUpperCase();
        return config.getInt(path, getDefaultPoints(punishmentType));
    }

    private static int getDefaultPoints(String punishmentType) {
        return switch (punishmentType.toUpperCase()) {
            case "BAN", "IPBAN" -> 100;
            case "TEMPBAN" -> 50;
            case "MUTE", "TEMPMUTE" -> 25;
            case "KICK" -> 10;
            case "UNBAN", "UNMUTE", "IPUNBAN" -> -20;
            case "BANEVADING" -> 150;
            case "DATAWIPE" -> 0;
            default -> 10;
        };
    }

    public static void checkPointThresholds(String playerName, int currentPoints, FileConfiguration config) {
        if (!config.getBoolean("point-system.alerts.enabled", true)) {
            return;
        }

        List<Map<?, ?>> thresholds = config.getMapList("point-system.thresholds");

        int highestThreshold = -1;
        Map<?, ?> highestThresholdData = null;

        for (Map<?, ?> threshold : thresholds) {
            int points = (int) threshold.get("points");

            if (currentPoints >= points && points > highestThreshold) {
                highestThreshold = points;
                highestThresholdData = threshold;
            }
        }

        if (highestThresholdData != null && shouldTriggerAlert(playerName, highestThreshold)) {
            String action = (String) highestThresholdData.get("action");
            String message = (String) highestThresholdData.get("message");
            executeThresholdAction(playerName, action, message, currentPoints);
        }
    }

    private static final Map<String, Map<Integer, Long>> lastAlertTimes = new HashMap<>();

    private static boolean shouldTriggerAlert(String playerName, int threshold) {
        long currentTime = System.currentTimeMillis();
        long cooldown = 300000;

        lastAlertTimes.putIfAbsent(playerName, new HashMap<>());
        Map<Integer, Long> playerAlerts = lastAlertTimes.get(playerName);

        Long lastAlert = playerAlerts.get(threshold);
        if (lastAlert == null || (currentTime - lastAlert) > cooldown) {
            playerAlerts.put(threshold, currentTime);
            return true;
        }
        return false;
    }

    private static void executeThresholdAction(String playerName, String action, String message, int points) {
        String formattedMessage = ChatColor.translateAlternateColorCodes('&', message
                .replace("{player}", playerName)
                .replace("{points}", String.valueOf(points)));

        switch (action.toLowerCase()) {
            case "alert_staff" -> alertStaff(formattedMessage);
            case "kick" -> kickPlayer(playerName, formattedMessage);
            case "tempban" -> tempbanPlayer(playerName, formattedMessage);
            case "ban" -> banPlayer(playerName, formattedMessage);
            case "broadcast" -> {
                FoliaUtils.runGlobalTask(PunishmentGuiPlugin.getInstance(), () -> {
                    Bukkit.broadcastMessage(formattedMessage);
                });
            }
        }
    }

    private static void alertStaff(String message) {
        FoliaUtils.runGlobalTask(PunishmentGuiPlugin.getInstance(), () -> {
            for (Player staff : Bukkit.getOnlinePlayers()) {
                if (staff.hasPermission("punishmentsystem.alerts")) {
                    staff.sendMessage(ChatColor.RED + "[Alert] " + message);
                }
            }
        });

        Bukkit.getLogger().warning("[PunishmentSystem Alert] " + ChatColor.stripColor(message));
    }

    private static void kickPlayer(String playerName, String reason) {
        FoliaUtils.runGlobalTask(PunishmentGuiPlugin.getInstance(), () -> {
            Player player = Bukkit.getPlayer(playerName);
            if (player != null) {
                player.kickPlayer(reason);
            }
        });
    }

    private static void tempbanPlayer(String playerName, String reason) {
        String command = String.format("tempban %s 7d %s", playerName, reason);
        FoliaUtils.executeConsoleCommand(PunishmentGuiPlugin.getInstance(), command);
    }

    private static void banPlayer(String playerName, String reason) {
        String command = String.format("ban %s %s", playerName, reason);
        FoliaUtils.executeConsoleCommand(PunishmentGuiPlugin.getInstance(), command);
    }

    public static void ensureConfigDefaults(FileConfiguration config) {
        if (!config.contains("point-system")) {
            config.set("point-system.enabled", true);

            config.set("point-system.punishment-points.BAN", 100);
            config.set("point-system.punishment-points.TEMPBAN", 50);
            config.set("point-system.punishment-points.MUTE", 25);
            config.set("point-system.punishment-points.TEMPMUTE", 20);
            config.set("point-system.punishment-points.KICK", 10);
            config.set("point-system.punishment-points.IPBAN", 150);
            config.set("point-system.punishment-points.BANEVADING", 150);
            config.set("point-system.punishment-points.UNBAN", -20);
            config.set("point-system.punishment-points.UNMUTE", -10);
            config.set("point-system.punishment-points.IPUNBAN", -30);

            config.set("point-system.alerts.enabled", true);

            List<Map<String, Object>> thresholds = List.of(
                    Map.of("points", 50, "action", "alert_staff",
                            "message", "&e{player} has reached 50 points! Monitor their behavior."),
                    Map.of("points", 100, "action", "alert_staff",
                            "message", "&6{player} has reached 100 points! Consider stricter action."),
                    Map.of("points", 150, "action", "alert_staff",
                            "message", "&c{player} has reached 150 points! High risk player."),
                    Map.of("points", 200, "action", "tempban",
                            "message", "&cAutomatic 7-day tempban - {points} points reached"),
                    Map.of("points", 500, "action", "ban",
                            "message", "&4Automatic permanent ban - {points} points reached")
            );
            config.set("point-system.thresholds", thresholds);

            config.set("point-system.display.show-in-discord", true);
            config.set("point-system.display.show-in-history", true);
            config.set("point-system.display.show-on-join", true);
        }
    }
}