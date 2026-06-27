package com.example.tempmine;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.UUID;

public class Mine {

    private int id;

    private final UUID owner;
    private final World world;

    private final int minX;
    private final int minY;
    private final int minZ;
    private final int maxX;
    private final int maxY;
    private final int maxZ;

    private final long expireAt;
    private final List<OriginalBlock> originalBlocks;

    private int restoreIndex;

    private BukkitTask restorationTask;
    private BukkitTask countdownTask;
    private BukkitTask expirationTask;

    public Mine(
            int id,
            UUID owner,
            World world,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ,
            long expireAt,
            List<OriginalBlock> originalBlocks
    ) {
        this.id = id;
        this.owner = owner;
        this.world = world;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
        this.expireAt = expireAt;
        this.originalBlocks = originalBlocks;
    }

    public Mine(
            UUID owner,
            World world,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ,
            long expireAt,
            List<OriginalBlock> originalBlocks
    ) {
        this(0, owner, world, minX, minY, minZ, maxX, maxY, maxZ, expireAt, originalBlocks);
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public UUID getOwner() {
        return owner;
    }

    public World getWorld() {
        return world;
    }

    public int getMinX() {
        return minX;
    }

    public int getMinY() {
        return minY;
    }

    public int getMinZ() {
        return minZ;
    }

    public int getMaxX() {
        return maxX;
    }

    public int getMaxY() {
        return maxY;
    }

    public int getMaxZ() {
        return maxZ;
    }

    public long getExpireAt() {
        return expireAt;
    }

    public List<OriginalBlock> getOriginalBlocks() {
        return originalBlocks;
    }

    public boolean contains(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }

        if (!location.getWorld().equals(world)) {
            return false;
        }

        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();

        return x >= minX && x <= maxX
                && y >= minY && y <= maxY
                && z >= minZ && z <= maxZ;
    }

    public boolean hasExpired() {
        return System.currentTimeMillis() >= expireAt;
    }

    public boolean restoreNext(int amount) {
        int restored = 0;

        while (restoreIndex < originalBlocks.size() && restored < amount) {
            OriginalBlock originalBlock = originalBlocks.get(restoreIndex);

            originalBlock.applyTo(world.getBlockAt(
                    originalBlock.x,
                    originalBlock.y,
                    originalBlock.z
            ));

            restoreIndex++;
            restored++;
        }

        return restoreIndex >= originalBlocks.size();
    }

    public void resetRestoration() {
        restoreIndex = 0;
    }

    public BukkitTask getRestorationTask() {
        return restorationTask;
    }

    public void setRestorationTask(BukkitTask restorationTask) {
        this.restorationTask = restorationTask;
    }

    public BukkitTask getCountdownTask() {
        return countdownTask;
    }

    public void setCountdownTask(BukkitTask countdownTask) {
        this.countdownTask = countdownTask;
    }

    public BukkitTask getExpirationTask() {
        return expirationTask;
    }

    public void setExpirationTask(BukkitTask expirationTask) {
        this.expirationTask = expirationTask;
    }
}
