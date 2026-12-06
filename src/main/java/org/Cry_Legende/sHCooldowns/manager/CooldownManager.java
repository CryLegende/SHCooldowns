package org.Cry_Legende.sHCooldowns.manager;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Cooldowns en cours, en mémoire, lus et écrits par tous les fils (commandes des joueurs, placeholders, fil
 * d'enregistrement). Chaque opération sur un joueur est atomique.
 */
public class CooldownManager {

    private final Logger log;
    // Stocke les cooldowns actifs : UUID Joueur -> Map<Cooldown ID, Timestamp Fin Cooldown>
    private final Map<UUID, Map<String, Long>> activeCooldowns = new ConcurrentHashMap<>();
    // Un cooldown posé, fusionné ou retiré depuis la dernière écriture de cooldowns_data.yml
    private volatile boolean dirty;
    // Mode réseau : prévenu de chaque cooldown posé pour l'écrire en base. Nul sur un serveur seul.
    private volatile Sink sink;

    /** Reçoit chaque cooldown posé (mode réseau). Ne doit jamais bloquer : appelé depuis le fil qui traite la commande. */
    public interface Sink {
        void onSet(UUID playerUUID, String cooldownId, long expiryTime);

        /** Un cooldown (ou tous si cooldownId est nul) a été retiré par un administrateur. */
        default void onClear(UUID playerUUID, String cooldownId) {
        }
    }

    public CooldownManager(Logger log) {
        this.log = log;
    }

    public void setSink(Sink sink) {
        this.sink = sink;
    }

    /**
     * Ajoute des cooldowns venus d'un autre serveur : pour chaque identifiant, l'échéance la plus tardive est gardée.
     *
     * @param cooldowns identifiant -> échéance
     */
    public void merge(UUID playerUUID, Map<String, Long> cooldowns) {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> entry : cooldowns.entrySet()) {
            if (entry.getValue() <= now) continue;
            String idLower = entry.getKey().toLowerCase(Locale.ROOT);
            activeCooldowns.compute(playerUUID, (k, map) -> {
                if (map == null) map = new ConcurrentHashMap<>();
                map.merge(idLower, entry.getValue(), Math::max);
                return map;
            });
            dirty = true;
        }
    }

    /**
     * Pose le cooldown d'un groupe si le joueur n'en a pas déjà un en cours, en une seule opération : deux
     * commandes du même joueur traitées en même temps ne peuvent pas passer toutes les deux.
     *
     * @param cooldownId     identifiant du groupe (ex: "repair", "repair_all")
     * @param durationMillis durée du cooldown en millisecondes
     * @return 0 si le cooldown vient d'être posé (la commande peut passer), sinon le temps restant en millisecondes
     */
    public long tryAcquire(UUID playerUUID, String cooldownId, long durationMillis) {
        String idLower = cooldownId.toLowerCase(Locale.ROOT);
        long[] remaining = {0L};
        long[] expiry = {0L};
        activeCooldowns.compute(playerUUID, (k, map) -> {
            long now = System.currentTimeMillis();
            if (map == null) map = new ConcurrentHashMap<>();
            Long current = map.get(idLower);
            if (current != null && current > now) {
                remaining[0] = current - now;
            } else if (durationMillis > 0) {
                expiry[0] = now + durationMillis;
                map.put(idLower, expiry[0]);
            }
            return map.isEmpty() ? null : map;
        });
        if (remaining[0] > 0 || expiry[0] == 0L) {
            return remaining[0];
        }
        dirty = true;
        Sink network = sink;
        if (network != null) network.onSet(playerUUID, idLower, expiry[0]);
        return 0L;
    }

    /**
     * Applique un cooldown à un joueur pour un groupe de commandes, qu'il en ait déjà un ou non.
     *
     * @param playerUUID     UUID du joueur.
     * @param cooldownId     L'identifiant unique du groupe de cooldown (ex: "repair", "repair_all").
     * @param durationMillis Durée du cooldown en millisecondes.
     */
    public void setCooldown(UUID playerUUID, String cooldownId, long durationMillis) {
        if (durationMillis <= 0) return; // Ne pas mettre de cooldown négatif ou nul

        long expiryTime = System.currentTimeMillis() + durationMillis;
        String idLower = cooldownId.toLowerCase(Locale.ROOT); // Utiliser ID en minuscule comme clé

        // Atomique par joueur : une purge concurrente (placeholder asynchrone) ne peut pas jeter la map qu'on remplit
        activeCooldowns.compute(playerUUID, (k, map) -> {
            if (map == null) map = new ConcurrentHashMap<>();
            map.put(idLower, expiryTime);
            return map;
        });
        dirty = true;

        Sink network = sink;
        if (network != null) network.onSet(playerUUID, idLower, expiryTime);
    }

    /** Cooldowns actifs d'un joueur (id -> échéance), triés par id. */
    public Map<String, Long> getActive(UUID playerUUID) {
        Map<String, Long> active = new TreeMap<>();
        Map<String, Long> playerCooldowns = activeCooldowns.get(playerUUID);
        if (playerCooldowns != null) {
            long now = System.currentTimeMillis();
            playerCooldowns.forEach((id, expiry) -> {
                if (expiry > now) {
                    active.put(id, expiry);
                }
            });
        }
        return active;
    }

    /**
     * Retire le cooldown d'un groupe (ou tous ceux du joueur si cooldownId est nul), en mémoire et, en mode réseau,
     * en base.
     *
     * @return le nombre de cooldowns actifs retirés
     */
    public int clear(UUID playerUUID, String cooldownId) {
        String idLower = cooldownId == null ? null : cooldownId.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        int[] removed = {0};
        activeCooldowns.computeIfPresent(playerUUID, (k, map) -> {
            if (idLower == null) {
                removed[0] = (int) map.values().stream().filter(expiry -> expiry > now).count();
                return null;
            }
            Long expiry = map.remove(idLower);
            if (expiry != null && expiry > now) {
                removed[0]++;
            }
            return map.isEmpty() ? null : map;
        });
        dirty = true;
        Sink network = sink;
        if (network != null) network.onClear(playerUUID, idLower);
        return removed[0];
    }

    /**
     * Obtient le temps de cooldown restant pour un joueur et un groupe de commandes.
     *
     * @param playerUUID UUID du joueur.
     * @param cooldownId L'identifiant unique du groupe de cooldown.
     * @return Le temps restant en millisecondes, ou 0 si pas en cooldown ou expiré.
     */
    public long getRemainingCooldown(UUID playerUUID, String cooldownId) {
        String idLower = cooldownId.toLowerCase(Locale.ROOT);
        Map<String, Long> playerCooldowns = activeCooldowns.get(playerUUID);

        if (playerCooldowns != null) {
            Long expiryTime = playerCooldowns.get(idLower);
            if (expiryTime != null) {
                long remaining = expiryTime - System.currentTimeMillis();
                if (remaining <= 0) {
                    // Cooldown expiré, le nettoyer
                    removeCooldown(playerUUID, idLower, expiryTime);
                    return 0;
                }
                return remaining;
            }
        }
        return 0; // Pas de cooldown trouvé
    }

    /**
     * Supprime un cooldown spécifique pour un joueur (utilisé quand le temps est écoulé).
     * Seulement si l'échéance est toujours celle qu'on a lue : un cooldown reposé entre-temps est conservé.
     */
    private void removeCooldown(UUID playerUUID, String idLower, long expiry) {
        activeCooldowns.computeIfPresent(playerUUID, (k, map) -> {
            map.remove(idLower, expiry);
            // Si le joueur n'a plus aucun cooldown, on supprime son entrée de la map principale
            return map.isEmpty() ? null : map;
        });
    }

    // Purge des cooldowns expirés : les joueurs hors ligne ne repassent jamais par getRemainingCooldown
    public void cleanupExpiredCooldowns() {
        long now = System.currentTimeMillis();
        for (UUID uuid : activeCooldowns.keySet()) {
            activeCooldowns.computeIfPresent(uuid, (k, map) -> {
                map.values().removeIf(expiry -> expiry <= now);
                return map.isEmpty() ? null : map;
            });
        }
    }

    /** Vrai si des cooldowns ont changé depuis la dernière écriture du fichier. */
    public boolean isDirty() {
        return dirty;
    }

    /**
     * Sauvegarde les cooldowns actifs dans un fichier.
     *
     * @param dataFile Le fichier où sauvegarder les données.
     */
    public synchronized void saveCooldowns(File dataFile) {
        saveCooldowns(dataFile, false);
    }

    /**
     * Écrit les cooldowns encore actifs, d'un coup : le fichier est écrit à côté puis remplacé, donc un arrêt brutal
     * pendant l'écriture laisse l'ancien fichier intact.
     *
     * @param quiet pas de message en console (sauvegarde périodique)
     */
    public synchronized void saveCooldowns(File dataFile, boolean quiet) {
        dirty = false;
        YamlConfiguration cooldownsConfig = new YamlConfiguration();
        int savedCount = 0;
        long currentTime = System.currentTimeMillis();

        for (Map.Entry<UUID, Map<String, Long>> playerEntry : activeCooldowns.entrySet()) {
            String player = playerEntry.getKey().toString();
            for (Map.Entry<String, Long> cooldownEntry : playerEntry.getValue().entrySet()) {
                // On ne sauvegarde que les cooldowns qui ne sont pas encore expirés
                if (cooldownEntry.getValue() > currentTime) {
                    cooldownsConfig.set(player + "." + cooldownEntry.getKey(), cooldownEntry.getValue());
                    savedCount++;
                }
            }
        }

        try {
            if (savedCount == 0) {
                // plus rien d'actif : pas de fichier
                Files.deleteIfExists(dataFile.toPath());
                if (!quiet) log.info("Aucun cooldown actif à sauvegarder.");
                return;
            }
            ecrire(dataFile.toPath(), cooldownsConfig.saveToString());
            if (!quiet) log.info("Sauvegardé " + savedCount + " cooldown(s) actif(s) dans " + dataFile.getName());
        } catch (IOException e) {
            dirty = true;
            log.log(Level.SEVERE, "Impossible de sauvegarder les cooldowns dans " + dataFile.getName(), e);
        }
    }

    private static void ecrire(Path cible, String texte) throws IOException {
        Path temporaire = cible.resolveSibling(cible.getFileName() + ".tmp");
        Files.writeString(temporaire, texte, StandardCharsets.UTF_8);
        try {
            Files.move(temporaire, cible, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporaire, cible, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Charge les cooldowns depuis un fichier.
     *
     * @param dataFile Le fichier depuis lequel charger les données.
     */
    public void loadCooldowns(File dataFile) {
        if (!dataFile.exists()) {
            log.info("Aucun fichier de données de cooldowns (" + dataFile.getName() + ") trouvé, aucun cooldown chargé.");
            return;
        }

        YamlConfiguration cooldownsConfig = YamlConfiguration.loadConfiguration(dataFile);
        int loadedCount = 0;
        int expiredCount = 0;
        long currentTime = System.currentTimeMillis();

        for (String playerUUIDString : cooldownsConfig.getKeys(false)) {
            UUID playerUUID;
            try {
                playerUUID = UUID.fromString(playerUUIDString);
            } catch (IllegalArgumentException e) {
                log.warning("UUID invalide '" + playerUUIDString + "' trouvé dans " + dataFile.getName() + ". Entrée ignorée.");
                continue;
            }
            ConfigurationSection section = cooldownsConfig.getConfigurationSection(playerUUIDString);
            if (section == null) {
                log.warning("Structure invalide pour l'UUID '" + playerUUIDString + "' dans " + dataFile.getName() + ". Entrée ignorée.");
                continue;
            }
            Map<String, Long> playerLoadedCooldowns = new ConcurrentHashMap<>();
            for (String cooldownId : section.getKeys(false)) {
                long expiryTime = section.getLong(cooldownId);
                if (expiryTime > currentTime) { // Ne charge que les cooldowns encore valides
                    playerLoadedCooldowns.put(cooldownId.toLowerCase(Locale.ROOT), expiryTime);
                    loadedCount++;
                } else {
                    expiredCount++;
                }
            }
            if (!playerLoadedCooldowns.isEmpty()) {
                activeCooldowns.put(playerUUID, playerLoadedCooldowns);
            }
        }
        if (loadedCount > 0) {
            log.info("Chargé " + loadedCount + " cooldown(s) depuis " + dataFile.getName() + ".");
        }
        if (expiredCount > 0) {
            log.info(expiredCount + " cooldown(s) expiré(s) n'ont pas été rechargés depuis " + dataFile.getName() + ".");
        }
        if (loadedCount == 0 && expiredCount == 0) {
            log.info("Le fichier de données de cooldowns (" + dataFile.getName() + ") était vide ou ne contenait que des données expirées.");
        }
    }
}
