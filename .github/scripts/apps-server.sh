#!/usr/bin/env bash
# Our server's release files (apps.memocat.fr), shared by android.yml, promote.yml
# and rollback.yml. Who gets which build is decided here, in plain files that
# only CI writes. In each app's folder (wuos, wupad, wustore: built here by android.yml;
# wutorrent, wucine, foldup, wulink: built in their own repository, copied by
# mirror-apks.yml / mirror-wulink.yml):
#
#   <Prefix>-<N>.apk (+ .apk.json)   every build's APK (WuLink: its .exe), at the folder's root: the WuOS
#                                    and WuPad already installed only take a bare file name
#   builds/<N>.json                  that build: { version, build, apk, sha256, size, date,
#                                    commit, notes (the commit's title), rollbackOf?,
#                                    title (a short plain name; the owner's, once renamed:
#                                    titledBy « owner »), changes (plain lines) }
#   builds/index.json                every build kept, newest first (read by « Tour de contrôle »)
#   channels/test.json               « test »: the newest build, set by every CI build
#   latest.json                      « famille »: only what promote.yml sends (for WuOS, whose
#                                    only user is the owner, every build too)
#   channels/<channel>-history.json  each change of a channel, newest first (the last 50)
#   channels/controlled              the owner's switch, « sous contrôle » (written by promote.yml).
#                                    Absent (« libre »): the app's latest.json is written by each
#                                    new build, as it always was. Present: only promote.yml writes
#                                    it. WuPad and Wu Store are always under control.
#   channels/rollback.json           a « retour » asked of another repository (rollback.yml):
#                                    when its rebuild arrives, the mirror sends it to its channel
#
# WuLink's latest.json is what PCs read and check: its « famille » is the build's
# signed file as the release made it (builds/<N>.json's « signed »), nothing added.
#
# A channel file is its build's file plus { channel, promotedAt, notBefore?, mode? }:
# notBefore (UTC, ISO) = not offered before then; mode = « silencieux » or « notifié ».
# The last KEEP_BUILDS builds are kept, and always the ones a channel points to.
#
#   As functions:  source apps-server.sh; server_open || exit 0; publish_build …; server_close
#   As a command:  apps-server.sh prunable KEEP "PRESENT…" "REFERENCED…"   (pure, tested)
set -euo pipefail

BASE_URL=${BASE_URL:-https://apps.memocat.fr}
KEEP_BUILDS=${KEEP_BUILDS:-15}
SCRIPTS_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

# The file names' prefix of each app folder.
prefix_of() {
  case "$1" in
    wuos) echo WuOS ;;
    wupad) echo WuPad ;;
    wustore) echo WuStore ;;
    wutorrent) echo WuTorrent ;;
    wucine) echo WuCine ;;
    foldup) echo Fold-Up ;;
    wulink) echo WuLink ;;
    *) echo "::error::unknown app « $1 » (wuos, wupad, wustore, wutorrent, wucine, foldup or wulink)" >&2; return 1 ;;
  esac
}

# The extension of a folder's builds: WuLink is a Windows .exe, the others APKs.
ext_of() { [ "$1" = wulink ] && echo exe || echo apk; }

# What a mirror does with release N, as words: « latest » (latest.json written and the
# old files pruned, exactly as before the Tour de contrôle) only while the app is
# libre and the server's latest.json is older; « record » (builds/<N>.json, « test »,
# the index) while the server has not recorded it. STATE: free or controlled.
mirror_plan() {
  local state=$1 have_latest=$2 have_test=$3 n=$4 out=""
  if [ "$state" = free ] && [ "$have_latest" -lt "$n" ]; then out=latest; fi
  if [ "$have_test" -lt "$n" ]; then out="$out record"; fi
  echo $out
}

# ---- pure: which builds may go

# Prints, oldest first, the builds of PRESENT that may be deleted: all but the
# KEEP newest, never one in REFERENCED (what a channel points to).
prunable() {
  local keep=$1 present=$2 referenced=$3 newest n
  newest=$(printf '%s\n' $present | grep -E '^[0-9]+$' | sort -n -r -u | head -n "$keep" || true)
  for n in $(printf '%s\n' $present | grep -E '^[0-9]+$' | sort -n -u || true); do
    grep -qx "$n" <<< "$newest" && continue
    printf '%s\n' $referenced | grep -qx "$n" && continue
    echo "$n"
  done
}

# A channel's file: BUILD_FILE's build plus { channel, promotedAt, notBefore?, mode? }.
channel_json() {
  local build_file=$1 channel=$2 at=$3 not_before=${4:-} mode=${5:-}
  jq --arg ch "$channel" --arg at "$at" --arg nb "$not_before" --arg m "$mode" \
    '. + {channel: $ch, promotedAt: $at} + (if $nb == "" then {} else {notBefore: $nb} end) + (if $m == "" then {} else {mode: $m} end)' \
    "$build_file"
}

# A channel's history (OLD_FILE, a list) with CHANNEL_FILE's change first; the last 50.
history_add() {
  local old_file=$1 channel_file=$2 by=$3
  jq --slurpfile c "$channel_file" --arg by "$by" \
    '[$c[0] | {build, version, at: .promotedAt, by: $by} + (if .notBefore then {notBefore} else {} end) + (if .mode then {mode} else {} end) + (if .rollbackOf then {rollbackOf} else {} end)] + . | .[:50]' \
    "$old_file"
}

# builds/index.json: OLD_FILE (a list) with BUILD_FILE's build, newest first, without the builds GONE.
index_kept() {
  local old_file=$1 build_file=$2 gone=${3:-}
  jq --slurpfile b "$build_file" --arg gone "$gone" \
    '($gone | split("\n") | map(select(. != "") | tonumber)) as $g
     | map(select(.build != $b[0].build)) + $b | sort_by(-.build) | map(select(.build | IN($g[]) | not))' \
    "$old_file"
}

# ---- a build's plain name and what it brings (for « Tour de contrôle »)

# Commit titles on stdin (one per line, newest first) → { title, changes }: the
# technical ones left out (CI, docs, tests, merges), their prefixes, file names,
# hashes and issue numbers taken away, the same line once, at most 6. title: the
# first line, about 40 characters. Never empty: « Petites corrections ».
clean_changes() {
  jq -R -s '
    def technical: test("^\\s*(ci|docs?|build|tests?|style)(\\([^)]*\\))?\\s*!?:"; "i") or test("^Merge |\\[skip ci\\]"; "i");
    def unprefix: sub("^\\s*((feat|fix|refactor|perf|wip|chore|ui)(\\([^)]*\\))?|wuos|wupad|wu ?store|wulink|wucin[eé]|wutorrent|fold-up)\\s*!?:\\s*"; ""; "i");
    def tidy: unprefix | unprefix
      | gsub("\\s*\\(#[0-9]+\\)"; "") | gsub("`[^`]*`"; "") | gsub("\\b[0-9a-f]{7,40}\\b"; "")
      | gsub("[^\\s]+\\.(kts?|ya?ml|sh|py|json|md|xml|gradle|rs|toml|tsx?|js|html|css)\\b"; "")
      | gsub("\\s+"; " ") | sub("^[\\s:;,·-]+"; "") | sub("[\\s:;,·-]+$"; "")
      | if length > 0 then (.[0:1] | ascii_upcase) + .[1:] else . end;
    def short: if length > 40 then (.[0:40] | sub(" [^ ]*$"; "")) + "…" else . end;
    split("\n") | map(select(test("\\S")) | select(technical | not) | tidy | select(length > 2))
    | reduce .[] as $l ([]; if any(.[]; ascii_downcase == ($l | ascii_downcase)) then . else . + [$l] end)
    | .[:6] | if length == 0 then ["Petites corrections"] else . end
    | {title: (.[0] | short), changes: .}'
}

# The titles of the commits since FOLDER's previous build (its « test » build's
# commit) that touched PATHS, newest first, from the checkout in the current folder.
# Nothing when it cannot be told (the first build, a rollback to an older commit).
commits_since() {
  local folder=$1 prev; shift
  prev=$(fetch "$folder/channels/test.json" 2> /dev/null | jq -r '.commit // empty' 2> /dev/null || true)
  [ -n "$prev" ] || return 0
  git fetch -q --deepen=300 2> /dev/null || true
  git log --format=%s "$prev..HEAD" -- "$@" 2> /dev/null | head -n 50 || true
}

# ---- the connection (the deploy key only writes into /srv/apps: rrsync, relative paths)

# False (with a warning) when the two secrets are missing: nothing is sent then.
server_open() {
  if [ -z "${DEPLOY_KEY:-}" ] || [ -z "${HOST_KEY:-}" ]; then
    echo "::warning::APPS_DEPLOY_KEY or APPS_HOST_KEY missing: nothing sent to apps.memocat.fr"
    return 1
  fi
  mkdir -p ~/.ssh && chmod 700 ~/.ssh
  printf '%s\n' "$DEPLOY_KEY" > ~/.ssh/apps && chmod 600 ~/.ssh/apps
  printf '%s\n' "$HOST_KEY" > ~/.ssh/known_hosts
  ssh_cmd="ssh -i $HOME/.ssh/apps -o IdentitiesOnly=yes -o StrictHostKeyChecking=yes -o UserKnownHostsFile=$HOME/.ssh/known_hosts"
  to=deploy-apps@memocat.fr
  export ssh_cmd to
}

server_close() { rm -f ~/.ssh/apps; }

# rsync to our server, tried again while another copy runs there (rrsync takes one at a time).
put() { bash "$SCRIPTS_DIR/rsync-retry.sh" "$@"; }

# A file of our server, as phones read it (fails on 404).
fetch() { curl -fsS -H 'Cache-Control: no-cache' "$BASE_URL/$1"; }

# ---- a build

# Prints builds/<N>.json for FILE (its APK).
# LOG: the commit titles it brings (one per line); none: NOTES alone.
build_json() {
  local file=$1 apk=$2 version=$3 n=$4 commit=$5 notes=$6 rollback_of=${7:-} log=${8:-}
  printf '%s\n' "${log:-$notes}" | clean_changes | jq -n --arg v "$version" --arg b "$n" --arg f "$apk" \
    --arg s "$(sha256sum "$file" | cut -d' ' -f1)" --arg z "$(stat -c%s "$file")" \
    --arg d "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --arg c "$commit" --arg t "$notes" --arg r "$rollback_of" \
    '{version: $v, build: ($b | tonumber), apk: $f, sha256: $s, size: ($z | tonumber), date: $d, commit: $c, notes: $t}
     + (if $r == "" then {} else {rollbackOf: ($r | tonumber)} end) + input'
}

# Points CHANNEL (famille|test) of FOLDER at the build described by BUILD_FILE,
# and writes it in the channel's history. BY: build, promote or rollback.
write_channel() {
  local folder=$1 channel=$2 build_file=$3 not_before=${4:-} mode=${5:-} by=${6:-build}
  local work
  case "$channel" in
    famille|test) ;;
    *) echo "::error::unknown channel « $channel » (famille or test)"; return 1 ;;
  esac
  work=$(mktemp -d)
  mkdir -p "$work/channels"
  channel_json "$build_file" "$channel" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$not_before" "$mode" > "$work/channel.json"
  cat "$work/channel.json"
  # Its history: the server's, this change first (unreadable: started again).
  fetch "$folder/channels/$channel-history.json" > "$work/old.json" 2>/dev/null && jq -e 'type == "array"' "$work/old.json" > /dev/null 2>&1 || echo '[]' > "$work/old.json"
  history_add "$work/old.json" "$work/channel.json" "$by" > "$work/channels/$channel-history.json"
  if [ "$channel" = famille ] && [ "$folder" = wulink ]; then
    # PCs check this file's signature: the release's signed file, as it was.
    jq -e '.signed | objects' "$build_file" > "$work/latest.json" || { echo "::error::wulink: this build has no signed latest.json"; rm -rf "$work"; return 1; }
    put "$work/latest.json" "$to:$folder/latest.json"
  elif [ "$channel" = famille ]; then
    put "$work/channel.json" "$to:$folder/latest.json"
  else
    cp "$work/channel.json" "$work/channels/test.json"
  fi
  # As a folder: rsync makes channels/ the first time. test.json and the history in one copy.
  if ! put -r "$work/channels/" "$to:$folder/channels/"; then
    # For « test », that copy was the channel itself.
    [ "$channel" = test ] && { rm -rf "$work"; return 1; }
    echo "::warning::$folder: $channel-history.json not written"
  fi
  rm -rf "$work"
}

# The build a channel's file points to (on the server): its number, nothing when the
# channel has none yet (404). Fails when it cannot be told (no answer, a broken file).
channel_build() {
  local url=$1 code body
  body=$(mktemp)
  code=$(curl -s -o "$body" -w '%{http_code}' -H 'Cache-Control: no-cache' "$BASE_URL/$url" || true)
  case "$code" in
    404) rm -f "$body"; return 0 ;;
    200) jq -er '.build | select(type == "number")' "$body" 2> /dev/null || { rm -f "$body"; return 1; } ;;
    *) rm -f "$body"; return 1 ;;
  esac
  rm -f "$body"
}

# Adds BUILD_FILE to builds/index.json, then deletes the builds no longer kept
# (their APK, its sidecar, their builds/<N>.json). A failure here only warns.
update_index() {
  local folder=$1 build_file=$2
  local prefix ext work present referenced gone n args
  prefix=$(prefix_of "$folder")
  ext=$(ext_of "$folder")
  work=$(mktemp -d)
  fetch "$folder/builds/index.json" > "$work/old.json" 2>/dev/null && jq -e 'type == "array"' "$work/old.json" > /dev/null 2>&1 || echo '[]' > "$work/old.json"
  index_kept "$work/old.json" "$build_file" "" > "$work/index.json"
  # On the server: the indexed builds and every numbered APK (those from before the index too).
  present="$(jq -r '.[].build' "$work/index.json") $(put --list-only "$to:$folder/" | awk '{print $NF}' | sed -nE "s/^$prefix-([0-9]+)\.$ext\$/\1/p" || true)"
  # What the channels point to is never deleted; if a channel cannot be read, nothing is.
  local family testing
  gone=""
  if family=$(channel_build "$folder/latest.json") && testing=$(channel_build "$folder/channels/test.json"); then
    referenced="$(jq -r '.build' "$build_file") $family $testing"
    gone=$(prunable "$KEEP_BUILDS" "$present" "$referenced")
  else
    echo "::warning::$folder: a channel could not be read, no build removed this time"
  fi
  index_kept "$work/old.json" "$build_file" "$gone" > "$work/kept.json"
  mkdir -p "$work/up/builds"
  cp "$work/kept.json" "$work/up/builds/index.json"
  put -r "$work/up/builds/" "$to:$folder/builds/" || echo "::warning::$folder: builds/index.json not written"
  if [ -n "$gone" ]; then
    echo "$folder: builds removed: $(echo $gone)"
    rm -rf "$work/up" && mkdir -p "$work/up/builds"
    args=(--include=builds/)
    for n in $gone; do args+=(--include="$prefix-$n.$ext" --include="$prefix-$n.$ext.json" --include="builds/$n.json"); done
    put -r --delete "${args[@]}" --exclude='*' "$work/up/" "$to:$folder/" || echo "::warning::$folder: old builds not removed: $(echo $gone)"
  fi
  rm -rf "$work"
}

# Sends a new build of FOLDER (its APK FILE, number N) and makes it the « test » channel.
publish_build() {
  local folder=$1 file=$2 n=$3 version=$4 commit=$5 notes=$6 rollback_of=${7:-} log=${8:-}
  local prefix apk work
  prefix=$(prefix_of "$folder")
  apk="$prefix-$n.apk"
  work=$(mktemp -d)
  mkdir -p "$work/apk" "$work/builds"
  cp "$file" "$work/apk/$apk"
  # Its line for Wu Store's history (versions.json) and its own file.
  bash "$SCRIPTS_DIR/versions.sh" sidecar "$work/apk/$apk" "$apk" "$version" "$n" > "$work/apk/$apk.json"
  # The APK first, then what points to it: a phone never sees a build whose file has not arrived.
  put -r "$work/apk/" "$to:$folder/"
  record_build "$folder" "$work/apk/$apk" "$n" "$version" "$commit" "$notes" "$rollback_of" "" "$log"
  bash "$SCRIPTS_DIR/versions.sh" publish "$folder" "$prefix" apk || echo "::warning::$folder: versions.json not written"
  rm -rf "$work"
}

# Records a build whose file (FILE, a local copy) is already on our server: its
# builds/<N>.json, the « test » channel, the index. SIGNED: WuLink's signed latest.json;
# LOG: the commit titles it brings (see build_json).
record_build() {
  local folder=$1 file=$2 n=$3 version=$4 commit=$5 notes=$6 rollback_of=${7:-} signed=${8:-} log=${9:-}
  local name work
  name="$(prefix_of "$folder")-$n.$(ext_of "$folder")"
  work=$(mktemp -d)
  mkdir -p "$work/builds"
  build_json "$file" "$name" "$version" "$n" "$commit" "$notes" "$rollback_of" "$log" > "$work/b.json"
  if [ -n "$signed" ]; then
    jq --slurpfile s "$signed" '. + {signed: $s[0]}' "$work/b.json" > "$work/builds/$n.json"
  else
    cp "$work/b.json" "$work/builds/$n.json"
  fi
  cat "$work/builds/$n.json"
  put -r "$work/builds/" "$to:$folder/builds/"
  write_channel "$folder" test "$work/builds/$n.json" "" "" "${rollback_of:+rollback}"
  update_index "$folder" "$work/builds/$n.json"
  rm -rf "$work"
}

# « Renommer »: the owner's name for build N of FOLDER (it wins over the automatic one).
rename_build() {
  local folder=$1 n=$2 title=$3 work
  work=$(mktemp -d)
  mkdir -p "$work/builds"
  if ! fetch "$folder/builds/$n.json" > "$work/old.json" || ! jq -e '.build' "$work/old.json" > /dev/null; then
    echo "::error::$folder build $n is not on our server (builds/$n.json)"; rm -rf "$work"; return 1
  fi
  jq --arg t "$title" '. + {title: $t, titledBy: "owner"}' "$work/old.json" > "$work/builds/$n.json"
  put -r "$work/builds/" "$to:$folder/builds/"
  update_index "$folder" "$work/builds/$n.json"
  rm -rf "$work"
}

# ---- the owner's switch: « sous contrôle » or « libre »

# Prints controlled or free; fails when our server cannot tell (then nothing is decided).
control_state() {
  local code
  case "$1" in wupad|wustore) echo controlled; return 0 ;; esac
  code=$(curl -s -o /dev/null -w '%{http_code}' -H 'Cache-Control: no-cache' "$BASE_URL/$1/channels/controlled" || true)
  case "$code" in
    200) echo controlled ;;
    404) echo free ;;
    *) echo "::error::$1: cannot tell whether it is under control (HTTP $code)" >&2; return 1 ;;
  esac
}

# Deletes one file of a folder on our server (rrsync: an empty folder, synced with only it included).
remove_file() {
  local dir=$1 name=$2 empty
  empty=$(mktemp -d)
  put -r --delete --include="$name" --exclude='*' "$empty/" "$to:$dir/"
  rm -rf "$empty"
}

# « Prendre le contrôle »: the switch first (from then on no build reaches latest.json by
# itself), then what latest.json holds now is promoted to « famille »: the same build,
# so nothing changes for anyone. A build from before the Tour de contrôle gets its
# builds/<N>.json from latest.json. Already under control: nothing is done.
take_control() {
  local folder=$1 state n work
  prefix_of "$folder" > /dev/null
  state=$(control_state "$folder") || return 1
  if [ "$state" = controlled ]; then echo "$folder is already under control"; return 0; fi
  work=$(mktemp -d)
  mkdir -p "$work/channels" "$work/builds"
  jq -n --arg at "$(date -u +%Y-%m-%dT%H:%M:%SZ)" '{since: $at}' > "$work/channels/controlled"
  put -r "$work/channels/" "$to:$folder/channels/"
  n=$(channel_build "$folder/latest.json") || { echo "::error::$folder/latest.json cannot be read"; rm -rf "$work"; return 1; }
  if [ -z "$n" ]; then echo "$folder: no latest.json yet, under control from its first promote"; rm -rf "$work"; return 0; fi
  if ! fetch "$folder/builds/$n.json" > /dev/null 2>&1; then
    fetch "$folder/latest.json" > "$work/latest.json"
    jq --arg f "$folder" '
      if $f == "wulink" then {version: ("0.1." + (.build | tostring)), build, apk: .exe, sha256, notes: (.notes // ""), signed: .}
      else del(.channel, .promotedAt, .notBefore, .mode) end' "$work/latest.json" > "$work/builds/$n.json"
    put -r "$work/builds/" "$to:$folder/builds/"
    update_index "$folder" "$work/builds/$n.json"
  fi
  promote "$folder" "$n" famille "" "" control
  rm -rf "$work"
}

# « Rendre la main »: the switch removed; the next build writes latest.json again, as always.
release_control() {
  local folder=$1
  case "$folder" in wupad|wustore) echo "::error::$folder is always under control (famille only through promote)"; return 1 ;; esac
  prefix_of "$folder" > /dev/null
  remove_file "$folder/channels" controlled
}

# The « retour » rollback.yml asked for FOLDER, if its rebuild is COMMIT: prints
# « <build brought back> <channel> », nothing otherwise.
rollback_wanted() {
  local folder=$1 commit=$2
  [ -n "$commit" ] || return 0
  fetch "$folder/channels/rollback.json" 2> /dev/null | jq -r --arg c "$commit" 'select(.commit == $c) | "\(.build) \(.channel)"' 2> /dev/null || true
}

# Points CHANNEL of FOLDER at build N (already on the server). For WuPad's and
# Wu Store's « famille », WuPad.apk / WuStore.apk (the fixed links people are
# sent) become that build too.
promote() {
  local folder=$1 n=$2 channel=$3 not_before=${4:-} mode=${5:-} by=${6:-promote}
  local prefix work apk
  prefix=$(prefix_of "$folder")
  work=$(mktemp -d)
  if ! fetch "$folder/builds/$n.json" > "$work/build.json" || ! jq -e '.build and .apk and .sha256' "$work/build.json" > /dev/null; then
    echo "::error::$folder build $n is not on our server (builds/$n.json)"; return 1
  fi
  apk=$(jq -r '.apk' "$work/build.json")
  if ! curl -fsSI "$BASE_URL/$folder/$apk" > /dev/null; then
    echo "::error::$folder/$apk is not on our server"; return 1
  fi
  if [ "$channel" = famille ] && { [ "$folder" = wupad ] || [ "$folder" = wustore ]; }; then
    mkdir -p "$work/fixed"
    curl -fsS "$BASE_URL/$folder/$apk" -o "$work/fixed/$prefix.apk"
    if [ "$(sha256sum "$work/fixed/$prefix.apk" | cut -d' ' -f1)" != "$(jq -r '.sha256' "$work/build.json")" ]; then
      echo "::error::$folder/$apk: its SHA-256 is not the one announced"; return 1
    fi
    put "$work/fixed/$prefix.apk" "$to:$folder/$prefix.apk" || echo "::warning::$folder/$prefix.apk not updated"
  fi
  write_channel "$folder" "$channel" "$work/build.json" "$not_before" "$mode" "$by"
  rm -rf "$work"
}

# As a command (the tests; the workflows source this file).
if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  cmd=${1:-}; shift || true
  case "$cmd" in
    prunable) prunable "$@" ;;
    *) echo "usage: apps-server.sh prunable KEEP \"PRESENT…\" \"REFERENCED…\"" >&2; exit 2 ;;
  esac
fi
