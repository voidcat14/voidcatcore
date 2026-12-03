package com.voidcat.core;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class VoidcatCore extends JavaPlugin implements Listener {
    private Connection db;
    private final Map<UUID, UUID> tpa = new ConcurrentHashMap<>();
    private final Map<UUID, Location> pendingTeleport = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> teleportTasks = new ConcurrentHashMap<>();
    private YamlConfiguration ranks, messages, kits;
    private FeatureService features;
    private GameplayService gameplay;
    private AntiCheatService antiCheat;
    private boolean proxyMode;

    @Override public void onEnable() {
        saveDefaultConfig();
        saveResourceIfMissing("ranks.yml"); saveResourceIfMissing("messages.yml"); saveResourceIfMissing("kits.yml");
        ranks = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "ranks.yml"));
        messages = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "messages.yml"));
        kits = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "kits.yml"));
        proxyMode = detectVelocityBackend();
        try {
            Class.forName("com.voidcat.core.libs.sqlite.JDBC");
            db = DriverManager.getConnection("jdbc:sqlite:" + new File(getDataFolder(), "voidcat.db").getAbsolutePath());
            try (Statement s = db.createStatement()) {
                s.executeUpdate("PRAGMA journal_mode=WAL");
                s.executeUpdate("CREATE TABLE IF NOT EXISTS homes(uuid TEXT NOT NULL, name TEXT NOT NULL, world TEXT NOT NULL, x REAL, y REAL, z REAL, yaw REAL, pitch REAL, PRIMARY KEY(uuid,name))");
                s.executeUpdate("CREATE TABLE IF NOT EXISTS warps(name TEXT PRIMARY KEY, world TEXT NOT NULL, x REAL, y REAL, z REAL, yaw REAL, pitch REAL)");
                s.executeUpdate("CREATE TABLE IF NOT EXISTS player_ranks(uuid TEXT PRIMARY KEY, rank TEXT NOT NULL DEFAULT 'NEWPAW')");
                s.executeUpdate("CREATE TABLE IF NOT EXISTS teleport_requests(target TEXT PRIMARY KEY, requester TEXT NOT NULL, created INTEGER NOT NULL)");
            }
        } catch (Exception e) { getLogger().severe("Database startup failed: " + e.getMessage()); getServer().getPluginManager().disablePlugin(this); return; }
        try { features = new FeatureService(this, db, kits, proxyMode); gameplay = new GameplayService(this); antiCheat = new AntiCheatService(this); } catch (SQLException e) { getLogger().severe("Feature database setup failed: " + e.getMessage()); getServer().getPluginManager().disablePlugin(this); return; }
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info(" ");
        getLogger().info("  __   __      _     _           _    ____");
        getLogger().info("  \\ \\ / /__  (_) __| | ___ __ _| |_ / ___|___  _ __ ___");
        getLogger().info("   \\ V / _ \\ | |/ _` |/ __/ _` | __| |   / _ \\| '__/ _ \\");
        getLogger().info("    | | (_) || | (_| | (_| (_| | |_| |__| (_) | | |  __/");
        getLogger().info("    |_|\\___/ |_|\\__,_|\\___\\__,_|\\__|\\____\\___/|_|  \\___|");
        getLogger().info(" ");
        getLogger().info("  VoidcatCore v" + getDescription().getVersion() + " is starting up!");
        getLogger().info("  Server: " + Bukkit.getName() + " " + Bukkit.getBukkitVersion());
        getLogger().info("  Java: " + System.getProperty("java.version"));
        getLogger().info("  Database: SQLite connected (WAL mode)");
        getLogger().info("  Proxy mode: " + (proxyMode ? "Velocity backend detected; use /vcmute, /vcunmute, /vcban, /vcunban on the proxy" : "standalone backend moderation"));
        getLogger().info("  Status: ENABLED");
        getLogger().info("  Tip: Use /voidcore help for the command list.");
        getLogger().info(" ");

    }
    private boolean detectVelocityBackend() {
        if (!getConfig().getBoolean("proxy.auto-detect", true)) return getConfig().getBoolean("proxy.enabled", false);
        File paperGlobal = new File("config/paper-global.yml");
        if (paperGlobal.isFile()) {
            YamlConfiguration paper = YamlConfiguration.loadConfiguration(paperGlobal);
            if (paper.getBoolean("proxies.velocity.enabled", false)) return true;
        }
        File spigot = new File("spigot.yml");
        if (spigot.isFile()) {
            YamlConfiguration legacy = YamlConfiguration.loadConfiguration(spigot);
            if (legacy.getBoolean("settings.bungeecord", false)) return true;
        }
        return getConfig().getBoolean("proxy.enabled", false);
    }
    @Override public void onDisable() { try { if (db != null && !db.isClosed()) db.close(); } catch (SQLException ignored) {} }
    private void saveResourceIfMissing(String name) { File f = new File(getDataFolder(), name); if (!f.exists()) saveResource(name, false); }
    private String color(String s) { return ChatColor.translateAlternateColorCodes('&', s == null ? "" : s); }
    private void msg(CommandSender p, String key) { p.sendMessage(color(messages.getString(key, "&cMissing message: " + key))); }
    private boolean playerOnly(CommandSender s) { if (s instanceof Player) return false; msg(s, "player-only"); return true; }
    private Location loc(ResultSet r) throws SQLException {
        World w = Bukkit.getWorld(r.getString("world")); if (w == null) return null;
        return new Location(w, r.getDouble("x"), r.getDouble("y"), r.getDouble("z"), r.getFloat("yaw"), r.getFloat("pitch"));
    }
    private void saveLocation(String sql, String key, String name, Location l, UUID uuid) throws SQLException {
        try (PreparedStatement p = db.prepareStatement(sql)) {
            int i=1; if (uuid != null) p.setString(i++, uuid.toString()); p.setString(i++, name);
            p.setString(i++, l.getWorld().getName()); p.setDouble(i++, l.getX()); p.setDouble(i++, l.getY()); p.setDouble(i++, l.getZ()); p.setFloat(i++, l.getYaw()); p.setFloat(i, l.getPitch()); p.executeUpdate();
        }
    }
    private Location getLocation(String sql, String key, String name, UUID uuid) throws SQLException {
        try (PreparedStatement p=db.prepareStatement(sql)) {
            int i=1; if (uuid != null) p.setString(i++, uuid.toString()); p.setString(i,name);
            try (ResultSet r=p.executeQuery()) { return r.next() ? loc(r) : null; }
        }
    }
    private int homeLimit(Player p) {
        String rank = getRank(p.getUniqueId());
        return getConfig().getInt("settings.homes.limits." + rank, getConfig().getInt("settings.homes.default-limit", 2));
    }
    private String getRank(UUID id) {
        try (PreparedStatement p=db.prepareStatement("SELECT rank FROM player_ranks WHERE uuid=?")) {
            p.setString(1,id.toString()); try(ResultSet r=p.executeQuery()){return r.next()?r.getString(1):"NEWPAW";}
        } catch(SQLException e){return "NEWPAW";}
    }
    private void setRank(UUID id, String rank) throws SQLException {
        try(PreparedStatement p=db.prepareStatement("INSERT INTO player_ranks(uuid,rank) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET rank=excluded.rank")){p.setString(1,id.toString());p.setString(2,rank);p.executeUpdate();}
    }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        String c=command.getName().toLowerCase(Locale.ROOT);
        try {
            if (features != null && features.handle(sender, c, a)) return true;
            if (c.equals("vac") && antiCheat != null) return antiCheat.handle(sender, a);
            switch(c) {
                case "voidcore" -> {
                    String sub = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "help";
                    if (sub.equals("help") || sub.equals("commands")) {
                        sender.sendMessage(color("&8&m----------&r &b&lVoidcatCore &7Commands &8&m----------"));
                        sender.sendMessage(color("&e/voidcore &7- Show this help page."));
                        sender.sendMessage(color("&e/spawn &7- Teleport yourself to the server spawn. &8(Player)"));
                        sender.sendMessage(color("&e/setspawn &7- Set the server spawn at your location. &8(Admin, player only)"));
                        sender.sendMessage(color("&e/sethome [name] &7- Save your current location as a home. &8(Player)"));
                        sender.sendMessage(color("&e/home [name] &7- Teleport to one of your saved homes. &8(Player)"));
                        sender.sendMessage(color("&e/delhome [name] &7- Delete one of your saved homes. &8(Player)"));
                        sender.sendMessage(color("&e/setwarp <name> &7- Create or update a warp at your location. &8(Admin, player only)"));
                        sender.sendMessage(color("&e/warp <name> &7- Teleport yourself to a warp. &8(Player)"));
                        sender.sendMessage(color("&e/delwarp <name> &7- Delete a warp. &8(Admin; console or player)"));
                        sender.sendMessage(color("&e/tpa <player> &7- Ask a player to teleport to them. &8(Player)"));
                        sender.sendMessage(color("&e/tpaccept &7- Accept a pending teleport request. &8(Player)"));
                        sender.sendMessage(color("&e/rank &7- View your saved Voidcat rank. &8(Player)"));
                        sender.sendMessage(color("&e/rank set <player> <rank> &7- Assign a configured rank. &8(Admin; console or player)"));
                        sender.sendMessage(color("&7Console: enter commands without a leading slash. Player-location commands must be run in-game."));
                        sender.sendMessage(color("&8&m-----------------------------------------------"));
                    } else if (sub.equals("version")) {
                        sender.sendMessage(color("&bVoidcatCore &7version &f" + getDescription().getVersion()));
                    } else {
                        sender.sendMessage(color("&cUnknown subcommand. Use /voidcore help."));
                    }
                    return true;
                }
                case "setspawn" -> { if(!sender.hasPermission("voidcat.admin.spawn")){msg(sender,"no-permission");return true;} if(playerOnly(sender))return true; getConfig().set("spawn", ((Player)sender).getLocation()); saveConfig(); sender.sendMessage(color("&aSpawn set.")); return true; }
                case "spawn" -> { if(playerOnly(sender))return true; Location l=(Location)getConfig().get("spawn"); if(l==null){sender.sendMessage(color("&cSpawn is not set."));return true;} gameplay.teleport((Player)sender, l); return true; }
                case "sethome" -> { if(playerOnly(sender))return true; Player p=(Player)sender; String n=a.length>0?a[0]:"home"; int count; try(PreparedStatement q=db.prepareStatement("SELECT COUNT(*) FROM homes WHERE uuid=?")){q.setString(1,p.getUniqueId().toString());try(ResultSet r=q.executeQuery()){r.next();count=r.getInt(1);}} if(count>=homeLimit(p) && getLocation("SELECT world,x,y,z,yaw,pitch FROM homes WHERE uuid=? AND name=?","",n,p.getUniqueId())==null){p.sendMessage(color("&cYou have reached your home limit."));return true;} saveLocation("INSERT INTO homes(uuid,name,world,x,y,z,yaw,pitch) VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(uuid,name) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch","",n,p.getLocation(),p.getUniqueId()); p.sendMessage(color("&aHome saved: &f"+n));return true; }
                case "home" -> { if(playerOnly(sender))return true; Player p=(Player)sender; Location l=getLocation("SELECT world,x,y,z,yaw,pitch FROM homes WHERE uuid=? AND name=?","",a.length>0?a[0]:"home",p.getUniqueId()); if(l==null){msg(p,"not-found");return true;} gameplay.teleport(p, l);return true; }
                case "delhome" -> { if(playerOnly(sender))return true; Player p=(Player)sender; try(PreparedStatement q=db.prepareStatement("DELETE FROM homes WHERE uuid=? AND name=?")){q.setString(1,p.getUniqueId().toString());q.setString(2,a.length>0?a[0]:"home");q.executeUpdate();} msg(p,"deleted");return true; }
                case "setwarp" -> { if(!sender.hasPermission("voidcat.admin.warp")){msg(sender,"no-permission");return true;} if(playerOnly(sender))return true; if(a.length<1)return false; saveLocation("INSERT INTO warps(name,world,x,y,z,yaw,pitch) VALUES(?,?,?,?,?,?,?) ON CONFLICT(name) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch","",a[0].toLowerCase(Locale.ROOT),((Player)sender).getLocation(),null); msg(sender,"saved");return true; }
                case "warp" -> { if(playerOnly(sender))return true; if(a.length<1)return false; Location l=getLocation("SELECT world,x,y,z,yaw,pitch FROM warps WHERE name=?","",a[0].toLowerCase(Locale.ROOT),null);if(l==null){msg(sender,"not-found");return true;}((Player)sender).teleport(l);return true; }
                case "delwarp" -> { if(!sender.hasPermission("voidcat.admin.warp")){msg(sender,"no-permission");return true;}if(a.length<1)return false;try(PreparedStatement q=db.prepareStatement("DELETE FROM warps WHERE name=?")){q.setString(1,a[0].toLowerCase(Locale.ROOT));q.executeUpdate();}msg(sender,"deleted");return true; }
                case "tpa" -> { if(playerOnly(sender))return true; if(a.length<1)return false; Player from=(Player)sender,to=Bukkit.getPlayerExact(a[0]);if(to==null){msg(from,"unknown-player");return true;} if(to.equals(from)){from.sendMessage(color("&cYou cannot request yourself."));return true;} tpa.put(to.getUniqueId(),from.getUniqueId());to.sendMessage(color("&e"+from.getName()+" requests to teleport to you. Use /tpaccept."));from.sendMessage(color("&aRequest sent."));return true; }
                case "tpaccept" -> { if(playerOnly(sender))return true;Player to=(Player)sender;UUID id=tpa.remove(to.getUniqueId());Player from=id==null?null:Bukkit.getPlayer(id);if(from==null){to.sendMessage(color("&cNo pending request."));return true;}gameplay.teleport(from, to.getLocation());from.sendMessage(color("&aTeleport accepted."));to.sendMessage(color("&aRequest accepted."));return true; }
                case "rank" -> { if(a.length==0 && sender instanceof Player p){p.sendMessage(color("&7Your rank: &f"+getRank(p.getUniqueId())));return true;} if(!sender.hasPermission("voidcat.admin.rank")){msg(sender,"no-permission");return true;} if(a.length!=3||!a[0].equalsIgnoreCase("set"))return false;Player target=Bukkit.getPlayerExact(a[1]);if(target==null){msg(sender,"unknown-player");return true;}String rank=a[2].toUpperCase(Locale.ROOT);if(!ranks.isConfigurationSection("ranks."+rank)){sender.sendMessage(color("&cUnknown rank."));return true;}setRank(target.getUniqueId(),rank);sender.sendMessage(color("&aSet "+target.getName()+" to "+rank));return true;}
            }
        } catch(Exception e){getLogger().warning("Command "+c+" failed: "+e.getMessage());sender.sendMessage(color("&cThat action failed. Check the server log."));return true;}
        return false;
    }
    @EventHandler public void onMove(PlayerMoveEvent e) {
        if(!getConfig().getBoolean("settings.teleport.cancel-on-move",true))return;
        Location from=e.getFrom(),to=e.getTo(); if(to==null)return;
        if(from.getBlockX()!=to.getBlockX()||from.getBlockY()!=to.getBlockY()||from.getBlockZ()!=to.getBlockZ()){
            BukkitTask task=teleportTasks.remove(e.getPlayer().getUniqueId());if(task!=null)task.cancel();pendingTeleport.remove(e.getPlayer().getUniqueId());
        }
    }
}
