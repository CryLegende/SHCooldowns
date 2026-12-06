package org.Cry_Legende.sHCooldowns.listener;

import org.Cry_Legende.sHCooldowns.SHCooldowns;
import org.Cry_Legende.sHCooldowns.config.ConfigManager;
import org.Cry_Legende.sHCooldowns.config.CooldownEntry;
import org.Cry_Legende.sHCooldowns.config.Regles;
import org.Cry_Legende.sHCooldowns.manager.CooldownManager;
import org.Cry_Legende.sHCooldowns.network.NetworkCooldowns;
import org.Cry_Legende.sHCooldowns.util.FormatUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.UUID;

/**
 * Alias puis cooldowns, sur chaque commande d'un joueur. Appelé depuis n'importe quel fil de jeu : tout ce qui est lu
 * ici est un instantané immuable ({@link Regles}) ou une structure concurrente ({@link CooldownManager}).
 */
public class PlayerCommandListener implements Listener {

    private final SHCooldowns plugin;
    private final ConfigManager configManager;
    private final CooldownManager cooldownManager;

    public PlayerCommandListener(SHCooldowns plugin, ConfigManager configManager, CooldownManager cooldownManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.cooldownManager = cooldownManager;
    }

    // LOWEST : les alias doivent être posés avant tout autre traitement de la commande
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerCommandPreprocess(PlayerCommandPreprocessEvent event) {
        Regles regles = configManager.regles(); // une seule lecture : alias et règles d'une même configuration
        String commandLine = event.getMessage(); // Ex: "/erepair hand"

        // --- 1. Résolution d'Alias ---
        String targetCommand = regles.resoudreAlias(commandLine);
        if (targetCommand != null) {
            event.setMessage(targetCommand); // Modifie la commande qui sera exécutée
            commandLine = targetCommand; // Utilise la commande cible pour les vérifications de cooldown
        }

        // --- 2. Cooldowns, sur la commande finale après alias ---
        CooldownEntry[] potentialEntries = regles.reglesPour(commandLine);
        if (potentialEntries.length == 0) {
            return; // Aucune règle de cooldown pour cette commande
        }

        Player player = event.getPlayer();
        if (player.hasPermission("shcooldowns.bypass.all")) {
            return;
        }

        // Règle applicable : la première, dans l'ordre de choix, dont la permission est celle du joueur
        CooldownEntry activeEntry = null;
        for (CooldownEntry entry : potentialEntries) {
            String requiredPermission = entry.getSpecificPermission();
            if (requiredPermission == null || player.hasPermission(requiredPermission)) {
                activeEntry = entry;
                break;
            }
        }
        if (activeEntry == null) {
            return;
        }

        if (player.hasPermission(activeEntry.getBypassPermission())) {
            return;
        }

        UUID playerUUID = player.getUniqueId();

        // Mode réseau : ses cooldowns de la base ne sont pas encore chargés, on ne le laisse pas passer devant
        NetworkCooldowns network = plugin.getNetwork();
        if (network != null && network.isLoading(playerUUID)) {
            player.sendMessage(plugin.getMessage("reseau-chargement"));
            event.setCancelled(true);
            return;
        }

        // Pose le cooldown, ou donne le temps restant s'il court déjà : une seule opération, sans trou entre les deux
        long remainingMillis = cooldownManager.tryAcquire(playerUUID, activeEntry.getIdLower(), activeEntry.getCooldownMillis());
        if (remainingMillis > 0) {
            String formattedTime = FormatUtil.formatDuration(remainingMillis);
            player.sendMessage(FormatUtil.colorize(configManager.getCooldownMessage().replace("%time%", formattedTime)));
            event.setCancelled(true); // Annule l'exécution de la commande
        }
    }
}
