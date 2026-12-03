# Nos apps et WuOS : le contrat (v1)

Ce que WuOS offre à nos autres apps (MemoClock, Fold-Up, Lumo, Kit-nNote, MemoCat,
MemoChat…) : **les mettre à jour** proprement et **leur prêter son thème**.
Seules les apps de `Family` (dans `apps/Family.kt`) y ont accès, d'après leur
nom de paquet. Rien de privé n'est partagé : un thème et deux polices.

## 0. Dans le manifeste de l'app

Sans ça, Android 11+ cache WuOS à l'app :

```xml
<queries>
    <package android:name="app.wuos" />
</queries>
```

## 1. « Mettre à jour » à travers WuOS

```kotlin
try {
    context.startActivity(
        Intent("app.wuos.action.UPDATE_APP")
            .setPackage("app.wuos")
            .putExtra("package", context.packageName)
    )
} catch (_: ActivityNotFoundException) {
    // Pas de WuOS : ouvrir le lien de l'APK dans le navigateur, comme avant.
}
```

WuOS affiche une petite carte par-dessus l'app. Il cherche la dernière version
dans le dépôt GitHub de l'app, la télécharge, puis Android demande
« Mettre à jour ? ». La première fois seulement, Android demande d'autoriser
WuOS à installer des apps. L'app n'a rien d'autre à faire : elle ne choisit
que son propre nom de paquet, et WuOS refuse tout paquet hors de `Family`.

## 2. Le thème de WuOS

### Les couleurs : `content://app.wuos.look/look`

Une requête `query` renvoie une seule ligne. Les couleurs sont des entiers
ARGB. La couleur principale choisie dans WuOS est déjà appliquée.

| colonne | type | sens |
|---|---|---|
| `version` | int | 1. Ignorer toute autre valeur. |
| `theme` | texte | BRAISE, NEBULA, PAPER, CYBWU… (pour info) |
| `light` | int | 1 = thème clair, 0 = sombre |
| `bg` | couleur | fond |
| `elev1` | couleur | le premier niveau au-dessus du fond |
| `elev2` | couleur | le deuxième niveau |
| `elev3` | couleur | le troisième niveau |
| `surface` | couleur | cartes |
| `text` | couleur | texte |
| `text2` | couleur | texte secondaire |
| `muted` | couleur | texte effacé |
| `accent` | couleur | couleur principale |
| `accent2` | couleur | seconde couleur |
| `onAccent` | couleur | texte posé sur `accent` |
| `danger` | couleur | erreur, suppression |
| `line` | couleur | traits, bordures |
| `font` | texte | police du texte (WUOS, ROUND, LEXEND…) |
| `digits` | texte | police des chiffres |
| `weightBoost` | int | graisse ajoutée par WuOS (0, 100, 150…) ; facultatif |
| `bg2` | couleur | fin du dégradé du fond (`bg` → `bg2`), égale à `bg` si le fond est uni ; ajoutée après coup, une app qui l'ignore reste correcte |

### Les polices

- `content://app.wuos.look/font/text` : le fichier de la police du texte, en
  lecture avec `openInputStream`.
- `content://app.wuos.look/font/digits` : celui de la police des chiffres.

Une app ne peut pas charger une police directement dans l'APK d'une autre.
Il faut donc la copier dans son propre cache, puis la charger depuis ce
fichier. Le nom de la police (`font` / `digits`) sert de nom de fichier.

### Rester à jour

- Lire la ligne au démarrage et à chaque retour dans l'app (`onResume`).
- Écouter `content://app.wuos.look/look` avec un `ContentObserver`. WuOS
  appelle `notifyChange` dès que le thème, la couleur principale ou les
  polices changent.
- Sans WuOS, si `version` ≠ 1 ou si une colonne manque, l'app garde son
  propre thème.

### Le réglage dans l'app

« Suivre WuOS » est activé par défaut. Chaque app garde ses propres thèmes
et peut s'en servir à la place de celui de WuOS. Dans MemoClock et Fold-Up,
le bouton de thème fait le tour :
nuit → papier → WuOS → nuit.

## Où c'est fait

- WuOS : `look/Look.kt`, `look/LookProvider.kt`, `apps/UpdateActivity.kt`.
- MemoClock et Fold-Up : `wu/WuLook.kt`, ainsi que le bouton « Nouvelle
  version disponible ».
- Kit-nNote : le module Tauri `src-tauri/plugins/wuos` et `src/app/wuos.ts`.
- Pas encore fait : MemoCat, MemoChat et Nyx.

## Ce que MemoClock offre à WuOS : le rappel en cours

Quand une alarme est répétée (10 min), la carte « Prochain réveil » de WuOS
le montre avec un anneau qui décompte. Android ne dit pas si le prochain
réveil est un rappel, donc MemoClock le partage, à WuOS seul :

- `content://app.memoclock.snooze/snooze` : aucune ligne s'il n'y a pas de
  rappel, sinon une ligne : `version` (1), `until` (heure où ça sonne, en ms),
  `length` (durée totale du rappel, en ms), `label` (nom de l'alarme).
- WuOS la relit à chaque retour sur l'accueil.
- Code : `wu/SnoozeProvider.kt` dans MemoClock, `Device.snooze` dans WuOS.
