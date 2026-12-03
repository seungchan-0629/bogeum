#!/bin/bash
# 서버의 /opt/bogeum 에서 실행한다. 사용법: TAG=<이미지태그> bash deploy.sh
set -e
cd /opt/bogeum
: "${TAG:?TAG가 필요합니다}"

# 롤백할 수 있게 이전 태그를 남기고 새 태그를 기록한다
[ -f .env ] && cp .env .env.prev
echo "TAG=$TAG" > .env

# 새 태그 이미지가 없으면 GHCR에서 받아온다
docker compose up -d
# backend 컨테이너가 바뀌면 내부 주소도 바뀌므로 Nginx가 다시 찾게 한다
docker compose exec -T frontend nginx -s reload

# 백엔드가 응답할 때까지 최대 90초 기다린다 (502 = 백엔드가 아직 안 뜸)
for i in $(seq 1 30); do
  code=$(curl -sk -o /dev/null -w '%{http_code}' https://localhost/property || true)
  if [ "$code" != "000" ] && [ "$code" != "502" ]; then
    echo "배포 성공 ($TAG)"
    # 디스크가 차지 않게 3일 지난 안 쓰는 이미지를 정리한다
    docker image prune -af --filter "until=72h"
    exit 0
  fi
  sleep 3
done
echo "백엔드가 90초 안에 응답하지 않았습니다"
docker compose logs --tail 80 backend
exit 1
