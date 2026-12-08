# Contrôle d'urgence Wu (format v1)

Désactivé par défaut. Rien ne change tant qu'un appareil n'a pas été inscrit.

## Fichier de contrôle
URL : https://apps.memocat.fr/control/control.json (absent = aucun effet).

```json
{
  "v": 1,
  "seq": 7,
  "issued": "2026-12-08T12:00:00Z",
  "owners": [ {"id": "phone-1a2b", "role": "phone", "pub": "<SPKI DER base64, ECDSA P-256>"},
              {"id": "pc-3c4d",    "role": "pc",    "pub": "..."},
              {"id": "paper-5e6f", "role": "paper", "pub": "..."} ],
  "devices": { "<deviceId>": {"name": "Tél. Anya", "app": "wupad", "state": "ok",
                               "updates": true, "installs": true, "tower": false,
                               "wulink_fpr": "<sha256 hex du certificat WuLink/remote, optionnel>"} },
  "sig": [ {"by": "phone-1a2b", "sig": "<signature DER base64>"} ]
}
```

- `state` : `ok` | `restricted` (aucune mise à jour automatique, aucune installation) | `quarantined` (plus de mise à jour, de Store, de Tour ni de WuLink). Jamais d'effacement, et jamais de blocage du clavier ou de l'écran d'accueil.
- **Signature** : ECDSA P-256 / SHA-256, encodée en DER puis en base64. Elle porte sur la forme canonique du document **sans** `sig` : JSON aux clés triées, UTF-8, sans espaces (séparateurs `,` et `:`), avec seulement des entiers, des chaînes, des booléens, des tableaux et des objets.
- **Règles d'acceptation**, vérifiées par chaque appareil inscrit et aussi par la CI :
  - `seq` doit être strictement plus grand que le dernier vu ;
  - au moins 1 signature valide d'un propriétaire de l'ensemble **précédent** ;
  - si `owners` change, il faut 2 signatures valides de propriétaires **distincts** de l'ensemble précédent.
  - Premier fichier : 2 signatures distinctes parmi les propriétaires qu'il déclare, dont `paper`.
- **Clé papier** : le code de secours fait 32 octets aléatoires, affichés en base32 par groupes de 4. La clé privée = HKDF-SHA256(ikm = code, salt = "wu-owner-paper", info = "p256") → 32 octets, réduits modulo n (si le résultat vaut 0, on prend 1). Le code n'est jamais stocké : on le tape pour signer, puis on l'oublie.
- **Clés téléphone et PC** : non exportables (Android Keystore sur le téléphone, CNG/TPM ou DPAPI sur le PC).

## Publication
Le téléphone (Tour) ou le PC (WuLink › Tour) signe le fichier, puis lance `control.yml` (workflow_dispatch, entrée `doc` = le JSON signé en base64). La CI revérifie tout contre le `control.json` actuel du serveur avant de le publier.

## Inscription d'un appareil
Sur l'appareil, « Rejoindre la Tour » affiche un QR code : `{"device": id, "name", "app", "wulink_fpr"?}`. Alex le scanne dans la Tour (appareil photo WuOS). L'appareil lit alors `control.json`, épingle l'ensemble des propriétaires (confiance au premier usage, avec affichage de l'empreinte), et commence à obéir. « Quitter la Tour » sur l'appareil n'est possible qu'avec un ordre signé (ou en le réinstallant).
