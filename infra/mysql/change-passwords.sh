#!/usr/bin/env bash
#
# root와 MYSQL_USER 계정의 비밀번호를 컨테이너의 환경변수 값으로 바꾸는 스크립트. scripts/infra.sh의 passwd가 MySQL 컨테이너 안에서 실행한다.
# 지금 root 비밀번호는 표준 입력으로 받는다.

set -euo pipefail

: "${MYSQL_ROOT_PASSWORD:?}" "${MYSQL_USER:?}" "${MYSQL_PASSWORD:?}"

# SQL 문자열 리터럴로 감싼 값
sql_string() {
  local quote="'" value="${1//\\/\\\\}"
  printf "'%s'" "${value//$quote/$quote$quote}"
}

read -rsp "current root password: " current_password
echo

root_password="$(sql_string "$MYSQL_ROOT_PASSWORD")"

# 계정이 둘 이상인 ALTER USER는 하나라도 실패하면 전부 바꾸지 않는다.
MYSQL_PWD="$current_password" mysql --user=root --default-character-set=utf8mb4 <<SQL
ALTER USER
  'root'@'localhost' IDENTIFIED BY $root_password,
  'root'@'%' IDENTIFIED BY $root_password,
  $(sql_string "$MYSQL_USER")@'%' IDENTIFIED BY $(sql_string "$MYSQL_PASSWORD");
SQL

echo "passwords of root and $MYSQL_USER are changed."
