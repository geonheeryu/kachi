#!/bin/bash
# MongoDB 컨테이너 하나를 띄워 재고 지움. 인자는 측정(search, plan-cache, next-page, next-page-plan), 출력은 JSON
set -euo pipefail
measurement="$1"
name=notification-search-lab
here="$(cd "$(dirname "$0")" && pwd)"
ping() { docker exec "$name" mongosh --quiet --eval 'db.runCommand({ ping: 1 }).ok' >/dev/null; }

docker create --name "$name" --cpus 2 --memory 2g -v "$here:/lab:ro" mongo:7.0 --wiredTigerCacheSizeGB 1 >/dev/null
# 이 실행이 만든 컨테이너만 지우도록 만든 뒤에 거는 trap
trap 'docker rm -f -v "$name" >/dev/null' EXIT
docker start "$name" >/dev/null
for _ in $(seq 60); do ping 2>/dev/null && break; sleep 1; done
ping
docker exec -e TOTAL="${TOTAL:-1000000}" "$name" mongosh --quiet --file "/lab/$measurement.js"
