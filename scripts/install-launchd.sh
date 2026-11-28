#!/bin/sh
# 로그인하면 레마 서버(와 터널)가 자동으로 켜지고, 꺼지면 다시 켜지게 launchd에 등록한다.
#   scripts/install-launchd.sh          서버만
#   scripts/install-launchd.sh tunnel   서버 + Cloudflare 터널(~/.cloudflared/config.yml 필요)
# 해제: launchctl bootout gui/$(id -u)/app.rema.server (터널은 app.rema.tunnel)
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
AGENTS="$HOME/Library/LaunchAgents"
LOGS="$HOME/Library/Logs/rema"
mkdir -p "$AGENTS" "$LOGS"

install_agent() { # 이름, 실행할 명령...
  name=$1; shift
  plist="$AGENTS/$name.plist"
  args=""
  for a in "$@"; do args="$args<string>$a</string>"; done
  cat > "$plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>$name</string>
  <key>ProgramArguments</key><array>$args</array>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>StandardOutPath</key><string>$LOGS/$name.log</string>
  <key>StandardErrorPath</key><string>$LOGS/$name.log</string>
</dict></plist>
PLIST
  launchctl bootout "gui/$(id -u)/$name" 2>/dev/null || true
  launchctl bootstrap "gui/$(id -u)" "$plist"
  echo "등록: $name (로그: $LOGS/$name.log)"
}

install_agent app.rema.server /bin/sh "$ROOT/scripts/run-server.sh"
if [ "$1" = "tunnel" ]; then
  install_agent app.rema.tunnel /opt/homebrew/bin/cloudflared tunnel run rema
fi
