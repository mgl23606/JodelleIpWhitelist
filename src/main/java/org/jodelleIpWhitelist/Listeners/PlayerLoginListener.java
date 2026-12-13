package org.jodelleIpWhitelist.Listeners;

import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.connection.PreLoginEvent.PreLoginComponentResult;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.jodelleIpWhitelist.JodelleIpWhitelist;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;

public class PlayerLoginListener {

    private final JodelleIpWhitelist plugin;
    private final Logger logger;
    private final HttpClient httpClient;

    public PlayerLoginListener(JodelleIpWhitelist plugin, Logger logger) {
        this.plugin = plugin;
        this.logger = logger;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    /**
     * Runs before the player authenticates with the server.
     * Determines whether Velocity forces Online Mode or Offline Mode.
     */
    @Subscribe
    public EventTask onPreLogin(PreLoginEvent event) {
        return EventTask.async(() -> {
            String username = event.getUsername();

            if (isOfficialMojangAccount(username)) {
                logger.info("Player {} verified as official Mojang account - Skipping IpWhitelist check", username);

                event.setResult(PreLoginComponentResult.forceOnlineMode());
            } else {
                logger.info("Player {} verified as offline/cracked account - Verifying IpWhitelist", username);
                event.setResult(PreLoginComponentResult.forceOfflineMode());
            }
        });
    }

    private boolean isOfficialMojangAccount(String username) {
        String lowerName = username.toLowerCase();

        // Check MariaDB database cache first
        Boolean cachedStatus = plugin.getDatabaseManager().getCachedAccountStatus(lowerName);
        if (cachedStatus != null) {
            return cachedStatus;
        }

        // Username not in cache or expired
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.mojang.com/users/profiles/minecraft/" + lowerName))
                    .timeout(Duration.ofSeconds(4))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            boolean isOfficial = (response.statusCode() == 200);

            // Save result to MariaDB if HTTP status is 200 (Found) or 404 (Not Found)
            if (response.statusCode() == 200 || response.statusCode() == 404) {
                plugin.getDatabaseManager().saveAccountStatus(lowerName, isOfficial);
            }

            return isOfficial;
        } catch (Exception e) {
            logger.error("Failed to check Mojang API for username {}: {}", username, e.getMessage());
            // Fall back to offline mode on API error without caching transient errors
            return false;
        }
    }

    @Subscribe
    public void onPlayerLogin(LoginEvent event) {
        String playerIP = event.getPlayer().getRemoteAddress().getAddress().getHostAddress();
        String playerUsername = event.getPlayer().getUsername();


        if (!plugin.getWhiteListManager().containsUser(playerUsername)) {
            deny(event, playerUsername, playerIP, "USER_NOT_FOUND", "Your username is not Whitelisted!");
            return;
        }

        if (event.getPlayer().isOnlineMode()) {
            plugin.getDatabaseManager().logAttempt(playerUsername, playerIP, "ALLOWED", "Successful login (Online Mode)");
            logger.info("Player {} logged in successfully in Online Mode from {}", playerUsername, playerIP);
            return;
        }

        Set<String> ipsForUsername = plugin.getWhiteListManager().getIpsForUsername(playerUsername);

        if (ipsForUsername.isEmpty()) {
            deny(event, playerUsername, playerIP, "NO_IP_ASSIGNED", "Your IP is not Whitelisted! Head over to discord and !updateip");
            return;
        }

        if (!ipsForUsername.contains(playerIP)) {
            deny(event, playerUsername, playerIP, "IP_MISMATCH", "Your IP is not Whitelisted! Head over to discord and !updateip");
            return;
        }

        plugin.getDatabaseManager().logAttempt(playerUsername, playerIP, "ALLOWED", "Successful login (Whitelisted IP)");
        logger.info("Player {} logged in successfully from {}", playerUsername, playerIP);
    }

    @Subscribe
    public void onPlayerLogout(DisconnectEvent event) {
        String playerUsername = event.getPlayer().getUsername();
        String playerIP = event.getPlayer().getRemoteAddress().getAddress().getHostAddress();

        logger.info("Player {} has disconnected from {}", playerUsername, playerIP);

        plugin.getDatabaseManager().logAttempt(
                playerUsername,
                playerIP,
                "LOGOUT",
                "User disconnected"
        );
    }

    private void deny(LoginEvent event, String username, String ip, String status, String message) {
        event.setResult(ResultedEvent.ComponentResult.denied(Component.text(message, NamedTextColor.RED)));
        logger.warn("Access Denied for {} ({}): {}", username, ip, status);
        plugin.getDatabaseManager().logAttempt(username, ip, "DENIED", status);
    }
}
