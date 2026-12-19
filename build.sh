#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
server=$(realpath "${1:-Lavalink.jar}")
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
unzip -qj "$server" 'BOOT-INF/lib/*.jar' -d "$tmp/lib"
mkdir "$tmp/out"
python3 pack.py "$tmp/out" --fetch-only
if [[ -n "${ECJ:-}" ]]; then
 java -jar "$ECJ" -17 -proc:none -cp "$(echo "$tmp"/lib/*.jar "$tmp"/providers/*.jar|tr ' ' ':')" -d "$tmp/out" src/dev/sounds/*.java
else
 javac --release 17 -proc:none -cp "$tmp/lib/*:$tmp/providers/*" -d "$tmp/out" src/dev/sounds/*.java
fi
SOUNDS_RECOVERY=gnsearch,scsearch,ytmsearch SOUNDS_PROVIDERS=scsearch,ytsearch java -cp "$tmp/out:$tmp/lib/*:$tmp/providers/*" dev.sounds.Check
SOUNDS_RECOVERY=gnsearch,scsearch,ytmsearch java -cp "$tmp/out:$tmp/lib/*:$tmp/providers/*" dev.sounds.CheckSpeed
rm "$tmp/out/dev/sounds/Check"*.class
python3 pack.py "$tmp/out"
