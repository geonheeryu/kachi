#!/usr/bin/env bash
#
# 알림용 MySQL 데이터베이스 둘과 서비스 계정 셋을 만드는 스크립트. MySQL 컨테이너 안에서 돌고, 여러 번 실행해도 결과가 같다.
# 빈 volume에서는 이미지의 entrypoint가 실행하고, 이미 있는 volume에서는 scripts/infra.sh의 start가 실행한다.
# 이미 있는 계정의 비밀번호는 환경변수의 값으로 맞춘다.

set -euo pipefail

: "${MYSQL_ROOT_PASSWORD:?}" "${NOTIFICATION_SERVICE_MYSQL_PASSWORD:?}" \
  "${NOTIFICATION_WORKER_MYSQL_PASSWORD:?}" "${NOTIFICATION_ROUTING_MYSQL_PASSWORD:?}"

# SQL 문자열 리터럴로 감싼 값
sql_string() {
  local quote="'" value="${1//\\/\\\\}"
  printf "'%s'" "${value//$quote/$quote$quote}"
}

# 스키마를 만드는 계정(Flyway 실행)의 권한
SCHEMA_OWNER="SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES"
# 행을 읽고 더하고 고치기만 하는 계정의 권한
ROW_ACCESS="SELECT, INSERT, UPDATE"

# GRANT의 데이터베이스 이름은 패턴이라 `_`를 `\_`로 적는다.
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --user=root --default-character-set=utf8mb4 <<SQL
CREATE DATABASE IF NOT EXISTS kachi_notification CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS kachi_notification_routing CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE USER IF NOT EXISTS 'kachi_notification_service'@'%';
CREATE USER IF NOT EXISTS 'kachi_notification_worker'@'%';
CREATE USER IF NOT EXISTS 'kachi_notification_routing'@'%';
ALTER USER 'kachi_notification_service'@'%' IDENTIFIED BY $(sql_string "$NOTIFICATION_SERVICE_MYSQL_PASSWORD");
ALTER USER 'kachi_notification_worker'@'%' IDENTIFIED BY $(sql_string "$NOTIFICATION_WORKER_MYSQL_PASSWORD");
ALTER USER 'kachi_notification_routing'@'%' IDENTIFIED BY $(sql_string "$NOTIFICATION_ROUTING_MYSQL_PASSWORD");

GRANT $SCHEMA_OWNER ON \`kachi\_notification\`.* TO 'kachi_notification_service'@'%';
GRANT $ROW_ACCESS ON \`kachi\_notification\`.* TO 'kachi_notification_worker'@'%';
GRANT $SCHEMA_OWNER ON \`kachi\_notification\_routing\`.* TO 'kachi_notification_routing'@'%';
SQL

echo "notification databases and accounts are ready."
