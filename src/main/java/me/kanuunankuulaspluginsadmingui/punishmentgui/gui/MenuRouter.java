package me.kanuunankuulaspluginsadmingui.punishmentgui.gui;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import me.kanuunankuulaspluginsadmingui.punishmentgui.dialog.PunishDialogs;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Decides between the new dialog menu and the old chest GUI.
 *
 * menu.type in config.yml:  AUTO (dialogs when the server supports them, otherwise chest),
 *                           DIALOG (same as AUTO, but warns once if unsupported), CHEST (always the old GUI)
 *
 * The Paper dialog classes are only touched inside PunishDialogs, so this class is safe on servers without them.
 */
public final class MenuRouter {
    private static Boolean dialogsSupported;
    private static boolean warned;

    private MenuRouter() {}

    public static boolean serverSupportsDialogs() {
        if (dialogsSupported == null) {
            try {
                Class.forName("io.papermc.paper.dialog.Dialog");
                Class.forName("io.papermc.paper.registry.data.dialog.DialogBase");
                dialogsSupported = true;
            } catch (ClassNotFoundException e) {
                dialogsSupported = false;
            }
        }
        return dialogsSupported;
    }

    public static boolean useDialogs(Player player) {
        var cfg = PunishmentGuiPlugin.getInstance().getConfig();
        String mode = cfg.getString("menu.type", "AUTO").toUpperCase();
        if (mode.equals("CHEST")) return false;

        if (!serverSupportsDialogs()) {
            if (mode.equals("DIALOG") && !warned) {
                warned = true;
                PunishmentGuiPlugin.getPluginLogger().warning(
                        "menu.type is DIALOG but this server has no dialog API (needs Paper 1.21.7+). Using the chest GUI.");
            }
            return false;
        }

        String bedrockPrefix = cfg.getString("bedrock-prefix", ".");
        boolean bedrock = !bedrockPrefix.isEmpty() && player.getName().startsWith(bedrockPrefix);
        return !bedrock || cfg.getBoolean("menu.dialog-for-bedrock", false);
    }

    public static void open(Player player) {
        if (useDialogs(player)) PunishDialogs.openSelectPlayer(player, null);
        else Gui.openPlayerListGUI(player);
    }

    /** Opens the action menu for a given player, skipping player selection (used by /punish <player>). */
    public static void openFor(Player player, String target) {
        if (useDialogs(player)) PunishDialogs.openTypeMenu(player, target);
        else Gui.openPunishmentTypeGUI(player, target);
    }

    public static void openHistory(Player player, String target, List<PunishmentGuiPlugin.PunishmentRecord> records) {
        if (useDialogs(player)) PunishDialogs.openHistory(player, target, records, 0);
        else HistoryGui.openPunishmentHistoryGUI(player, target, records);
    }
}
