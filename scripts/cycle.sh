#!/usr/bin/env bash
#
# 전체 사이클 스모크용 기동 스크립트.
# 기동 순서: TEI -> 인프라(core, qdrant) -> Mongo index -> prometheus -> user-service -> 나머지 서비스 -> grafana.
# prometheus 기동 시점: 서비스보다 먼저(notification-worker가 기동 때 값 0으로 등록하는 counter 시리즈를 첫 기록보다 먼저 scrape).
# grafana 기동 시점: 서비스의 health 확인이 끝난 뒤(서비스가 없는 동안의 "서비스 down" 장애 알람 방지).
# 정지 순서: grafana·prometheus가 맨 먼저(같은 장애 알람 방지).
# story-service는 TEI 두 서버(임베딩, 판정기)와 Qdrant가 떠 있어야 기동한다.
# ai-service의 LLM 후보는 local 프로파일이 같은 머신의 Ollama 하나로 둔다. 그 서버와 모델이 준비됐는지 먼저 본다.
# 절차와 확인 항목은 docs/전체-사이클-스모크.md에 있다.

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
INFRA="$ROOT/scripts/infra.sh"
APP="$ROOT/scripts/app.sh"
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

MONGO_CONTAINER="${MONGO_CONTAINER:-kachi-mongo}"
KAFKA_CONTAINER="${KAFKA_CONTAINER:-kachi-kafka}"
GRAFANA_CONTAINER="${GRAFANA_CONTAINER:-kachi-grafana}"
USER_SERVICE_URL="${KACHI_USER_SERVICE_BASE_URL:-http://localhost:8080}"
HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-180}"
TEI_VOLUME="${TEI_VOLUME:-kachi_tei-data}"
TEI_EMBEDDING_URL="${KACHI_STORY_TEI_EMBEDDING_BASE_URL:-http://localhost:8090}"
TEI_RERANKER_URL="${KACHI_STORY_TEI_RERANKER_BASE_URL:-http://localhost:8091}"
PROMETHEUS_URL="http://localhost:9094"
GRAFANA_URL="http://localhost:3000"

# user-service 다음에 띄우는 서비스.
# collector·ai·routing·worker는 user-service를 호출하고, story-service와 notification-service는 호출하지 않는다.
FOLLOWERS=(collector-service story-service ai-service notification-routing notification-service notification-worker)

usage() {
  cat <<'USAGE'
Usage: ./scripts/cycle.sh <start|stop|status|reset>

  start   TEI(tei-embedding tei-reranker) -> 인프라(mysql redis mongo kafka qdrant)
          -> Mongo index -> prometheus -> user-service -> 나머지 6개 -> grafana 순으로 띄운다.
          prometheus는 서비스보다 먼저, grafana는 서비스의 health 확인이 끝난 뒤 띄운다.
  stop    observability를 먼저 내리고 서비스 7개, 인프라, TEI를 내린다.
  status  서비스, 인프라, TEI, observability 상태를 본다.
  reset   observability를 먼저 내리고 서비스 7개를 내린 뒤 mysql·redis·mongo·kafka·qdrant의 컨테이너와 데이터 volume을 지운다.
          TEI 가중치(kachi_tei-data)와 observability의 volume은 남는다. 다음 start가 스키마·시드·인덱스·컬렉션·topic을 다시 만든다.

  TEI는 첫 기동에 모델 가중치를 내려받는다. volume kachi_tei-data가 없으면 TEI를 띄우지 않고 실패한다.
  첫 기동은 './scripts/infra.sh tei start'로 따로 한다(docs/user-intervention.md 3번).
  TEI 주소는 story-service와 같은 KACHI_STORY_TEI_EMBEDDING_BASE_URL·KACHI_STORY_TEI_RERANKER_BASE_URL로 준다.

  Grafana는 http://localhost:3000, Prometheus는 http://localhost:9094에서 본다.
  stop 뒤에 시계열을 보려면 './scripts/infra.sh prometheus start'로 prometheus만 띄운다.
  서비스 없이 grafana까지 띄우면 2분 뒤 "서비스 down" 장애 알람이 Slack으로 간다.

  ai-service의 LLM 후보는 local 프로파일(application-local.yaml)이 Ollama 하나로 둔다. env로 덮는 값은 없다.
  Ollama 서버(localhost:11434)와 모델 qwen3.5:9b는 미리 준비한다. 다른 주소는 KACHI_AI_LLM_PROVIDERS_OLLAMA_BASEURL로 준다.
USAGE
}

wait_for_health() {
  local url="$1/actuator/health"
  local name="$2"
  local timeout="${3:-$HEALTH_TIMEOUT}"
  # 0 이하 대기 초의 하한(기한 없이 한 번의 확인)
  ((timeout > 0)) || timeout=0
  local deadline=$((SECONDS + timeout))
  while :; do
    if curl -fsS --max-time 2 "$url" >/dev/null 2>&1; then
      echo "$name is healthy."
      return 0
    fi
    ((SECONDS < deadline)) || break
    sleep 1
  done
  echo "$name did not become healthy in ${timeout}s: $url" >&2
  return 1
}

# compose의 kafka에는 healthcheck가 없어 --wait가 broker를 기다리지 않는다. 토픽 목록이 나올 때까지 기다린다.
wait_for_kafka() {
  local i
  for ((i = 0; i < 60; i++)); do
    if docker exec "$KAFKA_CONTAINER" /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list >/dev/null 2>&1; then
      echo "kafka is ready."
      return 0
    fi
    sleep 1
  done
  echo "kafka did not become ready in 60s" >&2
  return 1
}

# Ollama 서버가 떠 있고 모델을 받아 뒀는지 본다. 없으면 ai-service가 기동은 되지만 요약마다 실패한다.
# 모델은 ai-service의 LlmModel.OLLAMA_QWEN3_9B.code와 같은 값이다. 후보 모델은 코드에 있어 env로 바꾸지 않는다.
wait_for_ollama() {
  local base="${KACHI_AI_LLM_PROVIDERS_OLLAMA_BASEURL:-http://localhost:11434/v1}"
  local model="qwen3.5:9b"
  if ! curl -fsS "${base%/v1}/api/tags" >/dev/null 2>&1; then
    echo "ollama is not running at ${base%/v1}. run 'ollama serve' first." >&2
    return 1
  fi
  if ! curl -fsS "${base%/v1}/api/tags" | grep -q "\"name\":\"$model\""; then
    echo "ollama model $model is not pulled. run 'ollama pull $model' first." >&2
    return 1
  fi
  echo "ollama is ready ($model)."
}

# TEI 컨테이너는 첫 기동에 모델 가중치를 volume으로 내려받아 수 분이 걸린다. 내려받을지는 사람이 정한다(docs/user-intervention.md 3번).
# volume이 없으면 첫 기동 전이라 보고 실패한다. 있으면 infra.sh가 compose healthcheck 통과까지 기다린 뒤 story-service가 부를 주소를 본다.
wait_for_tei() {
  local url
  if ! docker volume inspect "$TEI_VOLUME" >/dev/null 2>&1; then
    echo "tei model volume $TEI_VOLUME does not exist. run './scripts/infra.sh tei start' first (downloads model weights, docs/user-intervention.md 3)." >&2
    return 1
  fi
  if ! "$INFRA" tei start; then
    echo "tei did not become healthy. check './scripts/infra.sh tei logs'." >&2
    return 1
  fi
  for url in "$TEI_EMBEDDING_URL" "$TEI_RERANKER_URL"; do
    if ! curl -fsS "$url/health" >/dev/null 2>&1; then
      echo "tei is not reachable at $url. check KACHI_STORY_TEI_EMBEDDING_BASE_URL and KACHI_STORY_TEI_RERANKER_BASE_URL." >&2
      return 1
    fi
  done
  echo "tei is ready."
}

# Prometheus 기동과 ready endpoint 응답 대기(compose에 healthcheck가 없어 --wait는 컨테이너 실행까지만 대기)
wait_for_prometheus() {
  local url="$PROMETHEUS_URL/-/ready"
  local i
  if ! "$INFRA" prometheus start; then
    echo "prometheus did not start. check './scripts/infra.sh prometheus logs'." >&2
    return 1
  fi
  # 이미 떠 있던 프로세스의 설정 파일 재적재(설정 오류 시 프로세스 종료로 아래 ready 확인 실패)
  if ! "$INFRA" prometheus restart >/dev/null; then
    echo "prometheus did not restart. check './scripts/infra.sh prometheus logs'." >&2
    return 1
  fi
  for ((i = 0; i < 60; i++)); do
    curl -fsS --max-time 2 "$url" >/dev/null 2>&1 && break
    sleep 1
  done
  if ((i == 60)); then
    echo "prometheus did not become ready in 60s: $url. check './scripts/infra.sh prometheus logs'." >&2
    return 1
  fi
  echo "prometheus is ready."
}

# Grafana 기동과 health endpoint 응답 대기(compose에 healthcheck가 없어 --wait는 컨테이너 실행까지만 대기)
wait_for_grafana() {
  local url="$GRAFANA_URL/api/health"
  local i
  if ! "$INFRA" grafana start; then
    echo "grafana did not start. check './scripts/infra.sh grafana logs'." >&2
    return 1
  fi
  # 이미 떠 있던 프로세스의 provisioning 파일 재적재(설정 오류 시 프로세스 종료로 아래 health 확인 실패)
  if ! "$INFRA" grafana restart >/dev/null; then
    echo "grafana did not restart. check './scripts/infra.sh grafana logs'." >&2
    return 1
  fi
  for ((i = 0; i < 60; i++)); do
    curl -fsS --max-time 2 "$url" >/dev/null 2>&1 && break
    sleep 1
  done
  if ((i == 60)); then
    echo "grafana did not become ready in 60s: $url. check './scripts/infra.sh grafana logs'." >&2
    return 1
  fi
  echo "grafana is ready."
}

# auto-index-creation은 각 서비스의 application-local.yaml만 켜므로, 다른 프로파일에서도 같은 index가 있게 스크립트로 만든다. 여러 번 실행해도 같은 결과다.
# stdin으로 넣으면 mongosh가 REPL로 읽어 여러 줄 문장이 SyntaxError가 되고도 0으로 끝나므로 --eval로 넣는다.
create_mongo_indexes() {
  local script body
  for script in notification-indexes.js notification-routing-indexes.js ai-indexes.js; do
    if ! body="$(<"$ROOT/infra/mongo/$script")" || [[ -z "$body" ]]; then
      echo "mongo index failed: cannot read infra/mongo/$script" >&2
      return 1
    fi
    docker exec "$MONGO_CONTAINER" mongosh --quiet --eval "$body" >/dev/null \
      && echo "mongo index applied: $script" \
      || { echo "mongo index failed: $script" >&2; return 1; }
  done
}

# app.sh는 서비스마다 gradlew bootRun을 따로 띄운다. 공유 모듈(ai-contract 등)을 두 빌드가 같은 시각에 컴파일하면 build 디렉터리에서 충돌하므로 먼저 한 번 컴파일한다.
compile_all() {
  if "$ROOT/gradlew" --quiet classes; then
    echo "classes compiled."
  else
    echo "compile failed. run './gradlew classes' to see the error." >&2
    return 1
  fi
}

# 기동 전 grafana 실행 여부의 기억과 기동 실패 시 grafana 복구를 맡는 start 진입점
start() {
  local grafana_was_running=false
  local exit_code
  [[ -n "$(docker ps -q --filter "name=^${GRAFANA_CONTAINER}$" --filter status=running 2>/dev/null)" ]] && grafana_was_running=true
  start_in_order
  exit_code=$?
  # 기동 실패 전에 떠 있던 grafana의 재기동(서비스가 도는 동안의 장애 알람 평가 유지)
  if ((exit_code != 0)) && [[ "$grafana_was_running" == true ]]; then
    "$INFRA" grafana start >/dev/null 2>&1
  fi
  return "$exit_code"
}

# TEI부터 grafana까지의 순서대로 기동
start_in_order() {
  wait_for_tei || return 1
  "$INFRA" core start || return 1
  "$INFRA" qdrant start || return 1
  wait_for_kafka || return 1
  create_mongo_indexes || return 1
  # 떠 있던 grafana의 정지(prometheus 재시작 동안의 datasource 오류 평가 방지)
  "$INFRA" grafana stop >/dev/null 2>&1
  wait_for_prometheus || return 1
  compile_all || return 1

  "$APP" user-service start
  wait_for_health "$USER_SERVICE_URL" user-service || return 1

  # ai-service의 events·relay·scheduler와 Ollama 후보는 local 프로파일이 켠다. 여기서는 Ollama 준비만 본다.
  wait_for_ollama || return 1

  local service
  for service in "${FOLLOWERS[@]}"; do
    "$APP" "$service" start
  done
  # follower 여섯의 공통 health 대기 기한
  local deadline=$((SECONDS + HEALTH_TIMEOUT))
  wait_for_health "http://localhost:8082" collector-service $((deadline - SECONDS))
  wait_for_health "http://localhost:8087" story-service $((deadline - SECONDS))
  wait_for_health "http://localhost:8083" ai-service $((deadline - SECONDS))
  wait_for_health "http://localhost:8086" notification-routing $((deadline - SECONDS))
  wait_for_health "http://localhost:8084" notification-service $((deadline - SECONDS))
  wait_for_health "http://localhost:8085" notification-worker $((deadline - SECONDS))

  wait_for_grafana || return 1
}

stop() {
  "$INFRA" observability stop
  "$APP" all stop
  "$INFRA" core stop
  "$INFRA" qdrant stop
  "$INFRA" tei stop
}

status() {
  "$APP" all status
  "$INFRA" core status
  "$INFRA" qdrant status
  "$INFRA" tei status
  "$INFRA" observability status
}

# 사이클의 데이터는 전부 기동 시 다시 만들어진다. MySQL 스키마와 시드(Flyway, local 프로파일 시드), Mongo 인덱스(start), Qdrant 컬렉션(story-service 기동),
# Kafka topic(자동 생성). 저장 형식이 바뀐 코드로 처음 띄우기 전이나 처음부터 다시 돌릴 때 쓴다.
reset() {
  "$INFRA" observability stop
  "$APP" all stop
  "$INFRA" core reset || return 1
  "$INFRA" qdrant reset || return 1
}

[[ $# -eq 1 ]] || { usage; exit 1; }
case "$1" in
  start) start ;;
  stop) stop ;;
  status) status ;;
  reset) reset ;;
  *) usage; exit 1 ;;
esac
