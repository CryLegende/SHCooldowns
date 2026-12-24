package org.Cry_Legende.sHCooldowns.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Alias et règles de cooldown de config.yml, indexés une fois à la lecture du fichier. L'objet ne change plus
 * ensuite : un rechargement en construit un autre et le remplace d'un coup, donc un fil qui traite une commande
 * voit toujours une configuration complète, jamais un état à moitié reconstruit.
 *
 * <p>Les recherches ne parcourent pas la liste des alias ni des règles : elles testent les débuts de la commande
 * tapée qui se terminent sur un espace (au plus quelques-uns), chacun dans une table de hachage.</p>
 */
public final class Regles {

    public static final Regles VIDE = new Regles(Map.of(), Map.of(), List.of(), List.of());

    private static final CooldownEntry[] AUCUNE = new CooldownEntry[0];
    private static final Pattern ESPACES = Pattern.compile(" +");

    /**
     * Alias à joker : « /pw * » (espace avant l'étoile) vise /pw et /pw suivi d'arguments, jamais /pweather ;
     * « /yy* » (étoile collée) vise toute commande qui commence par /yy.
     *
     * @param prefixe texte avant l'étoile, sans espace final
     * @param mot     le préfixe doit finir la commande ou être suivi d'un espace
     */
    private record Joker(String prefixe, String cible, boolean mot) {
    }

    private final Map<String, String> alias;
    /** Alias « ! » : la commande entière, sans argument. */
    private final Map<String, String> aliasSeuls;
    /** Clé d'un alias (avec son « ! ») → la permission qui garde la vraie commande. */
    private final Map<String, String> sauf;
    private final int espacesAlias;
    private final int longueurAlias;
    private final Joker[] jokers;
    private final int nombreAlias;

    private final Map<String, CooldownEntry[]> exactes = new HashMap<>();
    private final Map<String, CooldownEntry[]> prefixes = new HashMap<>();
    private final int longueurExacte;
    private final int espacesPrefixes;
    private final int longueurPrefixe;
    private final Set<String> groupes;

    /**
     * @param aliasSimples clé (minuscules, avec « / ») → cible, sans joker
     * @param sauf         clé d'un alias simple → permission de ceux pour qui il ne vaut pas
     * @param jokers       paires {clé normalisée contenant « * », cible}, du préfixe le plus long au plus court
     * @param regles       règles dans l'ordre de choix (paliers à permission d'abord, puis durée croissante)
     */
    Regles(Map<String, String> aliasSimples, Map<String, String> sauf, List<String[]> jokers, List<CooldownEntry> regles) {
        this.sauf = Map.copyOf(sauf);
        // « /is invite ! » : seulement la commande tapée sans rien derrière ; « /is invite Bob » n'est pas touchée
        Map<String, String> sansSuite = new LinkedHashMap<>();
        Map<String, String> avecSuite = new LinkedHashMap<>();
        aliasSimples.forEach((cle, cible) -> {
            if (cle.endsWith(" !")) {
                sansSuite.put(cle.substring(0, cle.length() - 2).trim(), cible);
            } else {
                avecSuite.put(cle, cible);
            }
        });
        this.aliasSeuls = Map.copyOf(sansSuite);
        this.alias = Map.copyOf(avecSuite);
        int espaces = 0;
        int longueur = 0;
        for (String cle : alias.keySet()) {
            espaces = Math.max(espaces, compterEspaces(cle));
            longueur = Math.max(longueur, cle.length());
        }
        this.espacesAlias = espaces;
        this.longueurAlias = longueur;

        List<Joker> liste = new ArrayList<>();
        for (String[] paire : jokers) {
            String cle = paire[0];
            int etoile = cle.indexOf('*');
            liste.add(new Joker(cle.substring(0, etoile).trim(), paire[1], etoile > 0 && cle.charAt(etoile - 1) == ' '));
        }
        this.jokers = liste.toArray(new Joker[0]);
        this.nombreAlias = alias.size() + aliasSeuls.size() + this.jokers.length;

        Map<String, List<CooldownEntry>> exactesBrut = new LinkedHashMap<>();
        Map<String, List<CooldownEntry>> prefixesBrut = new LinkedHashMap<>();
        Set<String> ids = new TreeSet<>();
        for (CooldownEntry regle : regles) {
            ids.add(regle.getIdLower());
            for (String motif : regle.getSharedCommandPatterns()) {
                if (motif.endsWith(" *")) {
                    prefixesBrut.computeIfAbsent(motif.substring(0, motif.length() - 2), k -> new ArrayList<>()).add(regle);
                } else {
                    exactesBrut.computeIfAbsent(motif, k -> new ArrayList<>()).add(regle);
                }
            }
        }
        int longueurExactes = 0;
        for (Map.Entry<String, List<CooldownEntry>> e : exactesBrut.entrySet()) {
            exactes.put(e.getKey(), e.getValue().toArray(AUCUNE));
            longueurExactes = Math.max(longueurExactes, e.getKey().length());
        }
        int espacesP = 0;
        int longueurP = 0;
        for (Map.Entry<String, List<CooldownEntry>> e : prefixesBrut.entrySet()) {
            prefixes.put(e.getKey(), e.getValue().toArray(AUCUNE));
            espacesP = Math.max(espacesP, compterEspaces(e.getKey()));
            longueurP = Math.max(longueurP, e.getKey().length());
        }
        this.longueurExacte = longueurExactes;
        this.espacesPrefixes = espacesP;
        this.longueurPrefixe = longueurP;
        this.groupes = java.util.Collections.unmodifiableSet(ids);
    }

    /** Identifiants des groupes de cooldown, en minuscules, triés. */
    public Set<String> groupes() {
        return groupes;
    }

    /** Alias chargés, jokers compris. */
    public int nombreAlias() {
        return nombreAlias;
    }

    /**
     * Commande remplacée par son alias, ou null s'il n'y en a pas. Un alias sans joker garde les arguments tapés,
     * avec leur casse ; le plus long alias qui correspond gagne. Un alias à joker donne sa cible telle quelle. Un alias écrit
     * avec « ! » à la fin passe avant les autres, et ne vaut que pour la commande tapée seule, sans argument.
     *
     * @param ligne      commande tapée, avec son « / » (ex. « /Mp Cry Bonjour »)
     * @param permission dit si le joueur a cette permission : un alias « sauf-permission » ne vaut pas pour lui
     */
    public String resoudreAlias(String ligne, Predicate<String> permission) {
        if (nombreAlias == 0) {
            return null;
        }
        String tape = ligne.trim();
        String bas = tape.toLowerCase(Locale.ROOT);
        String seule = aliasSeuls.get(bas);
        if (seule != null && vaut(bas + " !", permission)) {
            return seule;
        }
        String cible = null;
        int espacesTrouves = 0;
        if (!alias.isEmpty()) {
            int fin = bas.indexOf(' ');
            for (int espaces = 0; espaces <= espacesAlias; espaces++) {
                int bout = fin < 0 ? bas.length() : fin;
                if (bout > longueurAlias) {
                    break;
                }
                String cle = bout == bas.length() ? bas : bas.substring(0, bout);
                String trouve = alias.get(cle);
                if (trouve != null && vaut(cle, permission)) {
                    cible = trouve;
                    espacesTrouves = espaces;
                }
                if (fin < 0) {
                    break;
                }
                fin = bas.indexOf(' ', fin + 1);
            }
        }
        if (cible != null) {
            int debutArguments = indexEspace(tape, espacesTrouves + 1);
            return debutArguments < 0 ? cible : cible + tape.substring(debutArguments);
        }
        for (Joker joker : jokers) {
            String prefixe = joker.prefixe();
            if (!bas.startsWith(prefixe)) {
                continue;
            }
            if (joker.mot() && bas.length() > prefixe.length() && bas.charAt(prefixe.length()) != ' ') {
                continue;
            }
            return joker.cible();
        }
        return null;
    }

    /** L'alias d'un joueur qui n'a aucune permission particulière. */
    public String resoudreAlias(String ligne) {
        return resoudreAlias(ligne, permission -> false);
    }

    private boolean vaut(String cle, Predicate<String> permission) {
        String garde = sauf.isEmpty() ? null : sauf.get(cle);
        return garde == null || !permission.test(garde);
    }

    /**
     * Règles dont un motif correspond à la commande, dans l'ordre de choix : d'abord la commande entière et « /fix * » (/fix seul ou
     * suivi d'arguments), puis les motifs plus larges, « /fix » pour /fix hand. « /essentials:fix » compte comme « /fix ». Tableau
     * partagé : à ne pas modifier.
     *
     * @param ligne commande finale (après alias), avec son « / »
     */
    public CooldownEntry[] reglesPour(String ligne) {
        if (exactes.isEmpty() && prefixes.isEmpty()) {
            return AUCUNE;
        }
        String bas = ligne.trim().toLowerCase(Locale.ROOT);
        if (bas.isEmpty() || bas.charAt(0) != '/') {
            bas = "/" + bas;
        }
        if (bas.contains("  ")) {
            bas = ESPACES.matcher(bas).replaceAll(" ");
        }
        CooldownEntry[] trouvees = chercher(bas);
        int deuxPoints = bas.indexOf(':');
        int espace = bas.indexOf(' ');
        if (deuxPoints > 0 && (espace < 0 || deuxPoints < espace)) {
            trouvees = ajouter(trouvees, chercher("/" + bas.substring(deuxPoints + 1)));
        }
        return trouvees;
    }

    private CooldownEntry[] chercher(String bas) {
        CooldownEntry[] trouvees = AUCUNE;
        if (bas.length() <= longueurExacte) {
            trouvees = exactes.getOrDefault(bas, AUCUNE);
        }
        if (!prefixes.isEmpty()) {
            int fin = bas.indexOf(' ');
            for (int espaces = 0; espaces <= espacesPrefixes; espaces++) {
                int bout = fin < 0 ? bas.length() : fin;
                if (bout > longueurPrefixe) {
                    break;
                }
                CooldownEntry[] bloc = prefixes.get(bout == bas.length() ? bas : bas.substring(0, bout));
                if (bloc != null) {
                    trouvees = trouvees.length == 0 ? bloc : fusionner(trouvees, bloc);
                }
                if (fin < 0) {
                    break;
                }
                fin = bas.indexOf(' ', fin + 1);
            }
        }
        // du plus précis au plus large : « /warp box » avant « /warp » pour /warp box 2
        for (int fin = bas.lastIndexOf(' ', longueurExacte); fin > 0; fin = bas.lastIndexOf(' ', fin - 1)) {
            trouvees = ajouter(trouvees, exactes.getOrDefault(bas.substring(0, fin), AUCUNE));
        }
        return trouvees;
    }

    /** Les règles de a, puis celles de b qui n'y sont pas. */
    private static CooldownEntry[] ajouter(CooldownEntry[] a, CooldownEntry[] b) {
        if (a.length == 0 || b.length == 0) {
            return a.length == 0 ? b : a;
        }
        Set<CooldownEntry> toutes = new LinkedHashSet<>(Arrays.asList(a));
        toutes.addAll(Arrays.asList(b));
        return toutes.toArray(AUCUNE);
    }

    /** Fusionne deux blocs triés par rang, sans doublon. */
    private static CooldownEntry[] fusionner(CooldownEntry[] a, CooldownEntry[] b) {
        List<CooldownEntry> fusion = new ArrayList<>(a.length + b.length);
        int i = 0;
        int j = 0;
        while (i < a.length || j < b.length) {
            CooldownEntry prochain = j >= b.length || (i < a.length && a[i].rank() <= b[j].rank()) ? a[i++] : b[j++];
            if (fusion.isEmpty() || fusion.get(fusion.size() - 1) != prochain) {
                fusion.add(prochain);
            }
        }
        return fusion.toArray(AUCUNE);
    }

    private static int compterEspaces(String texte) {
        int n = 0;
        for (int i = 0; i < texte.length(); i++) {
            if (texte.charAt(i) == ' ') {
                n++;
            }
        }
        return n;
    }

    /** Position du n-ième espace (n ≥ 1), ou -1 s'il n'y en a pas autant. */
    private static int indexEspace(String texte, int n) {
        int index = -1;
        for (int i = 0; i < n; i++) {
            index = texte.indexOf(' ', index + 1);
            if (index < 0) {
                return -1;
            }
        }
        return index;
    }
}
