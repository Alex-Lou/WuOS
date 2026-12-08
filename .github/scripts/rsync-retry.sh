#!/usr/bin/env bash
# rsync to our server (apps.memocat.fr), as every workflow sends: rsync -e "$ssh_cmd" ARGS…
# The server's rrsync runs one copy at a time and refuses a second one
# (« Another instance of rrsync is running », exit 12): then this waits a little
# and tries again, a few times. Any other failure is given back at once.
# Needs $ssh_cmd (as the workflows set it). RSYNC_PAUSE: seconds before the first retry (tests: 0).
set -uo pipefail

pause=${RSYNC_PAUSE:-10}
err=$(mktemp)
trap 'rm -f "$err"' EXIT
for attempt in 1 2 3 4 5 6; do
  rsync -e "$ssh_cmd" "$@" 2> "$err"
  code=$?
  cat "$err" >&2
  [ "$code" = 0 ] && exit 0
  if [ "$code" != 12 ] && ! grep -q 'Another instance of rrsync' "$err"; then exit "$code"; fi
  [ "$attempt" = 6 ] && break
  echo "Our server is busy with another copy: again in $((pause * attempt)) s (attempt $attempt)" >&2
  sleep $((pause * attempt))
done
exit "$code"
