package me.kanuunankuulaspluginsadmingui.punishmentgui.executers;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.FoliaUtils;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.Debug.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.Log.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.gui.Gui.*;

public class Punishments {
    public static void executePunishment(Player player) {
        PunishmentGuiPlugin.BanSession session = activeSessions.get(player);
        if (session == null) return;

        Player targetPlayerObj = Bukkit.getPlayer(session.targetPlayer);
        if (targetPlayerObj != null && targetPlayerObj.isOnline() && targetPlayerObj.hasPermission("punishmentsystem.bypass")) {
            player.sendMessage(ChatColor.RED + "Cannot execute punishment - target player has bypass permission!");
            player.closeInventory();
            cleanupPlayerPageData(player);
            return;
        }

        if (session.targetPlayer.equalsIgnoreCase(player.getName())) {
            player.sendMessage(ChatColor.RED + "You cannot punish yourself!");
            player.closeInventory();
            cleanupPlayerPageData(player);
            return;
        }

        if (!isValidPlayer(session.targetPlayer)) {
            player.sendMessage(ChatColor.RED + "Invalid username: " + session.targetPlayer);
            player.closeInventory();
            cleanupPlayerPageData(player);
            return;
        }

        debugPunishmentExecution(player, session);

        player.closeInventory();

        StringBuilder commandBuilder = new StringBuilder();
        String reasonString = session.getCombinedReasons();
        String duration = "";

        if (session.punishmentType.equals("TEMPBAN") || session.punishmentType.equals("MUTE")) {
            duration = session.getCalculatedDuration();
        } else if (session.punishmentType.equals("BAN")) {
            duration = "Permanent";
        } else if (session.punishmentType.equals("KICK")) {
            duration = "No Duration";
        } else if (session.punishmentType.equals("UNBAN")) {
            duration = "No Duration";
            reasonString = "Unbanned; No reason required";
        }

        boolean hasPermission = true;
        switch (session.punishmentType) {
            case "KICK":
                if (!player.hasPermission("punishmentsystem.kick")) {
                    player.sendMessage("§cLacking permissions for this command");
                    hasPermission = false;
                    break;
                }
                commandBuilder.append("kick ").append(session.targetPlayer).append(" ").append(reasonString);
                break;
            case "BAN":
                if (!player.hasPermission("punishmentsystem.ban")) {
                    player.sendMessage("§cLacking permissions for this command");
                    hasPermission = false;
                    break;
                }
                commandBuilder.append("ban ").append(session.targetPlayer).append(" ").append(reasonString);
                break;
            case "TEMPBAN":
                if (!player.hasPermission("punishmentsystem.tempban")) {
                    player.sendMessage("§cLacking permissions for this command");
                    hasPermission = false;
                    break;
                }
                commandBuilder.append("tempban ").append(session.targetPlayer).append(" ")
                        .append(duration).append(" ").append(reasonString);
                break;
            case "MUTE":
                if (!player.hasPermission("punishmentsystem.mute")) {
                    player.sendMessage("§cLacking permissions for this command");
                    hasPermission = false;
                    break;
                }
                if (!builtInSystemActive) {
                    commandBuilder.append("mute ").append(session.targetPlayer).append(" ")
                            .append(duration).append(" ").append(reasonString);
                } else {
                    commandBuilder.append("tempmute ").append(session.targetPlayer).append(" ")
                            .append(duration).append(" ").append(reasonString);
                }
                break;
            case "UNBAN":
                if (!player.hasPermission("punishmentsystem.unban")) {
                    player.sendMessage("§cLacking permissions for this command");
                    hasPermission = false;
                    break;
                }
                commandBuilder.append("pardon ").append(session.targetPlayer);
                break;
        }

        if (!hasPermission) {
            cleanupPlayerPageData(player);
            return;
        }

        String command = commandBuilder.toString();
        if (!command.isEmpty()) {
            String commandKey = player.getName() + ":" + command;
            guiOriginatedCommands.add(commandKey);

            String finalDuration = duration;
            String finalReasonString = reasonString;
            String staffName = player.getName();

            FoliaUtils.runAsync(getInstance(), () -> {
                try {
                    logPunishment(session.targetPlayer, session.punishmentType, finalReasonString, finalDuration, staffName);
                    getPluginLogger().info("Logged GUI punishment by " + staffName + " against " + session.targetPlayer);
                } catch (Exception logError) {
                    getPluginLogger().warning("Error logging GUI punishment: " + logError.getMessage());
                }
            });

            FoliaUtils.runGlobalTask(getInstance(), () -> {
                try {
                    player.sendMessage(ChatColor.YELLOW + "Executing: " + command);

                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);

                    player.sendMessage(ChatColor.GREEN + "Punishment executed!");

                    FoliaUtils.runAsyncLater(getInstance(), () -> {
                        guiOriginatedCommands.remove(commandKey);
                    }, 2, java.util.concurrent.TimeUnit.SECONDS);

                } catch (Exception e) {
                    player.sendMessage(ChatColor.RED + "Error executing punishment: " + e.getMessage());
                    guiOriginatedCommands.remove(commandKey);
                }
            });
        }

        cleanupPlayerPageData(player);
    }
}