package com.voidcat.core;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Advisory anti-cheat checks integrated from Void Anti Cheat.
 * This service only reports suspicious activity; it never punishes players.
 */
final class AntiCheatService implements Listener {
    private final JavaPlugin plugin;
    private final Map<UUID, Map<String, Integer>> violations = new ConcurrentHashMap<>();
    private final Map<UUID, ClickSample> clicks = new ConcurrentHashMap<>();
    private volatile boolean alerts;
    private volatile boolean verbose;

    AntiCheatService(JavaPlugin plugin) {
        this.plugin = plugin;
        reloadSettings();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info("Void Anti Cheat checks loaded into VoidcatCore (advisory mode).");
    }

    private void reloadSettings() {
        plugin.reloadConfig();
        alerts = plugin.getConfig().getBoolean("anticheat.settings.alerts", true);
        verbose = plugin.getConfig().getBoolean("anticheat.settings.verbose", false);
    }

    private boolean enabled(String path, boolean fallback) {
        return plugin.getConfig().getBoolean("anticheat.checks." + path + ".enabled", fallback);
    }

    private void flag(Player player, String check, String detail) {
        if (player.hasPermission("vac.bypass") || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR) return;
        int vl = violations.computeIfAbsent(player.getUniqueId(), ignored -> new ConcurrentHashMap<>())
                .merge(check, 1, Integer::sum);
        int threshold = Math.max(1, plugin.getConfig().getInt("anticheat.settings.max-violations-before-alert", 3));
        if (alerts && vl >= threshold) {
            String message = ChatColor.DARK_PURPLE + "[VAC] " + ChatColor.LIGHT_PURPLE + player.getName()
                    + ChatColor.GRAY + " failed " + ChatColor.WHITE + check + ChatColor.GRAY
                    + " (VL " + vl + ") " + ChatColor.DARK_GRAY + detail;
            for (Player staff : Bukkit.getOnlinePlayers()) {
                if (staff.hasPermission("vac.alerts") || staff.hasPermission("vac.admin")) {
                    staff.sendMessage(message);
                }
            }
        }
        if (verbose) plugin.getLogger().info(player.getName() + " / " + check + " VL=" + vl + " " + detail);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!enabled("movement", true) || event.getTo() == null
                || event.getFrom().getWorld() != event.getTo().getWorld()) return;
        Player player = event.getPlayer();
        if (player.isFlying() || player.isGliding() || player.isInsideVehicle() || player.isSwimming()
                || player.getAllowFlight() || player.getGameMode() != GameMode.SURVIVAL) return;
        double dx = event.getTo().getX() - event.getFrom().getX();
        double dz = event.getTo().getZ() - event.getFrom().getZ();
        double horizontal = Math.hypot(dx, dz);
        double vertical = event.getTo().getY() - event.getFrom().getY();
        if (horizontal > plugin.getConfig().getDouble("anticheat.checks.movement.max-horizontal-speed", 1.25)) {
            flag(player, "Speed", String.format("horizontal=%.2f", horizontal));
        }
        if (vertical > plugin.getConfig().getDouble("anticheat.checks.movement.max-vertical-speed", 1.65)
                && !player.isOnGround()) {
            flag(player, "Flight", String.format("vertical=%.2f", vertical));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (!enabled("combat", true) || !(event.getDamager() instanceof Player player)
                || !(event.getEntity() instanceof LivingEntity target)) return;
        if (player.getGameMode() != GameMode.SURVIVAL || player.isInsideVehicle()) return;
        Location center = target.getBoundingBox().getCenter().toLocation(target.getWorld());
        double reach = player.getEyeLocation().distance(center);
        double maximum = plugin.getConfig().getDouble("anticheat.checks.combat.max-reach", 4.2);
        if (reach > maximum) flag(player, "Reach", String.format("distance=%.2f", reach));
    }

    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        if (!enabled("autoclicker", true)) return;
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL) return;
        long now = System.currentTimeMillis();
        ClickSample sample = clicks.computeIfAbsent(player.getUniqueId(), ignored -> new ClickSample(now));
        if (now - sample.windowStart < 1000) {
            sample.count++;
        } else {
            int count = sample.count;
            sample.count = 1;
            sample.windowStart = now;
            if (count >= plugin.getConfig().getInt("anticheat.checks.autoclicker.minimum-cps", 22)) {
                flag(player, "AutoClicker", "swings-per-second=" + count);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!enabled("scaffold", false)) return;
        Player player = event.getPlayer();
        if (player.isOnGround() || player.isFlying() || player.isInsideVehicle()) return;
        Location below = player.getLocation().clone().subtract(0, 1, 0);
        if (event.getBlockPlaced().getY() < player.getLocation().getY() - 1.2
                && below.getBlock().isPassable()) {
            flag(player, "Scaffold", "air placement pattern");
        }
    }

    @EventHandler
    public void onFlight(PlayerToggleFlightEvent event) {
        Player player = event.getPlayer();
        if (event.isFlying() && !player.getAllowFlight() && player.getGameMode() == GameMode.SURVIVAL) {
            flag(player, "Flight", "unexpected flight toggle");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clicks.remove(event.getPlayer().getUniqueId());
        violations.remove(event.getPlayer().getUniqueId());
    }

    boolean handle(CommandSender sender, String[] args) {
        if (!sender.hasPermission("vac.admin")) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(ChatColor.DARK_PURPLE + "Void Anti Cheat (inside VoidcatCore)");
            sender.sendMessage(ChatColor.LIGHT_PURPLE + "/vac help, checks, info <player>, alerts, verbose, reload");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "checks" -> sender.sendMessage(ChatColor.LIGHT_PURPLE
                    + "Enabled: Speed, Flight, Reach, AutoClicker. Scaffold heuristic is opt-in. All checks are advisory.");
            case "info" -> {
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "Usage: /vac info <player>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    sender.sendMessage(ChatColor.RED + "Player not online.");
                    return true;
                }
                Map<String, Integer> data = violations.getOrDefault(target.getUniqueId(), Map.of());
                sender.sendMessage(ChatColor.LIGHT_PURPLE + "VAC violations for " + target.getName() + ": " + data);
            }
            case "alerts" -> {
                alerts = !alerts;
                sender.sendMessage("VAC alerts: " + alerts);
            }
            case "verbose" -> {
                verbose = !verbose;
                sender.sendMessage("VAC verbose: " + verbose);
            }
            case "reload" -> {
                reloadSettings();
                sender.sendMessage(ChatColor.GREEN + "VoidcatCore configuration reloaded.");
            }
            default -> sender.sendMessage(ChatColor.RED + "Unknown subcommand. Use /vac help.");
        }
        return true;
    }

    private static final class ClickSample {
        private long windowStart;
        private int count = 1;
        private ClickSample(long now) { windowStart = now; }
    }
}
