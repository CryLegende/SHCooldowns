package org.Cry_Legende.sHCooldowns.config;

import org.Cry_Legende.sHCooldowns.util.FormatUtil;
import org.Cry_Legende.sHCooldowns.util.TimeUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Lecture de config.yml. Tout ce que lisent les fils de jeu (alias, règles, textes) est remplacé d'un coup à chaque
 * lecture : un rechargement pendant qu'une commande est traitée ne la fait jamais passer à travers une
 * configuration à moitié reconstruite.
 */
public class ConfigManager {

    /** Sections dont les clés sont des entrées de l'utilisateur : les exemples du jar n'y sont jamais ajoutés. */
    public static final String[] CONTENUS = {"cooldowns", "aliases"};

    private final Logger log;
    private volatile FileConfiguration config;

    private volatile String cooldownMessage;
    private volatile String noPermissionMessage;
    private volatile String placeholderReadyMessage;
    private volatile Regles regles = Regles.VIDE;

    public ConfigManager(Logger log) {
        this.log = log;
    }

    /** config.yml tel qu'il a été chargé (valeurs du jar pour les options absentes). */
    public FileConfiguration getConfig() {
        return config;
    }

    public void apply(FileConfiguration config) {
        Regles nouvelles = lire(config, log);
        this.config = config;
        this.cooldownMessage = config.getString("cooldown_message");
        this.noPermissionMessage = config.getString("no_permission_message");
        this.placeholderReadyMessage = config.getString("placeholder_ready_message");
        this.regles = nouvelles;
        log.info("Configuration chargée. " + nouvelles.groupes().size() + " groupe(s) de cooldowns et " + nouvelles.nombreAlias() + " alias chargés.");
    }

    /** Lit les sections cooldowns et aliases et en fait des règles indexées. */
    static Regles lire(FileConfiguration config, Logger log) {
        // Une entrée avant tri : le rang final dépend de toutes les autres
        record Brouillon(String groupe, String permission, long millis, List<String> motifs, boolean siChange) {
        }
        List<Brouillon> brouillons = new ArrayList<>();

        ConfigurationSection cooldownsSection = config.getConfigurationSection("cooldowns");
        if (cooldownsSection != null) {
            for (String groupId : cooldownsSection.getKeys(false)) {
                ConfigurationSection groupSection = cooldownsSection.getConfigurationSection(groupId);
                if (groupSection == null) continue;

                for (String entryKey : groupSection.getKeys(false)) { // ex: "default", "vip"
                    ConfigurationSection entrySection = groupSection.getConfigurationSection(entryKey);
                    if (entrySection == null) continue;

                    String cooldownString = entrySection.getString("cooldown");
                    long cooldownMillis = TimeUtil.parseTime(cooldownString);
                    if (cooldownMillis <= 0) {
                        log.warning("Cooldown invalide ou nul pour '" + groupId + "." + entryKey + "' : '" + cooldownString + "'. Cette entrée sera ignorée.");
                        continue;
                    }
                    if (!TimeUtil.isWhole(cooldownString)) {
                        log.warning("Durée mal écrite pour '" + groupId + "." + entryKey + "' : '" + cooldownString + "' vaut "
                            + FormatUtil.formatDuration(cooldownMillis) + ". L'écrire en nombres entiers avec leur unité, par exemple 1h30m.");
                    }

                    // Sans permission écrite, un palier autre que « default » prend shcooldowns.<groupe>.<palier>
                    String permission = null;
                    if (!entryKey.equalsIgnoreCase("default")) {
                        permission = entrySection.getString("permission", "shcooldowns." + groupId + "." + entryKey);
                    }

                    List<String> sharedCommands = entrySection.getStringList("shared_commands");
                    if (sharedCommands.isEmpty()) {
                        log.warning("Aucune 'shared_commands' définie pour '" + groupId + "." + entryKey + "'. Cette entrée sera ignorée.");
                        continue;
                    }

                    // Nettoyer et normaliser les commandes partagées : minuscules, « / » au début sauf pour « * » seul
                    List<String> motifs = new ArrayList<>();
                    for (String cmd : sharedCommands) {
                        String motif = cmd.trim().toLowerCase(Locale.ROOT);
                        if (motif.isEmpty()) continue;
                        motifs.add(!motif.startsWith("/") && !motif.equals("*") ? "/" + motif : motif);
                    }
                    if (motifs.isEmpty()) {
                        log.warning("Après normalisation, aucune 'shared_commands' valide pour '" + groupId + "." + entryKey + "'. Cette entrée sera ignorée.");
                        continue;
                    }
                    brouillons.add(new Brouillon(groupId, permission, cooldownMillis, motifs,
                        groupSection.getBoolean("only_if_inventory_changes")));
                }
            }
        } else {
            log.warning("Section 'cooldowns' non trouvée ou vide dans config.yml.");
        }

        // Ordre de choix : les paliers à permission d'abord, puis la durée la plus courte, puis l'ordre du fichier
        brouillons.sort(Comparator
            .comparing((Brouillon b) -> b.permission() == null)
            .thenComparingLong(Brouillon::millis));
        List<CooldownEntry> regles = new ArrayList<>(brouillons.size());
        for (int rang = 0; rang < brouillons.size(); rang++) {
            Brouillon b = brouillons.get(rang);
            regles.add(new CooldownEntry(b.groupe(), b.permission(), b.millis(), b.motifs(), b.siChange(), rang));
        }

        Map<String, String> aliasSimples = new LinkedHashMap<>();
        Map<String, String> aliasJokers = new LinkedHashMap<>();
        Map<String, String> sauf = new LinkedHashMap<>();
        ConfigurationSection aliasesSection = config.getConfigurationSection("aliases");
        if (aliasesSection != null) {
            for (String alias : aliasesSection.getKeys(false)) {
                // « '/tp': '/tpa' », ou une section : cible et sauf-permission
                ConfigurationSection detail = aliasesSection.getConfigurationSection(alias);
                String cible = detail == null ? aliasesSection.getString(alias) : detail.getString("cible");
                if (cible == null || cible.isEmpty()) {
                    log.warning("Alias invalide ou cible vide pour '" + alias + "'. Ignoré.");
                    continue;
                }
                String cle = alias.trim().toLowerCase(Locale.ROOT);
                if (!cle.startsWith("/") && !cle.equals("*")) {
                    cle = "/" + cle;
                }
                // La casse de la cible est gardée : un nom de menu ou de warp la demande parfois
                String destination = cible.trim();
                if (!destination.startsWith("/")) {
                    destination = "/" + destination;
                }
                (cle.contains("*") ? aliasJokers : aliasSimples).put(cle, destination);
                String garde = detail == null ? "" : detail.getString("sauf-permission", "").trim();
                if (!garde.isEmpty() && cle.contains("*")) {
                    log.warning("Alias '" + alias + "' : sauf-permission ne vaut pas avec « * », il s'applique à tous.");
                } else if (!garde.isEmpty()) {
                    sauf.put(cle, garde);
                }
            }
        } else {
            log.warning("Section 'aliases' non trouvée ou vide dans config.yml.");
        }
        // Jokers : le préfixe le plus long d'abord
        List<String[]> jokers = new ArrayList<>();
        aliasJokers.forEach((cle, destination) -> jokers.add(new String[]{cle, destination}));
        jokers.sort((a, b) -> Integer.compare(b[0].indexOf('*'), a[0].indexOf('*')));
        return new Regles(aliasSimples, sauf, jokers, regles);
    }

    /** Alias et règles de la lecture en cours : un instantané qui ne change plus. */
    public Regles regles() {
        return regles;
    }

    /** Identifiants des groupes de cooldown, en minuscules. */
    public java.util.Set<String> getGroupIds() {
        return regles.groupes();
    }

    public int getGroupCount() {
        return regles.groupes().size();
    }

    public int getAliasCount() {
        return regles.nombreAlias();
    }

    public String getCooldownMessage() {
        return cooldownMessage;
    }

    public String getNoPermissionMessage() {
        return noPermissionMessage;
    }

    public String getPlaceholderReadyMessage() {
        return placeholderReadyMessage;
    }
}
