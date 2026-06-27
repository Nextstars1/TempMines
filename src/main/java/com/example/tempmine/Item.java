package com.example.tempmine;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public class Item implements Listener {

    private final TempMinePlugin plugin;

    public Item(TempMinePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Action action = event.getAction();

        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        ItemStack item = event.getItem();

        if (!plugin.isMineItem(item)) {
            return;
        }

        event.setCancelled(true);

        Player player = event.getPlayer();
        Location origin = findMineOrigin(player);

        plugin.getMinesManager().createMine(player, origin, item);
    }

    private Location findMineOrigin(Player player) {
        int distance = Math.max(1, plugin.getConfig().getInt("mine.target-distance", 8));
        Block target = player.getTargetBlockExact(distance);

        if (target != null) {
            return target.getLocation();
        }

        return player.getEyeLocation()
                .add(player.getLocation().getDirection().normalize().multiply(Math.min(distance, 5)))
                .getBlock()
                .getLocation();
    }
}
