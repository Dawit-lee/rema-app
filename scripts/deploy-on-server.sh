#!/bin/sh
# AWS 서버에서 돈다. 같은 폴더에 올라온 web.jar.new로 서버를 바꾸고, 안 뜨면 되돌린다.
# 왜: 배포를 GitHub Actions(.github/workflows/deploy.yml)가 하게 해서 Mac 없이 올리려고.
# 사용(서버에서): sh deploy-on-server.sh   — /home/ubuntu/rema/web/build/libs/web.jar.new 가 있어야 한다
set -eu
cd "${REMA_JAR_DIR:-/home/ubuntu/rema/web/build/libs}" # 바꾸는 건 시험할 때만
[ -s web.jar.new ] || { echo "web.jar.new가 없습니다" >&2; exit 1; }

BACKUP="web.jar.bak-$(TZ=Asia/Seoul date +%Y%m%d-%H%M)"
cp web.jar "$BACKUP"
mv web.jar.new web.jar
sudo systemctl restart rema

# 새 서버가 카드 API에 답하면 성공 (최대 90초)
i=0
until curl -fsS -o /dev/null http://localhost:8080/api/current; do
  i=$((i + 1))
  if [ "$i" -ge 45 ]; then
    echo "새 서버가 뜨지 않아 $BACKUP 으로 되돌립니다" >&2
    cp "$BACKUP" web.jar
    sudo systemctl restart rema
    exit 1
  fi
  sleep 2
done
echo "배포 성공. 되돌리기용 백업: $BACKUP"

# 디스크를 아끼려고 최근 백업 3개만 남긴다
ls -1t web.jar.bak-* 2>/dev/null | tail -n +4 | xargs -r rm -f
