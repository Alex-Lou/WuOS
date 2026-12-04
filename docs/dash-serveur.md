# Dash : ce que le serveur MemoCat / MemoChat envoie à WuOS (contrat v1)

À transmettre à la session **usy2**. WuOS (écran **Dash**) affiche en direct les
connexions, les tentatives et les **vrais logs** de MemoCat et de MemoChat, comme
un petit Kibana à nous. Les deux apps tournent sur le même serveur (`memocat.fr`).

Tout passe par ce qui existe déjà pour la console de sécurité :
- même hôte `https://memocat.fr` ;
- même jeton `Authorization: Bearer …` du **compte console** ;
- même WebSocket STOMP `wss://memocat.fr/ws`.

Pour tout autre compte, le serveur répond `403`.

## 1. Le principe

| Besoin | Où |
|---|---|
| Chiffres par app (en ligne, connexions, erreurs) | `GET /api/dash/overview`, puis poussés toutes les 5 s |
| Historique des logs, filtré | `GET /api/dash/logs` |
| Logs et connexions en direct | STOMP `SUBSCRIBE /user/queue/dash` |

Côté WuOS, les champs inconnus sont ignorés et les champs absents prennent une
valeur par défaut. Le serveur peut donc ajouter des champs sans rien casser.

## 2. `GET /api/dash/overview`

```json
{
  "at": "2026-12-04T18:20:00Z",
  "apps": [
    {
      "app": "memocat",
      "version": "1.42.0",
      "upSince": "2026-12-01T03:10:00Z",
      "onlineNow": 3,
      "openSockets": 5,
      "last24h": { "success": 41, "refused": 6, "blocked": 2 },
      "requestsPerMin": 120,
      "errorsPerMin": 0,
      "lastErrorAt": null
    },
    { "app": "memochat", "...": "mêmes champs" }
  ]
}
```

- `app` vaut `memocat` ou `memochat`. On peut ajouter `server` pour le processus
  commun : JVM, base de données, disque.
- `errorsPerMin` compte les réponses 5xx et les exceptions non gérées.

## 3. `GET /api/dash/logs`

Paramètres, tous optionnels :

| Paramètre | Valeurs |
|---|---|
| `app` | `memocat`, `memochat` ou `server` |
| `level` | niveau minimum : `DEBUG`, `INFO`, `WARN` ou `ERROR` (défaut `INFO`) |
| `q` | texte cherché dans `message` et `logger`, insensible à la casse |
| `before` | `id` : les lignes plus anciennes que celle-ci (pagination) |
| `limit` | 1 à 200 (défaut 100) |

Réponse, la plus récente en premier :

```json
{
  "items": [
    {
      "id": 99812,
      "at": "2026-12-04T18:19:58.231Z",
      "app": "memochat",
      "level": "WARN",
      "logger": "chat.ws.SessionHandler",
      "message": "WebSocket fermé par le client (1006)",
      "requestId": "a1b2c3",
      "ip": "203.0.113.7",
      "account": "lou",
      "stack": null
    }
  ],
  "nextBefore": 99700
}
```

- `id` croît strictement (sert à la pagination et à éviter les doublons).
- `stack` n'apparaît que pour `ERROR`, coupée à 4 000 caractères.
- `account` est le prénom du compte quand il est connu, sinon `null`.

## 4. En direct : `SUBSCRIBE /user/queue/dash`

Une en-tête d'abonnement optionnelle, `level:WARN`, ne pousse que les lignes de
ce niveau ou plus (défaut `INFO`). Chaque `MESSAGE` a la forme
`{ "type": …, "data": … }` :

| `type` | `data` | Quand |
|---|---|---|
| `log` | une ligne, comme au § 3 | à chaque ligne de log |
| `stats` | l'objet du § 2 | toutes les 5 s |
| `connection` | voir ci-dessous | à chaque connexion, déconnexion ou refus |
| `dropped` | `{ "count": 120 }` | trop de lignes d'un coup (voir § 5) |

```json
{ "app": "memochat", "at": "…", "kind": "login",
  "account": "lou", "ip": "203.0.113.7", "location": "Lyon, FR", "device": "Android" }
```

`kind` vaut :
- `login` : connexion réussie ;
- `logout` : déconnexion ;
- `refused` : mauvais mot de passe, compte inconnu… ;
- `blocked` : adresse bannie ;
- `socket_open` : WebSocket ouvert ;
- `socket_close` : WebSocket fermé.

Les tentatives de MemoChat passent-elles déjà par le labyrinthe de MemoCat ? Si
oui, ajoutez `"app": "memochat"` aux `Event` de `/api/security/events` et de
`/user/queue/security`. WuOS les colorera, et le labyrinthe montrera les deux
apps.

## 5. Règles

- **Jamais de secret dans un log envoyé** : retirer les mots de passe, jetons,
  cookies, en-têtes `Authorization`, clés et contenus de messages. Le serveur
  nettoie la ligne avant de la garder pour Dash.
- **Débit** : au plus 50 lignes par seconde poussées par abonné ; au-delà, un
  seul `dropped` avec le nombre de lignes sautées. L'historique (§ 3) garde tout.
- **Rétention** : les 7 derniers jours, ou 100 000 lignes au plus (un tampon
  tournant suffit, en mémoire ou en base).
- Le compte console seul (`403` sinon). Le WebSocket ne pousse rien aux autres comptes.
- Même limitation de débit que les autres routes de la console (`429`).

## 6. Questions pour usy2

1. Quelle bibliothèque de logs utilise le serveur (Logback ? autre) ? Un
   *appender* qui recopie chaque ligne dans le tampon de Dash est la voie la
   plus simple.
2. MemoCat et MemoChat sont-ils un seul processus ou deux ? Si c'est un seul,
   comment distinguer `app` (paquet Java, préfixe de route) ?
3. Les tentatives de MemoChat passent-elles déjà par la sécurité de MemoCat (§ 4) ?
