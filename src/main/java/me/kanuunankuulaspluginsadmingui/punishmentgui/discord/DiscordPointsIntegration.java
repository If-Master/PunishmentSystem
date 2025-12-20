package me.kanuunankuulaspluginsadmingui.punishmentgui.discord;

import me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin;
import net.dv8tion.jda.api.EmbedBuilder;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;

import static me.kanuunankuulaspluginsadmingui.punishmentgui.PunishmentGuiPlugin.*;

public class DiscordPointsIntegration {

    public static void handleJDALookupCommandWithPoints(String playerName, String authorId,
                                                        net.dv8tion.jda.api.entities.channel.middleman.MessageChannel channel) {
        CompletableFuture.runAsync(() -> {
            try {
                EmbedBuilder embed = new EmbedBuilder();
                embed.setTitle("🔍 Player Lookup: " + playerName);
                embed.setColor(0x3498db);
                embed.setTimestamp(java.time.Instant.now());

                int totalPoints = 0;
                String pointsDisplay = "N/A";
                String pointsColor = "⚪";

                if (databaseManager != null) {
                    try {
                        totalPoints = databaseManager.getPlayerPoints(playerName);

                        if (totalPoints >= 500) {
                            pointsColor = "🔴";
                        } else if (totalPoints >= 200) {
                            pointsColor = "🟠";
                        } else if (totalPoints >= 100) {
                            pointsColor = "🟡";
                        } else if (totalPoints >= 50) {
                            pointsColor = "🟢";
                        }

                        pointsDisplay = pointsColor + " " + totalPoints + " points";
                    } catch (SQLException e) {
                        getPluginLogger().warning("Error fetching points: " + e.getMessage());
                        pointsDisplay = "Error fetching points";
                    }
                }

                var records = Discord.findPlayerRecords(playerName);

                if (records != null && !records.isEmpty()) {
                    long activeBans = records.stream()
                            .filter(r -> (r.punishmentType.equals("BAN") || r.punishmentType.equals("TEMPBAN")) && r.active)
                            .count();

                    long activeMutes = records.stream()
                            .filter(r -> r.punishmentType.equals("MUTE") && r.active)
                            .count();

                    embed.addField("Punishment Points", pointsDisplay, true);
                    embed.addField("Active Bans", String.valueOf(activeBans), true);
                    embed.addField("Active Mutes", String.valueOf(activeMutes), true);
                    embed.addField("Total Punishments", String.valueOf(records.size()), false);

                    LocalDateTime weekAgo = LocalDateTime.now().minusDays(7);
                    long recentCount = records.stream()
                            .filter(r -> {
                                try {
                                    LocalDateTime recordTime = LocalDateTime.parse(r.timestamp);
                                    return recordTime.isAfter(weekAgo);
                                } catch (Exception e) {
                                    return false;
                                }
                            })
                            .count();

                    if (recentCount > 0) {
                        embed.addField("Recent Activity (7 days)", recentCount + " punishment(s)", false);
                    }

                    if (totalPoints >= 100) {
                        String riskLevel;
                        if (totalPoints >= 500) {
                            riskLevel = "🔴 **CRITICAL RISK**";
                        } else if (totalPoints >= 200) {
                            riskLevel = "🟠 **HIGH RISK**";
                        } else {
                            riskLevel = "🟡 **MODERATE RISK**";
                        }
                        embed.addField("Risk Assessment", riskLevel, false);
                    }
                } else {
                    embed.addField("Punishment History", "No punishment history found", false);
                    embed.addField("Punishment Points", pointsDisplay, true);
                }

                String playerIP = getPlayerIP(playerName);
                StringBuilder banEvasionInfo = new StringBuilder();
                Discord.checkDiscordBanEvasion(playerName, playerIP, banEvasionInfo);
                if (banEvasionInfo.length() > 0) {
                    embed.addField("Ban Evasion Check", banEvasionInfo.toString(), false);
                }

                embed.addField("Requested by", "<@" + authorId + ">", false);
                channel.sendMessageEmbeds(embed.build()).queue();

            } catch (Exception e) {
                getPluginLogger().warning("Error in JDA lookup command: " + e.getMessage());
                channel.sendMessage("❌ Error looking up player " + playerName).queue();
            }
        });
    }

    public static PunishmentGuiPlugin.DiscordEmbed createHistoryEmbedWithPoints(
            Discord.HistorySession session) {

        PunishmentGuiPlugin.DiscordEmbed embed = Discord.createHistoryEmbed(session);

        try {
            if (databaseManager != null) {
                int totalPoints = databaseManager.getPlayerPoints(session.playerName);

                String pointsInfo = "\n**Total Points:** " + totalPoints;

                if (embed.fields != null && embed.fields.length > 0) {
                    embed.fields[0].value += pointsInfo;
                }
            }
        } catch (SQLException e) {
            getPluginLogger().warning("Error adding points to embed: " + e.getMessage());
        }

        return embed;
    }

    public static void sendPointsReport(net.dv8tion.jda.api.entities.channel.middleman.MessageChannel channel,
                                        String authorId) {
        CompletableFuture.runAsync(() -> {
            try {
                if (databaseManager == null) {
                    channel.sendMessage("❌ Database not available").queue();
                    return;
                }

                var topOffenders = databaseManager.getTopOffenders(10);

                EmbedBuilder embed = new EmbedBuilder();
                embed.setTitle("📊 Top Offenders by Points");
                embed.setColor(0xe74c3c);
                embed.setTimestamp(java.time.Instant.now());

                if (topOffenders.isEmpty()) {
                    embed.setDescription("No punishment data available");
                } else {
                    StringBuilder description = new StringBuilder();
                    int rank = 1;

                    for (var entry : topOffenders.entrySet()) {
                        String medal = switch (rank) {
                            case 1 -> "🥇";
                            case 2 -> "🥈";
                            case 3 -> "🥉";
                            default -> rank + ".";
                        };

                        description.append(String.format("%s **%s** - %d points\n",
                                medal, entry.getKey(), entry.getValue()));
                        rank++;
                    }

                    embed.setDescription(description.toString());
                }

                embed.addField("Requested by", "<@" + authorId + ">", false);
                channel.sendMessageEmbeds(embed.build()).queue();

            } catch (Exception e) {
                getPluginLogger().warning("Error generating points report: " + e.getMessage());
                channel.sendMessage("❌ Error generating report").queue();
            }
        });
    }
}