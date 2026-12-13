package org.jodelleIpWhitelist.Database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.jodelleIpWhitelist.Config.ConfigManager;
import org.slf4j.Logger;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class DatabaseManager {

    private final Logger logger;
    private HikariDataSource dataSource;
    private final ExecutorService asyncDbExecutor;
    private static final long CACHE_TTL_MS = 24 * 60 * 60 * 1000L;

    public DatabaseManager(ConfigManager configManager, Logger logger) {
        this.logger = logger;
        this.asyncDbExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "JodelleIpWhitelist-DB-Worker");
            thread.setDaemon(true);
            return thread;
        });

        try {
            HikariConfig hikariConfig = new HikariConfig();
            String jdbcUrl = String.format("jdbc:mariadb://%s:%d/%s?autoReconnect=true&useUnicode=yes&characterEncoding=UTF-8",
                    configManager.getDbHost(),
                    configManager.getDbPort(),
                    configManager.getDbName());

            hikariConfig.setDriverClassName("org.mariadb.jdbc.Driver");
            hikariConfig.setJdbcUrl(jdbcUrl);
            hikariConfig.setUsername(configManager.getDbUsername());
            hikariConfig.setPassword(configManager.getDbPassword());

            hikariConfig.setMaximumPoolSize(10);
            hikariConfig.setMinimumIdle(2);
            hikariConfig.setIdleTimeout(600000);
            hikariConfig.setConnectionTimeout(10000);
            hikariConfig.setMaxLifetime(1800000);
            hikariConfig.setPoolName("JodelleIpWhitelist-Pool");

            this.dataSource = new HikariDataSource(hikariConfig);
            setupTables();
            logger.info("Successfully connected to MariaDB database: {}", configManager.getDbName());
        } catch (Exception e) {
            logger.error("Failed to initialize MariaDB connection pool", e);
        }
    }

    private Connection getConnection() throws SQLException {
        if (dataSource == null || dataSource.isClosed()) {
            throw new SQLException("DataSource is closed or not initialized");
        }
        return dataSource.getConnection();
    }

    private void setupTables() throws SQLException {
        String createLogsTable = """
            CREATE TABLE IF NOT EXISTS login_attempts (
                id INT AUTO_INCREMENT PRIMARY KEY,
                timestamp DATETIME DEFAULT CURRENT_TIMESTAMP,
                username VARCHAR(64) NOT NULL,
                ip VARCHAR(64) NOT NULL,
                status VARCHAR(32) NOT NULL,
                reason TEXT
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
            """;

        String createCacheTable = """
            CREATE TABLE IF NOT EXISTS mojang_cache (
                username VARCHAR(64) PRIMARY KEY,
                is_official BOOLEAN NOT NULL,
                last_checked BIGINT NOT NULL
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
            """;

        String createWhitelistTable = """
            CREATE TABLE IF NOT EXISTS whitelist (
                id INT AUTO_INCREMENT PRIMARY KEY,
                username VARCHAR(64) NOT NULL,
                ip VARCHAR(64) NOT NULL,
                created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                UNIQUE KEY uq_user_ip (username, ip)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
            """;

        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute(createLogsTable);
            stmt.execute(createCacheTable);
            stmt.execute(createWhitelistTable);
        }
    }

    /**
     * Asynchronously log connection/disconnection attempts to the MariaDB database.
     */
    public void logAttempt(String user, String ip, String status, String reason) {
        asyncDbExecutor.execute(() -> {
            String sql = "INSERT INTO login_attempts (username, ip, status, reason) VALUES (?, ?, ?, ?)";
            try (Connection conn = getConnection(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, user);
                pstmt.setString(2, ip);
                pstmt.setString(3, status);
                pstmt.setString(4, reason);
                pstmt.executeUpdate();
            } catch (SQLException e) {
                logger.error("Failed to log attempt for user {}", user, e);
            }
        });
    }

    /**
     * Check Mojang account cache in MariaDB.
     */
    public Boolean getCachedAccountStatus(String user) {
        String sql = "SELECT is_official, last_checked FROM mojang_cache WHERE username = ?";
        try (Connection conn = getConnection(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, user.toLowerCase());
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    long lastChecked = rs.getLong("last_checked");
                    if ((System.currentTimeMillis() - lastChecked) < CACHE_TTL_MS) {
                        return rs.getBoolean("is_official");
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to query Mojang cache for user {}", user, e);
        }
        return null;
    }

    /**
     * Save Mojang account status to MariaDB cache.
     */
    public void saveAccountStatus(String user, boolean isOfficial) {
        asyncDbExecutor.execute(() -> {
            String sql = """
                INSERT INTO mojang_cache (username, is_official, last_checked)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    is_official = VALUES(is_official),
                    last_checked = VALUES(last_checked);
                """;
            try (Connection conn = getConnection(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
                pstmt.setString(1, user.toLowerCase());
                pstmt.setBoolean(2, isOfficial);
                pstmt.setLong(3, System.currentTimeMillis());
                pstmt.executeUpdate();
            } catch (SQLException e) {
                logger.error("Failed to save Mojang cache status for user {}", user, e);
            }
        });
    }

    /**
     * Loads all whitelist records from the database.
     */
    public Map<String, Set<String>> loadWhitelist() {
        Map<String, Set<String>> whitelistMap = new HashMap<>();
        String sql = "SELECT username, ip FROM whitelist";
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                String username = rs.getString("username").toLowerCase();
                String ip = rs.getString("ip");
                whitelistMap.computeIfAbsent(username, k -> new HashSet<>()).add(ip);
            }
        } catch (SQLException e) {
            logger.error("Failed to load whitelist from MariaDB", e);
        }
        return whitelistMap;
    }

    /**
     * Adds an IP to the whitelist in MariaDB.
     */
    public boolean addWhitelistEntry(String username, String ip) {
        String sql = "INSERT IGNORE INTO whitelist (username, ip) VALUES (?, ?)";
        try (Connection conn = getConnection(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, username.toLowerCase());
            pstmt.setString(2, ip);
            int affected = pstmt.executeUpdate();
            return affected > 0;
        } catch (SQLException e) {
            logger.error("Failed to insert IP into whitelist in MariaDB", e);
            return false;
        }
    }

    /**
     * Removes an IP for a user from the whitelist in MariaDB.
     */
    public boolean removeWhitelistEntry(String username, String ip) {
        String sql = "DELETE FROM whitelist WHERE username = ? AND ip = ?";
        try (Connection conn = getConnection(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, username.toLowerCase());
            pstmt.setString(2, ip);
            int affected = pstmt.executeUpdate();
            return affected > 0;
        } catch (SQLException e) {
            logger.error("Failed to remove IP from whitelist in MariaDB", e);
            return false;
        }
    }

    /**
     * Disconnects database and shuts down async executor.
     */
    public void disconnect() {
        try {
            asyncDbExecutor.shutdown();
            if (!asyncDbExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                asyncDbExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            asyncDbExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }

        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
            logger.info("MariaDB DataSource closed.");
        }
    }
}
