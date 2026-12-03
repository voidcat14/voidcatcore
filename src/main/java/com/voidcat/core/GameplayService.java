package com.voidcat.core;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class GameplayService implements Listener {
    private final JavaPlugin plugin;
    private final MiniMessage mini = MiniMessage.miniMessage();
    private final Map<UUID, Long> combat = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> teleports = new ConcurrentHashMap<>();
    private final NamespacedKey firstJoinKey;

    GameplayService(JavaPlugin plugin) {
        this.plugin = plugin;
        this.firstJoinKey = new NamespacedKey(plugin, "starter_kit_claimed");
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player p : Bukkit.getOnlinePlayers()) refreshTab(p);
    }

    boolean teleport(Player player, Location destination) {
        long now = System.currentTimeMillis();
        long taggedUntil = combat.getOrDefault(player.getUniqueId(), 0L);
        if (taggedUntil > now) {
            player.sendMessage(mini.deserialize("<red>You cannot teleport while combat-tagged. <gray>("
                    + Math.max(1, (taggedUntil - now + 999) / 1000) + "s remaining)"));
            return false;
        }
        BukkitTask previous = teleports.remove(player.getUniqueId());
        if (previous != null) previous.cancel();
        int delay = Math.max(0, plugin.getConfig().getInt("settings.teleport.delay-seconds", 5));
        if (delay == 0) {
            player.teleport(destination);
            return true;
        }
        Location start = player.getLocation().clone();
        player.sendMessage(mini.deserialize("<yellow>Teleporting in " + delay + " seconds. Don't move!"));
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            teleports.remove(player.getUniqueId());
            if (!player.isOnline()) return;
            if (combat.getOrDefault(player.getUniqueId(), 0L) > System.currentTimeMillis()) {
                player.sendMessage(mini.deserialize("<red>Teleport cancelled: you are in combat."));
                return;
            }
            if (plugin.getConfig().getBoolean("settings.teleport.cancel-on-move", true)
                    && (player.getLocation().distanceSquared(start) > 0.01)) {
                player.sendMessage(mini.deserialize("<red>Teleport cancelled because you moved."));
                return;
            }
            player.teleport(destination);
            player.sendMessage(mini.deserialize("<green>Teleported."));
        }, delay * 20L);
        teleports.put(player.getUniqueId(), task);
        return true;
    }

    private boolean protectedAt(Location location) {
        if (!plugin.getConfig().getBoolean("settings.spawn-protection.enabled", true)) return false;
        Location spawn = plugin.getConfig().getLocation("spawn");
        if (spawn == null || location.getWorld() == null || !location.getWorld().equals(spawn.getWorld())) return false;
        int radius = Math.max(0, plugin.getConfig().getInt("settings.spawn-protection.radius",  spawn == null ? 0 : 32));
        return location.distanceSquared(spawn) <= (double) radius * radius;
    }

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent event) {
        Player victim = event.getEntity() instanceof Player p ? p : null;
        Player attacker = event.getDamager() instanceof Player p ? p : null;
        if (victim == null && attacker == null) return;
        long until = System.currentTimeMillis() + Math.max(1, plugin.getConfig().getInt("settings.combat-tag-seconds", 15)) * 1000L;
        if (victim != null) combat.put(victim.getUniqueId(), until);
        if (attacker != null) combat.put(attacker.getUniqueId(), until);
    }

    @EventHandler public void onMove(org.bukkit.event.player.PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        if (event.getFrom().getBlockX() == event.getTo().getBlockX()
                && event.getFrom().getBlockY() == event.getTo().getBlockY()
                && event.getFrom().getBlockZ() == event.getTo().getBlockZ()) return;
        BukkitTask task = teleports.remove(event.getPlayer().getUniqueId());
        if (task != null) {
            task.cancel();
            event.getPlayer().sendMessage(mini.deserialize("<red>Teleport cancelled because you moved."));
        }
    }

    @EventHandler public void onBlockBreak(BlockBreakEvent e) {
        if (protectedAt(e.getBlock().getLocation()) && !e.getPlayer().hasPermission("voidcat.admin.spawn")) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(mini.deserialize("<red>You cannot break blocks in spawn protection."));
        }
    }
    @EventHandler public void onBlockPlace(BlockPlaceEvent e) {
        if (protectedAt(e.getBlock().getLocation()) && !e.getPlayer().hasPermission("voidcat.admin.spawn")) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(mini.deserialize("<red>You cannot place blocks in spawn protection."));
        }
    }
    @EventHandler public void onExplosion(EntityExplodeEvent e) {
        if (e.blockList().removeIf(block -> protectedAt(block.getLocation()))) { /* protected blocks removed */ }
    }

    @EventHandler public void onChat(AsyncChatEvent e) {
        String format = plugin.getConfig().getString("chat.format", "<gray><player></gray><dark_gray>: </dark_gray>");
        Component prefix = mini.deserialize(format.replace("<player>", e.getPlayer().getName()));
        e.renderer((source, displayName, message, viewer) -> prefix.append(message));
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        String join = plugin.getConfig().getString("chat.join-message", "<green>+ <player>");
        e.joinMessage(mini.deserialize(join.replace("<player>", p.getName())));
        refreshTab(p);
        if (!p.getPersistentDataContainer().has(firstJoinKey, PersistentDataType.BYTE)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline()) return;
                for (String line : plugin.getConfig().getStringList("kits.starter.items")) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length != 2) continue;
                    Material material = Material.matchMaterial(parts[0]);
                    if (material == null || !material.isItem()) continue;
                    try {
                        int amount = Integer.parseInt(parts[1]);
                        if (amount > 0) p.getInventory().addItem(new org.bukkit.inventory.ItemStack(material, Math.min(amount, material.getMaxStackSize())));
                    } catch (NumberFormatException ignored) { }
                }
                p.getPersistentDataContainer().set(firstJoinKey, PersistentDataType.BYTE, (byte) 1);
                p.sendMessage(mini.deserialize("<green>Welcome! Your starter kit has been delivered."));
            });
        }
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) {
        String quit = plugin.getConfig().getString("chat.leave-message", "<red>- <player>");
        e.quitMessage(mini.deserialize(quit.replace("<player>", e.getPlayer().getName())));
        BukkitTask task = teleports.remove(e.getPlayer().getUniqueId());
        if (task != null) task.cancel();
        combat.remove(e.getPlayer().getUniqueId());
    }
    private void refreshTab(Player p) {
        String format = plugin.getConfig().getString("chat.tab-format", "<gray><player>");
        p.playerListName(mini.deserialize(format.replace("<player>", p.getName())));
        p.sendPlayerListHeaderAndFooter(mini.deserialize(plugin.getConfig().getString("chat.tab-header", "<aqua>Voidcat SMP")), mini.deserialize(plugin.getConfig().getString("chat.tab-footer", "<gray>Have fun!")));
    }
    @EventHandler public void onBed(PlayerBedEnterEvent e) {
        if (e.getBedEnterResult() != PlayerBedEnterEvent.BedEnterResult.OK) return;
        int required = Math.max(1, plugin.getConfig().getInt("settings.sleep.required-players", 1));
        long sleepers = e.getPlayer().getWorld().getPlayers().stream().filter(Player::isSleeping).count() + 1;
        if (sleepers >= required) {
            World world = e.getPlayer().getWorld();
            Bukkit.getScheduler().runTask(plugin, () -> {
                world.setTime(0);
                world.setStorm(false);
                world.setThundering(false);
                world.getPlayers().forEach(player -> player.wakeup(false));
                world.getPlayers().forEach(player -> player.sendMessage(mini.deserialize("<yellow>Good morning! The night was skipped.")));
            });
        }
    }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        String format = plugin.getConfig().getString("chat.death-message", "<gray><player> met an unfortunate end.");
        e.deathMessage(mini.deserialize(format.replace("<player>", e.getEntity().getName())));
    }
}
