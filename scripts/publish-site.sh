#!/bin/sh
# 지금 공개 화면을 정적 파일로 내보내고 Cloudflare Pages에 올린다 (서버가 켜져 있어야 함).
# 템플릿·CSS를 고친 뒤나 배포가 실패했을 때 쓴다. 카드가 완성될 때는 서버가 알아서 한다.
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
set -a
[ -f "$ROOT/.env" ] && . "$ROOT/.env"
set +a
# 비밀번호가 명령줄(ps)에 보이지 않도록 curl 설정을 표준 입력으로 넘긴다
printf 'user = "admin:%s"\n' "$REMA_ADMIN_PASSWORD" \
  | curl -fsS -K - -X POST "http://127.0.0.1:8080/site/publish"
