package com.voidcat.core;

import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class FeatureService implements Listener {
    private final JavaPlugin plugin;
    private final Connection db;
    private final YamlConfiguration kits;
    private final boolean proxyMode;
    private final Set<UUID> muted = ConcurrentHashMap.newKeySet();

    FeatureService(JavaPlugin plugin, Connection db, YamlConfiguration kits, boolean proxyMode) throws SQLException {
        this.plugin=plugin; this.db=db; this.kits=kits; this.proxyMode=proxyMode;
        try (Statement s=db.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS economy(uuid TEXT PRIMARY KEY,balance_cents INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS kit_cooldowns(uuid TEXT NOT NULL,kit TEXT NOT NULL,ready_at INTEGER NOT NULL,PRIMARY KEY(uuid,kit))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS mutes(uuid TEXT PRIMARY KEY,reason TEXT NOT NULL,expires_at INTEGER NOT NULL DEFAULT 0)");
        }
        Bukkit.getPluginManager().registerEvents(this,plugin);
        Bukkit.getOnlinePlayers().forEach(p -> refreshMute(p.getUniqueId()));
    }

    boolean handle(CommandSender s,String cmd,String[] a) throws SQLException {
        switch(cmd.toLowerCase(Locale.ROOT)) {
            case "balance" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Player only."); return true; }
                s.sendMessage("Balance: $"+money(balance(p.getUniqueId()))); return true;
            }
            case "pay" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Player only."); return true; }
                if(a.length!=2){s.sendMessage("Usage: /pay <player> <amount>");return true;}
                Player target=Bukkit.getPlayerExact(a[0]); long cents=parseMoney(a[1]);
                if(target==null||target.equals(p)||cents<=0){s.sendMessage("Invalid player or amount.");return true;}
                db.setAutoCommit(false);
                try {
                    long have=balance(p.getUniqueId());
                    if(have<cents){db.rollback();s.sendMessage("Insufficient funds.");return true;}
                    setBalance(p.getUniqueId(),have-cents); setBalance(target.getUniqueId(),Math.addExact(balance(target.getUniqueId()),cents)); db.commit();
                } catch(SQLException | RuntimeException ex){db.rollback();throw ex;} finally{db.setAutoCommit(true);}
                p.sendMessage("Paid $"+money(cents)+" to "+target.getName()+"."); target.sendMessage("Received $"+money(cents)+" from "+p.getName()+"."); return true;
            }
            case "eco" -> {
                if(!s.hasPermission("voidcat.admin.economy")){s.sendMessage("No permission.");return true;}
                if(a.length!=3){s.sendMessage("Usage: /eco <give|take|set> <player> <amount>");return true;}
                Player p=Bukkit.getPlayerExact(a[1]);long cents=parseMoney(a[2]);
                if(p==null||cents<0){s.sendMessage("Invalid player or amount.");return true;}
                long old=balance(p.getUniqueId());long next=switch(a[0].toLowerCase(Locale.ROOT)){case "give"->Math.addExact(old,cents);case "take"->Math.max(0,old-cents);case "set"->cents;default->-1;};
                if(next<0){s.sendMessage("Use give, take, or set.");return true;}setBalance(p.getUniqueId(),next);s.sendMessage("Balance updated.");p.sendMessage("Your balance is now $"+money(next)+".");return true;
            }
            case "kit" -> {
                if(!(s instanceof Player p)){s.sendMessage("Player only.");return true;}
                if(a.length!=1){s.sendMessage("Usage: /kit <name>");return true;}
                String path="kits."+a[0].toLowerCase(Locale.ROOT);
                if(!kits.isConfigurationSection(path)){s.sendMessage("Kit not found.");return true;}
                String permission=kits.getString(path+".permission","");
                if(!permission.isBlank()&&!p.hasPermission(permission)){s.sendMessage("No permission.");return true;}
                long now=System.currentTimeMillis()/1000L,ready=kitReady(p.getUniqueId(),a[0].toLowerCase(Locale.ROOT));
                if(ready>now){s.sendMessage("Kit cooldown: "+(ready-now)+" seconds.");return true;}
                List<String> items=kits.getStringList(path+".items");
                if(items.isEmpty()){s.sendMessage("Kit is empty.");return true;}
                for(String line:items){String[] bits=line.trim().split("\\s+");if(bits.length!=2)continue;Material m=Material.matchMaterial(bits[0]);if(m==null||!m.isItem())continue;int amount;try{amount=Integer.parseInt(bits[1]);}catch(NumberFormatException ex){continue;}while(amount>0){int n=Math.min(amount,m.getMaxStackSize());p.getInventory().addItem(new ItemStack(m,n)).values().forEach(i->p.getWorld().dropItemNaturally(p.getLocation(),i));amount-=n;}}
                setKitReady(p.getUniqueId(),a[0].toLowerCase(Locale.ROOT),now+Math.max(0,kits.getLong(path+".cooldown-seconds",0)));
                p.sendMessage("Kit claimed.");return true;
            }
            case "mute" -> {
                if (proxyMode) { s.sendMessage("Velocity proxy backend detected. Use /vcmute on the Velocity proxy for network-wide moderation."); return true; }
                if(!s.hasPermission("voidcat.admin.moderation")){s.sendMessage("No permission.");return true;}
                if(a.length<3){s.sendMessage("Usage: /mute <online-player> <10m|2h|1d|perm> <reason>");return true;}
                Player p=Bukkit.getPlayerExact(a[0]);if(p==null){s.sendMessage("Player must be online.");return true;}
                long expiry=a[1].equalsIgnoreCase("perm")?0:System.currentTimeMillis()/1000L+duration(a[1]);
                if(expiry<0){s.sendMessage("Invalid duration.");return true;}
                String reason=String.join(" ",Arrays.copyOfRange(a,2,a.length));
                try(PreparedStatement q=db.prepareStatement("INSERT INTO mutes(uuid,reason,expires_at) VALUES(?,?,?) ON CONFLICT(uuid) DO UPDATE SET reason=excluded.reason,expires_at=excluded.expires_at")){q.setString(1,p.getUniqueId().toString());q.setString(2,reason);q.setLong(3,expiry);q.executeUpdate();}
                muted.add(p.getUniqueId());p.sendMessage("You are muted: "+reason);s.sendMessage("Muted "+p.getName()+".");return true;
            }
            case "unmute" -> {
                if (proxyMode) { s.sendMessage("Velocity proxy backend detected. Use /vcunmute on the Velocity proxy for network-wide moderation."); return true; }
                if(!s.hasPermission("voidcat.admin.moderation")){s.sendMessage("No permission.");return true;}
                if(a.length!=1){s.sendMessage("Usage: /unmute <online-player>");return true;}
                Player p=Bukkit.getPlayerExact(a[0]);if(p==null){s.sendMessage("Player must be online.");return true;}
                try(PreparedStatement q=db.prepareStatement("DELETE FROM mutes WHERE uuid=?")){q.setString(1,p.getUniqueId().toString());q.executeUpdate();}
                muted.remove(p.getUniqueId());p.sendMessage("Your mute was removed.");s.sendMessage("Unmuted "+p.getName()+".");return true;
            }
            case "kick" -> {
                if(!s.hasPermission("voidcat.admin.moderation")){s.sendMessage("No permission.");return true;}
                if(a.length<1){s.sendMessage("Usage: /kick <player> [reason]");return true;}
                Player p=Bukkit.getPlayerExact(a[0]);if(p==null){s.sendMessage("Player not found.");return true;}
                p.kickPlayer(a.length>1?String.join(" ",Arrays.copyOfRange(a,1,a.length)):"Kicked by a moderator");s.sendMessage("Kicked "+p.getName()+".");return true;
            }
            case "ban" -> {
                if (proxyMode) { s.sendMessage("Velocity proxy backend detected. Use /vcban on the Velocity proxy for network-wide moderation."); return true; }
                if(!s.hasPermission("voidcat.admin.moderation")){s.sendMessage("No permission.");return true;}
                if(a.length<1){s.sendMessage("Usage: /ban <player> [reason]");return true;}
                String reason=a.length>1?String.join(" ",Arrays.copyOfRange(a,1,a.length)):"Banned by a moderator";
                Bukkit.getBanList(BanList.Type.NAME).addBan(a[0],reason,null,s.getName());Player p=Bukkit.getPlayerExact(a[0]);if(p!=null)p.kickPlayer("Banned: "+reason);s.sendMessage("Banned "+a[0]+".");return true;
            }
            case "unban" -> {
                if (proxyMode) { s.sendMessage("Velocity proxy backend detected. Use /vcunban on the Velocity proxy for network-wide moderation."); return true; }
                if(!s.hasPermission("voidcat.admin.moderation")){s.sendMessage("No permission.");return true;}
                if(a.length!=1){s.sendMessage("Usage: /unban <player>");return true;}
                Bukkit.getBanList(BanList.Type.NAME).pardon(a[0]);s.sendMessage("Unbanned "+a[0]+".");return true;
            }
            default -> { return false; }
        }
    }

    private long balance(UUID id)throws SQLException{try(PreparedStatement q=db.prepareStatement("SELECT balance_cents FROM economy WHERE uuid=?")){q.setString(1,id.toString());try(ResultSet r=q.executeQuery()){return r.next()?r.getLong(1):0;}}}
    private void setBalance(UUID id,long n)throws SQLException{try(PreparedStatement q=db.prepareStatement("INSERT INTO economy(uuid,balance_cents) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET balance_cents=excluded.balance_cents")){q.setString(1,id.toString());q.setLong(2,n);q.executeUpdate();}}
    private long kitReady(UUID id,String kit)throws SQLException{try(PreparedStatement q=db.prepareStatement("SELECT ready_at FROM kit_cooldowns WHERE uuid=? AND kit=?")){q.setString(1,id.toString());q.setString(2,kit);try(ResultSet r=q.executeQuery()){return r.next()?r.getLong(1):0;}}}
    private void setKitReady(UUID id,String kit,long t)throws SQLException{try(PreparedStatement q=db.prepareStatement("INSERT INTO kit_cooldowns(uuid,kit,ready_at) VALUES(?,?,?) ON CONFLICT(uuid,kit) DO UPDATE SET ready_at=excluded.ready_at")){q.setString(1,id.toString());q.setString(2,kit);q.setLong(3,t);q.executeUpdate();}}
    private void refreshMute(UUID id){try(PreparedStatement q=db.prepareStatement("SELECT expires_at FROM mutes WHERE uuid=?")){q.setString(1,id.toString());try(ResultSet r=q.executeQuery()){if(!r.next()){muted.remove(id);return;}long t=r.getLong(1);if(t!=0&&t<=System.currentTimeMillis()/1000L){try(PreparedStatement d=db.prepareStatement("DELETE FROM mutes WHERE uuid=?")){d.setString(1,id.toString());d.executeUpdate();}muted.remove(id);}else muted.add(id);}}catch(SQLException ex){plugin.getLogger().warning("Mute lookup failed: "+ex.getMessage());}}
    @EventHandler public void onJoin(PlayerJoinEvent e){refreshMute(e.getPlayer().getUniqueId());}
    @EventHandler public void onChat(AsyncPlayerChatEvent e){if(muted.contains(e.getPlayer().getUniqueId())){e.setCancelled(true);e.getPlayer().sendMessage("You are muted.");}}
    private long duration(String s){try{if(s.length()<2)return -1;long n=Long.parseLong(s.substring(0,s.length()-1));if(n<=0)return -1;return switch(Character.toLowerCase(s.charAt(s.length()-1))){case 's'->n;case 'm'->Math.multiplyExact(n,60);case 'h'->Math.multiplyExact(n,3600);case 'd'->Math.multiplyExact(n,86400);default->-1;};}catch(Exception ex){return -1;}}
    private long parseMoney(String s){try{return new BigDecimal(s).setScale(2,RoundingMode.UNNECESSARY).movePointRight(2).longValueExact();}catch(Exception ex){return -1;}}
    private String money(long n){return BigDecimal.valueOf(n,2).setScale(2).toPlainString();}
}
