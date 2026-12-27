#!/usr/bin/env bash

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PROFILE="${SPRING_PROFILES_ACTIVE:-local}"

FILE_KEYS=()

# 셸에 이미 export된 값을 우선하고, 없는 키만 파일에서 채운다.
load_env() {
  local line key
  [[ -f "$1" ]] || return 0
  while IFS= read -r line || [[ -n "$line" ]]; do
    [[ "$line" =~ ^[A-Za-z_][A-Za-z0-9_]*= ]] || continue
    key="${line%%=*}"
    # 값이 빈 줄(KEY=)은 건너뛴다. 빈 문자열을 export하면 Spring이 그것을 값으로 채택해 yaml의 ${KEY:default}가 default 대신 빈 값이 된다.
    [[ -n "${line#*=}" ]] || continue
    [[ -z "${!key+x}" ]] || continue
    FILE_KEYS+=("$key")
    export "$line"
  done <"$1"
}

load_env "$ROOT/.env.$PROFILE"
load_env "$ROOT/.env"
export SPRING_PROFILES_ACTIVE="$PROFILE"

SERVICES=(user-service collector-service story-service ai-service notification-service notification-worker notification-routing)

usage() {
  echo "Usage: [SPRING_PROFILES_ACTIVE=<profile>] ./scripts/app.sh <service|all> <start|stop|restart|status|logs>"
}

is_service() {
  local service
  for service in "${SERVICES[@]}"; do
    [[ "$service" == "$1" ]] && return 0
  done
  return 1
}

pid_file() { echo "$ROOT/.run/$1.pid"; }
log_file() { echo "$ROOT/logs/$1.log"; }

running_pid() {
  local file
  local pid
  file="$(pid_file "$1")"
  [[ -f "$file" ]] || return 1
  pid="$(<"$file")"
  kill -0 "$pid" 2>/dev/null || return 1
  echo "$pid"
}

# 프로파일 설정이 기본값 없이 요구하는 환경변수 가운데 값이 없는 것의 이름
missing_env() {
  local file="$ROOT/$1/src/main/resources/application-$PROFILE.yaml"
  local key
  [[ -f "$file" ]] || return 0
  grep -oE '\$\{[A-Z][A-Z0-9_]*\}' "$file" | tr -d '${}' | sort -u | while read -r key; do
    [[ -n "${!key:-}" ]] || echo "$key"
  done
}

# scripts/env-keys.txt에서 이 서비스에 넘기지 않는 비밀 키의 이름
withheld_keys() {
  local key receivers
  while read -r key receivers; do
    [[ -n "$key" && "$key" != \#* && "$receivers" != public ]] || continue
    [[ " $receivers " == *" $1 "* ]] || echo "$key"
  done <"$ROOT/scripts/env-keys.txt"
}

# env 파일에서 읽었는데 scripts/env-keys.txt에 없거나 shell로 적힌 키의 이름(이 스크립트가 직접 정하는 SPRING_PROFILES_ACTIVE 제외)
rejected_file_keys() {
  [[ ${#FILE_KEYS[@]} -gt 0 ]] || return 0
  printf '%s\n' "${FILE_KEYS[@]}" | sort -u | grep -vxF -e SPRING_PROFILES_ACTIVE -f <(sed -n -e '/^[^ ]* shell /d' -e 's/^\([A-Za-z_][A-Za-z0-9_]*\) .*/\1/p' "$ROOT/scripts/env-keys.txt")
}

start() {
  local service="$1"
  local pid missing withheld rejected key
  local -a run=(env)
  if pid="$(running_pid "$service")"; then
    echo "$service is already running (PID $pid)."
    return
  fi
  missing="$(missing_env "$service")"
  if [[ -n "$missing" ]]; then
    echo "$service requires" $missing "in .env.$PROFILE." >&2
    return 1
  fi
  withheld="$(withheld_keys "$service")" || return 1
  rejected="$(rejected_file_keys)"
  [[ -z "$rejected" ]] || echo "Not passed to $service, export in the shell instead of the env file (scripts/env-keys.txt):" $rejected >&2
  for key in $withheld $rejected; do run+=(-u "$key"); done

  mkdir -p "$ROOT/.run" "$ROOT/logs"
  cd "$ROOT"
  nohup "${run[@]}" ./gradlew --no-daemon ":$service:bootRun" >"$(log_file "$service")" 2>&1 &
  echo $! >"$(pid_file "$service")"
  echo "$service started (PID $!, profile $PROFILE). Log: $(log_file "$service")"
}

stop() {
  local service="$1"
  local pid
  if ! pid="$(running_pid "$service")"; then
    echo "$service is not running."
    return
  fi
  kill "$pid"
  for _ in $(seq 1 30); do
    kill -0 "$pid" 2>/dev/null || break
    sleep 1
  done
  kill -0 "$pid" 2>/dev/null && kill -9 "$pid"
  rm -f "$(pid_file "$service")"
  echo "$service stopped."
}

status() {
  local pid
  if pid="$(running_pid "$1")"; then
    echo "$1: running (PID $pid)"
  else
    echo "$1: stopped"
  fi
}

logs() {
  local file
  file="$(log_file "$1")"
  [[ -f "$file" ]] || { echo "$1 has no log yet." >&2; return 1; }
  tail -n 100 -f "$file"
}

execute() {
  case "$2" in
    start) start "$1" ;;
    stop) stop "$1" ;;
    restart) stop "$1"; start "$1" ;;
    status) status "$1" ;;
    logs) logs "$1" ;;
    *) usage; return 1 ;;
  esac
}

[[ $# -eq 2 ]] || { usage; exit 1; }
TARGET="$1"
ACTION="$2"

if [[ "$TARGET" == "all" ]]; then
  [[ "$ACTION" != "logs" ]] || { echo "Select one service for logs." >&2; exit 1; }
  for service in "${SERVICES[@]}"; do execute "$service" "$ACTION"; done
elif is_service "$TARGET"; then
  execute "$TARGET" "$ACTION"
else
  usage
  exit 1
fi
