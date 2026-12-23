package com.quest.voiceover.modules.database;

import com.quest.voiceover.modules.database.functions.LevenshteinFunction;
import lombok.extern.slf4j.Slf4j;

import javax.inject.Singleton;
import java.io.FileNotFoundException;
import java.sql.*;
import java.util.HashSet;
import java.util.Set;

@Slf4j
@Singleton
public class DatabaseManager {

    private static final String SQL_PATH_PREFIX = "jdbc:sqlite:";
    private static final String LINE_POSITION_COLUMN = "position";

    private Connection connection;
    private volatile boolean linePositionsAvailable;

    public void initializeConnection() {
        getConnection();
    }

    public boolean isConnected() {
        try {
            return connection != null && !connection.isClosed();
        } catch (SQLException e) {
            return false;
        }
    }

    public void closeConnection() throws SQLException {
        linePositionsAvailable = false;
        if (connection != null) {
            connection.close();
            connection = null;
        }
    }

    /**
     * A database downloaded before line positions were added is still usable, and stays in
     * use when a newer one can't be downloaded.
     */
    public boolean hasLinePositions() {
        return linePositionsAvailable;
    }

    public PreparedStatement prepareStatement(String query) throws SQLException {
        return getConnection().prepareStatement(query);
    }

    public Set<String> getVoicedQuests() {
        Set<String> voicedQuests = new HashSet<>();

        try (PreparedStatement statement = prepareStatement("SELECT DISTINCT quest FROM dialogs");
             ResultSet resultSet = statement.executeQuery()) {

            while (resultSet.next()) {
                voicedQuests.add(resultSet.getString("quest"));
            }
        } catch (SQLException e) {
            log.error("Failed to query voiced quests", e);
        }

        return voicedQuests;
    }

    public int getVoiceLineCount() {
        try (PreparedStatement statement = prepareStatement("SELECT COUNT(DISTINCT uri) FROM dialogs");
             ResultSet resultSet = statement.executeQuery()) {

            return resultSet.next() ? resultSet.getInt(1) : 0;
        } catch (SQLException e) {
            log.error("Failed to count voice lines", e);
            return 0;
        }
    }

    private static boolean hasLinePositionColumn(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet columns = statement.executeQuery("PRAGMA table_info(dialogs)")) {

            while (columns.next()) {
                if (LINE_POSITION_COLUMN.equals(columns.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private Connection getConnection() {
        if (connection != null) {
            try {
                if (!connection.isClosed()) {
                    return connection;
                }
            } catch (SQLException e) {
                log.warn("Error checking connection status, reconnecting", e);
            }
            connection = null;
        }

        try {
            Class.forName("org.sqlite.JDBC");
            String databasePath = DatabaseVersionManager.getDatabasePath();
            connection = DriverManager.getConnection(SQL_PATH_PREFIX + databasePath);
            LevenshteinFunction.register(connection);
            linePositionsAvailable = hasLinePositionColumn(connection);
            log.info("Established connection to voiceover database");
        } catch (FileNotFoundException e) {
            log.error("Database file not found", e);
        } catch (SQLException e) {
            log.error("Failed to connect to database", e);
        } catch (ClassNotFoundException e) {
            log.error("SQLite JDBC driver not found", e);
            throw new RuntimeException(e);
        }

        return connection;
    }
}
