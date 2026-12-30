#!/bin/sh
#
# 서비스마다 계정을 만들어 Redis를 띄우는 스크립트. Redis 컨테이너의 entrypoint이고, 인자로 받은 기동 명령에 계정을 더해 실행한다.
# 계정은 자기 key만 읽고 쓴다. key의 이름에 세션 식별자와 로그인 코드가 있어 이름을 훑는 명령(SCAN, KEYS)과 다른 연결의 명령을 보는 MONITOR를 허용하지 않는다.
# 비밀번호가 빈 계정은 만들지 않는다. 고친 권한은 `./scripts/infra.sh redis restart`로, 바꾼 비밀번호는 `./scripts/infra.sh redis start`로 적용한다.

set -eu
# key 패턴의 `*`를 파일 이름으로 펼치지 않는 설정
set -f

# 빈 비밀번호는 Redis가 인증 없음으로 처리
[ -n "${REDIS_PASSWORD:-}" ] || { echo "REDIS_PASSWORD is required" >&2; exit 1; }

# 계정 하나의 기동 인자: account <이름> <비밀번호의 환경변수> <권한...>
account() {
  name="$1"
  key="$2"
  shift 2
  eval "password=\${$key:-}"
  if [ -z "$password" ]; then
    echo "$key is empty. skipped the account $name." >&2
    return
  fi
  echo "--user $name on #$(printf %s "$password" | sha256sum | cut -d ' ' -f 1) resetkeys resetchannels -@all $*"
}

# 연결을 열고 상태를 확인하는 명령
connection="+ping +info +client|setinfo"
# 값 하나를 읽고 쓰는 명령
value="+@string +del"
script="+eval +evalsha"
# Spring Session이 세션 하나를 저장하는 명령
session="+@hash +exists +pexpireat"

set -- "$@" --requirepass "$REDIS_PASSWORD" \
  $(account exporter REDIS_EXPORTER_PASSWORD +info +ping) \
  $(account gateway GATEWAY_REDIS_PASSWORD "~gateway:*" $connection $value $script $session) \
  $(account user-service USER_SERVICE_REDIS_PASSWORD "~login_code:*" "~refresh_token:*" $connection $value +exists $script) \
  $(account notification-service NOTIFICATION_SERVICE_REDIS_PASSWORD "~notification:request:*" $connection $value) \
  $(account notification-worker NOTIFICATION_WORKER_REDIS_PASSWORD "~notification:dispatch:*" "~notification:sent:*" "~notification:vendor-idempotency:*" "~notification:recipient:*" $connection $value +exists)

exec docker-entrypoint.sh "$@"
