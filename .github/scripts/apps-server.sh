#!/usr/bin/env bash
# Our server's release files (apps.memocat.fr), shared by android.yml, promote.yml
# and rollback.yml. Who gets which build is decided here, in plain files that
# only CI writes. In each app's folder (wuos, wupad, wustore):
#
#   <Prefix>-<N>.apk (+ .apk.json)   every build's APK, at the folder's root: the WuOS
#                                    and WuPad already installed only take a bare file name
#   builds/<N>.json                  that build: { version, build, apk, sha256, size, date,
#                                    commit, notes (the commit's title), rollbackOf? }
#   builds/index.json                every build kept, newest first (read by « Tour de contrôle »)
#   channels/test.json               « test »: the newest build, set by every CI build
#   latest.json                      « famille »: only what promote.yml sends (for WuOS, whose
#                                    only user is the owner, every build too)
#   channels/<channel>-history.json  each change of a channel, newest first (the last 50)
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
    *) echo "::error::unknown app « $1 » (wuos, wupad or wustore)" >&2; return 1 ;;
  esac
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
build_json() {
  local file=$1 apk=$2 version=$3 n=$4 commit=$5 notes=$6 rollback_of=${7:-}
  jq -n --arg v "$version" --arg b "$n" --arg f "$apk" \
    --arg s "$(sha256sum "$file" | cut -d' ' -f1)" --arg z "$(stat -c%s "$file")" \
    --arg d "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --arg c "$commit" --arg t "$notes" --arg r "$rollback_of" \
    '{version: $v, build: ($b | tonumber), apk: $f, sha256: $s, size: ($z | tonumber), date: $d, commit: $c, notes: $t}
     + (if $r == "" then {} else {rollbackOf: ($r | tonumber)} end)'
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
  if [ "$channel" = famille ]; then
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
  local prefix work present referenced gone n args
  prefix=$(prefix_of "$folder")
  work=$(mktemp -d)
  fetch "$folder/builds/index.json" > "$work/old.json" 2>/dev/null && jq -e 'type == "array"' "$work/old.json" > /dev/null 2>&1 || echo '[]' > "$work/old.json"
  index_kept "$work/old.json" "$build_file" "" > "$work/index.json"
  # On the server: the indexed builds and every numbered APK (those from before the index too).
  present="$(jq -r '.[].build' "$work/index.json") $(put --list-only "$to:$folder/" | awk '{print $NF}' | sed -nE "s/^$prefix-([0-9]+)\.apk\$/\1/p" || true)"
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
    for n in $gone; do args+=(--include="$prefix-$n.apk" --include="$prefix-$n.apk.json" --include="builds/$n.json"); done
    put -r --delete "${args[@]}" --exclude='*' "$work/up/" "$to:$folder/" || echo "::warning::$folder: old builds not removed: $(echo $gone)"
  fi
  rm -rf "$work"
}

# Sends a new build of FOLDER (its APK FILE, number N) and makes it the « test » channel.
publish_build() {
  local folder=$1 file=$2 n=$3 version=$4 commit=$5 notes=$6 rollback_of=${7:-}
  local prefix apk work
  prefix=$(prefix_of "$folder")
  apk="$prefix-$n.apk"
  work=$(mktemp -d)
  mkdir -p "$work/apk" "$work/builds"
  cp "$file" "$work/apk/$apk"
  # Its line for Wu Store's history (versions.json) and its own file.
  bash "$SCRIPTS_DIR/versions.sh" sidecar "$work/apk/$apk" "$apk" "$version" "$n" > "$work/apk/$apk.json"
  build_json "$work/apk/$apk" "$apk" "$version" "$n" "$commit" "$notes" "$rollback_of" > "$work/builds/$n.json"
  cat "$work/builds/$n.json"
  # The APK first, then what points to it: a phone never sees a build whose file has not arrived.
  put -r "$work/apk/" "$to:$folder/"
  put -r "$work/builds/" "$to:$folder/builds/"
  write_channel "$folder" test "$work/builds/$n.json" "" "" "${rollback_of:+rollback}"
  update_index "$folder" "$work/builds/$n.json"
  bash "$SCRIPTS_DIR/versions.sh" publish "$folder" "$prefix" apk || echo "::warning::$folder: versions.json not written"
  rm -rf "$work"
}

# Points CHANNEL of FOLDER at build N (already on the server). For WuPad's
# « famille », WuPad.apk (the fixed link people are sent) becomes that build too.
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
  if [ "$channel" = famille ] && [ "$folder" = wupad ]; then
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
