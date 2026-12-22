#!/usr/bin/env bash
set -euo pipefail
server=$(realpath "$1")
plugin=$(realpath "$2")
probe=$(realpath "$(dirname "$0")/AudioProbe.java")
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
unzip -qj "$server" 'BOOT-INF/lib/*.jar' -d lib
mkdir out
cp="$plugin:$(echo lib/*.jar | tr ' ' ':')"
if [[ -n "${ECJ:-}" ]]; then
 java -jar "$ECJ" -17 -proc:none -d out -cp "$cp" "$probe"
else
 javac --release 17 -proc:none -d out -cp "$cp" "$probe"
fi
ffmpeg -v error -f lavfi -i sine=frequency=440:duration=2:sample_rate=48000 -ac 2 tone.wav
ffmpeg -v error -i tone.wav -c:a libopus tone.webm
ffmpeg -v error -i tone.wav -c:a aac tone.m4a
ffmpeg -v error -f lavfi -i color=size=64x64:duration=2 -i tone.m4a -c:v mpeg4 -c:a copy reel.mp4
java -cp "out:$cp" dev.sounds.AudioProbe "$tmp"/tone.{wav,webm,m4a} "$tmp"/reel.mp4
