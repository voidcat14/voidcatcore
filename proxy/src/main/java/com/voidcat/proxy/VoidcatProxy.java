package com.voidcat.proxy;

import com.google.inject.Inject;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Plugin(id = "voidcatproxy", name = "VoidcatProxy", version = "0.1.0", authors = {"Voidcat"})
public final class VoidcatProxy {
    private final ProxyServer server;
    private final Logger logger;
    private final Path dataDirectory;
    private Connection database;

    @Inject
    public VoidcatProxy(ProxyServer server, Logger logger, @com.velocitypowered.api.plugin.annotation.DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        try {
            Files.createDirectories(dataDirectory);
            Class.forName("com.voidcat.proxy.libs.sqlite.JDBC");
            database = DriverManager.getConnection("jdbc:sqlite:" + dataDirectory.resolve("moderation.db"));
            try (Statement statement = database.createStatement()) {
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS mutes(uuid TEXT PRIMARY KEY, username TEXT NOT NULL, reason TEXT NOT NULL, expires_at INTEGER NOT NULL DEFAULT 0)");
                statement.executeUpdate("CREATE TABLE IF NOT EXISTS bans(uuid TEXT PRIMARY KEY, username TEXT NOT NULL, reason TEXT NOT NULL, created_at INTEGER NOT NULL)");
            }
            register("vcmute", new ModerationCommand("mute"));
            register("vcunmute", new ModerationCommand("unmute"));
            register("vcban", new ModerationCommand("ban"));
            register("vcunban", new ModerationCommand("unban"));
            register("vcproxy", new StatusCommand());
            logger.info("VoidcatProxy enabled. Network-wide mute and ban enforcement is active.");
        } catch (Exception exception) {
            logger.error("VoidcatProxy could not start moderation storage.", exception);
        }
    }

    private void register(String name, SimpleCommand command) {
        server.getCommandManager().register(server.getCommandManager().metaBuilder(name).plugin(this).build(), command);
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        try { if (database != null && !database.isClosed()) database.close(); }
        catch (SQLException exception) { logger.warn("Could not close moderation database cleanly.", exception); }
    }

    @Subscribe
    public void onPlayerChat(PlayerChatEvent event) {
        if (database == null || !isMuted(event.getPlayer().getUniqueId())) return;
        event.setResult(PlayerChatEvent.ChatResult.message(""));
        event.getPlayer().sendMessage(Component.text("You are muted on this network."));
    }

    @Subscribe
    public void onPreLogin(PreLoginEvent event) {
        if (database == null) return;
        UUID playerId = event.getUniqueId();
        if (playerId == null) return;
        try (PreparedStatement query = database.prepareStatement("SELECT reason FROM bans WHERE uuid=?")) {
            query.setString(1, playerId.toString());
            try (ResultSet result = query.executeQuery()) {
                if (result.next()) {
                    event.setResult(PreLoginEvent.PreLoginComponentResult.denied(
                            Component.text("You are banned from this network. Reason: " + result.getString("reason"))));
                }
            }
        } catch (SQLException exception) {
            logger.error("Could not check network ban for " + event.getUsername(), exception);
        }
    }

    private boolean isMuted(UUID uuid) {
        try (PreparedStatement query = database.prepareStatement("SELECT expires_at FROM mutes WHERE uuid=?")) {
            query.setString(1, uuid.toString());
            try (ResultSet result = query.executeQuery()) {
                if (!result.next()) return false;
                long expiry = result.getLong("expires_at");
                if (expiry != 0 && expiry <= System.currentTimeMillis() / 1000L) {
                    try (PreparedStatement delete = database.prepareStatement("DELETE FROM mutes WHERE uuid=?")) {
                        delete.setString(1, uuid.toString());
                        delete.executeUpdate();
                    }
                    return false;
                }
                return true;
            }
        } catch (SQLException exception) {
            logger.error("Could not check network mute for " + uuid, exception);
            return false;
        }
    }

    private final class ModerationCommand implements SimpleCommand {
        private final String action;
        private ModerationCommand(String action) { this.action = action; }

        @Override
        public void execute(Invocation invocation) {
            String[] args = invocation.arguments();
            if (args.length < (action.equals("mute") ? 3 : action.equals("ban") ? 1 : 1)) {
                invocation.source().sendMessage(Component.text(usage()));
                return;
            }
            if (!invocation.source().hasPermission("voidcatproxy.moderation")) {
                invocation.source().sendMessage(Component.text("You do not have permission."));
                return;
            }
            try {
                switch (action) {
                    case "mute" -> mute(invocation, args);
                    case "unmute" -> unmute(invocation, args);
                    case "ban" -> ban(invocation, args);
                    case "unban" -> unban(invocation, args);
                }
            } catch (Exception exception) {
                logger.error("Proxy moderation command failed: " + action, exception);
                invocation.source().sendMessage(Component.text("Moderation action failed. Check the proxy console."));
            }
        }

        private void mute(Invocation invocation, String[] args) throws SQLException {
            Optional<Player> target = server.getPlayer(args[0]);
            if (target.isEmpty()) { invocation.source().sendMessage(Component.text("Player must be online to resolve their UUID.")); return; }
            long expiry = parseDuration(args[1]);
            if (expiry < 0) { invocation.source().sendMessage(Component.text("Duration must be 10m, 2h, 1d, or perm.")); return; }
            long expiresAt = expiry == 0 ? 0 : System.currentTimeMillis() / 1000L + expiry;
            String reason = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
            try (PreparedStatement query = database.prepareStatement("INSERT INTO mutes(uuid,username,reason,expires_at) VALUES(?,?,?,?) ON CONFLICT(uuid) DO UPDATE SET username=excluded.username,reason=excluded.reason,expires_at=excluded.expires_at")) {
                query.setString(1, target.get().getUniqueId().toString());
                query.setString(2, target.get().getUsername());
                query.setString(3, reason);
                query.setLong(4, expiresAt);
                query.executeUpdate();
            }
            invocation.source().sendMessage(Component.text("Muted " + target.get().getUsername() + " network-wide."));
            target.get().sendMessage(Component.text("You are muted on this network: " + reason));
        }

        private void unmute(Invocation invocation, String[] args) throws SQLException {
            Optional<Player> target = server.getPlayer(args[0]);
            if (target.isEmpty()) { invocation.source().sendMessage(Component.text("Player must be online to resolve their UUID.")); return; }
            try (PreparedStatement query = database.prepareStatement("DELETE FROM mutes WHERE uuid=?")) {
                query.setString(1, target.get().getUniqueId().toString()); query.executeUpdate();
            }
            invocation.source().sendMessage(Component.text("Unmuted " + target.get().getUsername() + " network-wide."));
        }

        private void ban(Invocation invocation, String[] args) throws SQLException {
            Optional<Player> target = server.getPlayer(args[0]);
            if (target.isEmpty()) { invocation.source().sendMessage(Component.text("Player must be online to resolve their UUID.")); return; }
            String reason = args.length > 1 ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "Banned by a moderator";
            try (PreparedStatement query = database.prepareStatement("INSERT INTO bans(uuid,username,reason,created_at) VALUES(?,?,?,?) ON CONFLICT(uuid) DO UPDATE SET username=excluded.username,reason=excluded.reason,created_at=excluded.created_at")) {
                query.setString(1, target.get().getUniqueId().toString());
                query.setString(2, target.get().getUsername());
                query.setString(3, reason);
                query.setLong(4, System.currentTimeMillis() / 1000L);
                query.executeUpdate();
            }
            target.get().disconnect(Component.text("You are banned from this network. Reason: " + reason));
            invocation.source().sendMessage(Component.text("Banned " + target.get().getUsername() + " network-wide."));
        }

        private void unban(Invocation invocation, String[] args) throws SQLException {
            UUID uuid;
            try { uuid = UUID.fromString(args[0]); }
            catch (IllegalArgumentException exception) {
                Optional<Player> target = server.getPlayer(args[0]);
                if (target.isEmpty()) { invocation.source().sendMessage(Component.text("Use an online player name or UUID.")); return; }
                uuid = target.get().getUniqueId();
            }
            try (PreparedStatement query = database.prepareStatement("DELETE FROM bans WHERE uuid=?")) {
                query.setString(1, uuid.toString()); query.executeUpdate();
            }
            invocation.source().sendMessage(Component.text("Removed network ban for " + uuid + "."));
        }

        private String usage() {
            return switch (action) {
                case "mute" -> "Usage: /vcmute <online-player> <10m|2h|1d|perm> <reason>";
                case "unmute" -> "Usage: /vcunmute <online-player>";
                case "ban" -> "Usage: /vcban <online-player> [reason]";
                default -> "Usage: /vcunban <online-player|uuid>";
            };
        }
    }

    private final class StatusCommand implements SimpleCommand {
        @Override public void execute(Invocation invocation) {
            invocation.source().sendMessage(Component.text("VoidcatProxy: " + (database == null ? "storage unavailable" : "online; network-wide mutes and bans active") + "."));
        }
    }

    private long parseDuration(String input) {
        if (input.equalsIgnoreCase("perm")) return 0;
        try {
            if (input.length() < 2) return -1;
            long amount = Long.parseLong(input.substring(0, input.length() - 1));
            if (amount <= 0) return -1;
            return switch (Character.toLowerCase(input.charAt(input.length() - 1))) {
                case 's' -> amount;
                case 'm' -> Math.multiplyExact(amount, 60);
                case 'h' -> Math.multiplyExact(amount, 3600);
                case 'd' -> Math.multiplyExact(amount, 86400);
                default -> -1;
            };
        } catch (Exception exception) { return -1; }
    }
}
