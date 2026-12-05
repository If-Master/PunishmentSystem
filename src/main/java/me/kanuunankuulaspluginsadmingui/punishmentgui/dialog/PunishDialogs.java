package me.kanuunankuulaspluginsadmingui.punishmentgui.dialog;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import me.kanuunankuulaspluginsadmingui.punishmentgui.EventListeners.CommandsEvents;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.FoliaUtils;
import me.kanuunankuulaspluginsadmingui.punishmentgui.Utils.MessageManager;
import me.kanuunankuulaspluginsadmingui.punishmentgui.discord.Discord;
import me.kanuunankuulaspluginsadmingui.punishmentgui.executers.PunishRequest;
import me.kanuunankuulaspluginsadmingui.punishmentgui.executers.Punishments;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.ItemStack;
import org.bukkit.OfflinePlayer;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class PunishDialogs {
    private static final String NONE = "__none__";
    private static final int HISTORY_PAGE_SIZE = 5;

    private static final ClickCallback.Options OPTS =
            ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(15)).build();

    private PunishDialogs() {}

    private static PunishmentGuiPlugin plugin() {
        return PunishmentGuiPlugin.getInstance();
    }

    private static void show(Player player, Dialog dialog) {
        FoliaUtils.executeWithPlayer(plugin(), player, p -> p.showDialog(dialog));
    }

    private static ActionButton button(String labelPath, String tipPath, int width, DialogActionCallback cb, String... kv) {
        return ActionButton.create(
                MessageManager.get(labelPath, kv),
                tipPath == null ? null : MessageManager.get(tipPath, kv),
                width,
                cb == null ? null : DialogAction.customClick(cb, OPTS));
    }

    private static List<DialogBody> body(Component... parts) {
        List<DialogBody> list = new ArrayList<>();
        for (Component c : parts) {
            if (c != null) list.add(DialogBody.plainMessage(c));
        }
        return list;
    }

    private static DialogBody headBody(String name) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta meta) {
            Player online = Bukkit.getPlayerExact(name);
            if (online != null) {
                meta.setOwningPlayer(online);
            } else {
                OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
                if (cached != null) {
                    meta.setOwningPlayer(cached);
                } else {
                    meta.setPlayerProfile(Bukkit.createProfile(null, name));
                }
            }
            head.setItemMeta(meta);
        }
        return DialogBody.item(head)
                .description(DialogBody.plainMessage(Component.text(name)))
                .showDecorations(false)
                .showTooltip(false)
                .width(32)
                .height(32)
                .build();
    }

    private static List<DialogBody> headed(String target, List<DialogBody> rest) {
        List<DialogBody> list = new ArrayList<>(rest);
        if (plugin().getConfig().getBoolean("dialog.show-head", true)) {
            list.add(0, headBody(target));
        }
        return list;
    }

    private static List<DialogBody> headed(String target, Component... parts) {
        return headed(target, body(parts));
    }

    private static String text(DialogResponseView view, String key) {
        String s = view.getText(key);
        return s == null ? "" : s.trim();
    }

    private static boolean flag(DialogResponseView view, String key) {
        return Boolean.TRUE.equals(view.getBoolean(key));
    }

    private static String typeName(String type) {
        return MessageManager.plain("dialog.type-names." + type);
    }

    public static void openSelectPlayer(Player staff, Component error) {
        String bedrockPrefix = plugin().getConfig().getString("bedrock-prefix", ".");

        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        online.remove(staff);
        online.sort(Comparator
                .comparing((Player p) -> p.getName().startsWith(bedrockPrefix))
                .thenComparing(Player::getName, String.CASE_INSENSITIVE_ORDER));

        List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
        entries.add(SingleOptionDialogInput.OptionEntry.create(NONE, MessageManager.get("dialog.select.none-option"), true));
        for (Player p : online.subList(0, Math.min(online.size(), 150))) {
            Component label = Component.text(p.getName());
            if (p.hasPermission("punishmentsystem.bypass")) {
                label = label.append(MessageManager.get("dialog.select.protected-tag"));
            }
            entries.add(SingleOptionDialogInput.OptionEntry.create(p.getName(), label, false));
        }

        DialogBase base = DialogBase.builder(MessageManager.get("dialog.select.title"))
                .canCloseWithEscape(true)
                .body(body(error, MessageManager.get("dialog.select.intro", "online", String.valueOf(online.size()))))
                .inputs(List.of(
                        DialogInput.singleOption("online", MessageManager.get("dialog.select.online-label"), entries)
                                .width(300).build(),
                        DialogInput.text("name", MessageManager.get("dialog.select.name-label"))
                                .width(300).maxLength(20).build()))
                .build();

        ActionButton next = button("dialog.select.continue", "dialog.select.continue-tip", 200, (view, audience) -> {
            String typed = text(view, "name");
            String picked = text(view, "online");
            String name = !typed.isEmpty() ? typed : (picked.equals(NONE) ? "" : picked);
            Component err = validateTarget(staff, name);
            if (err != null) {
                openSelectPlayer(staff, err);
            } else {
                openTypeMenu(staff, name);
            }
        });
        ActionButton cancel = button("dialog.cancel", null, 120, null);

        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(List.of(next), cancel, 1))));
    }

    private static Component validateTarget(Player staff, String name) {
        if (name.isEmpty() || !PunishmentGuiPlugin.isValidPlayer(name)) {
            return MessageManager.get("dialog.select.error-invalid", "player", name);
        }
        if (name.equalsIgnoreCase(staff.getName())) {
            return MessageManager.get("dialog.select.error-self");
        }
        Player online = Bukkit.getPlayerExact(name);
        if (online != null && online.hasPermission("punishmentsystem.bypass")) {
            return MessageManager.get("dialog.select.error-protected", "player", name);
        }
        return null;
    }

    public static void openTypeMenu(Player staff, String target) {
        Player online = Bukkit.getPlayerExact(target);
        String points = "?";
        String records = "?";
        if (plugin().getConfig().getBoolean("menu.show-player-summary", true) && PunishmentGuiPlugin.databaseManager != null) {
            try {
                points = String.valueOf(PunishmentGuiPlugin.databaseManager.getPlayerPoints(target));
                records = String.valueOf(PunishmentGuiPlugin.databaseManager.getPlayerPunishments(target).size());
            } catch (Exception ignored) {
            }
        }
        String[] kv = {
                "player", target,
                "status", MessageManager.plain(online != null ? "dialog.type.status-online" : "dialog.type.status-offline"),
                "points", points,
                "records", records
        };

        List<ActionButton> actions = new ArrayList<>();
        for (String type : new String[]{"MUTE", "TEMPBAN", "BAN", "KICK", "UNBAN"}) {
            if (!staff.hasPermission(Punishments.permissionFor(type))) continue;
            String lower = type.toLowerCase();
            actions.add(button("dialog.type." + lower, "dialog.type." + lower + "-tip", 150, (view, audience) -> {
                PunishRequest req = new PunishRequest(target);
                req.type = type;
                if (type.equals("UNBAN")) openConfirm(staff, req, null);
                else openDetails(staff, req, null);
            }));
        }
        if (staff.hasPermission("punishmentsystem.history")) {
            actions.add(button("dialog.type.history", "dialog.type.history-tip", 150,
                    (view, audience) -> openHistory(staff, target, 0)));
        }
        if (Punishments.wipeAllowed(staff)) {
            actions.add(button("dialog.type.wipe", "dialog.type.wipe-tip", 150, (view, audience) -> {
                PunishRequest req = new PunishRequest(target);
                req.type = "WIPE";
                req.wipe = true;
                openConfirm(staff, req, null);
            }));
        }

        DialogBase base = DialogBase.builder(MessageManager.get("dialog.type.title", kv))
                .canCloseWithEscape(true)
                .body(headed(target, MessageManager.get("dialog.type.summary", kv)))
                .build();
        ActionButton back = button("dialog.back", null, 120, (view, audience) -> openSelectPlayer(staff, null));

        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(actions, back, 2))));
    }

    private static ActionButton rawButton(Component label, Component tip, int width, DialogActionCallback cb) {
        return ActionButton.create(label, tip, width, cb == null ? null : DialogAction.customClick(cb, OPTS));
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "…";
    }

    public static void openDetails(Player staff, PunishRequest req, Component error) {
        String layout = plugin().getConfig().getString("dialog.layout", "CHECKBOX").toUpperCase();
        switch (layout) {
            case "GRID" -> openDetailsGrid(staff, req, error);
            case "CHECKBOX" -> openDetailsCheckbox(staff, req, error);
            case "HYBRID" -> openDetailsHybrid(staff, req, error);
            default -> openReasonsFlow(staff, req, error);
        }
    }

    private static String nb(String s) {
        return s.replace(' ', '\u00A0');
    }

    private static int charWidth(char c) {
        switch (c) {
            case 'i': case '!': case '\'': case ',': case '.': case ':': case ';': case '|':
                return 2;
            case 'l': case '`':
                return 3;
            case ' ': case 'I': case 't': case '"': case '(': case ')': case '*':
            case '[': case ']': case '{': case '}':
                return 4;
            case 'f': case 'k': case '<': case '>':
                return 5;
            case '@': case '~':
                return 7;
            default:
                return 6;
        }
    }

    private static int textWidth(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) w += charWidth(s.charAt(i));
        return w;
    }

    private static List<List<Integer>> packRows(List<Integer> px, int maxRowPx, int sepPx) {
        List<List<Integer>> rows = new ArrayList<>();
        List<Integer> row = new ArrayList<>();
        int used = 0;
        for (int i = 0; i < px.size(); i++) {
            int w = px.get(i);
            if (!row.isEmpty() && used + sepPx + w > maxRowPx) {
                rows.add(row);
                row = new ArrayList<>();
                used = 0;
            }
            used = row.isEmpty() ? w : used + sepPx + w;
            row.add(i);
        }
        if (!row.isEmpty()) rows.add(row);
        return rows;
    }

    public static void openReasonsFlow(Player staff, PunishRequest req, Component error) {
        var cfg = plugin().getConfig();
        List<String> reasons = new ArrayList<>(PunishmentGuiPlugin.banReasons);
        reasons.sort(String.CASE_INSENSITIVE_ORDER);
        boolean timed = req.isTimed();
        var durations = req.type.equals("MUTE") ? PunishmentGuiPlugin.muteReasonDurations : PunishmentGuiPlugin.banReasonDurations;

        List<Component> items = new ArrayList<>();
        List<Integer> itemPx = new ArrayList<>();
        for (String r : reasons) {
            boolean on = req.reasons.contains(r);
            String d = durations.get(r);
            Component tip = timed && d != null
                    ? MessageManager.get("dialog.details.reason-tip", "duration", d)
                    : MessageManager.get("dialog.details.reason-tip-untimed");
            Component item = MessageManager.get(on ? "dialog.details.reason-flow-on" : "dialog.details.reason-flow-off",
                            "reason", " " + r)
                    .hoverEvent(HoverEvent.showText(tip))
                    .clickEvent(ClickEvent.callback(audience -> {
                        if (!req.reasons.remove(r)) req.reasons.add(r);
                        openReasonsFlow(staff, req, null);
                    }, OPTS));
            items.add(item);
            int px = textWidth((on ? "[x] " : "[ ] ") + r);
            itemPx.add(px);
        }

        int sepSpaces = 3;
        int sepPx = sepSpaces * 8 + 2;
        int widest = 0;
        for (int px : itemPx) widest = Math.max(widest, px);
        int maxRow = Math.max(widest, cfg.getInt("dialog.flow-width", 460));

        int rowCount = packRows(itemPx, maxRow, sepPx).size();
        int best = maxRow;
        for (int w = maxRow - 6; w >= widest; w -= 6) {
            if (packRows(itemPx, w, sepPx).size() > rowCount) break;
            best = w;
        }
        List<List<Integer>> rows = packRows(itemPx, best, sepPx);

        Component separator = Component.text("|", NamedTextColor.DARK_GRAY);
        String custom = req.customReason == null ? "" : req.customReason.trim();
        List<DialogBody> bodies = new ArrayList<>(body(error, MessageManager.get("dialog.details.flow-intro")));

        for (List<Integer> indexes : rows) {
            Component row = Component.empty();
            int rowPx = 0;
            for (int k = 0; k < indexes.size(); k++) {
                int i = indexes.get(k);
                if (k > 0) {
                    row = row.append(Component.text(" ".repeat(sepSpaces)))
                            .append(separator)
                            .append(Component.text(" ".repeat(sepSpaces)));
                    rowPx += sepPx;
                }
                row = row.append(items.get(i));
                rowPx += itemPx.get(i);
            }
            bodies.add(DialogBody.plainMessage(row, Math.min(1024, rowPx + 80)));
        }

        bodies.add(DialogBody.plainMessage(MessageManager.get("dialog.details.summary",
                "count", String.valueOf(req.reasons.size()),
                "duration", req.duration(),
                "custom", custom.isEmpty() ? "-" : shorten(custom, 40))));

        DialogBase base = DialogBase.builder(MessageManager.get("dialog.details.title",
                        "type", typeName(req.type), "player", req.target))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .body(headed(req.target, bodies))
                .build();

        ActionButton clear = button("dialog.details.clear", null, 150, (view, audience) -> {
            req.reasons.clear();
            openReasonsFlow(staff, req, null);
        });
        ActionButton next = button("dialog.details.next", null, 150, (view, audience) -> openExtras(staff, req, null));
        ActionButton back = button("dialog.back", null, 120, (view, audience) -> openTypeMenu(staff, req.target));

        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(List.of(clear, next), back, 2))));
    }

    public static void openExtras(Player staff, PunishRequest req, Component error) {
        var cfg = plugin().getConfig();
        boolean canOverride = req.isTimed() && staff.hasPermission("punishmentsystem.duration.override");
        boolean canSilent = staff.hasPermission("punishmentsystem.silent") && cfg.getBoolean("broadcast.enabled", true);
        boolean canWipe = Punishments.wipeAllowed(staff)
                && (req.type.equals("BAN") || req.type.equals("TEMPBAN") || req.type.equals("KICK"));

        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("custom", MessageManager.get("dialog.details.custom-label"))
                .width(300).maxLength(128).initial(req.customReason == null ? "" : req.customReason).build());
        if (canOverride) {
            inputs.add(DialogInput.text("duration", MessageManager.get("dialog.details.duration-label"))
                    .width(300).maxLength(12).initial(req.durationOverride == null ? "" : req.durationOverride).build());
        }
        if (canSilent) {
            inputs.add(DialogInput.bool("silent", MessageManager.get("dialog.details.silent-label")).initial(req.silent).build());
        }
        if (canWipe) {
            inputs.add(DialogInput.bool("wipe", MessageManager.get("dialog.details.wipe-label")).initial(req.wipe).build());
        }

        DialogBase base = DialogBase.builder(MessageManager.get("dialog.details.title",
                        "type", typeName(req.type), "player", req.target))
                .canCloseWithEscape(true)
                .body(headed(req.target, error, MessageManager.get("dialog.extras.intro",
                        "count", String.valueOf(req.reasons.size()), "duration", req.duration())))
                .inputs(inputs)
                .build();

        ActionButton next = button("dialog.details.next", null, 200, (view, audience) -> {
            req.customReason = text(view, "custom");
            if (canOverride) req.durationOverride = text(view, "duration");
            req.silent = canSilent && flag(view, "silent");
            req.wipe = canWipe && flag(view, "wipe");

            if (!req.hasReason()) {
                openExtras(staff, req, MessageManager.get("dialog.details.error-no-reason"));
            } else if (canOverride && !req.durationOverride.isEmpty()
                    && !CommandsEvents.isValidDuration(req.durationOverride)) {
                openExtras(staff, req, MessageManager.get("dialog.details.error-duration"));
            } else {
                openConfirm(staff, req, null);
            }
        });
        ActionButton back = button("dialog.back", null, 120, (view, audience) -> {
            req.customReason = text(view, "custom");
            if (canOverride) req.durationOverride = text(view, "duration");
            req.silent = canSilent && flag(view, "silent");
            req.wipe = canWipe && flag(view, "wipe");
            openReasonsFlow(staff, req, null);
        });

        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(List.of(next), back, 1))));
    }

    public static void openDetailsHybrid(Player staff, PunishRequest req, Component error) {
        var cfg = plugin().getConfig();
        List<String> reasons = new ArrayList<>(PunishmentGuiPlugin.banReasons);
        reasons.sort(String.CASE_INSENSITIVE_ORDER);
        boolean timed = req.isTimed();
        var durations = req.type.equals("MUTE") ? PunishmentGuiPlugin.muteReasonDurations : PunishmentGuiPlugin.banReasonDurations;

        boolean canOverride = timed && staff.hasPermission("punishmentsystem.duration.override");
        boolean canSilent = staff.hasPermission("punishmentsystem.silent") && cfg.getBoolean("broadcast.enabled", true);
        boolean canWipe = Punishments.wipeAllowed(staff)
                && (req.type.equals("BAN") || req.type.equals("TEMPBAN") || req.type.equals("KICK"));

        int longest = 12;
        for (String r : reasons) longest = Math.max(longest, r.length() + 4);
        int width = cfg.getInt("dialog.button-width", 0);
        if (width <= 0) width = Math.max(100, Math.min(190, longest * 6 + 20));
        int maxColumns = Math.max(1, Math.min(6, cfg.getInt("dialog.max-columns", 4)));
        int budget = cfg.getInt("dialog.width-budget", 470);
        int columns = Math.max(1, Math.min(maxColumns, budget / (width + 6)));

        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("custom", MessageManager.get("dialog.details.custom-label"))
                .width(300).maxLength(128).initial(req.customReason == null ? "" : req.customReason).build());
        if (canOverride) {
            inputs.add(DialogInput.text("duration", MessageManager.get("dialog.details.duration-label"))
                    .width(300).maxLength(12).initial(req.durationOverride == null ? "" : req.durationOverride).build());
        }
        if (canSilent) {
            inputs.add(DialogInput.bool("silent", MessageManager.get("dialog.details.silent-label")).initial(req.silent).build());
        }
        if (canWipe) {
            inputs.add(DialogInput.bool("wipe", MessageManager.get("dialog.details.wipe-label")).initial(req.wipe).build());
        }

        java.util.function.Consumer<DialogResponseView> capture = view -> {
            req.customReason = text(view, "custom");
            if (canOverride) req.durationOverride = text(view, "duration");
            if (canSilent) req.silent = flag(view, "silent");
            if (canWipe) req.wipe = flag(view, "wipe");
        };

        List<ActionButton> grid = new ArrayList<>();
        for (String r : reasons) {
            boolean on = req.reasons.contains(r);
            String d = durations.get(r);
            Component label = MessageManager.get(on ? "dialog.details.reason-box-on" : "dialog.details.reason-box-off", "reason", r);
            Component tip = timed && d != null
                    ? MessageManager.get("dialog.details.reason-tip", "duration", d)
                    : MessageManager.get("dialog.details.reason-tip-untimed");
            grid.add(rawButton(label, tip, width, (view, audience) -> {
                capture.accept(view);
                if (!req.reasons.remove(r)) req.reasons.add(r);
                openDetailsHybrid(staff, req, null);
            }));
        }

        int pad = (columns - grid.size() % columns) % columns;
        for (int i = 0; i < pad; i++) {
            grid.add(rawButton(MessageManager.get("dialog.details.filler"), null, width, (view, audience) -> {
                capture.accept(view);
                openDetailsHybrid(staff, req, null);
            }));
        }

        grid.add(rawButton(MessageManager.get("dialog.details.clear"), null, width, (view, audience) -> {
            capture.accept(view);
            req.reasons.clear();
            openDetailsHybrid(staff, req, null);
        }));

        grid.add(rawButton(MessageManager.get("dialog.details.next"), null, width, (view, audience) -> {
            capture.accept(view);
            if (!req.hasReason()) {
                openDetailsHybrid(staff, req, MessageManager.get("dialog.details.error-no-reason"));
            } else if (canOverride && !req.durationOverride.isEmpty()
                    && !CommandsEvents.isValidDuration(req.durationOverride)) {
                openDetailsHybrid(staff, req, MessageManager.get("dialog.details.error-duration"));
            } else {
                openConfirm(staff, req, null);
            }
        }));

        String custom = req.customReason == null ? "" : req.customReason.trim();
        DialogBase base = DialogBase.builder(MessageManager.get("dialog.details.title",
                        "type", typeName(req.type), "player", req.target))
                .canCloseWithEscape(true)
                .body(headed(req.target, error,
                        MessageManager.get("dialog.details.intro-hybrid"),
                        MessageManager.get("dialog.details.summary",
                                "count", String.valueOf(req.reasons.size()),
                                "duration", req.duration(),
                                "custom", custom.isEmpty() ? "-" : shorten(custom, 40))))
                .inputs(inputs)
                .build();

        ActionButton back = button("dialog.back", null, 120, (view, audience) -> openTypeMenu(staff, req.target));
        final int cols = columns;
        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(grid, back, cols))));
    }

    public static void openDetailsCheckbox(Player staff, PunishRequest req, Component error) {
        var cfg = plugin().getConfig();
        List<String> reasons = new ArrayList<>(PunishmentGuiPlugin.banReasons);
        reasons.sort(String.CASE_INSENSITIVE_ORDER);
        boolean timed = req.isTimed();
        var durations = req.type.equals("MUTE") ? PunishmentGuiPlugin.muteReasonDurations : PunishmentGuiPlugin.banReasonDurations;

        boolean canOverride = timed && staff.hasPermission("punishmentsystem.duration.override");
        boolean canSilent = staff.hasPermission("punishmentsystem.silent") && cfg.getBoolean("broadcast.enabled", true);
        boolean canWipe = Punishments.wipeAllowed(staff)
                && (req.type.equals("BAN") || req.type.equals("TEMPBAN") || req.type.equals("KICK"));

        List<DialogInput> inputs = new ArrayList<>();
        for (int i = 0; i < reasons.size(); i++) {
            String r = reasons.get(i);
            String d = durations.get(r);
            Component label = timed
                    ? MessageManager.get("dialog.details.reason-label-timed", "reason", r, "duration", d == null ? "-" : d)
                    : MessageManager.get("dialog.details.reason-label", "reason", r);
            inputs.add(DialogInput.bool("r" + i, label).initial(req.reasons.contains(r)).build());
        }

        inputs.add(DialogInput.text("custom", MessageManager.get("dialog.details.custom-label"))
                .width(300).maxLength(128).initial(req.customReason == null ? "" : req.customReason).build());

        if (canOverride) {
            inputs.add(DialogInput.text("duration", MessageManager.get("dialog.details.duration-label"))
                    .width(300).maxLength(12).initial(req.durationOverride == null ? "" : req.durationOverride).build());
        }
        if (canSilent) {
            inputs.add(DialogInput.bool("silent", MessageManager.get("dialog.details.silent-label")).initial(req.silent).build());
        }
        if (canWipe) {
            inputs.add(DialogInput.bool("wipe", MessageManager.get("dialog.details.wipe-label")).initial(req.wipe).build());
        }

        DialogBase base = DialogBase.builder(MessageManager.get("dialog.details.title",
                        "type", typeName(req.type), "player", req.target))
                .canCloseWithEscape(true)
                .body(headed(req.target, error, MessageManager.get("dialog.details.intro-checkbox")))
                .inputs(inputs)
                .build();

        ActionButton next = button("dialog.details.next", null, 200, (view, audience) -> {
            req.reasons.clear();
            for (int i = 0; i < reasons.size(); i++) {
                if (flag(view, "r" + i)) req.reasons.add(reasons.get(i));
            }
            req.customReason = text(view, "custom");
            if (canOverride) req.durationOverride = text(view, "duration");
            req.silent = canSilent && flag(view, "silent");
            req.wipe = canWipe && flag(view, "wipe");

            if (!req.hasReason()) {
                openDetailsCheckbox(staff, req, MessageManager.get("dialog.details.error-no-reason"));
            } else if (canOverride && !req.durationOverride.isEmpty()
                    && !CommandsEvents.isValidDuration(req.durationOverride)) {
                openDetailsCheckbox(staff, req, MessageManager.get("dialog.details.error-duration"));
            } else {
                openConfirm(staff, req, null);
            }
        });
        ActionButton back = button("dialog.back", null, 120, (view, audience) -> openTypeMenu(staff, req.target));

        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(List.of(next), back, 1))));
    }

    public static void openDetailsGrid(Player staff, PunishRequest req, Component error) {
        var cfg = plugin().getConfig();
        List<String> reasons = new ArrayList<>(PunishmentGuiPlugin.banReasons);
        reasons.sort(String.CASE_INSENSITIVE_ORDER);
        boolean timed = req.isTimed();
        var durations = req.type.equals("MUTE") ? PunishmentGuiPlugin.muteReasonDurations : PunishmentGuiPlugin.banReasonDurations;

        boolean canOverride = timed && staff.hasPermission("punishmentsystem.duration.override");
        boolean canSilent = staff.hasPermission("punishmentsystem.silent") && cfg.getBoolean("broadcast.enabled", true);
        boolean canWipe = Punishments.wipeAllowed(staff)
                && (req.type.equals("BAN") || req.type.equals("TEMPBAN") || req.type.equals("KICK"));

        int longest = 16;
        for (String r : reasons) longest = Math.max(longest, r.length() + 2);
        int width = cfg.getInt("dialog.button-width", 0);
        if (width <= 0) width = Math.max(100, Math.min(190, longest * 6 + 20));
        int maxColumns = Math.max(1, Math.min(6, cfg.getInt("dialog.max-columns", 4)));
        int budget = cfg.getInt("dialog.width-budget", 470);
        int columns = Math.max(1, Math.min(maxColumns, budget / (width + 6)));

        List<ActionButton> grid = new ArrayList<>();

        for (String r : reasons) {
            boolean on = req.reasons.contains(r);
            String d = durations.get(r);
            Component label = MessageManager.get(on ? "dialog.details.reason-on" : "dialog.details.reason-off", "reason", r);
            Component tip = timed && d != null
                    ? MessageManager.get("dialog.details.reason-tip", "duration", d)
                    : MessageManager.get("dialog.details.reason-tip-untimed");
            grid.add(rawButton(label, tip, width, (view, audience) -> {
                if (!req.reasons.remove(r)) req.reasons.add(r);
                openDetails(staff, req, null);
            }));
        }

        int pad = (columns - grid.size() % columns) % columns;
        for (int i = 0; i < pad; i++) {
            grid.add(rawButton(MessageManager.get("dialog.details.filler"), null, width,
                    (view, audience) -> openDetails(staff, req, null)));
        }

        String custom = req.customReason == null ? "" : req.customReason.trim();
        grid.add(rawButton(custom.isEmpty()
                        ? MessageManager.get("dialog.details.custom-btn")
                        : MessageManager.get("dialog.details.custom-btn-set", "custom", shorten(custom, 12)),
                MessageManager.get("dialog.details.custom-tip"), width,
                (view, audience) -> openCustomReason(staff, req)));

        if (canOverride) {
            String manual = req.durationOverride == null ? "" : req.durationOverride.trim();
            boolean hasManual = CommandsEvents.isValidDuration(manual);
            grid.add(rawButton(MessageManager.get(hasManual ? "dialog.details.duration-btn-set" : "dialog.details.duration-btn-auto",
                            "duration", req.duration()),
                    MessageManager.get("dialog.details.duration-tip"), width,
                    (view, audience) -> openDurationOverride(staff, req, null)));
        }

        if (canSilent) {
            grid.add(rawButton(MessageManager.get(req.silent ? "dialog.details.silent-on" : "dialog.details.silent-off"),
                    MessageManager.get("dialog.details.silent-tip"), width,
                    (view, audience) -> {
                        req.silent = !req.silent;
                        openDetails(staff, req, null);
                    }));
        }

        if (canWipe) {
            grid.add(rawButton(MessageManager.get(req.wipe ? "dialog.details.wipe-on" : "dialog.details.wipe-off"),
                    MessageManager.get("dialog.details.wipe-tip"), width,
                    (view, audience) -> {
                        req.wipe = !req.wipe;
                        openDetails(staff, req, null);
                    }));
        }

        grid.add(rawButton(MessageManager.get("dialog.details.clear"), null, width, (view, audience) -> {
            req.reasons.clear();
            req.customReason = "";
            req.durationOverride = "";
            openDetails(staff, req, null);
        }));

        grid.add(rawButton(MessageManager.get("dialog.details.next"), null, width, (view, audience) -> {
            if (!req.hasReason()) {
                openDetails(staff, req, MessageManager.get("dialog.details.error-no-reason"));
            } else {
                openConfirm(staff, req, null);
            }
        }));

        DialogBase base = DialogBase.builder(MessageManager.get("dialog.details.title",
                        "type", typeName(req.type), "player", req.target))
                .canCloseWithEscape(true)
                .body(headed(req.target, error,
                        MessageManager.get("dialog.details.intro"),
                        MessageManager.get("dialog.details.summary",
                                "count", String.valueOf(req.reasons.size()),
                                "duration", req.duration(),
                                "custom", custom.isEmpty() ? "-" : shorten(custom, 40))))
                .build();

        ActionButton back = button("dialog.back", null, 120, (view, audience) -> openTypeMenu(staff, req.target));
        final int cols = columns;
        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(grid, back, cols))));
    }

    public static void openCustomReason(Player staff, PunishRequest req) {
        DialogBase base = DialogBase.builder(MessageManager.get("dialog.custom.title"))
                .canCloseWithEscape(true)
                .body(body(MessageManager.get("dialog.custom.intro")))
                .inputs(List.of(DialogInput.text("custom", MessageManager.get("dialog.custom.label"))
                        .width(300).maxLength(128).initial(req.customReason == null ? "" : req.customReason).build()))
                .build();

        ActionButton save = button("dialog.save", null, 150, (view, audience) -> {
            req.customReason = text(view, "custom");
            openDetails(staff, req, null);
        });
        ActionButton cancel = button("dialog.back", null, 150, (view, audience) -> openDetails(staff, req, null));
        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.confirmation(save, cancel))));
    }

    public static void openDurationOverride(Player staff, PunishRequest req, Component error) {
        DialogBase base = DialogBase.builder(MessageManager.get("dialog.duration.title"))
                .canCloseWithEscape(true)
                .body(body(error, MessageManager.get("dialog.duration.intro")))
                .inputs(List.of(DialogInput.text("duration", MessageManager.get("dialog.duration.label"))
                        .width(300).maxLength(12).initial(req.durationOverride == null ? "" : req.durationOverride).build()))
                .build();

        ActionButton save = button("dialog.save", null, 150, (view, audience) -> {
            String value = text(view, "duration");
            if (!value.isEmpty() && !CommandsEvents.isValidDuration(value)) {
                openDurationOverride(staff, req, MessageManager.get("dialog.duration.error"));
                return;
            }
            req.durationOverride = value;
            openDetails(staff, req, null);
        });
        ActionButton cancel = button("dialog.back", null, 150, (view, audience) -> openDetails(staff, req, null));
        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.confirmation(save, cancel))));
    }

    public static void openConfirm(Player staff, PunishRequest req, Component error) {
        boolean wiping = req.wipe || req.type.equals("WIPE");
        boolean needName = wiping && plugin().getConfig().getBoolean("data-wipe.require-name-confirmation", true);

        String[] kv = Punishments.previewPlaceholders(req, staff.getName());
        List<Component> parts = new ArrayList<>();
        parts.add(error);
        parts.add(MessageManager.get("dialog.confirm.summary",
                "player", req.target,
                "type", typeName(req.type),
                "reason", req.type.equals("UNBAN") || req.type.equals("WIPE") ? "-" : req.reasonText(),
                "duration", req.isTimed() ? req.duration() : MessageManager.plain(req.type.equals("BAN") ? "words.permanent" : "words.none"),
                "silent", MessageManager.plain(req.silent ? "words.yes" : "words.no")));

        String screenKey = Punishments.screenKey(req.type);
        if (screenKey != null && plugin().getConfig().getBoolean("dialog.show-preview", true)) {
            parts.add(MessageManager.get("dialog.confirm.preview-header"));
            parts.add(MessageManager.get("screens." + screenKey, kv));
        }
        if (wiping) {
            parts.add(MessageManager.get("dialog.confirm.wipe-warning", "player", req.target));
        }

        List<DialogInput> inputs = new ArrayList<>();
        if (needName) {
            inputs.add(DialogInput.text("confirm", MessageManager.get("dialog.confirm.wipe-name-label", "player", req.target))
                    .width(300).maxLength(20).build());
        }

        DialogBase base = DialogBase.builder(MessageManager.get("dialog.confirm.title"))
                .canCloseWithEscape(true)
                .body(headed(req.target, parts.toArray(new Component[0])))
                .inputs(inputs)
                .build();

        ActionButton yes = button("dialog.confirm.yes-agree", "dialog.confirm.yes-tip", 150, (view, audience) -> {
            if (needName && !text(view, "confirm").equalsIgnoreCase(req.target)) {
                openConfirm(staff, req, MessageManager.get("dialog.confirm.error-name"));
                return;
            }
            Punishments.execute(staff, req);
        });
        ActionButton no = button("dialog.back", null, 150, (view, audience) -> {
            if (req.type.equals("UNBAN") || req.type.equals("WIPE")) openTypeMenu(staff, req.target);
            else openDetails(staff, req, null);
        });

        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.confirmation(yes, no))));
    }

    public static void openHistory(Player staff, String target, int page) {
        List<PunishmentGuiPlugin.PunishmentRecord> records = Discord.findPlayerRecords(target);
        openHistory(staff, target, records, page);
    }

    public static void openHistory(Player staff, String target, List<PunishmentGuiPlugin.PunishmentRecord> records, int page) {
        int total = records == null ? 0 : records.size();
        int pages = Math.max(1, (int) Math.ceil(total / (double) HISTORY_PAGE_SIZE));
        int p = Math.min(Math.max(0, page), pages - 1);

        List<Component> lines = new ArrayList<>();
        if (total == 0) {
            lines.add(MessageManager.get("dialog.history.empty", "player", target));
        } else {
            int from = p * HISTORY_PAGE_SIZE;
            int to = Math.min(total, from + HISTORY_PAGE_SIZE);
            for (PunishmentGuiPlugin.PunishmentRecord r : records.subList(from, to)) {
                String date = r.timestamp == null ? "?" : r.timestamp.replace('T', ' ');
                if (date.length() > 16) date = date.substring(0, 16);
                lines.add(MessageManager.get("dialog.history.entry",
                        "type", r.punishmentType,
                        "date", date,
                        "reason", r.reason == null ? "" : r.reason.replaceAll("\\s*\\(Case ID: [^)]*\\)\\s*$", ""),
                        "duration", r.duration == null ? "-" : r.duration,
                        "staff", r.staffMember,
                        "case_id", r.caseId == null ? "-" : r.caseId,
                        "status", MessageManager.plain(r.active ? "dialog.history.active" : "dialog.history.inactive")));
            }
        }

        DialogBase base = DialogBase.builder(MessageManager.get("dialog.history.title",
                        "player", target, "page", String.valueOf(p + 1), "pages", String.valueOf(pages)))
                .canCloseWithEscape(true)
                .body(body(lines.toArray(new Component[0])))
                .build();

        List<ActionButton> actions = new ArrayList<>();
        if (p > 0) {
            actions.add(button("dialog.history.prev", null, 120, (v, a) -> openHistory(staff, target, records, p - 1)));
        }
        if (p < pages - 1) {
            actions.add(button("dialog.history.next", null, 120, (v, a) -> openHistory(staff, target, records, p + 1)));
        }
        actions.add(button("dialog.back", null, 120, (v, a) -> openTypeMenu(staff, target)));

        ActionButton close = button("dialog.close", null, 120, null);
        show(staff, Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(actions, close, 3))));
    }
}