#!/usr/bin/env bash

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
COMPOSE=(docker compose
  -f "$ROOT/infra/docker-compose.yml"
  -f "$ROOT/infra/docker-compose.mysql.yml"
  -f "$ROOT/infra/docker-compose.redis.yml"
  -f "$ROOT/infra/docker-compose.mongo.yml"
  -f "$ROOT/infra/docker-compose.kafka.yml"
  -f "$ROOT/infra/docker-compose.tei.yml"
  -f "$ROOT/infra/docker-compose.qdrant.yml"
  -f "$ROOT/infra/docker-compose.observability.yml")

usage() {
  cat <<'EOF'
Usage: ./scripts/infra.sh <target> <start|stop|restart|status|logs|reset>
       ./scripts/infra.sh mysql passwd

Targets:
  mysql, redis, mongo, kafka, tei, qdrant, prometheus, grafana, observability
  mysql-exporter, mongodb-exporter, redis-exporter, kafka-exporter, exporters
  user, collector, ai, notification, story, core, all

  exporter의 start는 지표를 읽을 저장소나 Kafka가 꺼져 있으면 함께 띄운다. observability의 start도 같다.
  passwd는 이미 있는 MySQL volume의 root와 user-service 계정의 비밀번호를 env의 값으로 바꾼다.
  지금 root 비밀번호를 물어본다.
  reset은 컨테이너와 데이터 volume을 지운다. tei는 모델 가중치라 reset 대상에서 뺀다.
EOF
}

# 서비스별 데이터 volume. compose 프로젝트 이름(kachi)이 접두어로 붙는다.
volume_of() {
  case "$1" in
    mysql|redis|mongo|kafka|qdrant|prometheus|grafana) echo "kachi_$1-data" ;;
    *) return 1 ;;
  esac
}

# 컨테이너를 지우고 데이터 volume을 지운다. TEI 가중치(kachi_tei-data)는 다시 받는 데 수 분이 걸려 건드리지 않는다.
reset_services() {
  local service volume
  local -a targets=()
  for service in "$@"; do
    case "$service" in
      tei-embedding|tei-reranker) echo "skip $service: 모델 가중치 volume은 지우지 않는다" ;;
      *) targets+=("$service") ;;
    esac
  done
  [[ ${#targets[@]} -gt 0 ]] || return 0
  "${COMPOSE[@]}" rm -s -f "${targets[@]}" || return 1
  for service in "${targets[@]}"; do
    volume="$(volume_of "$service")" || continue
    if docker volume inspect "$volume" >/dev/null 2>&1; then
      docker volume rm "$volume" >/dev/null || return 1
      echo "volume removed: $volume"
    fi
  done
}

services() {
  case "$1" in
    mysql|redis|mongo|kafka|qdrant|prometheus|grafana) echo "$1" ;;
    mysql-exporter|mongodb-exporter|redis-exporter|kafka-exporter) echo "$1" ;;
    exporters) echo "mysql-exporter mongodb-exporter redis-exporter kafka-exporter" ;;
    tei) echo "tei-embedding tei-reranker" ;;
    observability) echo "prometheus $(services exporters) grafana" ;;
    user) echo "mysql redis" ;;
    collector) echo "mongo" ;;
    ai) echo "mongo kafka" ;;
    notification) echo "mysql mongo redis kafka" ;;
    story) echo "mongo kafka tei-embedding tei-reranker qdrant" ;;
    core) echo "mysql redis mongo kafka" ;;
    all) echo "mysql redis mongo kafka tei-embedding tei-reranker qdrant $(services observability)" ;;
    *) return 1 ;;
  esac
}

[[ $# -eq 2 ]] || { usage; exit 1; }
TARGET="$1"
ACTION="$2"
SERVICE_NAMES="$(services "$TARGET")" || { usage; exit 1; }
read -r -a SELECTED <<<"$SERVICE_NAMES"

PROFILE="${SPRING_PROFILES_ACTIVE:-local}"

# 셸에 이미 export된 값을 우선하고, 없는 키만 파일에서 채운다.
load_env() {
  local line key
  [[ -f "$1" ]] || return 0
  while IFS= read -r line || [[ -n "$line" ]]; do
    [[ "$line" =~ ^[A-Za-z_][A-Za-z0-9_]*= ]] || continue
    key="${line%%=*}"
    # 값이 빈 줄(KEY=)은 건너뛴다. 빈 문자열을 export하면 Spring이 그것을 값으로 채택해 yaml의 ${KEY:default}가 default 대신 빈 값이 된다.
    [[ -n "${line#*=}" ]] || continue
    [[ -n "${!key+x}" ]] || export "$line"
  done <"$1"
}

load_env "$ROOT/.env.$PROFILE"
load_env "$ROOT/.env"
export SPRING_PROFILES_ACTIVE="$PROFILE"

# 이미지의 entrypoint는 빈 volume에서만 이 스크립트를 실행하므로, 이미 있는 volume을 위해 start마다 실행한다.
# 떠 있던 컨테이너의 bind mount가 옛 파일을 가리킬 수 있어 호스트의 파일을 넘긴다.
create_mysql_accounts() {
  local script
  for script in notification-databases.sh exporter-account.sh; do
    "${COMPOSE[@]}" exec -T mysql bash -s <"$ROOT/infra/mysql/$script" || return 1
  done
}

selected() {
  [[ " ${SELECTED[*]} " == *" $1 "* ]]
}

# 비밀번호가 빈 exporter는 떠 있어도 지표를 읽지 못하므로 띄우기 전에 확인한다.
require_exporter_passwords() {
  local missing=0
  ! selected mysql-exporter || [[ -n "${MYSQL_EXPORTER_PASSWORD:-}" ]] || { echo "MYSQL_EXPORTER_PASSWORD is required" >&2; missing=1; }
  ! selected redis-exporter || [[ -n "${REDIS_EXPORTER_PASSWORD:-}" ]] || { echo "REDIS_EXPORTER_PASSWORD is required" >&2; missing=1; }
  return "$missing"
}

start() {
  require_exporter_passwords || return 1
  "${COMPOSE[@]}" up -d --wait "${SELECTED[@]}" || return 1
  { ! selected mysql && ! selected mysql-exporter; } || create_mysql_accounts || {
    echo "if MYSQL_ROOT_PASSWORD differs from the one in the volume, run './scripts/infra.sh mysql passwd'." >&2
    return 1
  }
}

change_mysql_passwords() {
  "${COMPOSE[@]}" up -d --wait mysql || return 1
  "${COMPOSE[@]}" exec mysql bash -c "$(<"$ROOT/infra/mysql/change-passwords.sh")" || return 1
  create_mysql_accounts
}

case "$ACTION" in
  start) start ;;
  stop) "${COMPOSE[@]}" stop "${SELECTED[@]}" ;;
  restart) "${COMPOSE[@]}" restart "${SELECTED[@]}" ;;
  status) "${COMPOSE[@]}" ps "${SELECTED[@]}" ;;
  logs) "${COMPOSE[@]}" logs -f "${SELECTED[@]}" ;;
  reset) reset_services "${SELECTED[@]}" ;;
  passwd) [[ "$TARGET" == mysql ]] || { usage; exit 1; }; change_mysql_passwords ;;
  *) usage; exit 1 ;;
esac
