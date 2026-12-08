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

# A build's plain name and changes: no CI/docs commits, no prefixes, file names, hashes; once each; at most 6.
cl() { printf '%s\n' "$@" | clean_changes | jq -c .; }
check "changes: cleaned" '{"title":"Clavier plus précis","changes":["Clavier plus précis","Corrige le crash"]}' \
  "$(cl 'CI : retry rsync' 'WuPad: feat(clavier): Clavier plus précis (#12)' 'docs: README' 'fix: corrige le crash Keyboard.kt abc1234def' 'Merge branch x' 'clavier plus précis')"
check "changes: never empty" '{"title":"Petites corrections","changes":["Petites corrections"]}' "$(cl 'ci: cache' 'docs(readme): typo')"
check "changes: at most 6" "6" "$(cl a1x b2x c3x d4x e5x f6x g7x | jq '.changes | length')"
check "title: about 40 characters" "Un titre beaucoup trop long pour la…" "$(cl 'Un titre beaucoup trop long pour la tour de contrôle' | jq -r .title)"
check "build file: its name from the commits" "Corrige le clavier" "$(jq -r .title "$work/b.json")"
build_json "$work/a.apk" WuPad-14.apk 1.0.14 14 abc "x" "" "$(printf 'Thème sombre\nci: y')" > "$work/l.json"
check "build file: changes from its commits" '["Thème sombre"]' "$(jq -c .changes "$work/l.json")"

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

# What a mirror does: libre = latest.json as always (and the build recorded); under control = recorded only.
check "mirror: libre, new build" "latest record" "$(mirror_plan free 7 7 8)"
check "mirror: under control, new build" "record" "$(mirror_plan controlled 7 7 8)"
check "mirror: libre, latest.json already written by the app's own CI" "record" "$(mirror_plan free 8 7 8)"
check "mirror: under control, nothing new" "" "$(mirror_plan controlled 7 8 8)"
check "mirror: libre, all done" "" "$(mirror_plan free 8 8 8)"

# « Prendre le contrôle » / « Rendre la main » on a small local server: put() writes into its folder.
if command -v python3 > /dev/null; then
  www="$work/srv"
  mkdir -p "$www/wucine" "$www/wulink"
  printf 'cine' > "$www/wucine/WuCine-7.apk"
  jq -n --arg s "$(printf 'cine' | sha256sum | cut -d' ' -f1)" '{version: "0.1.7", build: 7, apk: "WuCine-7.apk", sha256: $s, size: 4}' > "$www/wucine/latest.json"
  printf 'link' > "$www/wulink/WuLink-5.exe"
  jq -n --arg s "$(printf 'link' | sha256sum | cut -d' ' -f1)" '{build: 5, sha256: $s, sig: "MEUC", exe: "WuLink-5.exe", notes: "Corrige"}' > "$www/wulink/latest.json"
  cp "$www/wulink/latest.json" "$work/wulink-signed.json"
  to=srv
  put() { # the forms apps-server.sh uses: a file, -r a folder, --list-only, --delete of the included
    local list="" del="" incs=() args=() a
    for a in "$@"; do
      case "$a" in
        -r) ;; --list-only) list=1 ;; --delete) del=1 ;; --include=*) incs+=("${a#--include=}") ;; --exclude=*) ;;
        *) args+=("${a/#srv:/$www/}") ;;
      esac
    done
    if [ -n "$list" ]; then ls -l "${args[0]}" | tail -n +2; return; fi
    if [ -n "$del" ]; then for a in "${incs[@]}"; do rm -f "${args[1]}$a" 2> /dev/null || true; done; return; fi
    if [ -d "${args[0]}" ]; then mkdir -p "${args[1]}" && cp -r "${args[0]}." "${args[1]}"; else mkdir -p "$(dirname "${args[1]}")" && cp "${args[0]}" "${args[1]}"; fi
  }
  port=$((20000 + RANDOM % 20000))
  python3 -m http.server "$port" --bind 127.0.0.1 --directory "$www" > /dev/null 2>&1 &
  server=$!
  for _ in 1 2 3 4 5 6 7 8 9 10; do curl -s -o /dev/null "http://127.0.0.1:$port/" && break; sleep 0.3; done
  export BASE_URL="http://127.0.0.1:$port"
  check "control: libre at first" "free" "$(control_state wucine)"
  check "control: WuPad always" "controlled" "$(control_state wupad)"
  take_control wucine > /dev/null
  check "control: taken" "controlled" "$(control_state wucine)"
  check "control: famille is the same build" "famille 7 0.1.7 WuCine-7.apk" "$(jq -r '"\(.channel) \(.build) \(.version) \(.apk)"' "$www/wucine/latest.json")"
  check "control: its build recorded" "7 7" "$(jq -r '.build' "$www/wucine/builds/7.json") $(jq -r '.[0].build' "$www/wucine/builds/index.json")"
  before=$(cat "$www/wucine/latest.json")
  take_control wucine > /dev/null
  check "control: taken twice changes nothing" "$before" "$(cat "$www/wucine/latest.json")"
  release_control wucine > /dev/null
  check "control: handed back" "free" "$(control_state wucine)"
  check "control: handing back leaves famille" "$before" "$(cat "$www/wucine/latest.json")"
  take_control wulink > /dev/null
  check "control: WuLink's latest.json still the signed file" "$(jq -S . "$work/wulink-signed.json")" "$(jq -S . "$www/wulink/latest.json")"
  check "control: WuLink's build keeps it" "MEUC WuLink-5.exe" "$(jq -r '"\(.signed.sig) \(.apk)"' "$www/wulink/builds/5.json")"
  rename_build wucine 7 "Films plus rapides" > /dev/null
  check "rename: the owner's name" "Films plus rapides owner Films plus rapides" "$(jq -r '"\(.title) \(.titledBy)"' "$www/wucine/builds/7.json") $(jq -r '.[0].title' "$www/wucine/builds/index.json")"
  jq -n '{build: 3, commit: "abc", channel: "famille"}' > "$www/wulink/channels/rollback.json"
  check "rollback: its rebuild arrives" "3 famille" "$(rollback_wanted wulink abc)"
  check "rollback: another build" "" "$(rollback_wanted wulink def)"
  kill "$server" 2> /dev/null || true
fi
rm -rf "$work"

[ "$fails" = 0 ] && echo "all good" || { echo "$fails failed"; exit 1; }
