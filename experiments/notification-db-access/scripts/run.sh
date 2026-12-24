#!/usr/bin/env bash
# 알림 저장소의 MySQL 접근 방식 셋을 같은 부하로 비교한다.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
EXP_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ROOT="$(cd "$EXP_DIR/../.." && pwd)"
APP="$EXP_DIR/build/install/notification-db-access/bin/notification-db-access"
STATE_DIR="$HOME/.local/state/experiments/notification-db-access"
CONTAINER="kachi-experiment-notification-db-access"
IMAGE="mysql:8.0"
VARIANTS="${VARIANTS:-r2dbc jdbc-platform jdbc-virtual}"

usage() {
  cat <<'USAGE'
Usage: ./scripts/run.sh <up|build|smoke|bench|run|report|down>
  up                  실험용 MySQL을 띄운다. DB_ACCESS_STORAGE=tmpfs(기본)|disk
  build               실행 파일을 만든다. R2DBC_MYSQL_VERSION을 주면 BOM 대신 그 버전을 쓴다
  smoke               모든 조건을 작은 값으로 한 번씩 돌린다. 측정이 아니다
  bench [RESULT_DIR]  섞은 순서로 되풀이해 잰다. RESULT_DIR을 주면 끝난 실행을 건너뛰고 이어서 잰다
                      REPEATS(기본 5), SCENARIOS(기본 "dispatch hold batch cancel". listener, read도 고를 수 있다),
                      VARIANTS(기본 셋 모두), SEED, EXTRA(모든 실행에 붙일 옵션)
  run OPTIONS         실행 한 번. 예: run --run-id x --variant r2dbc --scenario dispatch --output "$HOME/.local/state/experiments/notification-db-access/x.jsonl"
  report JSONL        조건마다 중앙값과 범위를 표로 낸다
  down                실험용 MySQL을 멈춘다. 데이터도 함께 사라진다
USAGE
}

start_database() {
  local storage="${DB_ACCESS_STORAGE:-tmpfs}"
  local mount=()
  local datadir=()
  case "$storage" in
    tmpfs) mount=(--tmpfs /var/lib/mysql:rw,size=4g) ;;
    disk) datadir=(--datadir=/var/lib/mysql-experiment) ;;
    *) echo "unknown DB_ACCESS_STORAGE: $storage" >&2; exit 1 ;;
  esac
  MYSQL_ROOT_PASSWORD="$(openssl rand -hex 24)"
  MYSQL_PASSWORD="$(openssl rand -hex 24)"
  export MYSQL_ROOT_PASSWORD MYSQL_PASSWORD
  docker run --detach --rm --name "$CONTAINER" \
    --publish 127.0.0.1::3306 \
    ${mount[@]+"${mount[@]}"} \
    --env MYSQL_ROOT_PASSWORD --env MYSQL_PASSWORD \
    --env MYSQL_DATABASE=notification_db_access --env MYSQL_USER=bench \
    --env DB_ACCESS_STORAGE="$storage" \
    "$IMAGE" --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci \
    ${datadir[@]+"${datadir[@]}"} >/dev/null
  # 초기화용 임시 서버는 TCP를 열지 않는다.
  for _ in $(seq 1 120); do
    if docker exec "$CONTAINER" mysqladmin ping --protocol=tcp --host=127.0.0.1 --silent >/dev/null 2>&1; then
      echo "mysql ready on $(docker port "$CONTAINER" 3306/tcp) storage=$storage"
      return
    fi
    sleep 1
  done
  echo "mysql did not become ready" >&2
  exit 1
}

load_connection() {
  DB_ACCESS_PORT="$(docker port "$CONTAINER" 3306/tcp | head -n 1 | sed 's/.*://')"
  DB_ACCESS_DATABASE="$(docker exec "$CONTAINER" printenv MYSQL_DATABASE)"
  DB_ACCESS_USER="$(docker exec "$CONTAINER" printenv MYSQL_USER)"
  DB_ACCESS_PASSWORD="$(docker exec "$CONTAINER" printenv MYSQL_PASSWORD)"
  DB_ACCESS_ROOT_PASSWORD="$(docker exec "$CONTAINER" printenv MYSQL_ROOT_PASSWORD)"
  DB_ACCESS_STORAGE="$(docker exec "$CONTAINER" printenv DB_ACCESS_STORAGE)"
  export DB_ACCESS_PORT DB_ACCESS_DATABASE DB_ACCESS_USER DB_ACCESS_PASSWORD DB_ACCESS_ROOT_PASSWORD DB_ACCESS_STORAGE
}

conditions_of() {
  case "$1" in
    dispatch)
      echo "--scenario dispatch --concurrency 10 --connections 10"
      echo "--scenario dispatch --concurrency 64 --connections 10"
      echo "--scenario dispatch --concurrency 512 --connections 10"
      echo "--scenario dispatch --concurrency 64 --connections 30"
      ;;
    hold)
      echo "--scenario hold --concurrency 64 --connections 10"
      echo "--scenario hold --concurrency 512 --connections 10"
      ;;
    listener)
      echo "--scenario dispatch --caller listener --concurrency 1 --connections 10"
      echo "--scenario dispatch --caller listener --concurrency 10 --connections 10"
      ;;
    read)
      echo "--scenario read --concurrency 64 --connections 10 --warmup-seconds 5 --measure-seconds 15"
      ;;
    batch)
      echo "--scenario batch --concurrency 4 --connections 10 --batch-size 50 --warmup-seconds 5 --measure-seconds 15"
      ;;
    cancel)
      for kind in query dispatch multi nested; do
        echo "--scenario cancel --cancel-kind $kind --concurrency 16 --connections 10 --warmup-seconds 5 --measure-seconds 15"
      done
      ;;
    *) echo "unknown scenario: $1" >&2; exit 1 ;;
  esac
}

# 회차마다 조건과 방식의 모든 짝을 한 번씩 넣고 그 안에서 순서를 섞는다.
write_plan() {
  local seed="$1" repeats="$2" round scenario condition variant
  for round in $(seq 1 "$repeats"); do
    for scenario in ${SCENARIOS:-dispatch hold batch cancel}; do
      conditions_of "$scenario" | while read -r condition; do
        for variant in $VARIANTS; do
          echo "--round $round --variant $variant $condition"
        done
      done
    done | awk -v seed="$((seed + round))" 'BEGIN { srand(seed) } { printf "%.12f\t%s\n", rand(), $0 }' | sort -n | cut -f 2-
  done | awk '{ printf "--run-id r%04d %s\n", NR, $0 }'
}

# 실행 하나가 실패해도 기록을 남기고 다음 실행으로 넘어간다.
execute_plan() {
  local result_dir="$1" line run_id
  mkdir -p "$result_dir/logs"
  while read -r line <&3; do
    run_id="$(echo "$line" | awk '{ print $2 }')"
    if [[ -f "$result_dir/runs.jsonl" ]] && grep -q "\"runId\":\"$run_id\"" "$result_dir/runs.jsonl"; then
      continue
    fi
    # shellcheck disable=SC2086
    "$APP" run $line --output "$result_dir/runs.jsonl" 2>"$result_dir/logs/$run_id.log" ||
      echo "$run_id failed. see $result_dir/logs/$run_id.log" >&2
  done 3<"$result_dir/plan.txt"
  echo "results: $result_dir/runs.jsonl"
}

[[ $# -ge 1 ]] || { usage; exit 1; }
COMMAND="$1"
shift

case "$COMMAND" in
  up) start_database ;;
  build)
    "$ROOT/gradlew" -p "$EXP_DIR" -q installDist ${R2DBC_MYSQL_VERSION:+"-Pr2dbcMysqlVersion=$R2DBC_MYSQL_VERSION"}
    ;;
  smoke)
    load_connection
    result_dir="$STATE_DIR/smoke-$(date +%Y%m%d-%H%M%S)"
    mkdir -p "$result_dir"
    write_plan 1 1 |
      sed 's/$/ --warmup-seconds 1 --measure-seconds 2/' >"$result_dir/plan.txt"
    execute_plan "$result_dir"
    ;;
  bench)
    load_connection
    result_dir="${1:-$STATE_DIR/bench-$(date +%Y%m%d-%H%M%S)}"
    if [[ ! -f "$result_dir/plan.txt" ]]; then
      mkdir -p "$result_dir"
      seed="${SEED:-$RANDOM}"
      echo "seed=$seed" >"$result_dir/seed.txt"
      write_plan "$seed" "${REPEATS:-5}" | sed "s/\$/ ${EXTRA:-}/" >"$result_dir/plan.txt"
    fi
    execute_plan "$result_dir"
    ;;
  run)
    load_connection
    "$APP" run "$@"
    ;;
  report) "$APP" report "$1" ;;
  down) docker stop "$CONTAINER" >/dev/null && echo "stopped $CONTAINER" ;;
  *) usage; exit 1 ;;
esac
