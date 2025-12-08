package me.kanuunankuulaspluginsadmingui.punishmentgui.EventListeners;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Updater.UpdateChecker.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.CommandHandler.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.Debug.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.FoliaUtils.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.discord.Discord.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.gui.Gui.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.gui.HistoryGui.*;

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
                    // Check if it's a mute with duration or permanent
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

                case "repairfiles":
                    if (!player.hasPermission("punishmentsystem.repair")) {
                        player.sendMessage(ChatColor.RED + "You don't have permission to use the file repair commands!");
                        return true;
                    }

                    if (args.length < 2) {
                        player.sendMessage(ChatColor.RED + "Usage: /punish repairfiles [confirm]");
                        player.sendMessage(ChatColor.GOLD + "This will delete the corrupted file and attempt to load the backup file");
                        return true;
                    }

                    if (!args[1].equalsIgnoreCase("confirm")) {
                        return true;
                    }

                    recoverFromBackups();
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

                case "help":
                    showHelpMenu(player);
                    return true;
            }
        }

        executeWithPlayer(getInstance(), player, p -> {
            openPlayerListGUI(p);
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