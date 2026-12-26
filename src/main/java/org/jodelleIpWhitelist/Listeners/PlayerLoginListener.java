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
     * This method runs before the player connects to the server
     * Here we force the player into either online or offline mode.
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

    /**
     * This method checks the username of a player against the mojang api
     * to verify if the account exists.
     * In case the mojang api is down, it forces the player into online mode.
     * This way, offline clients won't be able to connect but will also prevent a
     * possible username spoofing exploit.
     */
    private boolean isOfficialMojangAccount(String username) {
        String lowerName = username.toLowerCase();

        // First we check the MariaDB cache.
        //This cache has a TTL of one day, therefore there's no need to connect to the mojang api.
        Boolean cachedStatus = plugin.getDatabaseManager().getCachedAccountStatus(lowerName);
        if (cachedStatus != null) {
            return cachedStatus;
        }

        //Reaching this state, means that the cached data was expired or didn't exist.
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.mojang.com/users/profiles/minecraft/" + lowerName))
                    .timeout(Duration.ofSeconds(4))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            boolean isOfficial = (response.statusCode() == 200);

            // If the result was either 200(found) or 404(Not found), we save it
            //to the MariaDB.
            if (response.statusCode() == 200 || response.statusCode() == 404) {
                plugin.getDatabaseManager().saveAccountStatus(lowerName, isOfficial);
                return isOfficial;
            }else{
                //reaching this state, it means that the mojang api returned something other than 200 or 404
                //we can safely assume that the mojang api is down. Therefore, the safest approach is to
                //force the player to login into online mode, this was the server will still verify
                //that the account is original. The only downside is for cracked users, who won't be
                //able to connect. But tbh everyone should buy minecraft, it's a great game.
                logger.error("Failed to check Mojang API for username {}: {}, forcing player into online mode.", username, response.statusCode());
                return true;
            }


        } catch (Exception e) {
            logger.error("Failed to check Mojang API for username {}: {}", username, e.getMessage());
            return true;
        }
    }

    //this method runs after the prelogin. When reaching this point,
    // i already defined that the user is online or offline
    @Subscribe
    public void onPlayerLogin(LoginEvent event) {
        String playerIP = event.getPlayer().getRemoteAddress().getAddress().getHostAddress();
        String playerUsername = event.getPlayer().getUsername();

        //first we check if the username exists in the whitelist.
        if (!plugin.getWhiteListManager().containsUser(playerUsername)) {
            deny(event, playerUsername, playerIP, "USER_NOT_FOUND", "Your username is not Whitelisted!");
            return;
        }

        //second we check if the player is in online mode.
        //if they are in online mode, means they're logged in with a microsoft account, therefore we can safely let them in
        if (event.getPlayer().isOnlineMode()) {
            //log the connection details to the db
            plugin.getDatabaseManager().logAttempt(playerUsername, playerIP, "ALLOWED", "Successful login (Online Mode)");
            logger.info("Player {} logged in successfully in Online Mode from {}", playerUsername, playerIP);
            return;
        }

        //if we reach this point, it means that the player is in offline mode and their username exists in the whitelist.
        //all there's left to do is get a list of the ips belonging to the username and verify if the connecting ip is present there.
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
