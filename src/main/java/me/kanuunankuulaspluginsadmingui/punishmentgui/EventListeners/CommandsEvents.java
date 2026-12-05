package me.kanuunankuulaspluginsadmingui.punishmentgui.EventListeners;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.FoliaUtils;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.io.File;
import java.util.List;
import java.util.Map;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Updater.UpdateChecker.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.CommandHandler.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.Debug.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.FoliaUtils.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.discord.Discord.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.gui.Gui.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.gui.HistoryGui.*;
import static org.bukkit.ChatColor.GRAY;

import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.MessageManager;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.PlayerDataWiper;
import me.kanuunankuulaspluginsadmingui.punishmentgui.executers.PunishRequest;
import me.kanuunankuulaspluginsadmingui.punishmentgui.executers.Punishments;
import me.kanuunankuulaspluginsadmingui.punishmentgui.gui.MenuRouter;

public class CommandsEvents implements Listener, CommandExecutor {

    private static final java.util.Set<String> MONITORED_COMMANDS = new java.util.HashSet<>(
            java.util.Arrays.asList("/ban", "/tempban", "/tempmute", "/mute", "/unban", "/pardon", "/kick")
    );

    @EventHandler(priority = EventPriority.MONITOR)
    public static void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (builtInSystemActive) return;

        String message = event.getMessage();
        if (message == null || message.trim().isEmpty()) return;

        String command = message.toLowerCase();
        String[] args = command.split(" ");

        if (args.length < 2) return;

        String cmd = args[0];

        if (!MONITORED_COMMANDS.contains(cmd)) return;

        Player staff = event.getPlayer();
        String staffName = staff.getName();

        String commandWithoutSlash = message.substring(1);
        String commandKey = staffName + ":" + commandWithoutSlash;

        if (guiOriginatedCommands.contains(commandKey)) {
            getPluginLogger().fine("Skipping duplicate log for GUI command: " + commandWithoutSlash);
            return;
        }

        try {
            switch (cmd) {
                case "/ban":
                    executeWithPlayer(getInstance(), staff, player -> {
                        handleBanCommand(args, staffName);
                    });
                    break;
                case "/tempban":
                    if (args.length >= 3 && isValidDuration(args[2])) {
                        executeWithPlayer(getInstance(), staff, player -> {
                            handleTempBanCommand(args, staffName);
                        });
                    }
                    break;
                case "/tempmute":
                case "/mute":
                    executeWithPlayer(getInstance(), staff, player -> {
                        handleMuteCommand(args, staffName);
                    });
                    break;
                case "/unban":
                case "/pardon":
                    executeWithPlayer(getInstance(), staff, player -> {
                        handleUnBanCommand(args, staffName);
                    });
                    break;
                case "/kick":
                    executeWithPlayer(getInstance(), staff, player -> {
                        handleKickCommand(args, staffName);
                    });
                    break;
            }
        } catch (Exception e) {
            getPluginLogger().warning("Error processing command: " + e.getMessage());
        }
    }

    private static final java.util.regex.Pattern DURATION_PATTERN =
            java.util.regex.Pattern.compile("^\\d+[smhdwMy]$");

    public static boolean isValidDuration(String duration) {
        if (duration == null || duration.isEmpty()) return false;
        return DURATION_PATTERN.matcher(duration).matches();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.RED + "Only players can use this command!");
            return true;
        }

        if (!player.hasPermission("punishmentsystem.use")) {
            player.sendMessage(ChatColor.RED + "You don't have permission to use this command!");
            return true;
        }

        if (args.length > 0) {
            String subCommand = args[0].toLowerCase();

            switch (subCommand) {
                case "reload":
                    if (!player.hasPermission("punishmentsystem.reload")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to reload the config!");
                        return true;
                    }
                    runAsync(getInstance(), () -> {
                        try {
                            shutdownDiscordIntegration();

                            executeWithPlayer(getInstance(), player, p -> {
                                getInstance().reloadConfig();
                                loadBanReasons();
                                loadReasonDurations();
                                reloadDiscordConfig();
                                getInstance().reloadConfigData();
                                p.sendMessage(ChatColor.YELLOW + "Configuration reloaded, initializing Discord...");
                            });

                            initializeDiscordAsync();

                            runAsyncLater(getInstance(), () -> {
                                sendMessageSafely(getInstance(), player,
                                        ChatColor.GREEN + "PunishmentSystem configuration reloaded successfully!");
                            }, 2, java.util.concurrent.TimeUnit.SECONDS);

                        } catch (Exception e) {
                            getPluginLogger().warning("Error during reload: " + e.getMessage());
                            sendMessageSafely(getInstance(), player,
                                    ChatColor.RED + "Error occurred during reload: " + e.getMessage());
                        }
                    });
                    return true;

                case "reloaddata":
                    if (!player.hasPermission("punishmentsystem.reload")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to reload data!");
                        return true;
                    }
                    runAsync(getInstance(), () -> {
                        reloadPunishmentData(player);
                    });
                    return true;

                case "history":
                    if (args.length < 2) {
                        player.sendMessage(ChatColor.RED + "Usage: /punish history <player>");
                        return true;
                    }
                    executeWithPlayer(getInstance(), player, p -> {
                        onHistoryCommand(p, args);
                    });
                    return true;

                case "case":
                case "caseid":
                    if (!player.hasPermission("punishmentsystem.case")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to look up case IDs!");
                        return true;
                    }

                    if (args.length < 2) {
                        player.sendMessage(ChatColor.RED + "Usage: /punish case <case-id>");
                        return true;
                    }

                    String caseId = args[1];
                    player.sendMessage(ChatColor.YELLOW + "Looking up case: " + caseId + "...");

                    FoliaUtils.runAsync(getInstance(), () -> {
                        try {
                            if (PunishmentGuiPlugin.databaseManager != null) {
                                PunishmentGuiPlugin.PunishmentRecord record =
                                        PunishmentGuiPlugin.databaseManager.getPunishmentByCaseId(caseId);

                                if (record == null) {
                                    FoliaUtils.sendMessageSafely(getInstance(), player,
                                            ChatColor.RED + "No punishment found with case ID: " + caseId);
                                    return;
                                }

                                FoliaUtils.executeWithPlayer(getInstance(), player, p -> {
                                    p.sendMessage(ChatColor.GOLD + "=== Case Details: " + caseId + " ===");
                                    p.sendMessage(ChatColor.YELLOW + "Player: " + ChatColor.WHITE + record.playerName);
                                    p.sendMessage(ChatColor.YELLOW + "UUID: " + ChatColor.WHITE + record.playerUUID);
                                    p.sendMessage(ChatColor.YELLOW + "Type: " + ChatColor.WHITE + record.punishmentType);
                                    p.sendMessage(ChatColor.YELLOW + "Reason: " + ChatColor.WHITE + record.reason);

                                    if (record.duration != null && !record.duration.isEmpty()) {
                                        p.sendMessage(ChatColor.YELLOW + "Duration: " + ChatColor.WHITE + record.duration);
                                    }

                                    p.sendMessage(ChatColor.YELLOW + "Staff: " + ChatColor.WHITE + record.staffMember);
                                    p.sendMessage(ChatColor.YELLOW + "Date: " + ChatColor.WHITE + record.timestamp);
                                    p.sendMessage(ChatColor.YELLOW + "Status: " +
                                            (record.active ? ChatColor.GREEN + "Active" : GRAY + "Inactive"));

                                    if (record.playerIP != null && !record.playerIP.equals("Unknown")) {
                                        p.sendMessage(ChatColor.YELLOW + "IP: " + ChatColor.WHITE + record.playerIP);
                                    }

                                    p.sendMessage(ChatColor.GOLD + "========================");
                                });
                            } else {
                                FoliaUtils.sendMessageSafely(getInstance(), player,
                                        ChatColor.RED + "Database manager not available!");
                            }
                        } catch (Exception e) {
                            FoliaUtils.sendMessageSafely(getInstance(), player,
                                    ChatColor.RED + "Error looking up case: " + e.getMessage());
                            PunishmentGuiPlugin.logDatabaseError("CaseLookup", e);
                        }
                    });
                    return true;

                case "cases":
                    if (!player.hasPermission("punishmentsystem.case")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to view cases!");
                        return true;
                    }

                    if (args.length < 2) {
                        player.sendMessage(ChatColor.RED + "Usage: /punish cases <player>");
                        return true;
                    }

                    String targetPlayer = args[1];
                    player.sendMessage(ChatColor.YELLOW + "Fetching cases for " + targetPlayer + "...");

                    FoliaUtils.runAsync(getInstance(), () -> {
                        try {
                            if (PunishmentGuiPlugin.databaseManager != null) {
                                List<String> caseIds = PunishmentGuiPlugin.databaseManager.getPlayerCaseIds(targetPlayer);

                                FoliaUtils.executeWithPlayer(getInstance(), player, p -> {
                                    p.sendMessage(ChatColor.GOLD + "=== Cases for " + targetPlayer + " ===");

                                    if (caseIds.isEmpty()) {
                                        p.sendMessage(GRAY + "No cases found.");
                                    } else {
                                        p.sendMessage(ChatColor.YELLOW + "Total cases: " + ChatColor.WHITE + caseIds.size());
                                        p.sendMessage("");

                                        for (int i = 0; i < Math.min(caseIds.size(), 10); i++) {
                                            p.sendMessage("%d. %s%s".formatted("§7"+(i + 1), ChatColor.WHITE, caseIds.get(i)));
                                        }

                                        if (caseIds.size() > 10) {
                                            p.sendMessage(GRAY + "... and " + (caseIds.size() - 10) + " more");
                                        }

                                        p.sendMessage("");
                                        p.sendMessage(ChatColor.YELLOW + "Use " + ChatColor.WHITE + "/punish case <id>" +
                                                ChatColor.YELLOW + " to view details");
                                    }

                                    p.sendMessage(ChatColor.GOLD + "========================");
                                });
                            } else {
                                FoliaUtils.sendMessageSafely(getInstance(), player,
                                        ChatColor.RED + "Database manager not available!");
                            }
                        } catch (Exception e) {
                            FoliaUtils.sendMessageSafely(getInstance(), player,
                                    ChatColor.RED + "Error fetching cases: " + e.getMessage());
                            PunishmentGuiPlugin.logDatabaseError("CasesFetch", e);
                        }
                    });
                    return true;

                case "repairfiles":
                    if (!player.hasPermission("punishmentsystem.repair")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to use the file repair commands!");
                        return true;
                    }

                    player.sendMessage(ChatColor.RED + "The command has been removed, please use /punish db");
                    return true;

                case "discord":
                    if (args.length < 2) {
                        player.sendMessage(ChatColor.RED + "Usage: /punish discord <test|status|debug>");
                        return true;
                    }

                    String discordCmd = args[1].toLowerCase();
                    switch (discordCmd) {
                        case "test":
                            runAsync(getInstance(), () -> {
                                testDiscordConnection(player);
                            });
                            break;
                        case "status":
                            executeWithPlayer(getInstance(), player, p -> {
                                checkDiscordStatus(p);
                            });
                            break;
                        case "debug":
                            runAsync(getInstance(), () -> {
                                debugDiscordHistory(player, args.length > 2 ? args[2] : null);
                            });
                            break;
                        default:
                            player.sendMessage(ChatColor.RED + "Unknown discord command: " + discordCmd);
                    }
                    return true;

                case "debug":
                    if (!player.hasPermission("punishmentsystem.debug")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to use debug commands!");
                        return true;
                    }
                    runAsync(getInstance(), () -> {
                        debugPlugin(player);
                    });
                    return true;

                case "version":
                    if (!player.hasPermission("punishmentsystem.admin")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to check for updates!");
                        return true;
                    }
                    checkForUpdates(player);
                    return true;

                case "download":
                    if (!player.hasPermission("punishmentsystem.admin")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to download updates!");
                        return true;
                    }
                    updatePluginFromGitHub(sender, getInstance());
                    return true;

                case "updateinfo":
                    if (!player.hasPermission("punishmentsystem.admin")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to view update info!");
                        return true;
                    }
                    getUpdateInfo(player);
                    return true;

                case "database":
                case "db":
                    if (!player.hasPermission("punishmentsystem.database")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to manage the database!");
                        return true;
                    }

                    if (args.length < 2) {
                        player.sendMessage(ChatColor.GOLD + "=== Database Management ===");
                        player.sendMessage(ChatColor.YELLOW + "/punish db backup daily" + GRAY + " - Create daily backup now");
                        player.sendMessage(ChatColor.YELLOW + "/punish db backup weekly" + GRAY + " - Create weekly backup now");
                        player.sendMessage(ChatColor.YELLOW + "/punish db errors [limit]" + GRAY + " - View recent errors");
                        player.sendMessage(ChatColor.YELLOW + "/punish db info" + GRAY + " - View database info");
                        player.sendMessage(ChatColor.YELLOW + "/punish db clean" + GRAY + " - Clean old error logs");
                        return true;
                    }

                    String dbCommand = args[1].toLowerCase();

                    switch (dbCommand) {
                        case "backup":
                            if (args.length < 3) {
                                player.sendMessage(ChatColor.RED + "Usage: /punish db backup <daily|weekly>");
                                return true;
                            }

                            String backupType = args[2].toLowerCase();
                            player.sendMessage(ChatColor.YELLOW + "Creating " + backupType + " backup...");

                            FoliaUtils.runAsync(getInstance(), () -> {
                                try {
                                    if (PunishmentGuiPlugin.databaseManager != null) {
                                        if (backupType.equals("daily")) {
                                            PunishmentGuiPlugin.databaseManager.createDailyBackup();
                                            FoliaUtils.sendMessageSafely(getInstance(), player,
                                                    ChatColor.GREEN + "✓ Daily backup created successfully!");
                                        } else if (backupType.equals("weekly")) {
                                            PunishmentGuiPlugin.databaseManager.createWeeklyBackup();
                                            FoliaUtils.sendMessageSafely(getInstance(), player,
                                                    ChatColor.GREEN + "✓ Weekly backup created successfully!");
                                        } else {
                                            FoliaUtils.sendMessageSafely(getInstance(), player,
                                                    ChatColor.RED + "Unknown backup type. Use 'daily' or 'weekly'");
                                        }
                                    } else {
                                        FoliaUtils.sendMessageSafely(getInstance(), player,
                                                ChatColor.RED + "Database manager not available!");
                                    }
                                } catch (Exception e) {
                                    FoliaUtils.sendMessageSafely(getInstance(), player,
                                            ChatColor.RED + "Failed to create backup: " + e.getMessage());
                                    PunishmentGuiPlugin.logDatabaseError("ManualBackup", e);
                                }
                            });
                            return true;

                        case "errors":
                            int limit = 10;
                            if (args.length > 2) {
                                try {
                                    limit = Integer.parseInt(args[2]);
                                    limit = Math.min(Math.max(limit, 1), 50);
                                } catch (NumberFormatException ignored) {}
                            }

                            final int finalLimit = limit;
                            FoliaUtils.runAsync(getInstance(), () -> {
                                try {
                                    if (PunishmentGuiPlugin.databaseManager != null) {
                                        List<Map<String, String>> errors = PunishmentGuiPlugin.databaseManager.getRecentErrors(finalLimit);

                                        FoliaUtils.executeWithPlayer(getInstance(), player, p -> {
                                            p.sendMessage(ChatColor.GOLD + "=== Recent Errors (" + errors.size() + ") ===");

                                            if (errors.isEmpty()) {
                                                p.sendMessage(ChatColor.GREEN + "No errors logged!");
                                            } else {
                                                for (int i = 0; i < errors.size(); i++) {
                                                    Map<String, String> error = errors.get(i);
                                                    String level = error.get("level");
                                                    String source = error.get("source");
                                                    String message = error.get("message");
                                                    String timestamp = error.get("timestamp");

                                                    ChatColor levelColor = level.equals("ERROR") ? ChatColor.RED : ChatColor.YELLOW;

                                                    p.sendMessage(String.format("%s%d. [%s] %s%s",
                                                            levelColor, i + 1, timestamp, ChatColor.WHITE, source));
                                                    p.sendMessage(GRAY + "  " + message);

                                                    if (i < errors.size() - 1) {
                                                        p.sendMessage("");
                                                    }
                                                }
                                            }
                                        });
                                    } else {
                                        FoliaUtils.sendMessageSafely(getInstance(), player,
                                                ChatColor.RED + "Database manager not available!");
                                    }
                                } catch (Exception e) {
                                    FoliaUtils.sendMessageSafely(getInstance(), player,
                                            ChatColor.RED + "Failed to retrieve errors: " + e.getMessage());
                                }
                            });
                            return true;

                        case "info":
                            FoliaUtils.runAsync(getInstance(), () -> {
                                try {
                                    File dbFile = new File(getInstance().getDataFolder(), "punishments.db");
                                    File backupDir = new File(getInstance().getDataFolder(), "backups");

                                    StringBuilder info = new StringBuilder();
                                    info.append(ChatColor.GOLD).append("=== Database Information ===\n");
                                    info.append(ChatColor.WHITE).append("Database File: ").append(GRAY)
                                            .append(dbFile.exists() ? "✓ Exists" : "✗ Missing").append("\n");

                                    if (dbFile.exists()) {
                                        long sizeKB = dbFile.length() / 1024;
                                        info.append(ChatColor.WHITE).append("Database Size: ").append(GRAY)
                                                .append(sizeKB).append(" KB\n");
                                    }

                                    if (backupDir.exists()) {
                                        File[] dailyBackups = backupDir.listFiles((dir, name) -> name.endsWith(".bak_D"));
                                        File[] weeklyBackups = backupDir.listFiles((dir, name) -> name.endsWith(".bak_W"));

                                        info.append(ChatColor.WHITE).append("Daily Backups: ").append(GRAY)
                                                .append(dailyBackups != null ? dailyBackups.length : 0).append("\n");
                                        info.append(ChatColor.WHITE).append("Weekly Backups: ").append(GRAY)
                                                .append(weeklyBackups != null ? weeklyBackups.length : 0).append("\n");
                                    }

                                    info.append(ChatColor.WHITE).append("Status: ").append(ChatColor.GREEN).append("✓ Online");

                                    FoliaUtils.sendMessageSafely(getInstance(), player, info.toString());
                                } catch (Exception e) {
                                    FoliaUtils.sendMessageSafely(getInstance(), player,
                                            ChatColor.RED + "Failed to get database info: " + e.getMessage());
                                }
                            });
                            return true;

                        case "clean":
                            player.sendMessage(ChatColor.YELLOW + "Cleaning old error logs...");

                            FoliaUtils.runAsync(getInstance(), () -> {
                                try {
                                    if (PunishmentGuiPlugin.databaseManager != null) {
                                        int daysToKeep = getInstance().getConfig().getInt("database.error-log-retention-days", 30);
                                        PunishmentGuiPlugin.databaseManager.cleanOldErrorLogs(daysToKeep);
                                        FoliaUtils.sendMessageSafely(getInstance(), player,
                                                ChatColor.GREEN + "✓ Old error logs cleaned!");
                                    } else {
                                        FoliaUtils.sendMessageSafely(getInstance(), player,
                                                ChatColor.RED + "Database manager not available!");
                                    }
                                } catch (Exception e) {
                                    FoliaUtils.sendMessageSafely(getInstance(), player,
                                            ChatColor.RED + "Failed to clean error logs: " + e.getMessage());
                                }
                            });
                            return true;

                        default:
                            player.sendMessage(ChatColor.RED + "Unknown database command: " + dbCommand);
                            return true;
                    }

                case "export":
                    if (!player.hasPermission("punishmentsystem.export")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to export data!");
                        return true;
                    }

                    if (args.length < 2) {
                        player.sendMessage(ChatColor.YELLOW + "Usage: /punish export <player>");
                        return true;
                    }

                    String exportPlayer = args[1];
                    player.sendMessage(ChatColor.YELLOW + "Exporting data for " + exportPlayer + "...");

                    FoliaUtils.runAsync(getInstance(), () -> {
                        try {
                            if (PunishmentGuiPlugin.databaseManager != null) {
                                List<PunishmentGuiPlugin.PunishmentRecord> records =
                                        PunishmentGuiPlugin.databaseManager.getPlayerPunishments(exportPlayer);
                                int points = PunishmentGuiPlugin.databaseManager.getPlayerPoints(exportPlayer);
                                List<String> ips = PunishmentGuiPlugin.databaseManager.getPlayerIPs(exportPlayer);

                                File exportDir = new File(getInstance().getDataFolder(), "exports");
                                if (!exportDir.exists()) {
                                    exportDir.mkdirs();
                                }

                                File exportFile = new File(exportDir, exportPlayer + "_export.txt");
                                StringBuilder export = new StringBuilder();

                                export.append("=== Punishment Export for ").append(exportPlayer).append(" ===\n");
                                export.append("Generated: ").append(java.time.LocalDateTime.now()).append("\n\n");
                                export.append("Total Punishment Points: ").append(points).append("\n");
                                export.append("Known IPs: ").append(String.join(", ", ips)).append("\n\n");
                                export.append("Punishment History:\n");
                                export.append("=".repeat(50)).append("\n\n");

                                for (PunishmentGuiPlugin.PunishmentRecord record : records) {
                                    if (record.caseId != null) {
                                        export.append("Case ID: ").append(record.caseId).append("\n");
                                    }
                                    export.append("Type: ").append(record.punishmentType).append("\n");
                                    export.append("Date: ").append(record.timestamp).append("\n");
                                    export.append("Reason: ").append(record.reason).append("\n");
                                    export.append("Staff: ").append(record.staffMember).append("\n");
                                    if (record.duration != null) {
                                        export.append("Duration: ").append(record.duration).append("\n");
                                    }
                                    export.append("Status: ").append(record.active ? "Active" : "Inactive").append("\n");
                                    export.append("-".repeat(50)).append("\n\n");
                                }

                                java.nio.file.Files.writeString(exportFile.toPath(), export.toString());

                                FoliaUtils.sendMessageSafely(getInstance(), player,
                                        ChatColor.GREEN + "✓ Data exported to: " + exportFile.getName());
                                FoliaUtils.sendMessageSafely(getInstance(), player,
                                        GRAY + "Location: " + exportFile.getAbsolutePath());
                            } else {
                                FoliaUtils.sendMessageSafely(getInstance(), player,
                                        ChatColor.RED + "Database manager not available!");
                            }
                        } catch (Exception e) {
                            FoliaUtils.sendMessageSafely(getInstance(), player,
                                    ChatColor.RED + "Export failed: " + e.getMessage());
                            PunishmentGuiPlugin.logDatabaseError("ExportData", e);
                        }
                    });
                    return true;

                case "wipe": {
                    if (!player.hasPermission("punishmentsystem.wipe") || !PlayerDataWiper.isEnabled()) {
                        MessageManager.send(player, "staff.no-wipe-permission");
                        return true;
                    }
                    if (args.length < 2) {
                        MessageManager.send(player, "wipe.usage");
                        return true;
                    }
                    String wipeTarget = args[1];
                    PunishRequest wipeReq = new PunishRequest(wipeTarget);
                    wipeReq.type = "WIPE";
                    wipeReq.wipe = true;
                    if (MenuRouter.useDialogs(player)) {
                        // dialog shows the confirmation (with "type the name to confirm")
                        executeWithPlayer(getInstance(), player, p -> me.kanuunankuulaspluginsadmingui.punishmentgui.dialog.PunishDialogs.openConfirm(p, wipeReq, null));
                    } else if (args.length >= 3 && args[2].equalsIgnoreCase("confirm")) {
                        Punishments.execute(player, wipeReq);
                    } else {
                        MessageManager.send(player, "wipe.confirm-hint", "player", wipeTarget);
                    }
                    return true;
                }

                case "restore": {
                    if (!player.hasPermission("punishmentsystem.wipe") || !PlayerDataWiper.isEnabled()) {
                        MessageManager.send(player, "staff.no-wipe-permission");
                        return true;
                    }
                    if (args.length < 2) {
                        MessageManager.send(player, "wipe.restore-usage");
                        return true;
                    }
                    final String restoreTarget = args[1];
                    final boolean force = args.length >= 3 && args[2].equalsIgnoreCase("force");
                    runAsync(getInstance(), () -> {
                        try {
                            int n = PlayerDataWiper.restoreLatest(restoreTarget, force);
                            if (n < 0) {
                                MessageManager.send(player, "wipe.no-backup", "player", restoreTarget);
                            } else {
                                MessageManager.send(player, "wipe.restored", "player", restoreTarget, "count", String.valueOf(n));
                            }
                        } catch (Exception e) {
                            MessageManager.send(player, "wipe.restore-failed", "error", String.valueOf(e.getMessage()));
                        }
                    });
                    return true;
                }

                case "menu":
                    executeWithPlayer(getInstance(), player, p -> MenuRouter.open(p));
                    return true;

                case "help":
                    showHelpMenu(player);
                    return true;
            }

            // /punish <player> jumps straight to the action menu for that player
            if (PunishmentGuiPlugin.isValidPlayer(args[0])) {
                final String quickTarget = args[0];
                executeWithPlayer(getInstance(), player, p -> MenuRouter.openFor(p, quickTarget));
                return true;
            }
        }

        executeWithPlayer(getInstance(), player, p -> {
            MenuRouter.open(p);
        });
        return true;
    }

    private void showHelpMenu(Player player) {
        executeWithPlayer(getInstance(), player, p -> {
            StringBuilder help = new StringBuilder()
                    .append(ChatColor.GOLD).append("=== PunishmentSystem Help ===\n")
                    .append(ChatColor.YELLOW).append("/punish").append(ChatColor.WHITE)
                    .append(" - Open punishment GUI\n")
                    .append(ChatColor.YELLOW).append("/punish history <player>").append(ChatColor.WHITE)
                    .append(" - View punishment history\n");

            if (getInstance().getConfig().getBoolean("case-id-system.enabled", false)) {
                help.append(ChatColor.YELLOW).append("/punish case <id>").append(ChatColor.WHITE)
                        .append(" - Look up case by ID\n")
                        .append(ChatColor.YELLOW).append("/punish cases <player>").append(ChatColor.WHITE)
                        .append(" - View player's case IDs\n");
            }

            if (p.hasPermission("punishmentsystem.wipe") && PlayerDataWiper.isEnabled()) {
                help.append(ChatColor.YELLOW).append("/punish wipe <player>").append(ChatColor.WHITE)
                        .append(" - Wipe a player's world data\n")
                        .append(ChatColor.YELLOW).append("/punish restore <player>").append(ChatColor.WHITE)
                        .append(" - Restore the last wiped data\n");
            }

            if (p.hasPermission("punishmentsystem.reload")) {
                help.append(ChatColor.YELLOW).append("/punish reload").append(ChatColor.WHITE)
                        .append(" - Reload configuration\n")
                        .append(ChatColor.YELLOW).append("/punish reloaddata").append(ChatColor.WHITE)
                        .append(" - Reload punishment data\n");
            }

            if (p.hasPermission("punishmentsystem.debug")) {
                help.append(ChatColor.YELLOW).append("/punish debug").append(ChatColor.WHITE)
                        .append(" - Show debug information\n")
                        .append(ChatColor.YELLOW).append("/punish discord <test|status|debug>")
                        .append(ChatColor.WHITE).append(" - Discord commands\n");
            }

            if (p.hasPermission("punishmentsystem.admin")) {
                help.append(ChatColor.YELLOW).append("/punish version").append(ChatColor.WHITE)
                        .append(" - Check plugin version\n")
                        .append(ChatColor.YELLOW).append("/punish download").append(ChatColor.WHITE)
                        .append(" - Updates the plugin\n")
                        .append(ChatColor.YELLOW).append("/punish updateinfo").append(ChatColor.WHITE)
                        .append(" - shows update info\n");
            }

            help.append(ChatColor.GOLD).append("========================");

            p.sendMessage(help.toString());
        });
    }
}