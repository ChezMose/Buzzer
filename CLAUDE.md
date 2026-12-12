# Buzzer

App Android perso : un gros bouton rouge qui joue un son de buzzer de jeu télévisé.

- Stack : Kotlin, Jetpack Compose, Material 3 (thème sombre). Interface en français.
- Package : `io.github.chezmose.buzzer`.
- Projet frère : MySecretSanta (même stack, même chaîne de compilation et de signature).

## Comportement

- Écran principal : barre du haut avec le titre, un menu **Son** et un bouton **Partager**, et le reste de l'écran occupé par le bouton rouge.
- Le buzz part dès que le doigt touche le bouton. Un nouvel appui pendant le son le relance depuis le début. Pas de vibration.
- Menu Son : 4 sons au choix (Buzzer, Cloche, Bips, Sirène), pour reconnaître chaque téléphone quand plusieurs sont utilisés en même temps. Ils doivent rester différents à la fois par la hauteur et par le rythme. Choisir un son le fait entendre ; le choix est mémorisé (`SoundSettings`, par le nom de la constante de `Sound` : ne pas les renommer).
- Les sons sont synthétisés en code ([Sound.kt](app/src/main/java/io/github/chezmose/buzzer/sound/Sound.kt)), sans fichier audio.
- Latence minimale, priorité du projet ([BuzzerPlayer.kt](app/src/main/java/io/github/chezmose/buzzer/sound/BuzzerPlayer.kt)) : son calculé à la fréquence native du téléphone, `AudioTrack` en mode basse latence, sortie gardée ouverte (silence continu) tant que l'app est visible, tampon de deux blocs, et toucher lu directement (`awaitFirstDown`, pas `detectTapGestures` ni `clickable`). Ne pas revenir à un démarrage de la sortie à chaque appui.
- Écran Partager : QR code (zxing, dessiné hors ligne) vers la page du dépôt, dont le README explique l'installation.
- Aucune permission, pas d'accès Internet.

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
