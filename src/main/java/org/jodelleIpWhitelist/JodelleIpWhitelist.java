package org.jodelleIpWhitelist;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import org.jodelleIpWhitelist.Config.ConfigManager;
import org.jodelleIpWhitelist.Database.DatabaseManager;
import org.jodelleIpWhitelist.Listeners.CommandListener;
import org.jodelleIpWhitelist.Listeners.PlayerLoginListener;
import org.jodelleIpWhitelist.WhitelistManager.WhiteListManager;
import org.slf4j.Logger;

import java.nio.file.Path;

/**
 * JodelleIpWhitelist restricts proxy access to whitelisted IPs and handles login logging using MariaDB.
 */
@Plugin(id = "jodelleipwhitelist", name = "JodelleIpWhitelist", version = "26.8")
public class JodelleIpWhitelist {

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;

    private ConfigManager configManager;
    private DatabaseManager databaseManager;
    private WhiteListManager whiteListManager;

    @Inject
    public JodelleIpWhitelist(ProxyServer proxy, @DataDirectory Path dataDirectory, Logger logger) {
        this.proxy = proxy;
        this.dataDirectory = dataDirectory;
        this.logger = logger;
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        // Load configuration
        this.configManager = new ConfigManager(dataDirectory, logger);
        configManager.loadConfig();

        // Connect to MariaDB
        this.databaseManager = new DatabaseManager(configManager, logger);

        // Initialize WhitelistManager with database backend
        this.whiteListManager = new WhiteListManager(databaseManager, logger);
        whiteListManager.loadWhitelistedIPs();

        // Register event listeners and commands
        proxy.getEventManager().register(this, new PlayerLoginListener(this, logger));
        proxy.getCommandManager().register("jodellewhitelist", new CommandListener(whiteListManager));

        logger.info("JodelleIpWhitelist loaded successfully.");
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        if (databaseManager != null) {
            databaseManager.disconnect();
            logger.info("MariaDB database connection pool closed.");
        }
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public WhiteListManager getWhiteListManager() {
        return whiteListManager;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }
}
