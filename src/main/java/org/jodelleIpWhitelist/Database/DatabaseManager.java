package org.jodelleIpWhitelist.Database;

import org.slf4j.Logger;

import java.nio.file.Path;
import java.sql.*;

public class DatabaseManager {

    private final Logger logger;
    private Connection logsConnection;
    private Connection cacheConnection;
    private static final long CACHE_TTL_MS = 24 * 60 * 60 * 1000L;

    public DatabaseManager(Path dataDirectory, Logger logger) {
        this.logger = logger;
        try {
            Class.forName("org.sqlite.JDBC");

            // 1. Connection to auth_logs.db
            String logsUrl = "jdbc:sqlite:" + dataDirectory.resolve("auth_logs.db").toString();
            logsConnection = DriverManager.getConnection(logsUrl);
            applyPragmas(logsConnection);

            // 2. Connection to mojang_cache.db
            String cacheUrl = "jdbc:sqlite:" + dataDirectory.resolve("mojang_cache.db").toString();
            cacheConnection = DriverManager.getConnection(cacheUrl);
            applyPragmas(cacheConnection);

            setupTables();
        } catch (Exception e) {
            logger.error("Failed to initialize SQLite databases", e);
        }
    }

    private void applyPragmas(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA journal_mode=WAL;");
            stmt.execute("PRAGMA busy_timeout=3000;");
        }
    }

    private void setupTables() throws SQLException {
        String createLogsTable = """
            CREATE TABLE IF NOT EXISTS login_attempts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp DATETIME DEFAULT CURRENT_TIMESTAMP,
                username TEXT,
                ip TEXT,
                status TEXT,
                reason TEXT
            );
            """;

        String createCacheTable = """
            CREATE TABLE IF NOT EXISTS mojang_cache (
                username TEXT PRIMARY KEY,
                is_official INTEGER NOT NULL,
                last_checked INTEGER NOT NULL
            );
            """;

        try (Statement stmt = logsConnection.createStatement()) {
            stmt.execute(createLogsTable);
        }

        try (Statement stmt = cacheConnection.createStatement()) {
            stmt.execute(createCacheTable);
        }
    }

    public synchronized void logAttempt(String user, String ip, String status, String reason) {
        if (isDisconnected(logsConnection)) return;

        String sql = "INSERT INTO login_attempts(username, ip, status, reason) VALUES(?,?,?,?)";

        try (PreparedStatement pstmt = logsConnection.prepareStatement(sql)) {
            pstmt.setString(1, user);
            pstmt.setString(2, ip);
            pstmt.setString(3, status);
            pstmt.setString(4, reason);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to log login attempt for user {}", user, e);
        }
    }

    public synchronized Boolean getCachedAccountStatus(String user) {
        if (isDisconnected(cacheConnection)) return null;

        String sql = "SELECT is_official, last_checked FROM mojang_cache WHERE username = ?";

        try (PreparedStatement pstmt = cacheConnection.prepareStatement(sql)) {
            pstmt.setString(1, user.toLowerCase());
            ResultSet rs = pstmt.executeQuery();

            if (rs.next()) {
                long lastChecked = rs.getLong("last_checked");
                if ((System.currentTimeMillis() - lastChecked) < CACHE_TTL_MS) {
                    return rs.getInt("is_official") == 1;
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to query cache for user {}", user, e);
        }
        return null;
    }

    public synchronized void saveAccountStatus(String user, boolean isOfficial) {
        if (isDisconnected(cacheConnection)) return;

        String sql = """
            INSERT INTO mojang_cache (username, is_official, last_checked)
            VALUES (?, ?, ?)
            ON CONFLICT(username) DO UPDATE SET
                is_official = excluded.is_official,
                last_checked = excluded.last_checked;
            """;

        try (PreparedStatement pstmt = cacheConnection.prepareStatement(sql)) {
            pstmt.setString(1, user.toLowerCase());
            pstmt.setInt(2, isOfficial ? 1 : 0);
            pstmt.setLong(3, System.currentTimeMillis());
            pstmt.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to save cache status for user {}", user, e);
        }
    }

    public synchronized void disconnect() {
        closeConnection(logsConnection);
        closeConnection(cacheConnection);
    }

    private void closeConnection(Connection conn) {
        try {
            if (conn != null && !conn.isClosed()) {
                conn.close();
            }
        } catch (SQLException e) {
            logger.error("Error closing database connection", e);
        }
    }

    private boolean isDisconnected(Connection conn) {
        try {
            return conn == null || conn.isClosed();
        } catch (SQLException e) {
            return true;
        }
    }
}