package me.kanuunankuulaspluginsadmingui.punishmentgui.EventListeners;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.MessageManager;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.PlayerDataWiper;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Controls what punished players actually SEE.
 *
 *  - Kick/ban/tempban commands are still executed through your existing ban plugin (Essentials etc.). When that plugin
 *    kicks the player we swap its kick message for the template from messages.yml (screens.ban / tempban / kick).
 *  - When a banned player tries to join, we replace the default "You are banned" screen with screens.login-ban /
 *    screens.login-tempban, filled in from the punishment database (reason, staff, case ID, time left ...).
 *    We never decide WHETHER someone is banned, only what the denial screen says.
 *  - Finishes pending player-data wipes once the target has disconnected.
 */
public class PunishmentScreenListener implements Listener {

    private static final class Expectation {
        final Component screen;
        final long expires;
        Expectation(Component screen) {
            this.screen = screen;
            this.expires = System.currentTimeMillis() + 15_000L;
        }
    }

    private static final Map<String, Expectation> expected = new ConcurrentHashMap<>();

    /** Register the screen the next kick of this player should show. Call right before dispatching the command. */
    public static void expect(String playerName, Component screen) {
        expected.put(playerName.toLowerCase(), new Expectation(screen));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onKick(PlayerKickEvent event) {
        Expectation e = expected.remove(event.getPlayer().getName().toLowerCase());
        if (e == null || e.expires < System.currentTimeMillis()) return;
        event.reason(e.screen);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onLogin(PlayerLoginEvent event) {
        FileConfiguration cfg = PunishmentGuiPlugin.getInstance().getConfig();
        if (!cfg.getBoolean("screens.enabled", true) || !cfg.getBoolean("screens.show-login-screen", true)) return;
        if (event.getResult() != PlayerLoginEvent.Result.KICK_BANNED) return;
        if (PunishmentGuiPlugin.databaseManager == null) return;

        String name = event.getPlayer().getName();
        try {
            List<PunishmentGuiPlugin.PunishmentRecord> records = PunishmentGuiPlugin.databaseManager.getPlayerPunishments(name);
            PunishmentGuiPlugin.PunishmentRecord ban = null;

            // Newest first. The 'active' flag is not cleared on unban, so look for the newest ban-or-unban instead.
            for (PunishmentGuiPlugin.PunishmentRecord r : records) {
                String t = r.punishmentType;
                if (t.equals("UNBAN")) break;
                if (t.equals("BAN") || t.equals("TEMPBAN")) {
                    ban = r;
                    break;
                }
            }
            if (ban == null) return; // not one of ours - keep the default screen

            boolean temp = ban.punishmentType.equals("TEMPBAN");
            long expiry = 0;
            if (temp) {
                expiry = expiryMillis(ban.timestamp, ban.duration);
                if (expiry > 0 && expiry < System.currentTimeMillis()) return; // looks expired, don't second-guess the ban plugin
            }

            int points = 0;
            try {
                points = PunishmentGuiPlugin.databaseManager.getPlayerPoints(name);
            } catch (Exception ignored) {
            }

            String[] kv = placeholders(ban.playerName, ban.punishmentType, ban.reason, ban.duration, ban.staffMember,
                    ban.caseId, points, expiry, ban.timestamp);
            Component screen = MessageManager.get(temp ? "screens.login-tempban" : "screens.login-ban", kv);
            event.disallow(PlayerLoginEvent.Result.KICK_BANNED, screen);
        } catch (Exception ex) {
            PunishmentGuiPlugin.logDatabaseError("LoginScreen", ex);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        PlayerDataWiper.onQuit(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ shared placeholder builder

    /** Key/value pairs for MessageManager. expiryMillis = 0 means "no expiry". */
    public static String[] placeholders(String player, String type, String reason, String duration, String staff,
                                        String caseId, int points, long expiryMillis, String isoTimestamp) {
        FileConfiguration cfg = PunishmentGuiPlugin.getInstance().getConfig();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern(cfg.getString("screens.date-format", "yyyy-MM-dd HH:mm"));

        String shownStaff = cfg.getBoolean("screens.hide-staff-name", false)
                ? MessageManager.plain("words.staff-hidden") : staff;
        String never = MessageManager.plain("words.never");
        String expires = expiryMillis > 0
                ? LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(expiryMillis), ZoneId.systemDefault()).format(fmt)
                : never;
        String remaining = expiryMillis > 0
                ? PunishmentGuiPlugin.formatDuration(Math.max(1, (expiryMillis - System.currentTimeMillis()) / 60_000L))
                : MessageManager.plain("words.permanent");

        String date;
        try {
            date = isoTimestamp != null ? LocalDateTime.parse(isoTimestamp).format(fmt) : LocalDateTime.now().format(fmt);
        } catch (Exception e) {
            date = String.valueOf(isoTimestamp);
        }

        return new String[]{
                "player", player,
                "type", type,
                "reason", reason == null || reason.isBlank() ? MessageManager.plain("words.unknown-reason") : stripCaseSuffix(reason),
                "duration", duration == null ? "" : duration,
                "expires", expires,
                "remaining", remaining,
                "staff", shownStaff,
                "case_id", caseId == null || caseId.isBlank() ? MessageManager.plain("words.none") : caseId,
                "points", String.valueOf(points),
                "server", PunishmentGuiPlugin.ServerName == null ? "" : PunishmentGuiPlugin.ServerName,
                "date", date,
                "appeal", cfg.getString("screens.appeal-url", "")
        };
    }

    /** Reasons are stored with " (Case ID: XXX)" appended on some paths - the case ID has its own placeholder. */
    private static String stripCaseSuffix(String reason) {
        return reason.replaceAll("\\s*\\(Case ID: [^)]*\\)\\s*$", "");
    }

    /** timestamp (ISO local date-time) + duration like "7d" or "1d2h30m" -> epoch millis, or 0 if unknown. */
    public static long expiryMillis(String isoTimestamp, String duration) {
        try {
            long start = LocalDateTime.parse(isoTimestamp).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            long minutes = parseCompound(duration);
            return minutes <= 0 ? 0 : start + minutes * 60_000L;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Parses "1d2h30m" style (and single units like "7d") into minutes. */
    public static long parseCompound(String duration) {
        if (duration == null || duration.isBlank()) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)([smhdwMy])").matcher(duration);
        long total = 0;
        while (m.find()) {
            String unit = m.group(2);
            long value = Long.parseLong(m.group(1));
            total += unit.equals("M") ? value * 60 * 24 * 30
                    : PunishmentGuiPlugin.parseDuration(value + unit);
        }
        return total;
    }
}
