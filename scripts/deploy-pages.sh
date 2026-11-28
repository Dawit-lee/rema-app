#!/bin/sh
# 내보낸 정적 사이트 폴더를 Cloudflare Pages에 올린다. 서버가 카드를 완성할 때마다 자동으로 부른다.
#   scripts/deploy-pages.sh [폴더]   (기본: web/data/site)
# 인증: .env에 CLOUDFLARE_API_TOKEN이 있으면 그 토큰, 없으면 `npx wrangler login`으로 로그인한 계정.
# 프로젝트 이름은 REMA_PAGES_PROJECT (기본 rema). 계정이 하나면 CLOUDFLARE_ACCOUNT_ID는 없어도 된다.
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
DIR=${1:-$ROOT/web/data/site}
set -a
[ -f "$ROOT/.env" ] && . "$ROOT/.env"
set +a
# 빈 값이 wrangler에 넘어가면 로그인 대신 빈 토큰을 쓰므로 지운다
[ -z "$CLOUDFLARE_API_TOKEN" ] && unset CLOUDFLARE_API_TOKEN
[ -z "$CLOUDFLARE_ACCOUNT_ID" ] && unset CLOUDFLARE_ACCOUNT_ID
NODE_BIN=$(ls -d "$HOME"/.nvm/versions/node/*/bin 2>/dev/null | tail -1)
export PATH="${NODE_BIN:+$NODE_BIN:}/opt/homebrew/bin:$PATH"
export WRANGLER_SEND_METRICS=false
exec npx --yes wrangler@4 pages deploy "$DIR" --project-name "${REMA_PAGES_PROJECT:-rema}" --branch main --commit-dirty=true
