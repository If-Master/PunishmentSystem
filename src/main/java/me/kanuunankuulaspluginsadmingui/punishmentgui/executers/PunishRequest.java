package me.kanuunankuulaspluginsadmingui.punishmentgui.executers;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import me.kanuunankuulaspluginsadmingui.punishmentgui.EventListeners.CommandsEvents;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Everything needed to carry out one punishment, independent of which menu (dialog or chest) built it. */
public class PunishRequest {
    public final String target;
    /** MUTE, TEMPBAN, BAN, KICK, UNBAN or WIPE (wipe-only, no punishment command). */
    public String type;
    public final Set<String> reasons = new LinkedHashSet<>();
    public String customReason = "";
    /** Optional manual duration such as "3d" or "12h". Only honoured if valid. */
    public String durationOverride = "";
    public boolean silent;
    public boolean wipe;

    public PunishRequest(String target) {
        this.target = target;
    }

    public boolean isTimed() {
        return "TEMPBAN".equals(type) || "MUTE".equals(type);
    }

    public boolean hasReason() {
        return !reasons.isEmpty() || (customReason != null && !customReason.isBlank());
    }

    public String reasonText() {
        if (!hasReason()) return "No reason specified";
        StringBuilder sb = new StringBuilder();
        for (String r : reasons) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(r);
        }
        if (customReason != null && !customReason.isBlank()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(customReason.trim());
        }
        return sb.toString();
    }

    public String duration() {
        if (type == null) return "No Duration";
        switch (type) {
            case "BAN":
                return "Permanent";
            case "TEMPBAN":
            case "MUTE":
                break;
            default:
                return "No Duration";
        }

        if (durationOverride != null && CommandsEvents.isValidDuration(durationOverride.trim())) {
            return durationOverride.trim();
        }

        boolean mute = type.equals("MUTE");
        String fallback = mute ? "1d" : "3d";
        Map<String, String> durations = mute ? PunishmentGuiPlugin.muteReasonDurations : PunishmentGuiPlugin.banReasonDurations;

        long total = 0;
        for (String r : reasons) {
            String d = durations.get(r);
            if (d != null) total += PunishmentGuiPlugin.parseDuration(d);
        }
        if (customReason != null && !customReason.isBlank()) {
            total += PunishmentGuiPlugin.parseDuration(fallback);
        }
        return total == 0 ? fallback : PunishmentGuiPlugin.formatDuration(total);
    }
}
