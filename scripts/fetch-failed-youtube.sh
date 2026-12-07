#!/bin/sh
# 서버(AWS)가 유튜브 음성을 받지 못해 멈춘 설교를 이 Mac에서 대신 받아, 그 설교 자리에 올린다.
# 왜: 유튜브가 AWS IP의 음성 내려받기를 "로봇 확인"으로 막는다(2026-11-19 확인). 채널 목록 읽기는 서버가 한다.
# 사용: scripts/fetch-failed-youtube.sh          목록을 받아 설교마다 음성을 받고 올린다 (한 편에 OpenAI 약 $0.2)
#       scripts/fetch-failed-youtube.sh --list   올릴 설교 목록만 본다 (비용 없음)
# 자동 실행: scripts/install-youtube-launchd.sh (주일 매시 정각 + 로그인할 때)
set -eu
cd "$(dirname "$0")/.."
PASSWORD=$(grep '^REMA_ADMIN_PASSWORD=' .env | cut -d= -f2-)
[ -n "$PASSWORD" ] || { echo ".env에 REMA_ADMIN_PASSWORD가 없습니다" >&2; exit 1; }
SERVER="${REMA_SERVER:-https://rema.sarl}"
say() { echo "$(date '+%Y-%m-%d %H:%M:%S') $*"; }

# 비밀번호는 명령줄 대신 표준 입력으로 넘겨 ps에 보이지 않게 한다
admin_curl() { printf 'user = "admin:%s"\n' "$PASSWORD" | curl -sS -K - "$@"; }

LIST=$(admin_curl -f "$SERVER/admin/youtube-failures") || { say "목록을 받지 못했습니다 ($SERVER)"; exit 1; }
COUNT=$(printf '%s' "$LIST" | jq 'length')
if [ "$COUNT" = 0 ]; then
  say "음성을 기다리는 설교 없음"
  exit 0
fi
if [ "${1:-}" = "--list" ]; then
  printf '%s' "$LIST" | jq -r '.[] | "\(.id)  \(.url)  교회:\(if .churchId == "" then "기본" else .churchId end)"'
  exit 0
fi

DIR=$(mktemp -d)
trap 'rm -rf "$DIR"' EXIT
FAILED=0
printf '%s' "$LIST" | jq -r '.[] | "\(.id) \(.url)"' > "$DIR/list"
while read -r ID URL; do
  case "$ID" in *[!0-9a-zA-Z-]*|"") say "이상한 설교 ID 건너뜀: $ID"; continue ;; esac
  # 방송 중에 받으면 앞부분만 받거나 끝날 때까지 붙잡혀 있다 (2026-12-06 다른교회)
  LIVE=$(uvx yt-dlp --js-runtimes node --no-playlist --quiet --no-warnings --print live_status "$URL" < /dev/null 2>/dev/null || true)
  case "$LIVE" in is_live|is_upcoming|post_live) say "$ID: 생중계가 아직 안 끝남($LIVE), 다음 시간에 다시 시도"; continue ;; esac
  say "$ID: 음성 내려받는 중 ($URL)"
  rm -f "$DIR"/sermon.*
  if ! uvx yt-dlp --js-runtimes node --no-playlist --quiet --no-warnings \
      -f "bestaudio[ext=m4a]/bestaudio" -o "$DIR/sermon.%(ext)s" "$URL" < /dev/null; then
    say "$ID: 내려받기 실패 (라이브가 아직 안 끝났을 수 있음, 다음 시간에 다시 시도)"
    FAILED=$((FAILED + 1)); continue
  fi
  FILE=$(ls "$DIR"/sermon.* | head -1)
  CODE=$(admin_curl -o "$DIR/response" -w '%{http_code}' -F "file=@$FILE" "$SERVER/admin/sermons/$ID/audio" < /dev/null) || CODE=000
  case "$CODE" in
    202) say "$ID: 올림 ($(du -h "$FILE" | cut -f1)). 서버가 받아쓰기·카드 생성 중 ($SERVER/sermons/$ID)" ;;
    409) say "$ID: 이미 처리 중이거나 끝난 설교라 건너뜀" ;;
    *) say "$ID: 올리기 실패 HTTP $CODE $(cat "$DIR/response" 2>/dev/null)"; FAILED=$((FAILED + 1)) ;;
  esac
done < "$DIR/list"
[ "$FAILED" = 0 ]
