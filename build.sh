#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
server=$(realpath "${1:-Lavalink.jar}")
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
unzip -qj "$server" 'BOOT-INF/lib/*.jar' -d "$tmp/lib"
mkdir "$tmp/out"
cp -r lavalink-plugins "$tmp/out/"
if [[ -n "${ECJ:-}" ]]; then
 java -jar "$ECJ" -17 -proc:none -cp "$(echo "$tmp"/lib/*.jar|tr ' ' ':')" -d "$tmp/out" src/dev/sounds/*.java
else
 javac --release 17 -proc:none -cp "$tmp/lib/*" -d "$tmp/out" src/dev/sounds/*.java
fi
SOUNDS_PROVIDERS=scsearch,ytsearch java -cp "$tmp/out:$tmp/lib/*" dev.sounds.Check
rm "$tmp/out/dev/sounds/Check"*.class
(cd "$tmp/out"; zip -qr "$tmp/Sounds.jar" .)
cp "$tmp/Sounds.jar" Sounds-0.2.0.jar
