package com.example.tempmine;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

public class OriginalBlock {

    public int x;
    public int y;
    public int z;
    public String blockData;
    public String inventoryYaml;

    @Deprecated
    public String inventoryBase64;

    public OriginalBlock(Block block) {
        x = block.getX();
        y = block.getY();
        z = block.getZ();
        blockData = block.getBlockData().getAsString();

        BlockState state = block.getState();

        if (state instanceof Container container) {
            inventoryYaml = itemStacksToYaml(container.getSnapshotInventory().getContents());
        }
    }

    public OriginalBlock() {
    }

    public void applyTo(Block block) {
        try {
            BlockData data = Bukkit.createBlockData(blockData);
            block.setBlockData(data, false);
        } catch (Exception ignored) {
            block.setType(Material.AIR, false);
            return;
        }

        if (inventoryYaml == null || inventoryYaml.isBlank()) {
            return;
        }

        try {
            BlockState state = block.getState();

            if (state instanceof Container container) {
                Inventory inventory = container.getSnapshotInventory();
                inventory.setContents(itemStacksFromYaml(inventoryYaml, inventory.getSize()));
                container.update(true, false);
            }
        } catch (Exception ignored) {
        }
    }

    public boolean isBlockDataRestored(Block block) {
        if (blockData == null || blockData.isBlank()) {
            return false;
        }

        try {
            String currentData = block.getBlockData().getAsString();
            String expectedData = Bukkit.createBlockData(blockData).getAsString();

            return currentData.equals(expectedData);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String itemStacksToYaml(ItemStack[] items) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("size", items == null ? 0 : items.length);

        if (items == null) {
            return yaml.saveToString();
        }

        for (int slot = 0; slot < items.length; slot++) {
            ItemStack item = items[slot];

            if (item != null && item.getType() != Material.AIR) {
                yaml.set("items." + slot, item);
            }
        }

        return yaml.saveToString();
    }

    private static ItemStack[] itemStacksFromYaml(String data, int inventorySize) throws InvalidConfigurationException {
        int size = Math.max(0, inventorySize);
        ItemStack[] contents = new ItemStack[size];

        if (data == null || data.isBlank() || size == 0) {
            return contents;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(data);

        ConfigurationSection items = yaml.getConfigurationSection("items");

        if (items == null) {
            return contents;
        }

        for (String key : items.getKeys(false)) {
            int slot = parseSlot(key);

            if (slot < 0 || slot >= size) {
                continue;
            }

            Object value = items.get(key);

            if (value instanceof ItemStack item) {
                contents[slot] = item;
            }
        }

        return contents;
    }

    private static int parseSlot(String key) {
        try {
            return Integer.parseInt(key);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }
}
