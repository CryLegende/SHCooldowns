package org.Cry_Legende.sHCooldowns.util;

import java.util.concurrent.TimeUnit;

public class FormatUtil {

    // Unités du temps restant (messages.yml : duree-jours, duree-heures, duree-minutes, duree-secondes)
    private static volatile String[] units = {"j", "h", "m", "s"};

    /** Unités affichées par {@link #formatDuration(long)} ; une unité nulle garde la précédente. */
    public static void setUnits(String days, String hours, String minutes, String seconds) {
        String[] current = units;
        units = new String[]{
            days != null ? days : current[0],
            hours != null ? hours : current[1],
            minutes != null ? minutes : current[2],
            seconds != null ? seconds : current[3]};
    }

    /**
     * Formate une durée en millisecondes en une chaîne lisible (ex: "1h 30m 5s").
     *
     * @param millis Durée en millisecondes.
     * @return Chaîne formatée.
     */
    public static String formatDuration(long millis) {
        String[] unit = units;
        if (millis < 0) {
            return "0" + unit[3]; // Ou une autre indication d'erreur/temps invalide
        }

        long days = TimeUnit.MILLISECONDS.toDays(millis);
        millis -= TimeUnit.DAYS.toMillis(days);
        long hours = TimeUnit.MILLISECONDS.toHours(millis);
        millis -= TimeUnit.HOURS.toMillis(hours);
        long minutes = TimeUnit.MILLISECONDS.toMinutes(millis);
        millis -= TimeUnit.MINUTES.toMillis(minutes);
        long seconds = TimeUnit.MILLISECONDS.toSeconds(millis);

        StringBuilder sb = new StringBuilder();
        if (days > 0) {
            sb.append(days).append(unit[0]).append(" ");
        }
        if (hours > 0) {
            sb.append(hours).append(unit[1]).append(" ");
        }
        if (minutes > 0) {
            sb.append(minutes).append(unit[2]).append(" ");
        }
        if (seconds > 0 || sb.length() == 0) { // Affiche les secondes si c'est la seule unité ou si le reste est 0
            sb.append(seconds).append(unit[3]);
        }

        // Supprimer l'espace final s'il y en a un
        return sb.toString().trim();
    }

    /**
     * Remplace les codes couleurs Bukkit (&) par le caractère de section (§).
     */
    public static String colorize(String message) {
        if (message == null) return null;
        return message.replace('&', '§');
    }
}
