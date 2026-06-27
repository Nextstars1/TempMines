package com.example.tempmine;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;

public class BlockInteractionListener implements Listener {

    private final TempMinePlugin plugin;

    public BlockInteractionListener(TempMinePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Location blockLocation = event.getBlock().getLocation();

        if (plugin.getMinesManager().isLocationInForeignMine(blockLocation, player.getUniqueId())) {
            event.setCancelled(true);
            plugin.sendMessage(player, "foreign-break");
            plugin.playConfiguredSound(player, "effects.protected-sound", "BLOCK_NOTE_BLOCK_BASS", 0.8f, 0.7f);
            return;
        }

        plugin.getMinesManager().handleMineBlockBreak(player, blockLocation);
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        Location blockLocation = event.getBlock().getLocation();

        if (plugin.getMinesManager().isLocationInForeignMine(blockLocation, player.getUniqueId())) {
            event.setCancelled(true);
            plugin.sendMessage(player, "foreign-place");
            plugin.playConfiguredSound(player, "effects.protected-sound", "BLOCK_NOTE_BLOCK_BASS", 0.8f, 0.7f);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getClickedBlock() == null) {
            return;
        }

        Player player = event.getPlayer();
        Location blockLocation = event.getClickedBlock().getLocation();

        if (!plugin.getMinesManager().isLocationInForeignMine(blockLocation, player.getUniqueId())) {
            return;
        }

        if (plugin.isMineItem(event.getItem())) {
            return;
        }

        event.setCancelled(true);
        plugin.sendMessage(player, "foreign-interact");
        plugin.playConfiguredSound(player, "effects.protected-sound", "BLOCK_NOTE_BLOCK_BASS", 0.8f, 0.7f);
    }
}