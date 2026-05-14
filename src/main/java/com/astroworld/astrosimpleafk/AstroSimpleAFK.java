package com.astroworld.astrosimpleafk;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * AstroSimpleAFK - Lightweight AFK detection plugin.
 * Automatically marks players as AFK after a configurable idle period.
 * Resets on movement, chat, or interaction.
 */
public class AstroSimpleAFK extends JavaPlugin implements Listener {

    /** Tracks the last activity timestamp for each player */
    private final Map<UUID, Long> lastActivity = new HashMap<>();

    /** Tracks which players are currently marked AFK */
    private final Map<UUID, Boolean> afkPlayers = new HashMap<>();

    // Config values
    private int timeoutSeconds;
    private String afkPrefix;
    private boolean broadcastEnabled;
    private String broadcastAfkMessage;
    private String broadcastReturnMessage;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadConfigValues();

        // Register events
        getServer().getPluginManager().registerEvents(this, this);

        // Start the AFK check task - runs every second
        new BukkitRunnable() {
            @Override
            public void run() {
                checkAfkPlayers();
            }
        }.runTaskTimer(this, 20L, 20L); // Check every second (20 ticks)

        getLogger().info("AstroSimpleAFK enabled! Timeout: " + timeoutSeconds + "s");
    }

    @Override
    public void onDisable() {
        // Restore all player names on shutdown
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isAfk(player)) {
                removeAfkPrefix(player);
            }
        }
        lastActivity.clear();
        afkPlayers.clear();
        getLogger().info("AstroSimpleAFK disabled.");
    }

    /**
     * Load all configuration values from config.yml.
     */
    private void loadConfigValues() {
        reloadConfig();
        timeoutSeconds = getConfig().getInt("timeout-seconds", 300);
        afkPrefix = ChatColor.translateAlternateColorCodes('&',
                getConfig().getString("afk-prefix", "&7[AFK] "));
        broadcastEnabled = getConfig().getBoolean("broadcast-enabled", true);
        broadcastAfkMessage = ChatColor.translateAlternateColorCodes('&',
                getConfig().getString("broadcast-afk-message", "&7%player% is now AFK."));
        broadcastReturnMessage = ChatColor.translateAlternateColorCodes('&',
                getConfig().getString("broadcast-return-message", "&7%player% is no longer AFK."));
    }

    /**
     * Periodically check all online players for AFK status.
     */
    private void checkAfkPlayers() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            // Skip players with bypass permission
            if (player.hasPermission("astroafk.bypass")) {
                continue;
            }

            UUID uuid = player.getUniqueId();
            long lastActive = lastActivity.getOrDefault(uuid, now);
            long idleMs = now - lastActive;

            // Mark as AFK if idle time exceeds threshold
            if (idleMs >= (timeoutSeconds * 1000L) && !isAfk(player)) {
                setAfk(player, true);
            }
        }
    }

    /**
     * Check if a player is currently AFK.
     */
    private boolean isAfk(Player player) {
        return afkPlayers.getOrDefault(player.getUniqueId(), false);
    }

    /**
     * Set a player's AFK status and apply/remove prefix.
     */
    private void setAfk(Player player, boolean afk) {
        UUID uuid = player.getUniqueId();
        afkPlayers.put(uuid, afk);

        if (afk) {
            applyAfkPrefix(player);
            if (broadcastEnabled) {
                String msg = broadcastAfkMessage.replace("%player%", player.getName());
                Bukkit.broadcastMessage(msg);
            }
        } else {
            removeAfkPrefix(player);
            if (broadcastEnabled) {
                String msg = broadcastReturnMessage.replace("%player%", player.getName());
                Bukkit.broadcastMessage(msg);
            }
        }
    }

    /**
     * Apply the AFK prefix to the player's tab list name.
     */
    private void applyAfkPrefix(Player player) {
        String displayName = afkPrefix + player.getName();
        player.setPlayerListName(displayName);
    }

    /**
     * Remove the AFK prefix from the player's tab list name.
     */
    private void removeAfkPrefix(Player player) {
        player.setPlayerListName(player.getName());
    }

    /**
     * Record player activity - resets idle timer.
     */
    private void recordActivity(Player player) {
        UUID uuid = player.getUniqueId();
        lastActivity.put(uuid, System.currentTimeMillis());

        // If player was AFK, mark them as returned
        if (isAfk(player)) {
            setAfk(player, false);
        }
    }

    // ---- Event Listeners ----

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        recordActivity(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        lastActivity.remove(uuid);
        afkPlayers.remove(uuid);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        // Only trigger on actual position changes, not head rotation
        if (event.getFrom().getBlockX() != event.getTo().getBlockX()
                || event.getFrom().getBlockY() != event.getTo().getBlockY()
                || event.getFrom().getBlockZ() != event.getTo().getBlockZ()) {
            recordActivity(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        // Schedule activity recording on main thread since this event is async
        Bukkit.getScheduler().runTask(this, () -> recordActivity(event.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        recordActivity(event.getPlayer());
    }

    // ---- Commands ----

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("afk")) {
            return false;
        }

        // Handle /afk reload
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("astroafk.reload")) {
                sender.sendMessage(ChatColor.RED + "You don't have permission to reload AFK config.");
                return true;
            }
            loadConfigValues();
            sender.sendMessage(ChatColor.GREEN + "AstroSimpleAFK config reloaded!");
            return true;
        }

        // Handle /afk toggle
        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.RED + "Only players can toggle AFK.");
            return true;
        }

        if (!player.hasPermission("astroafk.command")) {
            player.sendMessage(ChatColor.RED + "You don't have permission to use /afk.");
            return true;
        }

        // Toggle AFK status
        if (isAfk(player)) {
            setAfk(player, false);
            recordActivity(player);
        } else {
            setAfk(player, true);
        }
        return true;
    }
}
