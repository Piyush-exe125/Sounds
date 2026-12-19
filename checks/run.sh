#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
server="$tmp/Lavalink.jar"
curl --retry 3 -fsSL --max-time 180 https://github.com/lavalink-devs/Lavalink/releases/download/4.2.2/Lavalink.jar -o "$server"
echo "8cb801e591072c3689fafd71ccf571a95a4ead3cc35dfc045e157d763d89119a  $server" | sha256sum -c -
version=$(sed -n 's/^version=//p' lavalink-plugins/sounds.properties)
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
jar="Sounds-$version.jar"
artifact="maven/com/github/Piyush-exe125/sounds/$version/sounds-$version.jar"
cmp "$jar" "$artifact"
curl --retry 3 -fsSL --max-time 90 "https://raw.githubusercontent.com/Piyush-exe125/Sounds/main/$artifact" -o "$tmp/$jar"
cmp "$jar" "$tmp/$jar"
bash checks/audio.sh "$server" "$tmp/$jar"
python3 checks/node.py "$server" "$tmp/$jar" application.example.yml
mkdir "$tmp/source"
cp -r src pack.py build.sh notices sounds-defaults.properties lavalink-plugins "$tmp/source/"
bash "$tmp/source/build.sh" "$server"
