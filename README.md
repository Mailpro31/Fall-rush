# FALL RUSH

Jeu **Minecraft TikTok Live** en deux composants, implémentant le cahier des charges **v5** :

- **`server/`** — plugin serveur **Paper/Spigot** (Java 21) : toute la logique de jeu, les ~29 commandes, les plateformes, les mobs, le score, les manches et la persistance.
- **`client/`** — mod **Fabric** (Java 21) : le HUD (colonne d'étages, compteur WIN + multiplicateur, chrono, zone Title/Subtitle). Le HUD vanilla ne permettant pas plusieurs zones custom simultanées, le rendu est déporté côté client.

Un joueur (le streamer) survit seul sur une tour de plateformes circulaires au‑dessus d'un monde superflat, chrono actif. Les dons des spectateurs déclenchent des commandes serveur (le mapping cadeau → commande est réalisé par un logiciel tiers, hors périmètre).

> **Cible :** Minecraft **1.21.1**, Java **21**. Voir « Adapter la version » plus bas pour changer de version.

---

## Sommaire

- [Architecture](#architecture)
- [Le protocole HUD (`fallrush:hud`)](#le-protocole-hud-fallrushhud)
- [Les commandes](#les-commandes)
- [Configuration](#configuration)
- [Construction (build)](#construction-build)
- [Installation](#installation)
- [Choix d'implémentation et écarts assumés](#choix-dimplémentation-et-écarts-assumés)
- [État de vérification](#état-de-vérification)

---

## Architecture

### Serveur (`server/`, package `com.fallrush`)

| Domaine | Classes | Rôle |
|---|---|---|
| Entrée | `FallRushPlugin` | Câble tous les managers, listeners et commandes. |
| Config / data | `config.FallRushConfig`, `persistence.DataStore` | Config rechargeable ; persistance disque (win, objectif, `/time`, joueur actif, multi). |
| Boucle de jeu | `game.GameManager`, `game.GameState` | Machine à états `IDLE → PRE_ROUND → IN_PROGRESS → ENDING`, cage, détection contact‑sol, victoire/défaite, nettoyage, relance auto. |
| Plateformes | `platform.PlatformManager`, `util.Geometry` | 5 disques circulaires, suivi par écarts (blocs manquants, glace, feu, destruction). |
| Mobs | `mob.MobManager`, `mob.MobType` | Spawn positionné, invulnérabilité du joueur, gel (pause + `/freezemob`), despawn au sol, limite globale. |
| Pièges / effets | `trap.TrapManager`, `trap.PlayerEffects` | TNT, toile, feu d'ambiance ; jetpack (lévitation), épée Recul I. |
| Score | `score.ScoreManager` | Win + objectif + multiplicateur additif, persistés. |
| Chrono | `time.TimerManager` | Chrono M:SS, gelé avant 1er contact, décompte réel. |
| Combos | `combo.ComboManager` | (spectateur, type, fenêtre glissante). |
| File | `queue.ActionQueue` | FIFO thread‑safe, rejeu post‑pause 0.5s, voie throttlée `/removeblock` (0.3s). |
| HUD | `hud.HudChannel`, `hud.Packets` | Plugin‑messaging + sérialisation des paquets, resync à la reconnexion. |
| Notifs | `notify.NotificationService`, `notify.Action` | Title/Subtitle + sons (section 8). |
| Commandes | `command.CommandRouter` | Dispatcher unique, gating IN_PROGRESS, permissions. |
| Listeners | `listener.GameListeners` | Invulnérabilité, sol protégé, TNT → blocs manquants, feu inoffensif, connexion/déconnexion. |

### Client (`client/`, package `com.fallrush.client`)

| Classe | Rôle |
|---|---|
| `FallRushClient` | Enregistre le payload, le récepteur, le handshake de resync, le rendu. |
| `HudPayload` | Payload custom `fallrush:hud` (octets bruts). |
| `HudState` | Décode les paquets et stocke l'état. **Ne calcule jamais rien.** |
| `hud.NotificationQueue`, `hud.Notif` | File FIFO à durée dynamique (min 1.5s / max 3s / fades). |
| `hud.HudRenderer` | Rendu : colonne d'étages (couronne/caca, dégradé d'opacité), WIN + multi, chrono, Title/Subtitle. |

---

## Le protocole HUD (`fallrush:hud`)

Canal de plugin‑messaging binaire (big‑endian). 1er octet = type de paquet. Le serveur pousse l'état vers le joueur actif ; le client décode et affiche. À la reconnexion (ou sur handshake du client), le serveur renvoie tout l'état mis en cache.

| Type | Nom | Charge utile |
|---:|---|---|
| 1 | `FLOOR_UPDATE` | `int` étage courant, `int` total |
| 2 | `WIN_UPDATE` | `int` valeur, `int` objectif, `int` couleur ARGB |
| 3 | `MULTI_UPDATE` | `int` multiplicateur, `byte` état (0 aucun / 1 timer / 2 infini), `int` secondes |
| 4 | `TIMER_UPDATE` | `int` secondes, `byte` flags (bit0 gelé, bit1 pause) |
| 5 | `NOTIFICATION` | `UTF` title, `int` argb, `UTF` subtitle, `int` argb, `byte` flags (bit0 système, bit1 prioritaire) |
| 6 | `ROUND_STATE` | `byte` état, `int` secondes avant relance (‑1 si aucune) |
| 7 | `CONFIG` | `int` min/max/fadeIn/fadeOut (ms) des notifications |

Sens client → serveur : n'importe quel message sur le canal déclenche une resynchronisation complète (utilisé par le handshake de connexion).

---

## Les commandes

Convention `/commande <spectateur> [quantité]`. Toutes réservées à la console/au service via permissions dédiées. `<spectateur>` = pseudo TikTok, utilisé pour le Title de la notification et le suivi de combo.

### Score / compteur — `fallrush.commande.compteur`
| Commande | Effet |
|---|---|
| `/compteurwin <valeur>` | Définit l'objectif de win. |
| `/addwin [n]` | +n au score net (× multiplicateur actif). |
| `/removewin [n]` | ‑n au score net (× multiplicateur actif), peut devenir négatif. |
| `/multi <mult> [durée_s]` | Multiplicateur **additif** sur `/addwin` et `/removewin`. Se cumule (valeur + durée). `0` ou omis = permanent. Persiste au‑delà des manches. |
| `/clearmulti` | Retour à x1. |

### Manche — `fallrush.commande.manche`
| Commande | Effet |
|---|---|
| `/start` | Démarre : cage d'attente → plateforme 1 → chrono gelé jusqu'au 1er contact. |
| `/stop` | Stoppe, annule la relance auto, nettoyage complet. |
| `/pause` | Bascule pause/reprise (chrono + mobs figés, file en attente). |
| `/time <s>` | Durée du chrono (nouvelle valeur par défaut permanente, persistée). |

### Gameplay — `fallrush.commande.gameplay`
| Commande | Effet | Subtitle |
|---|---|---|
| `/spawncreeper <spec> [qte]` | Creepers sur le joueur (stagger). | CREEPER |
| `/spawnzombie <spec> [qte]` | Zombies sur la plateforme. | ZOMBIE |
| `/spawnskeleton <spec> [qte]` | Squelettes sur la plateforme. | SQUELETTE |
| `/spawnwarden <spec> [qte]` | Wardens sur le joueur, cible forcée. | WARDEN |
| `/spawnblaze <spec> [qte]` | Blazes sur le joueur (stagger). | BLAZE |
| `/spawncobweb <spec>` | Toile sous les pieds. | TOILE |
| `/spawntnt <spec> [qte]` | 1 TNT sur le joueur + (qte‑1) en anneau, fuse 1s, non létal. | TNT |
| `/removeblock <spec>` | ‑1 bloc d'une plateforme **aléatoire** (throttle 0.3s). | *(aucune)* |
| `/addblock <spec>` | Restaure 1 bloc manquant de la plateforme du joueur. | +1 BLOC |
| `/ice <spec> [all]` | Plateforme courante (ou toutes) en glace. | ICE PLATEFORME |
| `/fire <spec> [durée]` | Feu d'ambiance sur toutes les plateformes (ne détruit rien). | FIRE BLOC |
| `/givesword <spec>` | Épée Recul I (une seule à la fois). | SWORD |
| `/jetpack <spec> [blocs]` | Lévitation sur N blocs. | JETPACK |
| `/addplatforme <spec>` | +1 étage, plateforme cible réparée avant TP. | PLATEFORME +1 |
| `/removeplatforme <spec>` | Détruit la plateforme du joueur (chute libre). | PLATEFORME -1 |
| `/repairall` | Répare toutes les plateformes (sans changer l'étage). | RÉPARATION |
| `/killmobs` | Supprime tous les mobs de manche. | ÉRADICATION |
| `/freezemob <s>` | Gèle tous les mobs pendant s (incl. spawns de la fenêtre). | FREEZE |

### Admin — `fallrush.commande.admin`
| Commande | Effet |
|---|---|
| `/crplugin` | Liste toutes les commandes par catégorie dans le chat. |
| `/fallrush setplayer <pseudo>` | Désigne le joueur actif (persisté). |
| `/fallrush resetwin` | Réinitialise le compteur de win (seule remise à zéro autorisée). |
| `/fallrush reload` | Recharge la config (la géométrie de la tour requiert un redémarrage). |
| `/fallrush status` | État courant (manche, joueur, étage, win, chrono, mobs). |

> **Gating d'état** : les commandes de **gameplay** n'ont d'effet qu'en `IN_PROGRESS` (sinon ignorées + loggées, cf. 11.8). `/multi`, `/clearmulti`, `/start`, `/stop`, `/pause`, ainsi que les commandes de score/config et d'admin restent utilisables à tout moment.

---

## Configuration

`server/src/main/resources/config.yml` regroupe **toutes** les valeurs numériques du cahier des charges (géométrie, timings, limites, couleurs de plateformes, etc.), chacune commentée. Les valeurs modifiables à chaud (`/time`, `/compteurwin`, joueur actif, multi) sont recopiées dans `plugins/FallRush/data.yml` et rechargées au démarrage — le compteur de WIN ne repasse jamais à 0 sauf `/fallrush resetwin`.

Points clés (défauts) :

- **Tour** : centre `(0,0)`, plateforme 1 à `Y=100`, espacement `5`, 5 plateformes, rayons `4..11` (disque `16 ≤ x²+z² ≤ 121`, **332 blocs/plateforme, 1660 au total**). Sol = laine rouge à `Y=64`.
- **Couleurs** : béton Jaune / Cyan / Vert clair / Violet / Blanc (aucune couleur rouge).
- **Chrono** : 180 s. **Relance** : 5 s. **removeblock** : 6 ticks (0.3 s). **fire** : 6 s. **Combo** : fenêtre 2.5 s. **Limite mobs** : 50.

Le monde ciblé (`world.name`) doit exister. Gamerules recommandées appliquées au démarrage (`doMobSpawning=false`, `doWeatherCycle=false`, `doDaylightCycle=false`, `keepInventory=true`, plus `doFireTick=false` et `mobGriefing=false` pour que seuls TNT/`removeblock`/`removeplatforme` cassent des blocs).

---

## Construction (build)

> ⚠️ **Dépendances externes requises.** Le build télécharge l'API Paper (`repo.papermc.io`) et, pour le client, Fabric Loom + les mappings Mojang/Fabric (`maven.fabricmc.net`, `piston-*.mojang.com`). Ces hôtes doivent être accessibles depuis votre réseau. *(Ils sont bloqués par la politique d'egress de l'environnement de développement Claude où ce code a été écrit ; le build doit donc être lancé dans un environnement disposant d'un accès réseau standard.)*

### Serveur (Maven)
```bash
cd server
mvn clean package
# -> server/target/FallRush-5.0.0.jar
```

### Client (Gradle / Fabric Loom)
```bash
cd client
gradle build          # ou ./gradlew build après avoir généré le wrapper
# -> client/build/libs/fallrush-client-5.0.0.jar
```

---

## Installation

1. **Serveur** : déposez `FallRush-5.0.0.jar` dans `plugins/` d'un serveur **Paper 1.21.1**. Démarrez, arrêtez, ajustez `plugins/FallRush/config.yml` (surtout `world.name` et le centre de la tour), redémarrez.
2. Désignez le streamer : `/fallrush setplayer <pseudo>`.
3. **Client** : les spectateurs n'ont rien à installer ; **seul le streamer** installe **Fabric Loader 1.21.1 + Fabric API + `fallrush-client-5.0.0.jar`** pour voir le HUD.
4. Lancez une manche : `/start`. Reliez votre logiciel de mapping cadeau → commandes aux commandes ci‑dessus.

---

## Choix d'implémentation et écarts assumés

Le cahier des charges laisse quelques points à l'interprétation ; voici les décisions prises (toutes configurables ou faciles à ajuster) :

- **Cage d'attente** : sol plein de barrières (pas de trou 3×3) puis TP sur un bloc **de l'anneau** de la plateforme 1 après ~1 s. Le trou central de la plateforme (rayon 4) rend un largage vertical au centre dangereux (chute directe au sol) ; le TP sur l'anneau est l'intention réelle (« TP sur bloc aléatoire de la plateforme 1 »).
- **Contact‑sol / défaite** : détection de position (`Y ≤ sol+1.5`), jamais de mort vanilla. Invulnérabilité par mise à 0 des dégâts (le recul, le flash et le son subsistent).
- **Glace** : `PACKED_ICE` (glissante, ne fond jamais — le feu ne la fait pas fondre).
- **Feu** : blocs de FEU posés sur les plateformes pour l'ambiance ; dégâts de feu annulés pour le joueur **et** les mobs de manche (« ne brûle rien »).
- **Étage courant** : dérivé de la position Y (dernière plateforme valide conservée en chute libre). `/addplatforme` monte d'un étage (max = sommet).
- **`/removeblock`** : modélisé comme une voie à débit global (1 bloc / 0.3 s) tirant une plateforme au hasard, cohérent avec la note de dimensionnement (section 10).
- **Gating** : voir la note sous le tableau des commandes (interprétation de 11.8).
- **Point ouvert 8** (`/multi` sans spectateur) : traité comme commande de service sous `fallrush.commande.compteur`.
- **TOTEM/MLG** (points `[?]` de la section 8/11.9) : hors périmètre, non implémentés (à définir avec le porteur de projet).

---

## État de vérification

- ✅ **Géométrie** validée par test isolé : `16 ≤ x²+z² ≤ 121` ⇒ **332 blocs/plateforme, 1660 au total** (conforme section 10).
- ✅ **Protocole HUD** validé par round‑trip sérialisation/désérialisation (NOTIFICATION, TIMER).
- ⚠️ **Compilation complète non exécutée dans l'environnement d'écriture** : les dépôts Paper/Fabric/Mojang y sont bloqués par la politique réseau. Le code cible fidèlement l'API **Paper 1.21.1** et **Fabric 1.21.1** ; lancez `mvn package` / `gradle build` dans un environnement disposant d'un accès réseau pour produire les jars.

### Adapter la version
- **Serveur** : changez `<paper.version>` dans `server/pom.xml`.
- **Client** : changez `minecraft_version` / `yarn_mappings` / `loader_version` / `fabric_version` dans `client/gradle.properties`. Certaines API 1.21.x évoluent (ex. `Attribute.GENERIC_MAX_HEALTH` renommé en `Attribute.MAX_HEALTH` en 1.21.3+, signature de `HudRenderCallback`) : de légers ajustements peuvent être nécessaires selon la version choisie.
