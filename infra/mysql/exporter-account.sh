#!/usr/bin/env bash
#
# mysql-exporter가 접속하는 계정을 만드는 스크립트. MySQL 컨테이너 안에서 돌고, 여러 번 실행해도 결과가 같다.
# 빈 volume에서는 이미지의 entrypoint가 실행하고, 이미 있는 volume에서는 scripts/infra.sh의 start가 실행한다.
# 이미 있는 계정의 비밀번호는 환경변수의 값으로 맞춘다. 값이 비면 계정을 만들지도 바꾸지도 않는다.

set -euo pipefail

: "${MYSQL_ROOT_PASSWORD:?}"

if [[ -z "${MYSQL_EXPORTER_PASSWORD:-}" ]]; then
  echo "MYSQL_EXPORTER_PASSWORD is empty. skipped the account kachi_exporter." >&2
  exit 0
fi

# SQL 문자열 리터럴로 감싼 값
sql_string() {
  local quote="'" value="${1//\\/\\\\}"
  printf "'%s'" "${value//$quote/$quote$quote}"
}

# 권한이 없는 계정(서버의 상태 값은 권한 없이 읽힘)
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --user=root --default-character-set=utf8mb4 <<SQL
CREATE USER IF NOT EXISTS 'kachi_exporter'@'%';
ALTER USER 'kachi_exporter'@'%' IDENTIFIED BY $(sql_string "$MYSQL_EXPORTER_PASSWORD") WITH MAX_USER_CONNECTIONS 3;
SQL

echo "exporter account is ready."
