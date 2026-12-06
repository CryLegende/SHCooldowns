package org.Cry_Legende.sHCooldowns.config;

import java.util.List;
import java.util.Locale;

/**
 * Une règle de cooldown : la durée d'un palier d'un groupe, la permission qui y donne droit et les commandes
 * du groupe. Immuable, partagée entre tous les fils.
 */
public final class CooldownEntry {
    private final String id; // ID unique du groupe (ex: "repair", "repair_all"), casse du fichier
    private final String idLower; // clé des cooldowns en mémoire, en base et dans cooldowns_data.yml
    private final String specificPermission; // Permission pour CETTE entrée (null si c'est la défaut)
    private final String bypassPermission; // shcooldowns.bypass.<id>, construit une fois
    private final long cooldownMillis;
    private final List<String> sharedCommandPatterns; // motifs normalisés (ex: "/repair", "/erepair *")
    private final int rank; // ordre de choix : paliers à permission d'abord, puis durée croissante, puis ordre du fichier

    CooldownEntry(String id, String specificPermission, long cooldownMillis, List<String> sharedCommandPatterns, int rank) {
        this.id = id;
        this.idLower = id.toLowerCase(Locale.ROOT);
        this.specificPermission = specificPermission;
        this.bypassPermission = "shcooldowns.bypass." + id;
        this.cooldownMillis = cooldownMillis;
        this.sharedCommandPatterns = List.copyOf(sharedCommandPatterns);
        this.rank = rank;
    }

    public String getId() {
        return id;
    }

    /** Identifiant en minuscules, tel qu'il est stocké. */
    public String getIdLower() {
        return idLower;
    }

    public String getSpecificPermission() {
        return specificPermission;
    }

    public String getBypassPermission() {
        return bypassPermission;
    }

    public long getCooldownMillis() {
        return cooldownMillis;
    }

    public List<String> getSharedCommandPatterns() {
        return sharedCommandPatterns;
    }

    int rank() {
        return rank;
    }
}
