package com.example.tempmine;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class TempMineCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUB_COMMANDS = List.of("give", "reload");
    private static final List<String> AMOUNTS = List.of("1", "8", "16", "32", "64");

    private final TempMinePlugin plugin;

    public TempMineCommand(TempMinePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendHelp(sender, label);
            return true;
        }

        String subCommand = args[0].toLowerCase(Locale.ROOT);

        switch (subCommand) {
            case "reload" -> reload(sender);
            case "give" -> give(sender, label, args);
            default -> sendHelp(sender, label);
        }

        return true;
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission("tempmine.admin")) {
            plugin.sendMessage(sender, "no-permission-reload");
            return;
        }

        plugin.reloadPluginConfig();
        plugin.sendMessage(sender, "reload-success");
    }

    private void give(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("tempmine.admin")) {
            plugin.sendMessage(sender, "no-permission-give");
            return;
        }

        if (args.length < 2) {
            plugin.sendMessage(sender, "give-usage", Map.of("label", label));
            return;
        }

        Player target = Bukkit.getPlayerExact(args[1]);

        if (target == null) {
            plugin.sendMessage(sender, "player-not-found", Map.of("player", args[1]));
            return;
        }

        int amount = readAmount(sender, args);

        if (amount <= 0) {
            return;
        }

        ItemStack item = plugin.createMineItem();
        item.setAmount(amount);

        int leftover = target.getInventory().addItem(item).values().stream()
                .mapToInt(ItemStack::getAmount)
                .sum();

        if (leftover > 0) {
            plugin.sendMessage(sender, "inventory-full", Map.of(
                    "player", target.getName(),
                    "leftover", String.valueOf(leftover)
            ));
        }

        plugin.sendMessage(sender, "give-sender", Map.of(
                "amount", String.valueOf(amount),
                "player", target.getName()
        ));

        plugin.sendMessage(target, "give-target", Map.of(
                "amount", String.valueOf(amount)
        ));

        plugin.playConfiguredSound(target, "effects.give-sound", "ENTITY_EXPERIENCE_ORB_PICKUP", 0.8f, 1.2f);
    }

    private int readAmount(CommandSender sender, String[] args) {
        if (args.length < 3) {
            return 1;
        }

        int amount;

        try {
            amount = Integer.parseInt(args[2]);
        } catch (NumberFormatException ignored) {
            plugin.sendMessage(sender, "invalid-amount", Map.of("amount", args[2]));
            return -1;
        }

        if (amount < 1) {
            plugin.sendMessage(sender, "amount-min");
            return -1;
        }

        if (amount > 64) {
            plugin.sendMessage(sender, "amount-max");
            return -1;
        }

        return amount;
    }

    private void sendHelp(CommandSender sender, String label) {
        plugin.sendMessage(sender, "help-header", Map.of("version", plugin.getDescription().getVersion()));
        plugin.sendMessage(sender, "help-give", Map.of("label", label));
        plugin.sendMessage(sender, "help-reload", Map.of("label", label));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return matching(SUB_COMMANDS, args[0]);
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            List<String> names = new ArrayList<>();
            String prefix = args[1].toLowerCase(Locale.ROOT);

            for (Player player : Bukkit.getOnlinePlayers()) {
                String name = player.getName();

                if (name.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    names.add(name);
                }
            }

            return names;
        }

        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            return matching(AMOUNTS, args[2]);
        }

        return List.of();
    }

    private List<String> matching(List<String> options, String input) {
        List<String> result = new ArrayList<>();
        String prefix = input.toLowerCase(Locale.ROOT);

        for (String option : options) {
            if (option.startsWith(prefix)) {
                result.add(option);
            }
        }

        return result;
    }
}
