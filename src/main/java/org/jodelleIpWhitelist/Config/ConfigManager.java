package org.jodelleIpWhitelist.Config;

import org.slf4j.Logger;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

public class ConfigManager {

    private final Path dataDirectory;
    private final Logger logger;
    private final Path configFile;

    private String dbHost = "localhost";
    private int dbPort = 3306;
    private String dbName = "survival_telemetry";
    private String dbUsername = "mc_admin";
    private String dbPassword = "atmd4";

    public ConfigManager(Path dataDirectory, Logger logger) {
        this.dataDirectory = dataDirectory;
        this.logger = logger;
        this.configFile = dataDirectory.resolve("config.yml");
    }

    public void loadConfig() {
        try {
            if (!Files.exists(dataDirectory)) {
                Files.createDirectories(dataDirectory);
            }

            if (!Files.exists(configFile)) {
                try (InputStream in = getClass().getResourceAsStream("/config.yml")) {
                    if (in != null) {
                        Files.copy(in, configFile);
                        logger.info("Default config.yml created at {}", configFile);
                    } else {
                        logger.warn("Default config.yml resource not found in jar!");
                    }
                }
            }

            if (Files.exists(configFile)) {
                Yaml yaml = new Yaml();
                Map<String, Object> data;
                try (InputStream in = Files.newInputStream(configFile)) {
                    data = yaml.load(in);
                }

                if (data != null && data.containsKey("database")) {
                    Object dbObj = data.get("database");
                    if (dbObj instanceof Map<?, ?> dbMap) {
                        if (dbMap.get("host") != null) this.dbHost = String.valueOf(dbMap.get("host"));
                        if (dbMap.get("port") != null) this.dbPort = Integer.parseInt(String.valueOf(dbMap.get("port")));
                        if (dbMap.get("name") != null) this.dbName = String.valueOf(dbMap.get("name"));
                        if (dbMap.get("username") != null) this.dbUsername = String.valueOf(dbMap.get("username"));
                        if (dbMap.get("password") != null) this.dbPassword = String.valueOf(dbMap.get("password"));
                    }
                }
                logger.info("Configuration loaded successfully from {}", configFile);
            }
        } catch (Exception e) {
            logger.error("Failed to load config.yml, using default settings", e);
        }
    }

    public String getDbHost() {
        return dbHost;
    }

    public int getDbPort() {
        return dbPort;
    }

    public String getDbName() {
        return dbName;
    }

    public String getDbUsername() {
        return dbUsername;
    }

    public String getDbPassword() {
        return dbPassword;
    }
}
