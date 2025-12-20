package me.kanuunankuulaspluginsadmingui.punishmentgui.api;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import org.bukkit.plugin.Plugin;

import java.util.List;


// To allow other people to create custom like 3rd party here's the API steps by steps
/**
 * Public API for accessing punishment data
 * Other plugins can use this class to interact with the punishment system
 */
public class PunishmentAPI {

    private final PunishmentGuiPlugin plugin;

    public PunishmentAPI(PunishmentGuiPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Retrieves a punishment record by its case ID
     *
     * @param caseId The case ID to look up (e.g., "CASE-A3F9B2")
     * @return The punishment record, or null if not found
     * @throws Exception if there's a database error
     */
    public PunishmentGuiPlugin.PunishmentRecord getPunishmentByCaseId(String caseId) throws Exception {
        if (plugin.databaseManager == null) {
            throw new IllegalStateException("Database manager is not initialized");
        }

        if (caseId == null || caseId.trim().isEmpty()) {
            throw new IllegalArgumentException("Case ID cannot be null or empty");
        }

        return plugin.databaseManager.getPunishmentByCaseId(caseId);
    }

    /**
     * Retrieves all case IDs associated with a specific player
     *
     * @param playerName The name of the player
     * @return A list of case IDs for the player's punishments
     * @throws Exception if there's a database error
     */
    public List<String> getPlayerCaseIds(String playerName) throws Exception {
        if (plugin.databaseManager == null) {
            throw new IllegalStateException("Database manager is not initialized");
        }

        if (playerName == null || playerName.trim().isEmpty()) {
            throw new IllegalArgumentException("Player name cannot be null or empty");
        }

        return plugin.databaseManager.getPlayerCaseIds(playerName);
    }

    /**
     * Retrieves all punishment records for a specific player
     *
     * @param playerName The name of the player
     * @return A list of punishment records
     * @throws Exception if there's a database error
     */
    public List<PunishmentGuiPlugin.PunishmentRecord> getPlayerPunishments(String playerName) throws Exception {
        if (plugin.databaseManager == null) {
            throw new IllegalStateException("Database manager is not initialized");
        }

        if (playerName == null || playerName.trim().isEmpty()) {
            throw new IllegalArgumentException("Player name cannot be null or empty");
        }

        return plugin.databaseManager.getPlayerPunishments(playerName);
    }

    /**
     * Gets the total punishment points for a player
     *
     * @param playerName The name of the player
     * @return The total punishment points
     * @throws Exception if there's a database error
     */
    public int getPlayerPoints(String playerName) throws Exception {
        if (plugin.databaseManager == null) {
            throw new IllegalStateException("Database manager is not initialized");
        }

        if (playerName == null || playerName.trim().isEmpty()) {
            throw new IllegalArgumentException("Player name cannot be null or empty");
        }

        return plugin.databaseManager.getPlayerPoints(playerName);
    }

    /**
     * Checks if the case ID system is enabled
     *
     * @return true if case IDs are being generated
     */
    public boolean isCaseIdSystemEnabled() {
        return plugin.getConfig().getBoolean("case-id-system.enabled", false);
    }

    /**
     * Gets information about a case ID format
     *
     * @return A string describing the case ID format
     */
    public String getCaseIdFormat() {
        if (!isCaseIdSystemEnabled()) {
            return "Case ID system is disabled";
        }

        String prefix = plugin.getConfig().getString("case-id-system.prefix", "CASE");
        int length = plugin.getConfig().getInt("case-id-system.id-length", 6);
        String charSet = plugin.getConfig().getString("case-id-system.character-set", "ALPHANUMERIC");

        return String.format("Format: %s-[%d %s characters]", prefix, length, charSet);
    }

    /**
     * Checks if Discord case lookup is enabled
     * This should be checked by Discord bot plugins before allowing lookups
     *
     * @return true if Discord plugins are allowed to use case lookups
     */
    public boolean isDiscordCaseLookupEnabled() {
        return plugin.getConfig().getBoolean("case-id-system.allow-discord-case-usage", false);
    }

    /**
     * Gets punishment data by case ID WITHOUT IP address
     * Specifically designed for Discord bot plugins to safely display punishment info
     *
     * @param caseId The case ID to look up
     * @return A map containing safe punishment data (no IP address)
     * @throws Exception if there's a database error
     * @throws IllegalStateException if Discord case usage is not enabled
     */
    public java.util.Map<String, String> getPunishmentForDiscord(String caseId) throws Exception {
        if (!isDiscordCaseLookupEnabled()) {
            throw new IllegalStateException("Discord case lookup is not enabled in config");
        }

        if (plugin.databaseManager == null) {
            throw new IllegalStateException("Database manager is not initialized");
        }

        if (caseId == null || caseId.trim().isEmpty()) {
            throw new IllegalArgumentException("Case ID cannot be null or empty");
        }

        PunishmentGuiPlugin.PunishmentRecord record = plugin.databaseManager.getPunishmentByCaseId(caseId);

        if (record == null) {
            return null;
        }

        // Create safe map without IP address
        java.util.Map<String, String> safeData = new java.util.HashMap<>();
        safeData.put("case_id", record.caseId != null ? record.caseId : "N/A");
        safeData.put("player_name", record.playerName);
        safeData.put("player_uuid", record.playerUUID);
        safeData.put("punishment_type", record.punishmentType);
        safeData.put("reason", record.reason);
        safeData.put("duration", record.duration != null ? record.duration : "Permanent");
        safeData.put("staff_member", record.staffMember);
        safeData.put("timestamp", record.timestamp);
        safeData.put("active", String.valueOf(record.active));

        return safeData;
    }
}