package org.jodelleIpWhitelist.WhitelistManager;

import org.jodelleIpWhitelist.Database.DatabaseManager;
import org.slf4j.Logger;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

public class WhiteListManager {
    private final Logger logger;
    private final DatabaseManager databaseManager;

    // Thread-safe map storing usernames (lowercase) and set of whitelisted IPs
    private final Map<String, Set<String>> usernameToIps = new ConcurrentHashMap<>();

    public WhiteListManager(DatabaseManager databaseManager, Logger logger) {
        this.databaseManager = databaseManager;
        this.logger = logger;
    }

    /**
     * Loads the whitelist data from the MariaDB database into in-memory cache.
     */
    public void loadWhitelistedIPs() {
        try {
            Map<String, Set<String>> loaded = databaseManager.loadWhitelist();
            usernameToIps.clear();
            for (Map.Entry<String, Set<String>> entry : loaded.entrySet()) {
                usernameToIps.put(entry.getKey(), new CopyOnWriteArraySet<>(entry.getValue()));
            }
            logger.info("Loaded {} usernames from MariaDB whitelist table.", usernameToIps.size());
        } catch (Exception e) {
            logger.error("Error loading whitelist from MariaDB", e);
        }
    }

    /**
     * Retrieves the set of IP addresses associated with a specific username.
     */
    public Set<String> getIpsForUsername(String username) {
        if (username == null) return Collections.emptySet();
        return usernameToIps.getOrDefault(username.toLowerCase(), Collections.emptySet());
    }

    /**
     * Checks if the specified username exists in the whitelist.
     */
    public boolean containsUser(String username) {
        if (username == null) return false;
        return usernameToIps.containsKey(username.toLowerCase());
    }

    /**
     * Reloads the whitelist from MariaDB.
     */
    public void reloadIPs() {
        loadWhitelistedIPs();
    }

    /**
     * Adds an IP address for a given username in MariaDB and updates in-memory cache.
     */
    public boolean addIP(String username, String ip) {
        if (username == null || ip == null) return false;
        String lowerUser = username.toLowerCase();

        boolean inserted = databaseManager.addWhitelistEntry(lowerUser, ip);
        if (inserted) {
            usernameToIps.computeIfAbsent(lowerUser, k -> new CopyOnWriteArraySet<>()).add(ip);
            return true;
        }

        Set<String> ips = usernameToIps.get(lowerUser);
        if (ips != null && ips.contains(ip)) {
            return false;
        }

        usernameToIps.computeIfAbsent(lowerUser, k -> new CopyOnWriteArraySet<>()).add(ip);
        return false;
    }

    /**
     * Removes an IP address for a username from MariaDB and cache.
     */
    public boolean removeIP(String username, String ip) {
        if (username == null || ip == null) return false;
        String lowerUser = username.toLowerCase();

        boolean removed = databaseManager.removeWhitelistEntry(lowerUser, ip);
        Set<String> ips = usernameToIps.get(lowerUser);
        if (ips != null) {
            ips.remove(ip);
            if (ips.isEmpty()) {
                usernameToIps.remove(lowerUser);
            }
        }
        return removed;
    }

    /**
     * Formats all allowed IPs for display.
     */
    public List<String> getAllowedIPs() {
        List<String> result = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : usernameToIps.entrySet()) {
            result.add(entry.getKey() + ": " + entry.getValue());
        }
        return result;
    }
}
