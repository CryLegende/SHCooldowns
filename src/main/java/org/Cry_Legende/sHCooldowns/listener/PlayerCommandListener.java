package org.Cry_Legende.sHCooldowns.listener;

import org.Cry_Legende.sHCooldowns.SHCooldowns;
import org.Cry_Legende.sHCooldowns.config.ConfigManager;
import org.Cry_Legende.sHCooldowns.config.CooldownEntry;
import org.Cry_Legende.sHCooldowns.config.Regles;
import org.Cry_Legende.sHCooldowns.manager.CooldownManager;
import org.Cry_Legende.sHCooldowns.util.FormatUtil;
import org.Cry_Legende.socle.Couleurs;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/**
 * Alias (avant tout le monde) puis cooldowns (après les refus des autres plugins), sur chaque commande d'un joueur. Appelé depuis
 * n'importe quel fil de jeu : tout ce qui est lu ici est un instantané immuable ({@link Regles}) ou une structure concurrente ({@link CooldownManager}).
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
    public void onAlias(PlayerCommandPreprocessEvent event) {
        String targetCommand = configManager.regles().resoudreAlias(event.getMessage(), event.getPlayer()::hasPermission); // Ex: "/erepair hand"
        if (targetCommand != null) {
            event.setMessage(targetCommand); // Modifie la commande qui sera exécutée
        }
    }

    // HIGHEST : une commande refusée par un autre plugin (grade manquant, combat, parcours…) ne lance aucun délai
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerCommandPreprocess(PlayerCommandPreprocessEvent event) {
        if (unknownToGame(event.getMessage())) {
            return;
        }
        Regles regles = configManager.regles(); // une seule lecture : toutes les règles d'une même configuration

        // Cooldowns, sur la commande finale après alias
        CooldownEntry[] potentialEntries = regles.reglesPour(event.getMessage());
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

        // Pose le cooldown, ou donne le temps restant s'il court déjà : une seule opération, sans trou entre les deux
        long remainingMillis = cooldownManager.tryAcquire(playerUUID, activeEntry.getIdLower(), activeEntry.getCooldownMillis());
        if (remainingMillis > 0) {
            String formattedTime = FormatUtil.formatDuration(remainingMillis);
            player.sendMessage(Couleurs.codes(configManager.getCooldownMessage().replace("%time%", formattedTime)));
            event.setCancelled(true); // Annule l'exécution de la commande
        } else if (activeEntry.onlyIfInventoryChanges()) {
            refundIfUnchanged(player, activeEntry.getIdLower());
        }
    }

    /**
     * « /FIX » n'exécute rien : le jeu ne connaît ses commandes qu'en minuscules. Elle ne lance donc aucun délai. Si un plugin la
     * relance en minuscules, la commande repasse par ici et c'est elle qui compte.
     */
    static boolean unknownToGame(String line) {
        int space = line.indexOf(' ');
        String command = space < 0 ? line : line.substring(0, space);
        return !command.equals(command.toLowerCase(Locale.ROOT));
    }

    /**
     * La commande s'exécute juste après cet évènement : au tick suivant, si aucune case de l'inventaire (armure et
     * seconde main comprises) n'a changé, le délai posé est retiré et le joueur lit pourquoi.
     */
    private void refundIfUnchanged(Player player, String cooldownId) {
        // les mêmes cases, copiées puis suivies : un objet réparé puis échangé contre son jumeau dans le même tick se voit
        ItemStack[] live = player.getInventory().getContents();
        ItemStack[] before = copy(live);
        player.getScheduler().run(plugin, task -> {
            if (Arrays.equals(before, live) && Arrays.equals(before, player.getInventory().getContents())) {
                cooldownManager.clear(player.getUniqueId(), cooldownId);
                String message = plugin.getMessage("delai-non-lance");
                if (!message.isEmpty()) {
                    player.sendMessage(message);
                }
            }
        }, null);
    }

    private static ItemStack[] copy(ItemStack[] contents) {
        ItemStack[] copy = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            copy[i] = contents[i] == null ? null : contents[i].clone();
        }
        return copy;
    }
}
