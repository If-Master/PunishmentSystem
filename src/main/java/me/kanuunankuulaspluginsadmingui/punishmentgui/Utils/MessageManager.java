package me.kanuunankuulaspluginsadmingui.punishmentgui.Utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


public final class MessageManager {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final Pattern LEGACY = Pattern.compile("&([0-9a-fk-or])");
    private static final Map<Character, String> TAGS = Map.ofEntries(
            Map.entry('0', "<black>"), Map.entry('1', "<dark_blue>"), Map.entry('2', "<dark_green>"),
            Map.entry('3', "<dark_aqua>"), Map.entry('4', "<dark_red>"), Map.entry('5', "<dark_purple>"),
            Map.entry('6', "<gold>"), Map.entry('7', "<gray>"), Map.entry('8', "<dark_gray>"),
            Map.entry('9', "<blue>"), Map.entry('a', "<green>"), Map.entry('b', "<aqua>"),
            Map.entry('c', "<red>"), Map.entry('d', "<light_purple>"), Map.entry('e', "<yellow>"),
            Map.entry('f', "<white>"), Map.entry('k', "<obfuscated>"), Map.entry('l', "<bold>"),
            Map.entry('m', "<strikethrough>"), Map.entry('n', "<underlined>"), Map.entry('o', "<italic>"),
            Map.entry('r', "<reset>"));

    private static YamlConfiguration messages = new YamlConfiguration();

    private MessageManager() {}

    public static void load(Plugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        YamlConfiguration loaded = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource("messages.yml")) {
            if (in != null) {
                loaded.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Could not load default messages.yml: " + e.getMessage());
        }
        messages = loaded;
    }

    public static String raw(String path) {
        Object value = messages.get(path);
        if (value instanceof java.util.List) {
            return String.join("<newline>", messages.getStringList(path));
        }
        if (value != null) {
            return value.toString();
        }
        return "<red>[missing message: " + path + "]</red>";
    }
    public static Component get(String path, String... kv) {
        return render(raw(path), kv);
    }

    public static Component render(String template, String... kv) {
        String t = legacyToMini(template);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String value = kv[i + 1] == null ? "" : kv[i + 1];
            t = t.replace("{" + kv[i] + "}", MM.escapeTags(value));
        }
        return MM.deserialize(t);
    }

    public static void send(CommandSender to, String path, String... kv) {
        to.sendMessage(get("prefix").append(get(path, kv)));
    }

    public static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    public static String plain(String path, String... kv) {
        return plain(get(path, kv));
    }

    private static String legacyToMini(String s) {
        Matcher hex = HEX.matcher(s);
        s = hex.replaceAll("<#$1>");
        Matcher m = LEGACY.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(TAGS.get(m.group(1).charAt(0))));
        }
        m.appendTail(out);
        return out.toString();
    }
}
