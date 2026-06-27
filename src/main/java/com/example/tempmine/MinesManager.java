package com.example.tempmine;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

public class MinesManager {

    private final TempMinePlugin plugin;
    private final Database database;

    private final Map<Integer, Mine> activeMines = new HashMap<>();
    private final Map<UUID, List<Integer>> playerMines = new HashMap<>();
    private final Map<UUID, Long> lastUseTime = new HashMap<>();
    private final Map<UUID, BukkitTask> playerCountdownTasks = new HashMap<>();

    private List<WeightedMaterial> weightedMaterials = new ArrayList<>();

    private int width;
    private int height;
    private int depth;
    private long durationMillis;

    public MinesManager(TempMinePlugin plugin, Database database) {
        this.plugin = plugin;
        this.database = database;
        reloadConfigValues();
    }

    public void reloadConfigValues() {
        width = plugin.getConfig().getInt("mine.width", 7);
        height = plugin.getConfig().getInt("mine.height", 5);
        depth = plugin.getConfig().getInt("mine.depth", 7);
        durationMillis = plugin.getConfig().getLong("mine.duration-seconds", 600L) * 1000L;

        List<Map<?, ?>> configuredBlocks = plugin.getConfig().getMapList("mine.blocks");
        List<WeightedMaterial> materials = new ArrayList<>();

        double totalWeight = 0.0D;

        for (Map<?, ?> entry : configuredBlocks) {
            Object materialValue = entry.get("material");
            Object chanceValue = entry.get("chance");

            if (!(chanceValue instanceof Number chanceNumber) || materialValue == null) {
                continue;
            }

            Material material = Material.matchMaterial(String.valueOf(materialValue));
            double chance = chanceNumber.doubleValue();

            if (material == null || chance <= 0.0D) {
                continue;
            }

            materials.add(new WeightedMaterial(material, chance));
            totalWeight += chance;
        }

        if (totalWeight > 0.0D) {
            for (WeightedMaterial material : materials) {
                material.normalised = material.weight / totalWeight;
            }
        }

        weightedMaterials = materials;
    }

    public void loadActiveMines() throws SQLException {
        for (Database.MineRow row : database.loadAllMines()) {
            World world = Bukkit.getWorld(row.worldName);

            if (world == null) {
                plugin.getLogger().warning("World " + row.worldName + " for mine " + row.id + " was not found.");
                database.deleteMine(row.id);
                continue;
            }

            Mine mine = new Mine(
                    row.id,
                    row.owner,
                    world,
                    row.minX,
                    row.minY,
                    row.minZ,
                    row.maxX,
                    row.maxY,
                    row.maxZ,
                    row.expireAt,
                    row.original
            );

            activeMines.put(mine.getId(), mine);
            playerMines.computeIfAbsent(mine.getOwner(), ignored -> new ArrayList<>()).add(mine.getId());

            if (mine.hasExpired()) {
                startRestoration(mine);
            } else {
                scheduleExpiration(mine);
            }
        }
    }

    public void saveActiveMines() throws SQLException {
        for (Mine mine : new ArrayList<>(activeMines.values())) {
            database.updateMine(mine);
        }
    }

    public void shutdown() {
        for (BukkitTask task : new ArrayList<>(playerCountdownTasks.values())) {
            cancelTask(task);
        }

        playerCountdownTasks.clear();

        for (Mine mine : new ArrayList<>(activeMines.values())) {
            cancelTask(mine.getExpirationTask());
            cancelTask(mine.getRestorationTask());
        }
    }

    public boolean createMine(Player player, Location origin, ItemStack itemInHand) {
        UUID owner = player.getUniqueId();

        if (!player.hasPermission("tempmine.use")) {
            return deny(player, "no-permission-use");
        }

        boolean admin = player.hasPermission("tempmine.admin");
        long now = System.currentTimeMillis();

        if (!admin && isOnCooldown(owner, now)) {
            long remaining = getRemainingCooldown(owner, now);
            return deny(player, "cooldown", Map.of("seconds", String.valueOf(remaining)));
        }

        if (!admin && reachedPlayerLimit(owner)) {
            return deny(player, "per-player-limit");
        }

        if (!admin && reachedGlobalLimit()) {
            return deny(player, "global-limit");
        }

        if (!isMineSizeAllowed()) {
            return deny(player, "mine-size-invalid");
        }

        Location safeOrigin = avoidPlayerInsideMine(player, origin);

        if (safeOrigin == null) {
            return deny(player, "mine-target-inside-player");
        }

        origin = safeOrigin;

        World world = origin.getWorld();

        if (world == null) {
            return deny(player, "create-error");
        }

        int halfWidth = width / 2;
        int halfDepth = depth / 2;

        int minX = origin.getBlockX() - halfWidth;
        int maxX = minX + width - 1;

        int minZ = origin.getBlockZ() - halfDepth;
        int maxZ = minZ + depth - 1;

        int minY = origin.getBlockY();
        int maxY = minY + height - 1;

        if (!isInsideBuildHeight(world, minY, maxY)) {
            return deny(player, "mine-out-of-world");
        }

        if (!isInsideWorldBorder(world, minX, minZ, maxX, maxZ)) {
            return deny(player, "mine-out-of-border");
        }

        if (plugin.getConfig().getBoolean("mine.prevent-overlap", true)
                && overlapsActiveMine(world, minX, minY, minZ, maxX, maxY, maxZ)) {
            return deny(player, "mine-overlap");
        }

        List<OriginalBlock> originalBlocks = captureOriginalBlocks(world, minX, minY, minZ, maxX, maxY, maxZ);
        Mine mine = new Mine(owner, world, minX, minY, minZ, maxX, maxY, maxZ, now + durationMillis, originalBlocks);

        if (!saveNewMine(player, mine)) {
            return false;
        }

        if (!fillMine(player, mine, originalBlocks)) {
            return false;
        }

        activeMines.put(mine.getId(), mine);
        playerMines.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(mine.getId());

        if (!admin) {
            lastUseTime.put(owner, now);
        }

        scheduleExpiration(mine);
        consumeOneToken(player, itemInHand);

        world.spawnParticle(plugin.getCreationParticle(), origin, 50, 0.5, 0.5, 0.5, 0);
        spawnMineBorderParticles(mine);

        plugin.playConfiguredSound(origin, "effects.creation-sound", "ENTITY_EVOKER_PREPARE_SUMMON", 1f, 1f);
        plugin.sendMessage(player, "mine-created");

        return true;
    }

    private boolean saveNewMine(Player player, Mine mine) {
        try {
            mine.setId(database.insertMine(mine));
            return true;
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not save mine", exception);
            return deny(player, "create-error");
        }
    }

    private boolean fillMine(Player player, Mine mine, List<OriginalBlock> originalBlocks) {
        World world = mine.getWorld();
        ThreadLocalRandom random = ThreadLocalRandom.current();

        try {
            for (int y = mine.getMinY(); y <= mine.getMaxY(); y++) {
                for (int x = mine.getMinX(); x <= mine.getMaxX(); x++) {
                    for (int z = mine.getMinZ(); z <= mine.getMaxZ(); z++) {
                        org.bukkit.block.Block block = world.getBlockAt(x, y, z);
                        Material material = chooseRandomMaterial(random);

                        if (block.getType() != material) {
                            block.setType(material, false);
                        }
                    }
                }
            }

            return true;
        } catch (Exception exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not place mine blocks", exception);
            rollbackMine(player, mine, originalBlocks);
            return false;
        }
    }

    private void rollbackMine(Player player, Mine mine, List<OriginalBlock> originalBlocks) {
        World world = mine.getWorld();

        for (OriginalBlock block : originalBlocks) {
            block.applyTo(world.getBlockAt(block.x, block.y, block.z));
        }

        try {
            database.deleteMine(mine.getId());
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not delete rolled back mine " + mine.getId(), exception);
        }

        deny(player, "create-error");
    }

    private List<OriginalBlock> captureOriginalBlocks(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        List<OriginalBlock> blocks = new ArrayList<>();

        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    blocks.add(new OriginalBlock(world.getBlockAt(x, y, z)));
                }
            }
        }

        return blocks;
    }

    private boolean isOnCooldown(UUID owner, long now) {
        long lastUse = lastUseTime.getOrDefault(owner, 0L);
        long cooldownMillis = plugin.getCooldownSeconds() * 1000L;

        return now - lastUse < cooldownMillis;
    }

    private long getRemainingCooldown(UUID owner, long now) {
        long lastUse = lastUseTime.getOrDefault(owner, 0L);
        long cooldownMillis = plugin.getCooldownSeconds() * 1000L;

        return Math.max(1L, (cooldownMillis - (now - lastUse)) / 1000L);
    }

    private boolean reachedPlayerLimit(UUID owner) {
        int limit = plugin.getMaxMinesPerPlayer();

        if (limit < 0) {
            return false;
        }

        return playerMines.getOrDefault(owner, Collections.emptyList()).size() >= limit;
    }

    private boolean reachedGlobalLimit() {
        int limit = plugin.getGlobalMaxMines();

        return limit >= 0 && activeMines.size() >= limit;
    }

    private boolean isInsideBuildHeight(World world, int minY, int maxY) {
        return minY >= world.getMinHeight() && maxY <= world.getMaxHeight() - 1;
    }

    private Location avoidPlayerInsideMine(Player player, Location desiredOrigin) {
        if (!plugin.getConfig().getBoolean("mine.avoid-player-overlap", true)) {
            return desiredOrigin;
        }

        World world = desiredOrigin.getWorld();

        if (world == null || !world.equals(player.getWorld())) {
            return desiredOrigin;
        }

        int maxShift = Math.max(0, plugin.getConfig().getInt("mine.max-forward-shift", 20));
        int stepX = getHorizontalStepX(player);
        int stepZ = getHorizontalStepZ(player);

        for (int shift = 0; shift <= maxShift; shift++) {
            Location candidate = desiredOrigin.clone().add(stepX * shift, 0, stepZ * shift);

            if (!wouldMineContainPlayer(player, candidate)) {
                return candidate;
            }
        }

        return null;
    }

    private int getHorizontalStepX(Player player) {
        double x = player.getLocation().getDirection().getX();
        double z = player.getLocation().getDirection().getZ();

        if (Math.abs(x) >= Math.abs(z)) {
            return x >= 0.0D ? 1 : -1;
        }

        return 0;
    }

    private int getHorizontalStepZ(Player player) {
        double x = player.getLocation().getDirection().getX();
        double z = player.getLocation().getDirection().getZ();

        if (Math.abs(z) > Math.abs(x)) {
            return z >= 0.0D ? 1 : -1;
        }

        return 0;
    }

    private boolean wouldMineContainPlayer(Player player, Location origin) {
        int halfWidth = width / 2;
        int halfDepth = depth / 2;

        int minX = origin.getBlockX() - halfWidth;
        int maxX = minX + width - 1;

        int minZ = origin.getBlockZ() - halfDepth;
        int maxZ = minZ + depth - 1;

        int minY = origin.getBlockY();
        int maxY = minY + height - 1;

        Location location = player.getLocation();

        double playerMinX = location.getX() - 0.35D;
        double playerMaxX = location.getX() + 0.35D;

        double playerMinY = location.getY();
        double playerMaxY = location.getY() + 1.90D;

        double playerMinZ = location.getZ() - 0.35D;
        double playerMaxZ = location.getZ() + 0.35D;

        return boxesOverlap(
                minX, minY, minZ,
                maxX + 1.0D, maxY + 1.0D, maxZ + 1.0D,
                playerMinX, playerMinY, playerMinZ,
                playerMaxX, playerMaxY, playerMaxZ
        );
    }

    private boolean boxesOverlap(
            double aMinX,
            double aMinY,
            double aMinZ,
            double aMaxX,
            double aMaxY,
            double aMaxZ,
            double bMinX,
            double bMinY,
            double bMinZ,
            double bMaxX,
            double bMaxY,
            double bMaxZ
    ) {
        return aMinX < bMaxX && aMaxX > bMinX
                && aMinY < bMaxY && aMaxY > bMinY
                && aMinZ < bMaxZ && aMaxZ > bMinZ;
    }

    private boolean isMineSizeAllowed() {
        return width > 0 && height > 0 && depth > 0;
    }

    private boolean isInsideWorldBorder(World world, int minX, int minZ, int maxX, int maxZ) {
        try {
            int y = world.getMinHeight() + 1;

            return world.getWorldBorder().isInside(new Location(world, minX + 0.5D, y, minZ + 0.5D))
                    && world.getWorldBorder().isInside(new Location(world, maxX + 0.5D, y, minZ + 0.5D))
                    && world.getWorldBorder().isInside(new Location(world, minX + 0.5D, y, maxZ + 0.5D))
                    && world.getWorldBorder().isInside(new Location(world, maxX + 0.5D, y, maxZ + 0.5D));
        } catch (Exception ignored) {
            return true;
        }
    }

    private void consumeOneToken(Player player, ItemStack itemInHand) {
        if (itemInHand == null || itemInHand.getType() == Material.AIR) {
            return;
        }

        int amount = itemInHand.getAmount();

        if (amount <= 1) {
            itemInHand.setAmount(0);
        } else {
            itemInHand.setAmount(amount - 1);
        }

        player.updateInventory();
    }

    private Material chooseRandomMaterial(ThreadLocalRandom random) {
        if (weightedMaterials.isEmpty()) {
            return Material.STONE;
        }

        double value = random.nextDouble();
        double current = 0.0D;

        for (WeightedMaterial material : weightedMaterials) {
            current += material.normalised;

            if (value <= current) {
                return material.material;
            }
        }

        return weightedMaterials.get(weightedMaterials.size() - 1).material;
    }

    private void scheduleExpiration(Mine mine) {
        long delayMillis = mine.getExpireAt() - System.currentTimeMillis();

        if (delayMillis <= 0L) {
            startRestoration(mine);
            return;
        }

        startPlayerCountdown(mine.getOwner());

        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> startRestoration(mine), Math.max(1L, delayMillis / 50L));
        mine.setExpirationTask(task);
    }

    private void startPlayerCountdown(UUID owner) {
        if (!plugin.getConfig().getBoolean("countdown.enabled", true)) {
            return;
        }

        BukkitTask existingTask = playerCountdownTasks.get(owner);

        if (existingTask != null && !existingTask.isCancelled()) {
            return;
        }

        long clickInterval = Math.max(1L, plugin.getConfig().getLong("countdown.interval-secs", 1L));

        BukkitTask task = new BukkitRunnable() {

            private long lastClickSecond = Long.MIN_VALUE;

            @Override
            public void run() {
                Mine mine = getNextExpiringMine(owner);

                if (mine == null) {
                    cancel();
                    playerCountdownTasks.remove(owner);
                    return;
                }

                long remainingMillis = mine.getExpireAt() - System.currentTimeMillis();

                if (remainingMillis <= 0L) {
                    return;
                }

                Player player = Bukkit.getPlayer(owner);

                if (player == null) {
                    return;
                }

                String message = plugin.getMessage("countdown-actionbar", Map.of("time", formatRemaining(remainingMillis)));

                if (!message.isEmpty()) {
                    player.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(message));
                }

                long remainingSeconds = Math.max(0L, (remainingMillis + 999L) / 1000L);
                long clickStart = Math.max(0L, plugin.getConfig().getLong(
                        "countdown.click-start-seconds",
                        plugin.getConfig().getLong("countdown.visible-start-seconds", 10L)
                ));

                if (!shouldPlayCountdownTick(remainingSeconds, clickStart, clickInterval)) {
                    return;
                }

                lastClickSecond = remainingSeconds;
                plugin.playConfiguredSound(player, "countdown.tick-sound", "BLOCK_NOTE_BLOCK_HAT", 0.35f, 1.6f);
            }

            private boolean shouldPlayCountdownTick(long remainingSeconds, long clickStart, long clickInterval) {
                return plugin.getConfig().getBoolean("countdown.sound-each-update", true)
                        && remainingSeconds <= clickStart
                        && remainingSeconds != lastClickSecond
                        && (remainingSeconds == clickStart || remainingSeconds % clickInterval == 0L);
            }
        }.runTaskTimer(plugin, 0L, 20L);

        playerCountdownTasks.put(owner, task);
    }

    private Mine getNextExpiringMine(UUID owner) {
        List<Integer> ids = playerMines.get(owner);

        if (ids == null || ids.isEmpty()) {
            return null;
        }

        Mine next = null;

        for (Integer id : new ArrayList<>(ids)) {
            Mine mine = activeMines.get(id);

            if (mine == null || mine.getRestorationTask() != null) {
                continue;
            }

            if (next == null || mine.getExpireAt() < next.getExpireAt()) {
                next = mine;
            }
        }

        return next;
    }

    private String formatRemaining(long remainingMillis) {
        long totalSeconds = Math.max(0L, (remainingMillis + 999L) / 1000L);
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;

        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    private void spawnMineBorderParticles(Mine mine) {
        if (!plugin.getConfig().getBoolean("effects.border-particles-enabled", true)) {
            return;
        }

        Particle particle = plugin.getConfiguredParticle("effects.border-particle", "ELECTRIC_SPARK");
        int count = Math.max(1, plugin.getConfig().getInt("effects.border-particle-count", 1));
        World world = mine.getWorld();

        for (int y = mine.getMinY(); y <= mine.getMaxY(); y++) {
            for (int x = mine.getMinX(); x <= mine.getMaxX(); x++) {
                spawnBorderParticle(world, particle, count, x, y, mine.getMinZ());
                spawnBorderParticle(world, particle, count, x, y, mine.getMaxZ());
            }

            for (int z = mine.getMinZ(); z <= mine.getMaxZ(); z++) {
                spawnBorderParticle(world, particle, count, mine.getMinX(), y, z);
                spawnBorderParticle(world, particle, count, mine.getMaxX(), y, z);
            }
        }
    }

    private void spawnBorderParticle(World world, Particle particle, int count, int x, int y, int z) {
        world.spawnParticle(particle, x + 0.5D, y + 0.5D, z + 0.5D, count, 0.05D, 0.05D, 0.05D, 0.0D);
    }

    private void startRestoration(Mine mine) {
        if (!activeMines.containsKey(mine.getId()) || mine.getRestorationTask() != null) {
            return;
        }

        cancelTask(mine.getCountdownTask());
        cancelTask(mine.getExpirationTask());

        mine.setCountdownTask(null);
        mine.setExpirationTask(null);
        mine.resetRestoration();

        int blocksPerTick = 200;

        BukkitTask task = new BukkitRunnable() {
            @Override
            public void run() {
                if (mine.restoreNext(blocksPerTick)) {
                    cancel();
                    finishRestoration(mine);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);

        mine.setRestorationTask(task);
    }

    private void finishRestoration(Mine mine) {
        int fixedBlocks = verifyRestoredBlocks(mine);

        if (fixedBlocks > 0) {
            plugin.getLogger().warning("Restoration safety pass fixed " + fixedBlocks + " block(s) for mine " + mine.getId());
        }

        try {
            database.deleteMine(mine.getId());
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not delete mine " + mine.getId(), exception);
        }

        activeMines.remove(mine.getId());

        List<Integer> ownedMines = playerMines.get(mine.getOwner());

        if (ownedMines != null) {
            ownedMines.remove(Integer.valueOf(mine.getId()));

            if (ownedMines.isEmpty()) {
                playerMines.remove(mine.getOwner());
                cancelTask(playerCountdownTasks.remove(mine.getOwner()));
            }
        }

        Player owner = Bukkit.getPlayer(mine.getOwner());

        if (owner != null) {
            plugin.sendMessage(owner, "mine-expired");
            plugin.playConfiguredSound(owner, "effects.expiration-sound", "ENTITY_ENDERMAN_TELEPORT", 1f, 1f);
        }
    }

    private int verifyRestoredBlocks(Mine mine) {
        int fixed = 0;
        World world = mine.getWorld();

        for (OriginalBlock originalBlock : mine.getOriginalBlocks()) {
            org.bukkit.block.Block block = world.getBlockAt(originalBlock.x, originalBlock.y, originalBlock.z);

            if (!originalBlock.isBlockDataRestored(block)) {
                originalBlock.applyTo(block);
                fixed++;
            }
        }

        return fixed;
    }

    public void handleMineBlockBreak(Player player, Location location) {
        Mine mine = getMineAt(location);

        if (mine == null || !mine.getOwner().equals(player.getUniqueId())) {
            return;
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!activeMines.containsKey(mine.getId()) || mine.getRestorationTask() != null) {
                return;
            }

            if (isMineMinedOut(mine)) {
                plugin.sendMessage(player, "mine-exhausted");
                plugin.playConfiguredSound(player, "effects.exhausted-sound", "ENTITY_PLAYER_LEVELUP", 0.8f, 1.2f);
                startRestoration(mine);
            }
        });
    }

    private Mine getMineAt(Location location) {
        for (Mine mine : activeMines.values()) {
            if (mine.contains(location)) {
                return mine;
            }
        }

        return null;
    }

    private boolean isMineMinedOut(Mine mine) {
        World world = mine.getWorld();

        for (int y = mine.getMinY(); y <= mine.getMaxY(); y++) {
            for (int x = mine.getMinX(); x <= mine.getMaxX(); x++) {
                for (int z = mine.getMinZ(); z <= mine.getMaxZ(); z++) {
                    if (!world.getBlockAt(x, y, z).getType().isAir()) {
                        return false;
                    }
                }
            }
        }

        return true;
    }

    private boolean overlapsActiveMine(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        for (Mine mine : activeMines.values()) {
            if (!mine.getWorld().equals(world)) {
                continue;
            }

            if (cuboidsOverlap(
                    minX,
                    minY,
                    minZ,
                    maxX,
                    maxY,
                    maxZ,
                    mine.getMinX(),
                    mine.getMinY(),
                    mine.getMinZ(),
                    mine.getMaxX(),
                    mine.getMaxY(),
                    mine.getMaxZ()
            )) {
                return true;
            }
        }

        return false;
    }

    private boolean cuboidsOverlap(
            int aMinX,
            int aMinY,
            int aMinZ,
            int aMaxX,
            int aMaxY,
            int aMaxZ,
            int bMinX,
            int bMinY,
            int bMinZ,
            int bMaxX,
            int bMaxY,
            int bMaxZ
    ) {
        return aMinX <= bMaxX && aMaxX >= bMinX
                && aMinY <= bMaxY && aMaxY >= bMinY
                && aMinZ <= bMaxZ && aMaxZ >= bMinZ;
    }

    public boolean isLocationInForeignMine(Location location, UUID playerUuid) {
        for (Mine mine : activeMines.values()) {
            if (mine.contains(location) && !mine.getOwner().equals(playerUuid)) {
                return true;
            }
        }

        return false;
    }

    public int getMineIdAt(Location location) {
        for (Mine mine : activeMines.values()) {
            if (mine.contains(location)) {
                return mine.getId();
            }
        }

        return -1;
    }

    private boolean deny(Player player, String messagePath) {
        plugin.sendMessage(player, messagePath);
        plugin.playConfiguredSound(player, "effects.denied-sound", "BLOCK_NOTE_BLOCK_BASS", 0.8f, 0.7f);
        return false;
    }

    private boolean deny(Player player, String messagePath, Map<String, String> placeholders) {
        plugin.sendMessage(player, messagePath, placeholders);
        plugin.playConfiguredSound(player, "effects.denied-sound", "BLOCK_NOTE_BLOCK_BASS", 0.8f, 0.7f);
        return false;
    }

    private void cancelTask(BukkitTask task) {
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }
    }

    private static class WeightedMaterial {

        private final Material material;
        private final double weight;

        private double normalised;

        private WeightedMaterial(Material material, double weight) {
            this.material = material;
            this.weight = weight;
        }
    }
}
