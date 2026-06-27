package com.example.tempmine;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

public class ItemUse implements Listener {

    private final TempMinePlugin plugin;

    public ItemUse(TempMinePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!isLockEnabled("enabled", true)) {
            return;
        }

        Player player = event.getWhoClicked() instanceof Player clicked ? clicked : null;

        boolean currentItem = plugin.isMineItem(event.getCurrentItem());
        boolean cursorItem = plugin.isMineItem(event.getCursor());
        boolean hotbarItem = isHotbarMineItem(event);

        if (!currentItem && !cursorItem && !hotbarItem) {
            return;
        }

        InventoryView view = event.getView();

        if (isLockEnabled("prevent-containers", true) && isExternalInventory(view)) {
            lockItem(event, player, "item-lock-container");
            return;
        }

        if (isLockEnabled("prevent-crafting", true)
                && isTopInventorySlot(event)
                && isPlayerCraftingInventory(view)) {
            lockItem(event, player, "item-lock-craft");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!isLockEnabled("enabled", true)) {
            return;
        }

        if (!plugin.isMineItem(event.getOldCursor())) {
            return;
        }

        Player player = event.getWhoClicked() instanceof Player clicked ? clicked : null;
        InventoryView view = event.getView();

        if (isLockEnabled("prevent-containers", true) && isExternalInventory(view)) {
            lockItem(event, player, "item-lock-drag");
            return;
        }

        if (!isLockEnabled("prevent-crafting", true) || !isPlayerCraftingInventory(view)) {
            return;
        }

        int topSize = view.getTopInventory().getSize();

        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < topSize) {
                lockItem(event, player, "item-lock-craft");
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        if (!isLockEnabled("enabled", true) || !isLockEnabled("prevent-crafting", true)) {
            return;
        }

        if (containsMineItem(event.getInventory().getMatrix())) {
            event.getInventory().setResult(new ItemStack(Material.AIR));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (!isLockEnabled("enabled", true) || !isLockEnabled("prevent-crafting", true)) {
            return;
        }

        CraftingInventory inventory = event.getInventory();

        if (containsMineItem(inventory.getMatrix())) {
            Player player = event.getWhoClicked() instanceof Player clicked ? clicked : null;

            lockItem(event, player, "item-lock-craft");
            inventory.setResult(new ItemStack(Material.AIR));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        if (!isLockEnabled("enabled", true) || !isLockEnabled("prevent-anvil", true)) {
            return;
        }

        ItemStack firstItem = event.getInventory().getItem(0);
        ItemStack secondItem = event.getInventory().getItem(1);

        if (plugin.isMineItem(firstItem) || plugin.isMineItem(secondItem)) {
            event.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryMoveItem(InventoryMoveItemEvent event) {
        if (!isLockEnabled("enabled", true) || !isLockEnabled("prevent-hopper", true)) {
            return;
        }

        if (plugin.isMineItem(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryPickupItem(InventoryPickupItemEvent event) {
        if (!isLockEnabled("enabled", true) || !isLockEnabled("prevent-hopper", true)) {
            return;
        }

        if (plugin.isMineItem(event.getItem().getItemStack())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!isLockEnabled("enabled", true) || !isLockEnabled("prevent-drop", true)) {
            return;
        }

        if (plugin.isMineItem(event.getItemDrop().getItemStack())) {
            lockItem(event, event.getPlayer(), "item-lock-drop");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (!isLockEnabled("enabled", true) || !isLockEnabled("prevent-offhand", true)) {
            return;
        }

        if (plugin.isMineItem(event.getMainHandItem()) || plugin.isMineItem(event.getOffHandItem())) {
            lockItem(event, event.getPlayer(), "item-lock-offhand");
        }
    }

    private boolean isHotbarMineItem(InventoryClickEvent event) {
        if (event.getHotbarButton() < 0 || !(event.getWhoClicked() instanceof Player player)) {
            return false;
        }

        ItemStack item = player.getInventory().getItem(event.getHotbarButton());
        return plugin.isMineItem(item);
    }

    private boolean containsMineItem(ItemStack[] items) {
        if (items == null) {
            return false;
        }

        for (ItemStack item : items) {
            if (plugin.isMineItem(item)) {
                return true;
            }
        }

        return false;
    }

    private boolean isExternalInventory(InventoryView view) {
        Inventory topInventory = view.getTopInventory();
        InventoryType type = topInventory.getType();

        return type != InventoryType.CRAFTING
                && type != InventoryType.CREATIVE
                && type != InventoryType.PLAYER;
    }

    private boolean isPlayerCraftingInventory(InventoryView view) {
        return view.getTopInventory().getType() == InventoryType.CRAFTING;
    }

    private boolean isTopInventorySlot(InventoryClickEvent event) {
        return event.getRawSlot() >= 0
                && event.getRawSlot() < event.getView().getTopInventory().getSize();
    }

    private boolean isLockEnabled(String path, boolean def) {
        return plugin.isItemLockEnabled(path, def);
    }

    private void lockItem(Cancellable event, Player player, String messagePath) {
        event.setCancelled(true);

        if (player == null) {
            return;
        }

        plugin.sendMessage(player, messagePath);
        plugin.playConfiguredSound(player, "effects.lock-denied-sound", "BLOCK_NOTE_BLOCK_BASS", 0.8f, 0.7f);
    }
}
