#!/bin/sh
# scripts/fetch-failed-youtube.sh를 주일 매시 정각(이 Mac 시계 기준, 한국 시간)과 로그인할 때 자동으로 돌게 launchd에 등록한다.
# Mac이 잠자던 시각은 깨어날 때 한 번 몰아서 돈다. 같은 작업이 도는 중이면 launchd가 겹쳐 띄우지 않는다.
# 메인 체크아웃(.env가 있는 곳)에서 실행한다: scripts/install-youtube-launchd.sh
# 해제: launchctl bootout gui/$(id -u)/app.rema.youtube && rm ~/Library/LaunchAgents/app.rema.youtube.plist
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
[ -f "$ROOT/.env" ] || { echo "$ROOT/.env가 없습니다. 메인 체크아웃에서 실행해 주세요" >&2; exit 1; }
NAME=app.rema.youtube
PLIST="$HOME/Library/LaunchAgents/$NAME.plist"
LOGS="$HOME/Library/Logs/rema"
mkdir -p "$HOME/Library/LaunchAgents" "$LOGS"

# launchd에는 PATH가 거의 없으므로 지금 쓰는 uvx·node·jq 위치를 넣어 둔다 (nvm 등으로 옮기면 다시 설치)
for cmd in uvx node jq curl; do command -v "$cmd" >/dev/null || { echo "$cmd가 없습니다" >&2; exit 1; }; done
PATHS="$(dirname "$(command -v uvx)"):$(dirname "$(command -v node)"):/opt/homebrew/bin:/usr/bin:/bin"

HOURS=""
for h in $(seq 0 23); do
  HOURS="$HOURS<dict><key>Weekday</key><integer>0</integer><key>Hour</key><integer>$h</integer><key>Minute</key><integer>0</integer></dict>"
done

cat > "$PLIST" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>$NAME</string>
  <key>ProgramArguments</key><array><string>/bin/sh</string><string>$ROOT/scripts/fetch-failed-youtube.sh</string></array>
  <key>EnvironmentVariables</key><dict><key>PATH</key><string>$PATHS</string></dict>
  <key>RunAtLoad</key><true/>
  <key>StartCalendarInterval</key><array>$HOURS</array>
  <key>StandardOutPath</key><string>$LOGS/$NAME.log</string>
  <key>StandardErrorPath</key><string>$LOGS/$NAME.log</string>
</dict></plist>
PLIST
plutil -lint "$PLIST" >/dev/null
echo "설정 파일: $PLIST"
[ "${1:-}" = "--no-load" ] && exit 0

launchctl bootout "gui/$(id -u)/$NAME" 2>/dev/null || true
launchctl bootstrap "gui/$(id -u)" "$PLIST"
echo "등록: $NAME (로그: $LOGS/$NAME.log). 등록하자마자 한 번 돕니다(RunAtLoad)."
