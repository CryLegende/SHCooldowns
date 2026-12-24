package org.Cry_Legende.sHCooldowns.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReglesTest {

    /** Configuration du serveur de jeu : alias simples, à deux mots, à joker, paliers à permission. */
    private static final String YAML = """
        cooldowns:
          repair:
            default:
              cooldown: 24h
              shared_commands:
                - /fix
            vip:
              cooldown: 12h
              permission: shcooldowns.repairvip
              shared_commands:
                - /fix
                - fix hand
          repair_all:
            default:
              cooldown: 72h
              shared_commands:
                - /fix *
          kittycannon:
            default:
              cooldown: 10s
              shared_commands:
                - /kittycannon
                - /ekittycannon
          egal:
            default:
              cooldown: 10s
              shared_commands:
                - /kittycannon
                - /home *
          casse:
            default:
              cooldown: 5m
              shared_commands:
                - '  /Spawn  '
                - /Warp Spawn
                - '*'
        aliases:
          '/erepair *': '/dm open repair'
          '/efix *': '/dm open Repair'
          '/ci': '/trash'
          '/clear': '/trash'
          '/mp': '/msg'
          '/tell': '/msg'
          '/is c': '/quest'
          '/is chall': '/quest'
          '/is': '/island'
          '/is warps': '/swg'
          '/superiorskyblock2:island manager': '/is'
          '/pw *': '/is warps'
          '/pw': '/is warps'
          '/yy*': '/yyy'
          'bare': 'cible'
          '/vide': ''
        """;

    private static Regles regles;
    private static final Map<String, String> ALIAS_SIMPLES = new LinkedHashMap<>();
    private static final List<String[]> JOKERS = new ArrayList<>();

    @BeforeAll
    static void charger() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(YAML);
        regles = ConfigManager.lire(yaml, Logger.getAnonymousLogger());
        // Mêmes normalisations que la lecture, pour l'oracle
        for (String alias : yaml.getConfigurationSection("aliases").getKeys(false)) {
            String cible = yaml.getString("aliases." + alias);
            if (cible == null || cible.isEmpty()) continue;
            String cle = alias.trim().toLowerCase(Locale.ROOT);
            if (!cle.startsWith("/") && !cle.equals("*")) cle = "/" + cle;
            String dest = cible.trim();
            if (!dest.startsWith("/")) dest = "/" + dest;
            if (cle.contains("*")) JOKERS.add(new String[]{cle, dest}); else ALIAS_SIMPLES.put(cle, dest);
        }
        JOKERS.sort((a, b) -> Integer.compare(b[0].indexOf('*'), a[0].indexOf('*')));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Oracle : le parcours de tous les alias et de toutes les règles, écrit le plus simplement possible.
    // ---------------------------------------------------------------------------------------------------------

    private static String oracleAlias(String ligne) {
        String tape = ligne.trim();
        String bas = tape.toLowerCase(Locale.ROOT);
        List<String> cles = new ArrayList<>(ALIAS_SIMPLES.keySet());
        cles.sort((a, b) -> Integer.compare(b.length(), a.length()));
        for (String alias : cles) {
            if (bas.equals(alias) || bas.startsWith(alias + " ")) {
                return ALIAS_SIMPLES.get(alias) + tape.substring(alias.length());
            }
        }
        for (String[] joker : JOKERS) {
            int etoile = joker[0].indexOf('*');
            String prefixe = joker[0].substring(0, etoile).trim();
            boolean mot = etoile > 0 && joker[0].charAt(etoile - 1) == ' ';
            if (bas.startsWith(prefixe) && (!mot || bas.length() == prefixe.length() || bas.charAt(prefixe.length()) == ' ')) {
                return joker[1];
            }
        }
        return null;
    }

    /** La commande sans son espace de noms, en minuscules, avec des espaces simples. */
    private static String oracleCommande(String ligne) {
        String c = ligne.toLowerCase(Locale.ROOT).trim().replaceAll(" +", " ");
        if (!c.startsWith("/")) c = "/" + c;
        return c.replaceFirst("^/[^ :]+:", "/");
    }

    /** 0 : aucun motif ne vise cette commande ; 2 : la commande entière ou « x * » ; 1 : « x » suivi d'arguments. */
    private static int oracleVise(List<String> motifs, String commande) {
        int vise = 0;
        for (String motif : motifs) {
            boolean joker = motif.endsWith(" *");
            String p = joker ? motif.substring(0, motif.length() - 2) : motif;
            if (commande.equals(p) || joker && commande.startsWith(p + " ")) return 2;
            if (commande.startsWith(p + " ")) vise = 1;
        }
        return vise;
    }

    private static List<CooldownEntry> oracleRegles(String ligne, List<CooldownEntry> toutes) {
        String commande = oracleCommande(ligne);
        List<CooldownEntry> trouvees = new ArrayList<>();
        for (CooldownEntry e : toutes) {
            if (oracleVise(e.getSharedCommandPatterns(), commande) > 0) trouvees.add(e);
        }
        trouvees.sort(Comparator.comparing((CooldownEntry e) -> oracleVise(e.getSharedCommandPatterns(), commande) < 2)
            .thenComparing(e -> e.getSpecificPermission() == null)
            .thenComparingLong(CooldownEntry::getCooldownMillis));
        return trouvees;
    }

    private static List<CooldownEntry> toutes() {
        // Toutes les règles de la configuration : retrouvées par les commandes qui les visent
        List<CooldownEntry> liste = new ArrayList<>();
        for (String c : List.of("/fix", "/fix hand", "/fix a", "/kittycannon", "/ekittycannon", "/home x", "/spawn", "/warp spawn", "*")) {
            for (CooldownEntry e : regles.reglesPour(c)) if (!liste.contains(e)) liste.add(e);
        }
        return liste;
    }

    // ---------------------------------------------------------------------------------------------------------

    @Test
    void aliasSaufPermission() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("""
            aliases:
              '/tp':
                cible: '/tpa'
                sauf-permission: essentials.tp
              '/list !':
                cible: 'joueurs'
                sauf-permission: essentials.list
              '/tp ici': '/home'
            """);
        Regles lues = ConfigManager.lire(yaml, Logger.getAnonymousLogger());
        assertEquals("/tpa Tom", lues.resoudreAlias("/tp Tom"));
        assertEquals("/joueurs", lues.resoudreAlias("/list"));
        assertNull(lues.resoudreAlias("/tp Tom", "essentials.tp"::equals));
        assertNull(lues.resoudreAlias("/list", "essentials.list"::equals));
        assertEquals("/home", lues.resoudreAlias("/tp ici", "essentials.tp"::equals));
        assertNull(lues.resoudreAlias("/tpx Tom"));
    }

    @Test
    void aliasGardeLesArgumentsAvecLeurCasse() {
        assertEquals("/msg Cry Bonjour A TOUS", regles.resoudreAlias("/mp Cry Bonjour A TOUS"));
        assertEquals("/msg Cry Message En MAJUSCULES", regles.resoudreAlias("/TELL Cry Message En MAJUSCULES"));
        assertEquals("/trash", regles.resoudreAlias("/ci"));
        assertEquals("/trash  Deux  Espaces", regles.resoudreAlias("/ci  Deux  Espaces"));
        assertEquals("/trash", regles.resoudreAlias("  /ci  "));
    }

    @Test
    void aliasLePlusLongGagne() {
        assertEquals("/quest", regles.resoudreAlias("/is c"));
        assertEquals("/quest Page2", regles.resoudreAlias("/IS Chall Page2"));
        assertEquals("/swg Visites", regles.resoudreAlias("/is warps Visites"));
        assertEquals("/island go", regles.resoudreAlias("/is go"));
        assertEquals("/island", regles.resoudreAlias("/is"));
        assertEquals("/is", regles.resoudreAlias("/superiorskyblock2:island manager"));
        assertNull(regles.resoudreAlias("/is"+"land go"));
        assertNull(regles.resoudreAlias("/isx"));
        assertNull(regles.resoudreAlias("/cix"));
        assertNull(regles.resoudreAlias("/gamemode creative"));
    }

    @Test
    void jokerAvecEspaceVisePasLesAutresCommandes() {
        assertEquals("/dm open repair", regles.resoudreAlias("/erepair"));
        assertEquals("/dm open repair", regles.resoudreAlias("/erepair hand"));
        assertEquals("/dm open Repair", regles.resoudreAlias("/EFIX all"));
        assertNull(regles.resoudreAlias("/erepairs"));
        assertNull(regles.resoudreAlias("/efixall"));
        // /pw et /pw avec arguments : l'alias simple garde les arguments
        assertEquals("/is warps", regles.resoudreAlias("/pw"));
        assertEquals("/is warps Nom", regles.resoudreAlias("/pw Nom"));
        assertNull(regles.resoudreAlias("/pweather"));
    }

    @Test
    void jokerCollePrefixe() {
        assertEquals("/yyy", regles.resoudreAlias("/yy"));
        assertEquals("/yyy", regles.resoudreAlias("/yyabc"));
        assertEquals("/yyy", regles.resoudreAlias("/yy a b"));
    }

    @Test
    void aliasSansSlashEtCibleVideSontGeres() {
        assertEquals("/cible", regles.resoudreAlias("/bare"));
        assertNull(regles.resoudreAlias("/vide"));
        assertEquals(ALIAS_SIMPLES.size() + JOKERS.size(), regles.nombreAlias());
    }

    @Test
    void reglesChoisiesDansLOrdre() {
        // /fix : le palier à permission d'abord (12h), puis la règle sans permission (24h)
        CooldownEntry[] fix = regles.reglesPour("/fix");
        assertEquals(3, fix.length);
        assertEquals("shcooldowns.repairvip", fix[0].getSpecificPermission());
        assertEquals(12 * 3600_000L, fix[0].getCooldownMillis());
        assertEquals("repair", fix[1].getId());
        assertEquals(24 * 3600_000L, fix[1].getCooldownMillis());
        assertEquals("repair_all", fix[2].getId());
        // /fix hand : motif « fix hand » (sans « / » au fichier) du palier vip, et « /fix * »
        CooldownEntry[] hand = regles.reglesPour("/FIX Hand");
        assertEquals(List.of("repair", "repair_all"), List.of(hand[0].getId(), hand[1].getId()));
        // /fix xyz : le joker, plus précis, avant /fix écrit sans « * »
        CooldownEntry[] xyz = regles.reglesPour("/fix xyz");
        assertEquals("repair_all", xyz[0].getId());
        assertEquals("repair", xyz[1].getId());
        assertEquals(0, regles.reglesPour("/fixx").length);
        assertEquals("kittycannon", regles.reglesPour("/KittyCannon")[0].getId());
    }

    @Test
    void unDelaiNeSeContournePas() {
        for (String ligne : List.of("/kittycannon", "/KITTYCANNON", " /kittycannon ", "/kittycannon x", "/kittycannon  x y",
            "/shtweaks:kittycannon", "/SHTweaks:KittyCannon x", "/essentials:ekittycannon a")) {
            assertEquals("kittycannon", regles.reglesPour(ligne)[0].getId(), ligne);
        }
        assertEquals("repair_all", regles.reglesPour("/essentials:fix all")[0].getId());
        assertEquals("shcooldowns.repairvip", regles.reglesPour("/essentials:fix")[0].getSpecificPermission());
        assertEquals("casse", regles.reglesPour("/warp   Spawn")[0].getId());
        assertEquals("casse", regles.reglesPour("/essentials:warp spawn 2")[0].getId());
        assertEquals(0, regles.reglesPour("/warp box").length);
        assertEquals(0, regles.reglesPour("/kittycannons").length);
        assertEquals(0, regles.reglesPour("/mp Bob essentials:fix").length);
    }

    @Test
    void uneRegleEcriteAvecSonEspaceDeNomsPasseAvantLaSimple() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString("""
            cooldowns:
              court:
                default:
                  cooldown: 5s
                  shared_commands:
                    - /essentials:fix
              long:
                default:
                  cooldown: 1h
                  shared_commands:
                    - /fix
            """);
        Regles lues = ConfigManager.lire(yaml, Logger.getAnonymousLogger());
        assertEquals("court", lues.reglesPour("/essentials:fix")[0].getId());
        assertEquals("long", lues.reglesPour("/fix")[0].getId());
        assertEquals("long", lues.reglesPour("/autre:fix hand")[0].getId());
    }

    @Test
    void motifsNormalises() {
        assertEquals("casse", regles.reglesPour("/spawn")[0].getId());
        assertEquals("casse", regles.reglesPour("/warp spawn")[0].getId());
        assertEquals(0, regles.reglesPour("/warp spawn2").length);
        // « * » seul ne vise aucune commande (comme avant)
        assertEquals(0, regles.reglesPour("/*").length);
    }

    @Test
    void groupesEnMinuscules() {
        assertEquals(List.of("casse", "egal", "kittycannon", "repair", "repair_all"), List.copyOf(regles.groupes()));
    }

    @Test
    void memeResultatQueLeParcoursCompletSurDesCommandesTirees() {
        String[] mots = {"/fix", "/FIX", "/is", "/Is", "/pw", "/pweather", "/mp", "/tell", "/ci", "/cix", "/erepair", "/efix",
            "/kittycannon", "/ekittycannon", "/home", "/spawn", "/warp", "/yy", "/yyz", "/superiorskyblock2:island",
            "/essentials:fix", "/msg", "/gamemode", "/vide", "/bare", "/c", "/clear"};
        String[] suites = {"", " hand", " Hand", " all", " c", " chall", " warps", " manager", " spawn", " Spawn", " a b c d e",
            " Texte avec Majuscules", "  deux", " go", "x", " ", "  "};
        Random hasard = new Random(20261206L);
        List<CooldownEntry> toutes = toutes();
        for (int i = 0; i < 30_000; i++) {
            String ligne = mots[hasard.nextInt(mots.length)] + suites[hasard.nextInt(suites.length)];
            if (hasard.nextInt(7) == 0) ligne += suites[hasard.nextInt(suites.length)];
            assertEquals(oracleAlias(ligne), regles.resoudreAlias(ligne), "alias de « " + ligne + " »");

            List<CooldownEntry> attendues = oracleRegles(ligne, toutes);
            CooldownEntry[] obtenues = regles.reglesPour(ligne);
            assertEquals(attendues.stream().map(e -> e.getId() + e.getCooldownMillis()).sorted().toList(),
                java.util.Arrays.stream(obtenues).map(e -> e.getId() + e.getCooldownMillis()).sorted().toList(),
                "règles de « " + ligne + " »");
            if (!attendues.isEmpty()) {
                // la première est du même type (avec ou sans permission) et de la même durée
                assertEquals(attendues.get(0).getSpecificPermission() == null, obtenues[0].getSpecificPermission() == null, ligne);
                assertEquals(attendues.get(0).getCooldownMillis(), obtenues[0].getCooldownMillis(), ligne);
            }
        }
    }

    @Test
    void tableauVideQuandRienNeCorrespond() {
        assertArrayEquals(new CooldownEntry[0], regles.reglesPour("/gamemode creative"));
        assertArrayEquals(new CooldownEntry[0], Regles.VIDE.reglesPour("/fix"));
        assertNull(Regles.VIDE.resoudreAlias("/ci"));
    }

    /** « ! » : seulement la commande tapée seule ; avec un argument, l'alias ordinaire ou rien. */
    @Test
    void aliasSansArgument() {
        Regles seuls = new Regles(Map.of("/is invite !", "/fenetre inviter", "/warp !", "/warps", "/warp", "/essentials:warp"), Map.of(), List.of(), List.of());
        assertEquals("/fenetre inviter", seuls.resoudreAlias("/is invite"));
        assertEquals("/fenetre inviter", seuls.resoudreAlias("/IS Invite "));
        assertNull(seuls.resoudreAlias("/is invite Bob"));
        assertEquals("/warps", seuls.resoudreAlias("/warp"));
        assertEquals("/essentials:warp arene", seuls.resoudreAlias("/warp arene"));
    }
}
