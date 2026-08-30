package org.jodelleIpWhitelist;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import org.jodelleIpWhitelist.Listeners.CommandListener;
import org.jodelleIpWhitelist.Listeners.PlayerLoginListener;
import org.jodelleIpWhitelist.WhitelistManager.WhiteListManager;
import org.jodelleIpWhitelist.Database.DatabaseManager;
import org.slf4j.Logger;

import java.nio.file.Path;

/**
 * JodelleIpWhitelist restricts proxy access to whitelisted IPs and handles login logging.
 */
@Plugin(id = "jodelleipwhitelist", name = "JodelleIpWhitelist", version = "26.8")
public class JodelleIpWhitelist {

    @Inject
    private Logger logger;

    private final ProxyServer proxy;
    private final WhiteListManager whiteListManager;
    private final Path dataDirectory;
    private DatabaseManager databaseManager;

    @Inject
    public JodelleIpWhitelist(ProxyServer proxy, @DataDirectory Path dataDirectory, Logger logger) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
        this.whiteListManager = new WhiteListManager(logger);
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        // Pass logger to DatabaseManager for structured error logging
        this.databaseManager = new DatabaseManager(dataDirectory, logger);

        // Load whitelist configuration
        whiteListManager.loadWhitelistedIPs();

        // Register event listeners and commands
        proxy.getEventManager().register(this, new PlayerLoginListener(this, logger));
        proxy.getCommandManager().register("jodellewhitelist", new CommandListener(whiteListManager));

        logger.info("JodelleIpWhitelist loaded successfully.");
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        // Safely close database connections on proxy shutdown
        if (databaseManager != null) {
            databaseManager.disconnect();
            logger.info("Database connections closed.");
        }
    }

    public WhiteListManager getWhiteListManager() {
        return whiteListManager;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }
}