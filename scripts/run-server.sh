#!/bin/sh
# 레마 서버를 jar로 실행한다. 루트 .env를 환경 변수로 읽고, 실행 중에는 Mac이 잠들지 않게 한다(caffeinate).
# launchd에서도 돌 수 있게 PATH(java, uvx, ffmpeg, node)를 직접 잡는다.
set -e
cd "$(dirname "$0")/.."
NODE_BIN=$(ls -d "$HOME"/.nvm/versions/node/*/bin 2>/dev/null | tail -1)
export PATH="/opt/homebrew/bin:$HOME/.local/bin:${NODE_BIN:+$NODE_BIN:}/usr/bin:/bin:/usr/sbin:/sbin"
./gradlew -q :web:bootJar
set -a
[ -f .env ] && . ./.env
set +a
cd web
exec caffeinate -is java -jar build/libs/web.jar
