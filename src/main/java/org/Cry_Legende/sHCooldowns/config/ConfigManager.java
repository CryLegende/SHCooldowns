package org.Cry_Legende.sHCooldowns.config;

import org.Cry_Legende.sHCooldowns.FichierConfig;
import org.Cry_Legende.sHCooldowns.SHCooldowns;
import org.Cry_Legende.sHCooldowns.util.TimeUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Lecture de config.yml. Tout ce que lisent les fils de jeu (alias, règles, textes) est remplacé d'un coup à chaque
 * lecture : un rechargement pendant qu'une commande est traitée ne la fait jamais passer à travers une
 * configuration à moitié reconstruite.
 */
public class ConfigManager {

    // Sections dont les clés sont des entrées de l'utilisateur : les exemples du jar n'y sont jamais ajoutés
    private static final String[] CONTENUS = {"cooldowns", "aliases"};

    private final SHCooldowns plugin;
    private volatile FileConfiguration config;

    private volatile String cooldownMessage;
    private volatile String noPermissionMessage;
    private volatile String placeholderReadyMessage;
    private volatile Regles regles = Regles.VIDE;

    public ConfigManager(SHCooldowns plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    /** Lecture au démarrage : un fichier illisible est signalé et la configuration reste vide. */
    public void loadConfig() {
        YamlConfiguration yaml;
        try {
            yaml = FichierConfig.charger(plugin, "config.yml", CONTENUS);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "config.yml illisible : " + raison(e));
            yaml = new YamlConfiguration();
        }
        apply(yaml);
    }

    /**
     * Relit config.yml sans rien changer tant qu'il est illisible.
     *
     * @return null si tout est rechargé, sinon « config.yml\nerreur »
     */
    public String reload() {
        YamlConfiguration yaml;
        try {
            yaml = FichierConfig.charger(plugin, "config.yml", CONTENUS);
        } catch (IOException | InvalidConfigurationException e) {
            String reason = raison(e).strip();
            int newline = reason.indexOf('\n');
            return "config.yml\n" + (newline < 0 ? reason : reason.substring(0, newline));
        }
        apply(yaml);
        return null;
    }

    /** Message de l'erreur de lecture, sans le nom du fichier ajouté par FichierConfig. */
    public static String raison(Exception e) {
        Throwable cause = e instanceof InvalidConfigurationException && e.getCause() instanceof InvalidConfigurationException
            ? e.getCause() : e;
        return String.valueOf(cause.getMessage());
    }

    /** config.yml tel qu'il a été chargé (valeurs du jar pour les options absentes). */
    public FileConfiguration getConfig() {
        return config;
    }

    private void apply(FileConfiguration config) {
        Logger log = plugin.getLogger();
        Regles nouvelles = lire(config, log);
        this.config = config;
        this.cooldownMessage = texte(config, "cooldown_message", "&cVous devez attendre %time% avant d'utiliser cette commande à nouveau.");
        this.noPermissionMessage = texte(config, "no_permission_message", "&cVous n'avez pas la permission d'utiliser cette commande.");
        this.placeholderReadyMessage = texte(config, "placeholder_ready_message", "Prêt");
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

    /** Texte de config.yml (valeur du jar si l'option manque) ; {@code secours} seulement si le fichier était illisible. */
    private static String texte(FileConfiguration config, String cle, String secours) {
        String valeur = config.getString(cle);
        return valeur != null ? valeur : secours;
    }

    /** Alias et règles de la lecture en cours : un instantané qui ne change plus. */
    public Regles regles() {
        return regles;
    }

    /** Remplacement de la commande tapée par son alias, ou null. Voir {@link Regles#resoudreAlias(String)}. */
    public String resolveAlias(String commandLine) {
        return regles.resoudreAlias(commandLine);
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
