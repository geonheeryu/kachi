#!/bin/bash
# MongoDB 컨테이너 하나를 띄워 재고 지움. 출력은 JSON
set -euo pipefail
name=list-paging-lab
here="$(cd "$(dirname "$0")" && pwd)"
trap 'docker rm -f "$name" >/dev/null 2>&1 || true' EXIT

docker run -d --name "$name" --cpus 2 --memory 2g -v "$here:/lab:ro" mongo:7.0 --wiredTigerCacheSizeGB 1 >/dev/null
until docker exec "$name" mongosh --quiet --eval 'db.runCommand({ ping: 1 }).ok' >/dev/null 2>&1; do sleep 1; done
docker exec -e TOTAL="${TOTAL:-1000000}" "$name" mongosh --quiet --file /lab/paging.js
