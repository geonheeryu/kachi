#!/usr/bin/env bash
# 로컬 user-service에 관리자로 로그인해 access token을 표준 출력에 적는다.

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
URL=http://localhost:8080/api/v1/internal/auth/admin/login

# 셸에 export된 값을 우선하고, 없으면 .env.local과 .env에서 비어 있지 않은 첫 값을 읽는다.
value_of() {
  if [[ -n "${!1:-}" ]]; then
    printf '%s' "${!1}"
  else
    sed -n "s/^$1=\(..*\)$/\1/p" "$ROOT/.env.local" "$ROOT/.env" 2>/dev/null | head -n 1
  fi
}

login_id="$(value_of KACHI_ADMIN_LOGIN_ID)"
password="$(value_of KACHI_ADMIN_PASSWORD)"
service_token="$(value_of KACHI_SERVICE_TOKEN_GATEWAY)"
if [[ -z "$login_id" || -z "$password" || -z "$service_token" ]]; then
  echo "KACHI_ADMIN_LOGIN_ID, KACHI_ADMIN_PASSWORD and KACHI_SERVICE_TOKEN_GATEWAY are required in the shell, .env.local or .env." >&2
  exit 1
fi

# 비밀번호와 서비스 토큰은 명령 인자로 넘기지 않는다. 인자는 프로세스 목록에 보인다.
response="$(
  KACHI_ADMIN_LOGIN_ID="$login_id" KACHI_ADMIN_PASSWORD="$password" \
    jq -n '{loginId: env.KACHI_ADMIN_LOGIN_ID, password: env.KACHI_ADMIN_PASSWORD}' |
    curl -sS --noproxy localhost --max-time 10 -H 'Content-Type: application/json' \
      -H @<(printf 'X-Internal-Token: %s\n' "$service_token") --data-binary @- "$URL"
)" || exit 1

if ! printf '%s' "$response" | jq -er '.data.accessToken // empty' 2>/dev/null; then
  reason="$(printf '%s' "$response" | jq -r '.error.code // empty' 2>/dev/null)"
  echo "Login failed: ${reason:-unexpected response}" >&2
  exit 1
fi
