package me.kanuunankuulaspluginsadmingui.punishmentgui.Utils;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Wipes a player's world data (inventory, ender chest, position, stats, advancements, optional extra files).
 *
 * IMPORTANT: the server re-saves a player's data when they disconnect, so a wipe can only happen AFTER the
 * player has left. For online targets we remember the request and run it shortly after PlayerQuitEvent.
 *
 * Files are moved to plugins/PunishmentSystem/wiped-data/ (if data-wipe.backup is true) so a false positive can be
 * undone with /punish restore <player>.
 *
 * Both world layouts are covered: 26.1+ (players/data, players/stats, players/advancements) and older
 * (playerdata, stats, advancements). Files that do not exist are simply skipped.
 */
public final class PlayerDataWiper {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    /** uuid -> staff name, for targets that were online when the wipe was requested. */
    private static final Map<UUID, String[]> pending = new ConcurrentHashMap<>();

    private PlayerDataWiper() {}

    public static boolean isEnabled() {
        return cfg().getBoolean("data-wipe.enabled", true);
    }

    private static FileConfiguration cfg() {
        return PunishmentGuiPlugin.getInstance().getConfig();
    }

    private static File backupRoot() {
        return new File(PunishmentGuiPlugin.getInstance().getDataFolder(), "wiped-data");
    }

    // ------------------------------------------------------------------ requesting

    /**
     * Requests a wipe. Call this right after the kick/ban has been dispatched.
     * If the target is still online the wipe is deferred until they disconnect.
     */
    public static void request(String staffName, String targetName) {
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            pending.put(online.getUniqueId(), new String[]{staffName, online.getName()});
            // Safety net: forget the request if the player somehow never leaves.
            PunishmentGuiPlugin plugin = PunishmentGuiPlugin.getInstance();
            FoliaUtils.runAsyncLater(plugin, () -> pending.remove(online.getUniqueId()), 60, TimeUnit.SECONDS);
            return;
        }
        FoliaUtils.runAsync(PunishmentGuiPlugin.getInstance(), () -> {
            UUID uuid = resolveOfflineUuid(targetName);
            if (uuid == null) {
                tell(staffName, "wipe.no-data", "player", targetName);
                return;
            }
            performLater(uuid, targetName, staffName);
        });
    }

    /** Called from PlayerQuitEvent. */
    public static void onQuit(UUID uuid) {
        String[] info = pending.remove(uuid);
        if (info != null) {
            performLater(uuid, info[1], info[0]);
        }
    }

    private static UUID resolveOfflineUuid(String name) {
        try {
            org.bukkit.OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
            if (cached != null) return cached.getUniqueId();
            if (PunishmentGuiPlugin.databaseManager != null) {
                for (PunishmentGuiPlugin.PunishmentRecord r : PunishmentGuiPlugin.databaseManager.getPlayerPunishments(name)) {
                    if (r.playerUUID != null && !r.playerUUID.equals("Unknown")) {
                        return UUID.fromString(r.playerUUID);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    // ------------------------------------------------------------------ performing

    private static void performLater(UUID uuid, String name, String staffName) {
        PunishmentGuiPlugin plugin = PunishmentGuiPlugin.getInstance();
        long delay = Math.max(1, cfg().getLong("data-wipe.delay-seconds", 3));
        // Resolve folders now (on a safe thread) so the delayed task only touches files.
        final File worldRoot = new File(Bukkit.getWorldContainer(), Bukkit.getWorlds().get(0).getName());
        final File pluginsDir = plugin.getDataFolder().getParentFile();
        final File container = Bukkit.getWorldContainer();

        FoliaUtils.runAsyncLater(plugin, () -> {
            if (Bukkit.getPlayer(uuid) != null) {
                tell(staffName, "wipe.aborted-online", "player", name);
                return;
            }
            try {
                int count = wipeFiles(uuid, name, worldRoot, pluginsDir, container);
                if (count == 0) {
                    tell(staffName, "wipe.no-data", "player", name);
                    return;
                }
                Log.logPunishment(name, "DATAWIPE", "Player data wiped (" + count + " files"
                        + (cfg().getBoolean("data-wipe.backup", true) ? ", backed up" : "") + ")", "N/A", staffName);
                plugin.getLogger().info("Wiped " + count + " data file(s) for " + name + " (" + uuid + ") requested by " + staffName);
                tell(staffName, "wipe.done", "player", name, "count", String.valueOf(count));
            } catch (Exception e) {
                PunishmentGuiPlugin.logError("PlayerDataWiper", "Wipe failed for " + name + ": " + e.getMessage());
                tell(staffName, "wipe.failed", "player", name, "error", String.valueOf(e.getMessage()));
            }
        }, delay, TimeUnit.SECONDS);
    }

    private static int wipeFiles(UUID uuid, String name, File worldRoot, File pluginsDir, File container) throws IOException {
        List<String> templates = new ArrayList<>(cfg().getStringList("data-wipe.paths"));
        if (templates.isEmpty()) {
            templates.addAll(defaultPaths());
        }
        templates.addAll(cfg().getStringList("data-wipe.extra-paths"));

        Set<Path> allowedRoots = new HashSet<>();
        allowedRoots.add(container.getCanonicalFile().toPath());
        allowedRoots.add(worldRoot.getCanonicalFile().toPath());
        allowedRoots.add(pluginsDir.getCanonicalFile().toPath());

        List<File> targets = new ArrayList<>();
        for (String t : templates) {
            String p = t.replace("{world}", worldRoot.getPath())
                    .replace("{plugins}", pluginsDir.getPath())
                    .replace("{uuid}", uuid.toString())
                    .replace("{name}", name);
            File f = new File(p);
            Path canonical = f.getCanonicalFile().toPath();
            boolean allowed = allowedRoots.stream().anyMatch(canonical::startsWith);
            if (!allowed) {
                PunishmentGuiPlugin.getPluginLogger().warning("data-wipe path outside allowed folders, skipped: " + p);
                continue;
            }
            if (f.isFile()) targets.add(f);
        }
        if (targets.isEmpty()) return 0;

        boolean backup = cfg().getBoolean("data-wipe.backup", true);
        Path backupDir = null;
        List<String> manifest = new ArrayList<>();
        if (backup) {
            backupDir = new File(backupRoot(), name.toLowerCase() + "_" + uuid + "_" + LocalDateTime.now().format(STAMP)).toPath();
            Files.createDirectories(backupDir);
        }

        int i = 0;
        for (File f : targets) {
            if (backup) {
                Path dest = backupDir.resolve(i + ".bak");
                Files.move(f.toPath(), dest, StandardCopyOption.REPLACE_EXISTING);
                manifest.add(i + "|" + f.getAbsolutePath());
            } else {
                Files.delete(f.toPath());
            }
            i++;
        }
        if (backup) {
            Files.write(backupDir.resolve("manifest.txt"), manifest, StandardCharsets.UTF_8);
        }
        return targets.size();
    }

    public static List<String> defaultPaths() {
        return List.of(
                // Minecraft / Paper 26.1 and newer
                "{world}/players/data/{uuid}.dat",
                "{world}/players/data/{uuid}.dat_old",
                "{world}/players/stats/{uuid}.json",
                "{world}/players/advancements/{uuid}.json",
                // Minecraft 1.21.x and older
                "{world}/playerdata/{uuid}.dat",
                "{world}/playerdata/{uuid}.dat_old",
                "{world}/stats/{uuid}.json",
                "{world}/advancements/{uuid}.json");
    }

    // ------------------------------------------------------------------ restore

    /** Restores the newest backup for a player. Returns number of files restored, or -1 if there is no backup. */
    public static int restoreLatest(String name, boolean force) throws IOException {
        if (Bukkit.getPlayerExact(name) != null) {
            throw new IOException("Player is online - they must be offline to restore data");
        }
        File[] dirs = backupRoot().listFiles(f -> f.isDirectory() && f.getName().startsWith(name.toLowerCase() + "_"));
        if (dirs == null || dirs.length == 0) return -1;
        Arrays.sort(dirs, Comparator.comparing(File::getName).reversed()); // timestamp suffix sorts chronologically
        File latest = dirs[0];

        Path manifest = new File(latest, "manifest.txt").toPath();
        if (!Files.exists(manifest)) return -1;

        int restored = 0;
        for (String line : Files.readAllLines(manifest, StandardCharsets.UTF_8)) {
            int bar = line.indexOf('|');
            if (bar < 0) continue;
            File src = new File(latest, line.substring(0, bar) + ".bak");
            File dest = new File(line.substring(bar + 1));
            if (!src.isFile()) continue;
            if (dest.exists() && !force) continue;
            if (dest.getParentFile() != null) dest.getParentFile().mkdirs();
            Files.copy(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
            restored++;
        }
        return restored;
    }

    /** Deletes backups older than data-wipe.backup-retention-days (0 = keep forever). */
    public static void cleanOldBackups() {
        int days = cfg().getInt("data-wipe.backup-retention-days", 14);
        if (days <= 0 || !backupRoot().isDirectory()) return;
        long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days);
        File[] dirs = backupRoot().listFiles(File::isDirectory);
        if (dirs == null) return;
        for (File d : dirs) {
            if (d.lastModified() < cutoff) {
                try (Stream<Path> walk = Files.walk(d.toPath())) {
                    walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                } catch (IOException ignored) {
                }
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static void tell(String staffName, String path, String... kv) {
        Player staff = Bukkit.getPlayerExact(staffName);
        if (staff != null) MessageManager.send(staff, path, kv);
    }
}
