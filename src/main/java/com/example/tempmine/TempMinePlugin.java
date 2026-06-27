package com.example.tempmine;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

public final class TempMinePlugin extends JavaPlugin {

    private NamespacedKey itemKey;
    private MinesManager minesManager;
    private Database database;
    private FileConfiguration config;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadConfig();

        config = getConfig();
        itemKey = new NamespacedKey(this, "tempmine-item");

        try {
            database = new Database(this);
            database.initialise();

            minesManager = new MinesManager(this, database);
            minesManager.loadActiveMines();
        } catch (Exception exception) {
            getLogger().log(Level.SEVERE, "Could not enable TempMinePlugin", exception);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        TempMineCommand tempMineCommand = new TempMineCommand(this);
        PluginCommand command = getCommand("tempmine");

        if (command != null) {
            command.setExecutor(tempMineCommand);
            command.setTabCompleter(tempMineCommand);
        }

        getServer().getPluginManager().registerEvents(new Item(this), this);
        getServer().getPluginManager().registerEvents(new BlockInteractionListener(this), this);
        getServer().getPluginManager().registerEvents(new ItemUse(this), this);

        getLogger().info("TempMinePlugin enabled.");
    }

    @Override
    public void onDisable() {
        if (minesManager != null) {
            try {
                minesManager.shutdown();
                minesManager.saveActiveMines();
            } catch (Exception exception) {
                getLogger().log(Level.SEVERE, "Could not save active mines", exception);
            }
        }

        if (database != null) {
            database.close();
        }

        getLogger().info("TempMinePlugin disabled.");
    }

    public ItemStack createMineItem() {
        Material material = Material.matchMaterial(config.getString("item.material", "NETHER_STAR"));

        if (material == null) {
            material = Material.NETHER_STAR;
        }

        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();

        if (meta == null) {
            return item;
        }

        meta.setDisplayName(color(config.getString("item.name", "Temporary Mine Token")));

        if (config.isList("item.lore")) {
            List<String> lore = new ArrayList<>();

            for (String line : config.getStringList("item.lore")) {
                lore.add(color(line));
            }

            meta.setLore(lore);
        }

        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(itemKey, PersistentDataType.BYTE, (byte) 1);

        item.setItemMeta(meta);
        return item;
    }

    public boolean isMineItem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return false;
        }

        ItemMeta meta = item.getItemMeta();

        if (meta == null) {
            return false;
        }

        return meta.getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    public MinesManager getMinesManager() {
        return minesManager;
    }

    public Particle getCreationParticle() {
        return getConfiguredParticle("effects.creation-particle", "EXPLOSION");
    }

    public Particle getConfiguredParticle(String path, String defaultName) {
        String name = config.getString(path, defaultName);
        Particle particle = parseParticle(name);

        if (particle != null) {
            return particle;
        }

        particle = parseParticle(defaultName);
        return particle != null ? particle : Particle.EXPLOSION;
    }

    public void playConfiguredSound(org.bukkit.entity.Player player, String path, String defaultName, float volume, float pitch) {
        if (player == null) {
            return;
        }

        Sound sound = parseSound(config.getString(path, defaultName), defaultName);
        player.playSound(player.getLocation(), sound, volume, pitch);
    }

    public void playConfiguredSound(Location location, String path, String defaultName, float volume, float pitch) {
        if (location == null || location.getWorld() == null) {
            return;
        }

        Sound sound = parseSound(config.getString(path, defaultName), defaultName);
        location.getWorld().playSound(location, sound, volume, pitch);
    }

    public boolean isItemLockEnabled(String option, boolean defaultValue) {
        return config.getBoolean("item-lock." + option, defaultValue);
    }

    public void reloadPluginConfig() {
        reloadConfig();
        config = getConfig();

        if (minesManager != null) {
            minesManager.reloadConfigValues();
        }
    }

    public String color(String text) {
        if (text == null) {
            return "";
        }

        return text.replace('&', '§');
    }

    public String getMessage(String path) {
        return color(config.getString("messages." + path, ""));
    }

    public String getMessage(String path, Map<String, String> placeholders) {
        String message = getMessage(path);

        if (placeholders == null) {
            return message;
        }

        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            message = message.replace("{" + entry.getKey() + "}", entry.getValue());
        }

        return message;
    }

    public void sendMessage(CommandSender sender, String path) {
        if (sender == null) {
            return;
        }

        String message = getMessage(path);

        if (!message.isEmpty()) {
            sender.sendMessage(message);
        }
    }

    public void sendMessage(CommandSender sender, String path, Map<String, String> placeholders) {
        if (sender == null) {
            return;
        }

        String message = getMessage(path, placeholders);

        if (!message.isEmpty()) {
            sender.sendMessage(message);
        }
    }

    public Sound getSound(String path, Sound fallback) {
        Sound sound = parseSound(config.getString(path), null);
        return sound != null ? sound : fallback;
    }

    public long getCooldownSeconds() {
        return config.getLong("limits.cooldown-seconds", 1800L);
    }

    public int getMaxMinesPerPlayer() {
        return config.getInt("limits.per-player", 1);
    }

    public int getGlobalMaxMines() {
        return config.getInt("limits.global", 50);
    }

    private Particle parseParticle(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }

        try {
            return Particle.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private Sound parseSound(String name, String defaultName) {
        Sound sound = parseSoundValue(name);

        if (sound != null) {
            return sound;
        }

        sound = parseSoundValue(defaultName);
        return sound != null ? sound : Sound.values()[0];
    }

    private Sound parseSoundValue(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }

        try {
            return Sound.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
