package me.kanuunankuulaspluginsadmingui.punishmentgui.executers;

import me.kanuunankuulaspluginsadmingui.punishmentgui.EventListeners.PunishmentScreenListener;
import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.FoliaUtils;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.Log;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.MessageManager;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.PlayerDataWiper;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.Set;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin.*;
import static me.kanuunankuulaspluginsadmingui.punishmentgui.gui.Gui.cleanupPlayerPageData;

public class Punishments {

    public static void executePunishment(Player player) {
        PunishmentGuiPlugin.BanSession session = activeSessions.get(player);
        if (session == null) return;

        PunishRequest req = new PunishRequest(session.targetPlayer);
        req.type = session.punishmentType;
        req.reasons.addAll(session.selectedReasons);
        req.customReason = session.customReason == null ? "" : session.customReason;

        player.closeInventory();
        execute(player, req);
        cleanupPlayerPageData(player);
    }

    private static final java.util.Map<String, Long> GUI_ORIGIN = new java.util.concurrent.ConcurrentHashMap<>();

    private static void markGuiOrigin(String target) {
        GUI_ORIGIN.put(target.toLowerCase(), System.currentTimeMillis() + 5000L);
    }

    public static boolean consumeGuiOrigin(String target) {
        Long expires = GUI_ORIGIN.remove(target.toLowerCase());
        return expires != null && expires > System.currentTimeMillis();
    }

    public static String permissionFor(String type) {
        return switch (type) {
            case "KICK" -> "punishmentsystem.kick";
            case "BAN" -> "punishmentsystem.ban";
            case "TEMPBAN" -> "punishmentsystem.tempban";
            case "MUTE" -> "punishmentsystem.mute";
            case "UNBAN" -> "punishmentsystem.unban";
            case "WIPE" -> "punishmentsystem.wipe";
            default -> "punishmentsystem.admin";
        };
    }

    public static String screenKey(String type) {
        return switch (type) {
            case "BAN" -> "ban";
            case "TEMPBAN" -> "tempban";
            case "KICK" -> "kick";
            case "MUTE" -> "mute";
            case "WIPE" -> "wipe";
            default -> null;
        };
    }

    public static boolean wipeAllowed(Player staff) {
        return PlayerDataWiper.isEnabled() && staff.hasPermission("punishmentsystem.wipe");
    }

    public static String[] previewPlaceholders(PunishRequest req, String staffName) {
        long expiry = req.isTimed()
                ? System.currentTimeMillis() + PunishmentScreenListener.parseCompound(req.duration()) * 60_000L : 0;
        return PunishmentScreenListener.placeholders(req.target, req.type, req.reasonText(), req.duration(),
                staffName, null, 0, expiry, null);
    }

    public static void execute(Player staff, PunishRequest req) {
        FileConfiguration cfg = getInstance().getConfig();
        String type = req.type;

        Player targetObj = Bukkit.getPlayerExact(req.target);
        if (targetObj != null && targetObj.hasPermission("punishmentsystem.bypass")) {
            MessageManager.send(staff, "staff.bypass", "player", req.target);
            return;
        }
        if (req.target.equalsIgnoreCase(staff.getName())) {
            MessageManager.send(staff, "staff.self");
            return;
        }
        if (!isValidPlayer(req.target)) {
            MessageManager.send(staff, "staff.invalid-name", "player", req.target);
            return;
        }
        if (!staff.hasPermission(permissionFor(type))) {
            MessageManager.send(staff, "staff.no-permission");
            return;
        }
        if ((req.wipe || type.equals("WIPE")) && !wipeAllowed(staff)) {
            MessageManager.send(staff, "staff.no-wipe-permission");
            return;
        }
        if (req.silent && !staff.hasPermission("punishmentsystem.silent")) {
            req.silent = false;
        }

        final String duration = req.duration();
        final String reasonString = type.equals("UNBAN") ? "Unbanned; No reason required" : req.reasonText();
        final String staffName = staff.getName();

        String command = null;
        switch (type) {
            case "KICK" -> command = "kick " + req.target + " " + reasonString;
            case "BAN" -> command = "ban " + req.target + " " + reasonString;
            case "TEMPBAN" -> command = "tempban " + req.target + " " + duration + " " + reasonString;
            case "MUTE" -> command = (builtInSystemActive ? "tempmute " : "mute ") + req.target + " " + duration + " " + reasonString;
            case "UNBAN" -> command = "pardon " + req.target;
            default -> {  }
        }
        final String baseCommand = command;

        FoliaUtils.runAsync(getInstance(), () -> {
            String caseId = null;
            int totalPoints = 0;
            try {
                if (!type.equals("WIPE")) {
                    PunishmentRecord rec = Log.logPunishment(req.target, type, reasonString, duration, staffName, true);
                    if (rec != null) caseId = rec.caseId;
                }
                if (databaseManager != null) totalPoints = databaseManager.getPlayerPoints(req.target);
            } catch (Exception e) {
                getPluginLogger().warning("Error logging GUI punishment: " + e.getMessage());
            }
            final String cid = caseId;
            final int pts = totalPoints;
            FoliaUtils.runGlobalTask(getInstance(), () -> dispatch(staff, req, baseCommand, cid, pts, duration, reasonString));
        });
    }

    private static void dispatch(Player staff, PunishRequest req, String baseCommand, String caseId, int points,
                                 String duration, String reasonString) {
        FileConfiguration cfg = getInstance().getConfig();
        String type = req.type;
        String staffName = staff.getName();

        long expiry = req.isTimed()
                ? System.currentTimeMillis() + PunishmentScreenListener.parseCompound(duration) * 60_000L : 0;
        String[] kv = PunishmentScreenListener.placeholders(req.target, type, reasonString, duration, staffName,
                caseId, points, expiry, null);

        Player target = Bukkit.getPlayerExact(req.target);
        String key = screenKey(type);
        boolean screens = cfg.getBoolean("screens.enabled", true);

        try {
            if (baseCommand != null) {
                String finalCommand = baseCommand;
                if (cfg.getBoolean("case-id-system.enabled", false)
                        && cfg.getBoolean("case-id-system.append-to-reason", true)
                        && caseId != null && !type.equals("UNBAN")) {
                    finalCommand += " (Case ID: " + caseId + ")";
                }

                if (screens && key != null && (type.equals("BAN") || type.equals("TEMPBAN") || type.equals("KICK"))) {
                    PunishmentScreenListener.expect(req.target, MessageManager.get("screens." + key, kv));
                }

                String commandKey = staffName + ":" + baseCommand;
                guiOriginatedCommands.add(commandKey);
                markGuiOrigin(req.target);
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), finalCommand);
                FoliaUtils.runAsyncLater(getInstance(), () -> guiOriginatedCommands.remove(commandKey), 2,
                        java.util.concurrent.TimeUnit.SECONDS);
            }

            if (type.equals("MUTE") && target != null && screens) {
                target.sendMessage(MessageManager.get("screens.mute", kv));
            }

            if (type.equals("WIPE") && target != null) {
                Component screen = MessageManager.get("screens.wipe", kv);
                FoliaUtils.runEntityTask(getInstance(), target, () -> target.kick(screen));
            }

            if (req.wipe || type.equals("WIPE")) {

                if (target != null && type.equals("MUTE")) {
                    Component screen = MessageManager.get("screens.wipe", kv);
                    FoliaUtils.runEntityTask(getInstance(), target, () -> target.kick(screen));
                }
                PlayerDataWiper.request(staffName, req.target);
                MessageManager.send(staff, "staff.wipe-queued", "player", req.target);
            }

            MessageManager.send(staff, "staff.done", kv);
            broadcast(req, kv);
        } catch (Exception e) {
            MessageManager.send(staff, "staff.error", "error", String.valueOf(e.getMessage()));
        }
    }

    private static void broadcast(PunishRequest req, String[] kv) {
        FileConfiguration cfg = getInstance().getConfig();
        if (!cfg.getBoolean("broadcast.enabled", true)) return;
        String key = req.type.toLowerCase();

        if (Set.of("wipe").contains(key)) return;

        Component msg = MessageManager.get("broadcast." + key, kv);
        if (req.silent) {
            Component tagged = MessageManager.get("broadcast.silent-tag").append(msg);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.hasPermission("punishmentsystem.use")) p.sendMessage(tagged);
            }
        } else {
            Bukkit.broadcast(msg);
        }
    }
}