#!/usr/bin/env bash
# The history of builds kept on our server (apps.memocat.fr/<folder>/versions.json),
# read by Wu Store (« Versions précédentes ») and nothing else: latest.json is untouched.
#
#   versions.sh sidecar FILE NAME VERSION BUILD
#       Prints NAME.json, the build's own line: { version, build, apk|exe, sha256, size, date }.
#       Sent next to the file, so the history keeps its fingerprint, size and date.
#   versions.sh publish FOLDER PREFIX EXT [VERSION_FORMAT]
#       Writes FOLDER/versions.json: the numbered files PREFIX-<n>.EXT still on the
#       server (rsync --list-only), newest first, the last 3, each from its sidecar.
#       A build sent before sidecars existed gets one made here once (its file
#       downloaded, measured; VERSION_FORMAT, e.g. "0.1.%s", gives its version).
#       Needs $ssh_cmd and $to (as the workflows set them).
set -euo pipefail

here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# rsync to our server, tried again while another copy runs there.
send() { bash "$here/rsync-retry.sh" "$@"; }

key_of() { [ "$1" = exe ] && echo exe || echo apk; }

sidecar() {
  local file=$1 name=$2 version=$3 build=$4 date=${5:-}
  local key; key=$(key_of "${name##*.}")
  [ -n "$date" ] || date=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  jq -n --arg v "$version" --arg b "$build" --arg f "$name" --arg k "$key" \
    --arg s "$(sha256sum "$file" | cut -d' ' -f1)" --arg z "$(stat -c%s "$file")" --arg d "$date" \
    '{version: (if $v == "" then null else $v end), build: ($b | tonumber), ($k): $f, sha256: $s, size: ($z | tonumber), date: $d}'
}

publish() {
  local folder=$1 prefix=$2 ext=$3 vfmt=${4:-}
  local base="https://apps.memocat.fr/$folder" work listing files f n line date version
  work=$(mktemp -d)
  listing=$(send --list-only "$to:$folder/")
  # sort -V: by build number, even with a dash in the name (Fold-Up-12.apk).
  files=$(printf '%s\n' "$listing" | awk '{print $NF}' | grep -E "^$prefix-[0-9]+\.$ext\$" | sort -V -r | head -n 3 || true)
  : > "$work/lines"
  for f in $files; do
    n=${f#"$prefix"-}; n=${n%."$ext"}
    if curl -fsS "$base/$f.json" -o "$work/side.json" && jq -e '(.sha256 | test("^[0-9a-f]{64}$")) and (.size > 0)' "$work/side.json" > /dev/null 2>&1; then
      cat "$work/side.json" >> "$work/lines"
      continue
    fi
    # Sent before the history existed: measured once, its sidecar sent for next time.
    if ! curl -fsS "$base/$f" -o "$work/file"; then echo "::warning::$folder/$f not read: left out of versions.json"; continue; fi
    line=$(printf '%s\n' "$listing" | awk -v f="$f" '$NF == f {print $3 "T" $4 "Z"}' | tr / - | head -n 1)
    version=""; [ -z "$vfmt" ] || version=$(printf "$vfmt" "$n")
    sidecar "$work/file" "$f" "$version" "$n" "$line" > "$work/$f.json"
    send "$work/$f.json" "$to:$folder/$f.json" || echo "::warning::$folder/$f.json not sent"
    cat "$work/$f.json" >> "$work/lines"
  done
  jq -s 'sort_by(-.build)' "$work/lines" > "$work/versions.json"
  cat "$work/versions.json"
  send "$work/versions.json" "$to:$folder/versions.json"
  rm -rf "$work"
}

cmd=${1:-}; shift || true
case "$cmd" in
  sidecar) sidecar "$@" ;;
  publish) publish "$@" ;;
  *) echo "usage: versions.sh sidecar FILE NAME VERSION BUILD | publish FOLDER PREFIX EXT [VERSION_FORMAT]" >&2; exit 2 ;;
esac
