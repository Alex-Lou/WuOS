# WuOS

Notre petit monde par-dessus Android, aux couleurs de CybWu : on ouvre WuOS
et tout est là, rangé dans des tiroirs. Pas de pub, pas de compte, rien
n'est changé dans le téléphone.

- **Splash** : le loup CybWu et sa barre de démarrage (un appui la passe).
- **Accueil vivant** : l'heure en chiffres ou à aiguilles (bouton ⇄ ; un appui
  sur l'heure ouvre MemoClock), la batterie, le prochain réveil (celui de MemoClock ou de
  n'importe quelle app de réveil), le stockage, des raccourcis vers nos apps,
  les Favoris (jusqu'à 8 apps qu'on épingle soi-même), « Souvent utilisées »
  (les apps qu'on ouvre le plus depuis WuOS), la
  recherche et un dock de 4 ou 5 apps.
- **La commode** : « Nos apps » (Kit-nNote, MemoCat, MemoClock, Fold-Up,
  Patotube, RPSLS, Nyx ; celles pas encore installées ouvrent leur page de
  téléchargement), puis nos tiroirs, puis « Tout le reste ». Chaque nouvelle
  app est rangée toute seule dans le tiroir de son genre : Appels & messages,
  Mails (Gmail, Proton…), Argent (BBVA, Santander, Revolut, CaixaBank…),
  Photo & musique, Jeux, Infos & cartes, Outils. Une app qu'on a déplacée
  soi-même reste où on l'a mise.
- **Ranger à la main** : appui long sur une app pour la changer de tiroir, la
  mettre au dock ou la masquer ; appui long puis glisser pour changer l'ordre
  dans un tiroir ou dans le dock ; appui long sur un tiroir pour le renommer,
  le recolorer, le déplacer ou le supprimer.
- **Recherche** : par nom d'app, accents ignorés, ou sur le web (DuckDuckGo).
- **Réglages** (le loup en haut à droite) : écran d'accueil et rangement
  (tout ranger à nouveau, oublier les apps souvent utilisées), ce qu'affiche
  l'accueil (réveil, stockage, raccourcis, souvent utilisées, heure 24 h /
  12 h), dock de 4 ou 5 apps, grandes icônes, icônes « WuOS » (turquoise sur
  nuit), apps masquées.
- **Écran d'accueil, en option** : depuis les Réglages. Android
  demande de confirmer, et on revient à l'accueil d'origine quand on veut
  (*Paramètres → Applications → Application d'accueil*).

## Ce que WuOS ne fait pas

Il ne lit les données d'aucune autre app : il voit seulement la liste des apps
qui ont une icône. Sa seule connexion : vérifier s'il existe une nouvelle
version. Le rangement et les réglages sont enregistrés dans son dossier privé
(`layout.json`, `prefs.json`).

## Stack

Kotlin + Jetpack Compose, natif. Seulement AndroidX et kotlinx.

```
app/src/main/java/app/wuos/
  home/    le rangement : tiroirs, dock, recherche (pur Kotlin, testé) et sa sauvegarde
  apps/    nos apps, les apps installées (liste, icônes, lancer), le web
  system/  ce que l'accueil lit d'Android (réveil, stockage, écran d'accueil)
  ui/      écrans Compose (tokens de cybwu.com, logo loup)
```

## Développer

```bash
./gradlew testDebugUnitTest   # tests du rangement
./gradlew assembleDebug
```

## Publier

Chaque push lance `.github/workflows/android.yml` (tests, APK signé, release).
Dernier APK : https://github.com/Alex-Lou/WuOS/releases/latest/download/WuOS.apk

Une fois : trois secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` (*Settings → Secrets and variables → Actions*). Garder la
clé (`.jks`) en double : sans elle, plus de mise à jour par-dessus.

## Licences

Polices Inter et Space Grotesk : SIL Open Font License (`FONTS-LICENSE.txt`).
Logo loup : celui de cybwu.com. Icônes de nos apps : celles de leurs dépôts.
