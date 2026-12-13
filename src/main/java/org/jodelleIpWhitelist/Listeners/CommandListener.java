package org.jodelleIpWhitelist.Listeners;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.jodelleIpWhitelist.WhitelistManager.WhiteListManager;

import java.util.List;
import java.util.regex.Pattern;

public class CommandListener implements SimpleCommand {
    private final WhiteListManager whitelistManager;

    public CommandListener(WhiteListManager whitelistManager) {
        this.whitelistManager = whitelistManager;
    }

    @Override
    public void execute(Invocation invocation) {
        String[] args = invocation.arguments();
        CommandSource source = invocation.source();

        if (args.length == 0) {
            source.sendMessage(Component.text("Usage: /jodellewhitelist <reload|addip|removeip|reloadips|showips>", NamedTextColor.YELLOW));
            return;
        }

        switch (args[0].toLowerCase()) {
            case "reload":
                if (!hasPermission(source, "jodellewhitelist.reload")) {
                    source.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
                    return;
                }
                reloadWhitelist(source);
                break;
            case "addip":
                if (!hasPermission(source, "jodellewhitelist.addip")) {
                    source.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
                    return;
                }
                if (args.length < 3) {
                    source.sendMessage(Component.text("Usage: /jodellewhitelist addip <username> <IP>", NamedTextColor.RED));
                    return;
                }

                addIP(source, args[1], args[2]);
                break;
            case "removeip":
                if (!hasPermission(source, "jodellewhitelist.removeip")) {
                    source.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
                    return;
                }
                if (args.length < 3) {
                    source.sendMessage(Component.text("Usage: /jodellewhitelist removeip <username> <IP>", NamedTextColor.RED));
                    return;
                }

                removeIP(source, args[1], args[2]);
                break;
            case "reloadips":
                if (!hasPermission(source, "jodellewhitelist.reloadips")) {
                    source.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
                    return;
                }
                reloadIPs(source);
                break;
            case "showips":
                if (!hasPermission(source, "jodellewhitelist.showips")) {
                    source.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
                    return;
                }
                showWhitelistedIPs(source);
                break;
            default:
                source.sendMessage(Component.text("Unknown command.", NamedTextColor.RED));
                break;
        }
    }

    private boolean hasPermission(CommandSource source, String permission) {
        return !(source instanceof Player) || source.hasPermission(permission);
    }

    private void reloadWhitelist(CommandSource source) {
        whitelistManager.loadWhitelistedIPs();
        source.sendMessage(Component.text("Whitelist reloaded from MariaDB!", NamedTextColor.GREEN));
    }

    private void addIP(CommandSource source, String username, String ip) {
        if (!isValidUsername(username)) {
            source.sendMessage(Component.text("Invalid username format.", NamedTextColor.RED));
            return;
        }

        if (!isValidIPv4(ip)) {
            source.sendMessage(Component.text("Invalid IP format.", NamedTextColor.RED));
            return;
        }

        if (whitelistManager.addIP(username, ip)) {
            source.sendMessage(Component.text("Added IP (" + ip + ") for user " + username + " to whitelist.", NamedTextColor.GREEN));
        } else {
            source.sendMessage(Component.text("IP (" + ip + ") for user " + username + " is already whitelisted.", NamedTextColor.YELLOW));
        }
    }

    private boolean isValidUsername(String username) {
        return username != null && username.matches("^[a-zA-Z0-9_]{3,16}$");
    }

    private boolean isValidIPv4(String ip) {
        String ipv4Pattern = "^((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$";
        return Pattern.compile(ipv4Pattern).matcher(ip).matches();
    }

    private void removeIP(CommandSource source, String username, String ip) {
        if (whitelistManager.removeIP(username, ip)) {
            source.sendMessage(Component.text("Removed IP (" + ip + ") for user " + username + " from whitelist.", NamedTextColor.GREEN));
        } else {
            source.sendMessage(Component.text("IP (" + ip + ") for user " + username + " was not found in whitelist.", NamedTextColor.YELLOW));
        }
    }

    private void reloadIPs(CommandSource source) {
        whitelistManager.reloadIPs();
        source.sendMessage(Component.text("IP whitelist cache reloaded!", NamedTextColor.GREEN));
    }

    private void showWhitelistedIPs(CommandSource source) {
        List<String> allowedIPs = whitelistManager.getAllowedIPs();
        if (allowedIPs.isEmpty()) {
            source.sendMessage(Component.text("No IPs are currently whitelisted.", NamedTextColor.YELLOW));
        } else {
            source.sendMessage(Component.text("Whitelisted entries:\n" + String.join("\n", allowedIPs), NamedTextColor.AQUA));
        }
    }
}
