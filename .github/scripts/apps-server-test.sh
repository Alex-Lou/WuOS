#!/usr/bin/env bash
# Tests of apps-server.sh's pure parts (no server): which builds may go, and the
# files it writes. Run: bash .github/scripts/apps-server-test.sh
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=apps-server.sh
source "$here/apps-server.sh"

fails=0
check() { # NAME EXPECTED ACTUAL
  if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: expected « $2 », got « $3 »"; fails=$((fails + 1)); fi
}
line() { echo $(cat); }

# Which builds may go.
check "nothing past the newest kept" "" "$(prunable 3 "10 11 12" "" | line)"
check "the oldest go" "8 9" "$(prunable 3 "8 9 10 11 12" "" | line)"
check "a channel's build stays" "9" "$(prunable 3 "8 9 10 11 12" "8" | line)"
check "duplicates and junk ignored" "1" "$(prunable 2 "1 2 3 3 x 2" "" | line)"
check "empty server" "" "$(prunable 15 "" "" | line)"

# A build's file.
work=$(mktemp -d)
printf 'apk bytes' > "$work/a.apk"
build_json "$work/a.apk" WuPad-12.apk 1.0.12 12 abc123 "Corrige le clavier" "" > "$work/b.json"
check "build file" "12 WuPad-12.apk 9 abc123 Corrige le clavier none" \
  "$(jq -r '"\(.build) \(.apk) \(.size) \(.commit) \(.notes) \(.rollbackOf // "none")"' "$work/b.json")"
build_json "$work/a.apk" WuPad-13.apk 1.0.13 13 abc123 "Retour" 9 > "$work/r.json"
check "rollback build" "9" "$(jq -r '.rollbackOf' "$work/r.json")"
check "sha256" "64" "$(jq -r '.sha256 | length' "$work/b.json")"

# A channel's file and its history.
channel_json "$work/b.json" famille 2026-12-08T10:00:00Z 2026-12-08T20:00:00Z silencieux > "$work/c.json"
check "channel file" "famille 12 2026-12-08T20:00:00Z silencieux" "$(jq -r '"\(.channel) \(.build) \(.notBefore) \(.mode)"' "$work/c.json")"
channel_json "$work/b.json" test 2026-12-08T10:00:00Z "" "" > "$work/t.json"
check "no notBefore nor mode when not asked" "false false" "$(jq -r '"\(has("notBefore")) \(has("mode"))"' "$work/t.json")"
echo '[{"build": 11}]' > "$work/h.json"
check "history: newest first" "12 promote 11" "$(history_add "$work/h.json" "$work/c.json" promote | jq -r '"\(.[0].build) \(.[0].by) \(.[1].build)"')"
seq 1 60 | jq -s 'map({build: .})' > "$work/long.json"
check "history: the last 50" "50" "$(history_add "$work/long.json" "$work/c.json" promote | jq 'length')"

# The index.
echo '[{"build": 10}, {"build": 12}, {"build": 9}]' > "$work/i.json"
check "index: added once, newest first" "12 10 9" "$(index_kept "$work/i.json" "$work/b.json" "" | jq -r '[.[].build] | join(" ")')"
check "index: without the builds gone" "12 10" "$(index_kept "$work/i.json" "$work/b.json" "$(printf '9\n')" | jq -r '[.[].build] | join(" ")')"

# rsync tried again while the server's rrsync is busy, never on another failure (a fake rsync).
mkdir -p "$work/bin"
cat > "$work/bin/rsync" <<'FAKE'
#!/usr/bin/env bash
n=$(cat "$COUNT" 2>/dev/null || echo 0); echo $((n + 1)) > "$COUNT"
if [ "$n" -lt "$BUSY" ]; then
  [ "$CODE" = 12 ] && echo "Another instance of rrsync is running" >&2 || echo "some other failure" >&2
  exit "$CODE"
fi
echo "sent $*"
FAKE
chmod +x "$work/bin/rsync"
retry() { PATH="$work/bin:$PATH" RSYNC_PAUSE=0 ssh_cmd=ssh COUNT="$work/count" BUSY=$1 CODE=$2 bash "$here/rsync-retry.sh" a b 2> /dev/null; echo " exit $? tries $(cat "$work/count")"; rm -f "$work/count"; }
check "rsync: busy twice, then sent" "sent -e ssh a b exit 0 tries 3" "$(retry 2 12 | line)"
check "rsync: busy too long" "exit 12 tries 6" "$(retry 9 12 | line)"
check "rsync: another failure is not retried" "exit 23 tries 1" "$(retry 1 23 | line)"

# Which build a channel points to; nothing deleted when it cannot be told (a small local server).
if command -v python3 > /dev/null; then
  mkdir -p "$work/www/wupad/channels"
  echo '{"build": 305}' > "$work/www/wupad/latest.json"
  echo 'not json' > "$work/www/wupad/channels/test.json"
  port=$((20000 + RANDOM % 20000))
  python3 -m http.server "$port" --bind 127.0.0.1 --directory "$work/www" > /dev/null 2>&1 &
  server=$!
  for _ in 1 2 3 4 5 6 7 8 9 10; do curl -s -o /dev/null "http://127.0.0.1:$port/" && break; sleep 0.3; done
  answer() { BASE_URL="http://127.0.0.1:$port" channel_build "$1" && echo " ok" || echo " unknown"; }
  check "channel: its build" "305 ok" "$(answer wupad/latest.json | line)"
  check "channel: none yet (404)" "ok" "$(answer wuos/latest.json | line)"
  check "channel: broken file" "unknown" "$(answer wupad/channels/test.json | line)"
  kill "$server" 2> /dev/null || true
  check "channel: no answer" "unknown" "$(answer wupad/latest.json | line)"
fi
rm -rf "$work"

[ "$fails" = 0 ] && echo "all good" || { echo "$fails failed"; exit 1; }
