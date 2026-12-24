<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHCooldowns

*Cooldowns sur des groupes de commandes, durée selon la permission, avec bypass et placeholders.*

<img src="https://img.shields.io/badge/Paper-26.4-f2a900?style=for-the-badge" alt="Paper 26.4"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Cooldowns sur des groupes de commandes, durée selon la permission, avec bypass et placeholders. Une commande refusée par un autre plugin (grade manquant, combat) ne lance aucun délai.

Utilisé sur : **Opale**.

## Dépendances

- Optionnelles : `PlaceholderAPI`

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shcooldowns reload` | — | Relit `config.yml` et `messages.yml`. Un fichier illisible ne change rien ; les cooldowns en cours sont conservés. Au démarrage du serveur, celui du jar le remplace jusqu'à sa correction. | `shcooldowns.admin.reload` |
| `/shcooldowns info <joueur>` | — | Cooldowns actifs d'un joueur (connecté, ou par UUID) et temps restant. | `shcooldowns.admin.info` |
| `/shcooldowns reset <joueur> [id\|all]` | — | Retire le cooldown d'un groupe, ou tous sans id. | `shcooldowns.admin.reset` |

Sans argument, ou avec une sous-commande inconnue, une ligne d'usage ne liste que les sous-commandes permises à l'expéditeur. Les trois sous-commandes marchent depuis la console.

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shcooldowns.admin` | Toute l'administration (parent des trois nœuds suivants). | `op` |
| `shcooldowns.admin.reload` | Recharger la configuration. | `op` |
| `shcooldowns.admin.info` | Consulter les cooldowns d'un joueur. | `op` |
| `shcooldowns.admin.reset` | Retirer un cooldown d'un joueur. | `op` |
| `shcooldowns.bypass.<id>` | Contourner le cooldown du groupe `<id>` (nœud construit à partir de `config.yml`, par exemple `shcooldowns.bypass.repair`). | `op` pour un id réel |
| `shcooldowns.bypass.all` | Contourner tous les cooldowns. | `false` |
| `permission:` d'une entrée | Durée réservée aux joueurs qui ont ce nœud (par exemple `shcooldowns.repairvip`). | `op` |

## Cooldowns

Un cooldown est posé à la première commande d'un groupe (`shared_commands`) ; tant qu'il court, toute commande du groupe est refusée avec le temps restant. Une commande de la liste vaut seule ou avec des arguments (`/kittycannon x`), et sous la forme `/plugin:commande` ; quand plusieurs règles correspondent, la plus précise passe d'abord (`/fix *` avant `/fix` pour `/fix all`). À précision égale, la règle appliquée est la première qui correspond au joueur : les paliers à `permission` d'abord, puis la durée la plus courte. La pose et le refus sont une seule opération : deux commandes simultanées du même joueur ne passent pas toutes les deux.

Un groupe marqué `only_if_inventory_changes: true` ne compte que si la commande a changé l'inventaire (armure et seconde main comprises), comparé au tick suivant : un `/fix` qui n'a rien à réparer rend le délai et le joueur lit `delai-non-lance`.

Les cooldowns en cours sont écrits dans `cooldowns_data.yml` toutes les `sauvegarde-secondes` secondes quand ils ont changé, par remplacement du fichier (un arrêt brutal pendant l'écriture laisse l'ancien intact), et à l'arrêt du plugin.

## Alias de commandes

La section `aliases` de `config.yml` remplace une commande tapée par sa cible avant l'exécution (`/ci` devient `/trash`...). Les arguments tapés suivent la cible, avec leur casse, et l'alias le plus long qui correspond gagne. Un `*` après un espace (`/pw *`) vise la commande seule ou suivie de n'importe quels arguments, jamais une commande qui commence par les mêmes lettres (`/pweather`) ; la cible est alors utilisée telle quelle. Un `*` collé (`/pw*`) vise toute commande qui commence par ces lettres. Ces alias ne sont pas des commandes enregistrées : `/shcooldowns` n'en a aucun.

Un alias qui finit par ` !` ne vaut que pour la commande tapée seule : `'/is invite !': '/shdialogs open inviter'` ouvre une fenêtre pour choisir le joueur, et `/is invite Tom` reste la commande habituelle.

Un alias écrit en section, avec `cible` et `sauf-permission`, ne vaut pas pour ceux qui ont cette permission : `/tp Tom` devient `/tpa Tom` pour un joueur, et reste la vraie commande pour le staff.

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHCooldowns/
├── <a href="src/main/resources/config.yml">config.yml</a>
└── <a href="src/main/resources/messages.yml">messages.yml</a>
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le pom parent et les classes communes viennent de [SHSocle](https://github.com/CryLegende/SHSocle) : `mvn install` dans son dossier avant la première compilation.

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
