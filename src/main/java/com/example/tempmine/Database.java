package com.example.tempmine;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.lang.reflect.Type;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public class Database {

    private static final Type ORIGINAL_BLOCKS_TYPE = new TypeToken<List<OriginalBlock>>() {}.getType();

    private final TempMinePlugin plugin;
    private final Gson gson = new Gson();

    private Connection connection;

    public Database(TempMinePlugin plugin) {
        this.plugin = plugin;
    }

    public void initialise() throws SQLException {
        File dataFolder = plugin.getDataFolder();

        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }

        File dbFile = new File(dataFolder, "mines.db");
        connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("PRAGMA busy_timeout = 5000");
            statement.executeUpdate("PRAGMA journal_mode = WAL");

            statement.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS mines (" +
                            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                            "owner TEXT NOT NULL," +
                            "world TEXT NOT NULL," +
                            "min_x INTEGER NOT NULL," +
                            "min_y INTEGER NOT NULL," +
                            "min_z INTEGER NOT NULL," +
                            "max_x INTEGER NOT NULL," +
                            "max_y INTEGER NOT NULL," +
                            "max_z INTEGER NOT NULL," +
                            "expire_at INTEGER NOT NULL," +
                            "original_data TEXT NOT NULL" +
                            ")"
            );
        }
    }

    public int insertMine(Mine mine) throws SQLException {
        String sql =
                "INSERT INTO mines " +
                        "(owner, world, min_x, min_y, min_z, max_x, max_y, max_z, expire_at, original_data) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            fillMineStatement(statement, mine);
            statement.executeUpdate();

            try (ResultSet result = statement.getGeneratedKeys()) {
                if (result.next()) {
                    return result.getInt(1);
                }
            }
        }

        throw new SQLException("Não foi possível obter o ID gerado.");
    }

    public void updateMine(Mine mine) throws SQLException {
        if (mine.getId() <= 0) {
            mine.setId(insertMine(mine));
            return;
        }

        String sql =
                "UPDATE mines SET " +
                        "owner=?, world=?, min_x=?, min_y=?, min_z=?, max_x=?, max_y=?, max_z=?, expire_at=?, original_data=? " +
                        "WHERE id=?";

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            fillMineStatement(statement, mine);
            statement.setInt(11, mine.getId());
            statement.executeUpdate();
        }
    }

    public void deleteMine(int id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM mines WHERE id=?")) {
            statement.setInt(1, id);
            statement.executeUpdate();
        }
    }

    public List<MineRow> loadAllMines() throws SQLException {
        List<MineRow> rows = new ArrayList<>();

        String sql =
                "SELECT id, owner, world, min_x, min_y, min_z, max_x, max_y, max_z, expire_at, original_data " +
                        "FROM mines";

        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {

            while (result.next()) {
                MineRow row = new MineRow();

                row.id = result.getInt("id");
                String ownerString = result.getString("owner");

                 if (ownerString == null) {
                    continue;
                }
                try {
                    row.owner = UUID.fromString(result.getString("owner"));
                } catch (IllegalArgumentException e) {
                        plugin.getLogger().warning("Ignorando mina " + row.id + " Porque UUID do dono parece invalida: " + ownerString);
                    continue;
                }
                row.worldName = result.getString("world");
                row.minX = result.getInt("min_x");
                row.minY = result.getInt("min_y");
                row.minZ = result.getInt("min_z");
                row.maxX = result.getInt("max_x");
                row.maxY = result.getInt("max_y");
                row.maxZ = result.getInt("max_z");
                row.expireAt = result.getLong("expire_at");
                row.original = readOriginalBlocks(row.id, result.getString("original_data"));

                rows.add(row);
            }
        }

        return rows;
    }

    public void close() {
        if (connection == null) {
            return;
        }

        try {
            connection.close();
        } catch (SQLException exception) {
            plugin.getLogger().log(Level.WARNING, "Could not close SQLite connection", exception);
        } finally {
            connection = null;
        }
    }

    private void fillMineStatement(PreparedStatement statement, Mine mine) throws SQLException {
        if (mine.getOwner() == null) {
           throw new IllegalArgumentException("Dono da mina não pode ser nulo.");
        }
        statement.setString(1, mine.getOwner().toString());
        if (mine.getWorld() == null) {
           throw new IllegalArgumentException("Mundo da mina não pode ser nulo.");
        }
        statement.setString(2, mine.getWorld().getName());
        statement.setInt(3, mine.getMinX());
        statement.setInt(4, mine.getMinY());
        statement.setInt(5, mine.getMinZ());
        statement.setInt(6, mine.getMaxX());
        statement.setInt(7, mine.getMaxY());
        statement.setInt(8, mine.getMaxZ());
        statement.setLong(9, mine.getExpireAt());
        statement.setString(10, gson.toJson(mine.getOriginalBlocks()));
    }

    private List<OriginalBlock> readOriginalBlocks(int mineId, String json) {
        try {
            List<OriginalBlock> blocks = gson.fromJson(json, ORIGINAL_BLOCKS_TYPE);
            return blocks != null ? blocks : new ArrayList<>();
        } catch (Exception exception) {
            plugin.getLogger().log(Level.WARNING, "Could not read saved blocks for mine " + mineId, exception);
            return new ArrayList<>();
        }
    }

    public static class MineRow {
        int id;
        UUID owner;
        String worldName;
        int minX;
        int minY;
        int minZ;
        int maxX;
        int maxY;
        int maxZ;
        long expireAt;
        List<OriginalBlock> original;
    }
}
