#!/bin/bash
# 앱 계정에는 DML만 남기고 마이그레이션 계정을 따로 만든다. mysql 컨테이너 안에서 돈다.
# 새 볼륨이면 MySQL 이미지가 처음 뜰 때 부른다. 이미 쓰던 볼륨에서는 사람이 한 번 돌린다(public-docs/DEPLOY.md). 여러 번 돌려도 결과가 같다.
set -eu
case "$DB_MIGRATION_USERNAME" in
  "$MYSQL_USER" | root) echo "DB_MIGRATION_USERNAME은 DB_USERNAME, root와 달라야 한다." >&2; exit 1 ;;
esac
# SQL 문자열에서 뜻이 있는 두 글자를 그대로 넣는다.
password=${DB_MIGRATION_PASSWORD//\\/\\\\}
password=${password//\'/\\\'}
# GRANT의 DB 이름에서 _는 아무 글자나 뜻한다.
db=${MYSQL_DATABASE//_/\\_}
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot <<SQL
REVOKE ALL PRIVILEGES, GRANT OPTION FROM '$MYSQL_USER'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON \`$db\`.* TO '$MYSQL_USER'@'%';
CREATE USER IF NOT EXISTS '$DB_MIGRATION_USERNAME'@'%' IDENTIFIED BY '$password';
ALTER USER '$DB_MIGRATION_USERNAME'@'%' IDENTIFIED BY '$password';
GRANT ALL ON \`$db\`.* TO '$DB_MIGRATION_USERNAME'@'%';
SQL
