package org.Cry_Legende.sHCooldowns;

import org.Cry_Legende.sHCooldowns.command.AdminCommand;
import org.Cry_Legende.sHCooldowns.config.ConfigManager;
import org.Cry_Legende.sHCooldowns.listener.PlayerCommandListener;
import org.Cry_Legende.sHCooldowns.manager.CooldownManager;
import org.Cry_Legende.sHCooldowns.placeholder.CooldownPlaceholder;
import org.Cry_Legende.sHCooldowns.util.FormatUtil;
import org.Cry_Legende.socle.Couleurs;
import org.Cry_Legende.socle.FichierConfig;
import org.Cry_Legende.socle.Socle;
import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

public final class SHCooldowns extends JavaPlugin {

    private ConfigManager configManager;
    private CooldownManager cooldownManager;
    private CooldownPlaceholder cooldownPlaceholder;
    private File cooldownsDataFile;
    private volatile YamlConfiguration messages;

    @Override
    public void onEnable() {
        Socle.demarrer(this);
        cooldownsDataFile = new File(getDataFolder(), "cooldowns_data.yml");
        configManager = new ConfigManager(getLogger());
        configManager.apply(readOrBundled("config.yml", ConfigManager.CONTENUS));
        messages = readOrBundled("messages.yml");
        applyMessages();

        // Initialiser les managers
        cooldownManager = new CooldownManager(getLogger());
        cooldownManager.loadCooldowns(cooldownsDataFile); // Charger les cooldowns persistants

        // Purge des cooldowns expirés et écriture de ceux qui ont changé (un arrêt brutal ne perd que les dernières secondes).
        // Réveil toutes les 5 s, travail à l'intervalle de config.yml : un rechargement le prend en compte.
        long[] last = {System.nanoTime()};
        getServer().getAsyncScheduler().runAtFixedRate(this, task -> {
            long now = System.nanoTime();
            long interval = TimeUnit.SECONDS.toNanos(Math.max(5, configManager.getConfig().getLong("sauvegarde-secondes", 60)));
            if (now - last[0] >= interval) {
                last[0] = now;
                cooldownManager.cleanupExpiredCooldowns();
                if (cooldownManager.isDirty()) {
                    cooldownManager.saveCooldowns(cooldownsDataFile, true);
                }
            }
        }, 5, 5, TimeUnit.SECONDS);

        // Enregistrer les listeners
        getServer().getPluginManager().registerEvents(new PlayerCommandListener(this, configManager, cooldownManager), this);

        // Enregistrer les commandes
        AdminCommand admin = new AdminCommand(this);
        Objects.requireNonNull(getCommand("shcooldowns"), "La commande shcooldowns n'est pas enregistrée dans plugin.yml !").setExecutor(admin);
        getCommand("shcooldowns").setTabCompleter(admin);

        // Intégration PlaceholderAPI (optionnelle)
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            cooldownPlaceholder = new CooldownPlaceholder(this, configManager, cooldownManager);
            cooldownPlaceholder.register();
        } else {
            getLogger().warning("PlaceholderAPI absent : %shcooldowns_time_<id>% reste vide.");
        }
    }

    @Override
    public void onDisable() {
        // Sauvegarder les cooldowns actifs
        if (cooldownManager != null) {
            cooldownManager.saveCooldowns(cooldownsDataFile);
        }

        if (cooldownPlaceholder != null) {
            cooldownPlaceholder.unregister();
        }
    }

    /** Au démarrage, un fichier illisible laisse la place à celui du jar, le temps qu'il soit corrigé : sans lui, plus aucun délai. */
    private YamlConfiguration readOrBundled(String name, String... contents) {
        List<String> errors = new ArrayList<>();
        YamlConfiguration read = read(name, errors, contents);
        if (read != null) {
            return read;
        }
        getLogger().severe(errors.getFirst().replace("\n", " illisible, celui du jar est utilisé jusqu'à sa correction (/shcooldowns reload) : "));
        return YamlConfiguration.loadConfiguration(new InputStreamReader(getResource(name), StandardCharsets.UTF_8));
    }

    /** Un fichier du plugin, complété des options nouvelles du jar ; null, et « fichier\nerreur » dans errors, s'il est illisible. */
    private YamlConfiguration read(String name, List<String> errors, String... contents) {
        try {
            return FichierConfig.charger(this, name, contents);
        } catch (IOException | InvalidConfigurationException e) {
            Throwable cause = e instanceof InvalidConfigurationException && e.getCause() instanceof InvalidConfigurationException ? e.getCause() : e;
            errors.add(name + "\n" + cause.getMessage());
            return null;
        }
    }

    /** Unités du temps restant, lues dans messages.yml. */
    private void applyMessages() {
        FormatUtil.setUnits(messages.getString("duree-jours"), messages.getString("duree-heures"),
            messages.getString("duree-minutes"), messages.getString("duree-secondes"));
    }

    /**
     * Relit config.yml et messages.yml. Les deux sont d'abord lus à part : si l'un est illisible, rien ne change.
     * Les cooldowns en cours (cooldowns_data.yml) ne sont pas touchés.
     *
     * @return une entrée « fichier\nerreur » par fichier illisible, vide si tout a été rechargé
     */
    public List<String> reloadAll() {
        List<String> errors = new ArrayList<>();
        YamlConfiguration newConfig = read("config.yml", errors, ConfigManager.CONTENUS);
        YamlConfiguration newMessages = read("messages.yml", errors);
        if (errors.isEmpty()) {
            configManager.apply(newConfig);
            messages = newMessages;
            applyMessages();
        }
        return errors;
    }

    /** Texte de messages.yml, couleurs appliquées et variables remplacées (paires « %nom% », « valeur »). */
    public String getMessage(String key, String... placeholders) {
        String text = messages.getString(key);
        if (text == null) text = key;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            text = text.replace(placeholders[i], placeholders[i + 1]);
        }
        return Couleurs.codes(text);
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public CooldownManager getCooldownManager() {
        return cooldownManager;
    }
}
