# Buzzer

App Android perso : un gros bouton rouge qui joue un son de buzzer de jeu télévisé.

- Stack : Kotlin, Jetpack Compose, Material 3 (thème sombre). Interface en français.
- Package : `io.github.chezmose.buzzer`.
- Projet frère : MySecretSanta (même stack, même chaîne de compilation et de signature).

## Comportement

- Écran principal : barre du haut avec trois entrées (**Son**, **Synchroniser**, **Partager**), et le reste de l'écran occupé par le bouton rouge.
- Le buzz part dès que le doigt touche le bouton. Un nouvel appui pendant le son le relance depuis le début. Pas de vibration.
- Menu Son : 4 sons au choix (Buzzer, Corne de brume, Buzzer aigu, Vache), pour reconnaître chaque téléphone quand plusieurs sont utilisés en même temps. Ils doivent rester différents à la fois par la hauteur et par le rythme. Choisir un son le fait entendre ; le choix est mémorisé (`SoundSettings`, par le nom de la constante de `Sound` : ne pas les renommer).
- Les sons sont synthétisés en code ([Sound.kt](app/src/main/java/io/github/chezmose/buzzer/sound/Sound.kt)), sans fichier audio. Pour les écouter sans téléphone : chaque build publie l'artefact `sounds` (WAV écrits par `SoundExportTest`), `gh run download <id> -n sounds`.
- Latence minimale, priorité du projet ([BuzzerPlayer.kt](app/src/main/java/io/github/chezmose/buzzer/sound/BuzzerPlayer.kt)) : son calculé à la fréquence native du téléphone, `AudioTrack` en mode basse latence, sortie gardée ouverte (silence continu) tant que l'app est visible, tampon de deux blocs, et toucher lu directement (`awaitFirstDown`, pas `detectTapGestures` ni `clickable`). Ne pas revenir à un démarrage de la sortie à chaque appui.
- Écran Partager : QR code (zxing, dessiné hors ligne) vers la page du dépôt, dont le README explique l'installation.
- Synchronisation : voir la section dédiée ci-dessous.
- Pas d'accès Internet. Seule autorisation : le NFC, accordée d'office.

## Synchronisation

But : plusieurs téléphones partagent une horloge commune, sans réseau, pour voir qui a buzzé en premier. Chacun fige l'heure de son buzz au millième et on compare les écrans à la main.

- Horloge commune ([SharedClock.kt](app/src/main/java/io/github/chezmose/buzzer/sync/SharedClock.kt)) : `elapsedRealtimeNanos` + un décalage, zéro à la création. Chaque horloge a un identifiant de session, d'où son nom : un animal (avec emoji) et une couleur. Perdue au redémarrage du téléphone.
- Synchronisation par NFC uniquement, téléphones collés dos à dos, sur l'écran Synchroniser. Un téléphone joue le lecteur, l'autre une carte sans contact (HCE, [SyncApduService.kt](app/src/main/java/io/github/chezmose/buzzer/sync/SyncApduService.kt)) : chacun alterne au hasard entre les deux rôles ([NfcRoleSwitcher.kt](app/src/main/java/io/github/chezmose/buzzer/sync/NfcRoleSwitcher.kt)).
- Protocole ([SyncProtocol.kt](app/src/main/java/io/github/chezmose/buzzer/sync/SyncProtocol.kt), testé) : SELECT (état de la carte), 20 PING façon NTP (l'aller-retour le plus court donne l'écart des horloges), COMMIT (décision du lecteur). L'AID `F042555A5A4552` doit rester identique dans `SyncProtocol.AID` et `res/xml/apdu_service.xml`.
- Règles : aucune horloge des deux côtés → tirage au sort, une nouvelle horloge partagée ; une seule → l'autre la prend ; la même → la plus précise affine l'autre ; deux différentes → écran de choix, et celui qui cède prend l'autre horloge au contact suivant. Tout téléphone synchronisé peut à son tour en synchroniser d'autres.
- La dérive des horloges (quelques ms par minute) est volontairement ignorée : usage court.
- Buzzer synchronisé : le premier appui fige l'heure (heure du toucher fournie par l'écran tactile) et verrouille le bouton, sans son ni nouvelle heure, jusqu'au bouton **Réarmer** en bas. Sans horloge, le buzzer garde son comportement libre.

## Compilation

Aucun outil Android ni Java sur le poste : **toute compilation passe par GitHub Actions** ([.github/workflows/build.yml](.github/workflows/build.yml)).

- Chaque push sur `main` lance les tests unitaires (`app/src/test`), puis compile l'APK release signé et le publie dans la release `dev` :
  `https://github.com/ChezMose/Buzzer/releases/download/dev/Buzzer.apk`
- Vérifier un build : `gh run list --limit 3`, puis `gh run view <id> --log-failed` en cas d'échec.
- Gradle est fourni par `gradle/actions/setup-gradle` (version fixée dans le workflow), sans wrapper dans le dépôt.

## Signature

- Clé PKCS12, alias `buzzer`, même mot de passe pour le store et la clé.
- Elle est dans les secrets GitHub `KEYSTORE_BASE64` et `KEYSTORE_PASSWORD`, et sauvegardée hors du dépôt dans `e:\Dev\- perso -\Buzzer-signature\`.
- Le dépôt est **public** : ne jamais y versionner la clé ni son mot de passe.
- Changer de clé empêche la mise à jour de l'app installée : il faudrait la désinstaller.
