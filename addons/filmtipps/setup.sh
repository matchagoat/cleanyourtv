#!/usr/bin/env bash
# Give the Filmtipps app your TMDB key, your film list and your streaming services, or read your list (with the
# ratings you gave on the TV) back. Only what you pass is changed. Install the app first with build-and-install.sh.
#
# Usage: TV_HOST=192.168.1.50 addons/filmtipps/setup.sh --key YOUR_TMDB_KEY            # the key (API key or read token)
#        TV_HOST=192.168.1.50 addons/filmtipps/setup.sh filme.csv                      # fold a film list in
#        TV_HOST=192.168.1.50 addons/filmtipps/setup.sh --key KEY filme.csv            # both at once
#        TV_HOST=192.168.1.50 addons/filmtipps/setup.sh --services "Netflix,Prime Video,RTL+,Joyn,YouTube"
#        TV_HOST=192.168.1.50 addons/filmtipps/setup.sh --export export.csv            # the list as the TV has it now
#        TV_HOST=192.168.1.50 START=1 addons/filmtipps/setup.sh ...                     # and open the app
#
# The film list is CSV with a header row: title,year,type,status,rating,tmdb_id (only title is needed). status is
# gesehen, watchlist, abgebrochen or nein; rating 1 to 10 (11 for the very best). A title already on the TV takes
# the file's status and rating; titles rated on the TV and not in the file stay. filme.example.csv shows the form.
set -euo pipefail
# The key check below uses ASCII ranges: pin the locale so they mean ASCII everywhere.
export LC_ALL=C
CALLER="$(pwd -W 2>/dev/null || pwd)"
cd "$(dirname "$0")"
ADDON="$(pwd -W 2>/dev/null || pwd)"
cd ../../tools
: "${TV_HOST:?set TV_HOST to the TV IP address, e.g. TV_HOST=192.168.1.50 $0}"
PY=venv/bin/python
[ -x "$PY" ] || PY=venv/Scripts/python.exe
[ -x "$PY" ] || { echo "run: python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt" >&2; exit 1; }
export MSYS_NO_PATHCONV=1
PKG=com.gathin.filmtipps
URI=content://$PKG.files
TMP=/data/local/tmp/cyt-filmtipps
tv() { "$PY" -I tv.py "$@"; }
abs() { case "$1" in /*|?:*) printf '%s' "$1" ;; *) printf '%s/%s' "$CALLER" "$1" ;; esac; }

KEY= LIST= SERVICES= EXPORT=
while [ $# -gt 0 ]; do
  case "$1" in
    --key) KEY="${2:?--key needs the key}"; shift 2 ;;
    --services) SERVICES="${2:?--services needs a list}"; shift 2 ;;
    --export) EXPORT="${2:--}"; shift; [ $# -gt 0 ] && shift ;;
    -*) echo "unknown option $1 (see the first lines of $0)" >&2; exit 1 ;;
    *) LIST="$(abs "$1")"; shift ;;
  esac
done
[ -n "$KEY$LIST$SERVICES$EXPORT" ] || { sed -n '2,14p' "$ADDON/setup.sh" >&2; exit 1; }

tv "pm path $PKG; true" | grep -q package: \
  || { echo "Filmtipps is not on the TV: run addons/filmtipps/build-and-install.sh first" >&2; exit 1; }

# One file from this computer into the app's files dir, through FilesProvider.
send() {
  local file="$1" name="$2"
  "$PY" -I b64push.py "$(cygpath -w "$file" 2>/dev/null || printf '%s' "$file")" "$TMP-$name" | grep -q md5 \
    || { echo "sending $name failed" >&2; exit 1; }
  tv "content write --uri $URI/$name < $TMP-$name; rm -f $TMP-$name" >/dev/null
}
CLEAN="$(mktemp)"
trap 'rm -f "$CLEAN"' EXIT

if [ -n "$KEY" ]; then
  # No {m,n} bound: macOS's bash 3.2 refuses counts over 255 and then matches nothing.
  [[ "$KEY" =~ ^[A-Za-z0-9._-]+$ ]] && [ "${#KEY}" -ge 20 ] && [ "${#KEY}" -le 400 ] || { echo "that does not look like a TMDB key (letters, digits, . _ -)" >&2; exit 1; }
  printf '%s' "$KEY" > "$CLEAN"
  send "$CLEAN" tmdb_key.txt
  echo "key: set"
fi
if [ -n "$SERVICES" ]; then
  printf '%s\n' "$SERVICES" | tr ',' '\n' | sed 's/^[[:space:]]*//; s/[[:space:]]*$//' | grep -v '^$' > "$CLEAN"
  send "$CLEAN" services.txt
  echo "services: $(tr '\n' ',' < "$CLEAN" | sed 's/,$//')"
fi
if [ -n "$LIST" ]; then
  [ -f "$LIST" ] || { echo "no file $LIST" >&2; exit 1; }
  head -1 "$LIST" | tr -d '\r\357\273\277' | grep -qi 'title' || { echo "$LIST needs a header row with a title column" >&2; exit 1; }
  N=$(($(grep -c . "$LIST") - 1))
  send "$LIST" import.csv
  echo "film list: $N titles from $LIST, folded in on the app's next start"
  # A running app reads the import when it next starts: close it so that is now.
  tv "am force-stop $PKG" >/dev/null
fi
if [ -n "$EXPORT" ]; then
  if [ "$EXPORT" = - ]; then
    tv "content read --uri $URI/filme.csv"
  else
    OUT="$(abs "$EXPORT")"
    tv "content read --uri $URI/filme.csv" > "$OUT"
    echo "film list: $(($(grep -c . "$OUT") - 1)) titles to $OUT"
  fi
fi
[ -z "${START:-}" ] || tv "am start -n $PKG/.MainActivity" >/dev/null
