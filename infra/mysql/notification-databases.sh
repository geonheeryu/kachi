#!/usr/bin/env bash
#
# 알림용 MySQL 데이터베이스 둘과 서비스 계정 셋을 만드는 스크립트. MySQL 컨테이너 안에서 돌고, 여러 번 실행해도 결과가 같다.
# 빈 volume에서는 이미지의 entrypoint가 실행하고, 이미 있는 volume에서는 scripts/infra.sh의 start가 실행한다.
# 이미 있는 계정의 비밀번호는 환경변수의 값으로 맞춘다. 값이 빈 계정은 만들지도 바꾸지도 않는다.

set -euo pipefail

: "${MYSQL_ROOT_PASSWORD:?}"

# SQL 문자열 리터럴로 감싼 값
sql_string() {
  local quote="'" value="${1//\\/\\\\}"
  printf "'%s'" "${value//$quote/$quote$quote}"
}

# 계정 하나를 만드는 SQL. 인자: 비밀번호의 환경변수 이름, 계정, 권한, GRANT의 데이터베이스 패턴
account_sql() {
  local password="${!1:-}"
  if [[ -z "$password" ]]; then
    echo "$1 is empty. skipped the account $2." >&2
    return 0
  fi
  echo "CREATE USER IF NOT EXISTS '$2'@'%';"
  echo "ALTER USER '$2'@'%' IDENTIFIED BY $(sql_string "$password");"
  echo "GRANT $3 ON \`$4\`.* TO '$2'@'%';"
}

# 스키마를 만드는 계정(Flyway 실행)의 권한
SCHEMA_OWNER="SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES"
# 행을 읽고 더하고 고치기만 하는 계정의 권한
ROW_ACCESS="SELECT, INSERT, UPDATE"

# GRANT의 데이터베이스 이름은 패턴이라 `_`를 `\_`로 적는다.
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --user=root --default-character-set=utf8mb4 <<SQL
CREATE DATABASE IF NOT EXISTS kachi_notification CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS kachi_notification_routing CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
$(account_sql NOTIFICATION_SERVICE_MYSQL_PASSWORD kachi_notification_service "$SCHEMA_OWNER" 'kachi\_notification')
$(account_sql NOTIFICATION_WORKER_MYSQL_PASSWORD kachi_notification_worker "$ROW_ACCESS" 'kachi\_notification')
$(account_sql NOTIFICATION_ROUTING_MYSQL_PASSWORD kachi_notification_routing "$SCHEMA_OWNER" 'kachi\_notification\_routing')
SQL

echo "notification databases are ready."
