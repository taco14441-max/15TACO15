#!/usr/bin/env bash
# Shows what the live services answer for one name. Usage: tools/probe-skinmc.sh Notch
set -euo pipefail

name="${1:?usage: probe-skinmc.sh <minecraft name>}"
[[ "$name" =~ ^[A-Za-z0-9_]{3,16}$ ]] || { echo "Not a valid nickname" >&2; exit 1; }
ua="Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
body="$(mktemp)"
trap 'rm -f "$body"' EXIT

show() {
	echo "== $1"
	curl -sS -L --max-time 8 -A "$ua" -o "$body" \
		-w 'status %{http_code}, type %{content_type}, %{size_download} bytes\n' "$1" || return 0
	if command -v file >/dev/null; then file -b "$body"; fi
}

show "https://api.mojang.com/users/profiles/minecraft/$name"
id="$(grep -oE '"id" *: *"[0-9a-fA-F]{32}"' "$body" | grep -oE '[0-9a-fA-F]{32}' || true)"
[[ -n "$id" ]] || { echo "No UUID, stopping." >&2; exit 1; }
uuid="${id:0:8}-${id:8:4}-${id:12:4}-${id:16:4}-${id:20:12}"

# The mod needs a 64x64 (or 64x32) PNG from the first of these.
show "https://skinmc.net/api/v1/skins/uuid/$uuid"
show "https://skinmc.net/api/v1/skinmcCape/$uuid"
