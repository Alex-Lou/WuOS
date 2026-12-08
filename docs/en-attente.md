# Mis de côté (à reprendre)

Rien de secret ici : aucun mot de passe, aucune clé.

## 1. Accès au serveur (UK) — bloque tout le reste de cette page
- La clé de WuShell n'est pas autorisée sur le serveur : passer par le **mode rescue d'OVH**
  (marche à suivre donnée par la session Usy2).
- Ensuite, sur le serveur : créer la paire de clés de publication, ajouter dans
  `/home/deploy-apps/.ssh/authorized_keys` la ligne
  `command="/usr/bin/rrsync /srv/apps",restrict <clé publique>`, puis supprimer le fichier de clé privée.

## 2. WuCiné — publication sur apps.memocat.fr
- Secrets GitHub à mettre dans Alex-Lou/WuCine : `APPS_DEPLOY_KEY`, `APPS_HOST_KEY` (après l'étape 1).
- La signature est déjà en place.

## 3. WuTorrent
- **Clé de signature** (sur le PC, dans PowerShell) :
  ```powershell
  cd $HOME
  & "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore wutorrent.jks -alias wutorrent -keyalg RSA -keysize 4096 -validity 10000
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\wutorrent.jks")) | Set-Clipboard
  ```
  Utiliser le même mot de passe pour la clé et pour le fichier. Garder `wutorrent.jks` sauvegardé : sans lui, plus de mise à jour.
- Secrets GitHub dans Alex-Lou/WuTorrent : `ANDROID_KEYSTORE_BASE64` (le presse-papier),
  `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` = `wutorrent`.
- Puis `APPS_DEPLOY_KEY` et `APPS_HOST_KEY` (après l'étape 1).
- Une fois publié : ajouter WuTorrent à `catalog.json`.

## 4. Après le serveur
- Notifications sans Google (UnifiedPush).
- Serveur de synchro et appel pour WuCiné.

## 5. Autres
- PatoTube 0.6.26 : à tester par Alex. L'entrée WuCiné dans PatoTube attend ce test.
- Fenêtres séparées, étape 2 (Téléphone, Messages, Contacts, Mots de passe) : dans le stash
  `etape2-telephone-messages-contacts-inachevee`. À reprendre seulement si Alex le demande.
- Clavier : choisir la touche du mot précédent, corriger le mot selon la position du doigt,
  espaces français avant « : ? ! ».

## Mise à jour du 8 décembre
- **Accès serveur retrouvé :** Alex se connecte depuis WuShell aux deux serveurs (MemoCat UK et l'autre). L'accès n'est plus bloqué par le mode rescue d'OVH.
- **Prochaine session :**
  1. Télécommande en 4G : un relais chiffré de bout en bout sur le serveur, qui ne voit ni l'image ni la frappe.
  2. Notifications sans Google (UnifiedPush/ntfy).
  3. Gestion d'urgence des comptes mail (Stalwart, à ne JAMAIS réinstaller) et MemoCat/MemoChat (attendre la réponse d'Usy2).
- **Déjà fait :** WuCiné, WuTorrent, Fold-Up et WuLink sont publiés par la CI de WuOS (miroirs), sans accès SSH.
- **Restes :**
  - la case Wu Store des tiroirs ;
  - le titre « Versions précédentes », qui contient aussi des versions plus récentes ;
  - les tests sur téléphone de Lumo (Fermer, fenêtre flottante, mise à jour via WuOS) ;
  - la compilation automatique de PatoTube, à voir avec la session PatoTube.
