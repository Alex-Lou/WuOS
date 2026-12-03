# WuOS

Notre petit monde par-dessus Android, aux couleurs de CybWu : on ouvre WuOS
et tout est là, rangé dans des tiroirs. Pas de pub, pas de compte, rien
n'est changé dans le téléphone.

- **Splash** : le loup CybWu et sa barre de démarrage (un appui la passe).
- **Accueil vivant** : l'heure, le prochain réveil (celui de MemoClock ou de
  n'importe quelle app de réveil), le stockage, des raccourcis vers nos apps,
  la recherche et un dock de 4 apps.
- **La commode** : « Nos apps » (Kit-nNote, MemoCat, MemoClock, Fold-Up,
  Patotube, RPSLS, Nyx ; celles pas encore installées ouvrent leur page de
  téléchargement), puis nos tiroirs, puis « Tout le reste ». Au premier
  lancement, les apps sont pré-rangées selon leur catégorie Android ; ensuite
  c'est nous qui rangeons (appui long sur une app ou sur un tiroir).
- **Recherche** : par nom d'app, accents ignorés, ou sur le web (DuckDuckGo).
- **Écran d'accueil, en option** : depuis le loup en haut à droite. Android
  demande de confirmer, et on revient à l'accueil d'origine quand on veut
  (*Paramètres → Applications → Application d'accueil*).

## Ce que WuOS ne fait pas

Il ne lit les données d'aucune autre app : il voit seulement la liste des apps
qui ont une icône. Sa seule connexion : vérifier s'il existe une nouvelle
version. Le rangement est enregistré dans son dossier privé (`layout.json`).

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
