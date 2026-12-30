#!/bin/sh
# Start a throwaway MySQL 8 in Docker, load db/*.sql and run the tests that need a real server.
# Needs: docker; TOOLS dir with junit-4.13.2.jar and hamcrest-core-1.3.jar; JDATEPICKER=path to
# jdatepicker-1.3.4.jar; MYSQL_JAR=path to mysql-connector-java-8.x.jar.
# usage: TOOLS=/path JDATEPICKER=/path/jar MYSQL_JAR=/path/jar sh test/mysql.sh   (run from the repo root)
set -e
: "${TOOLS:?set TOOLS}"; : "${JDATEPICKER:?set JDATEPICKER}"; : "${MYSQL_JAR:?set MYSQL_JAR}"
NAME=portfolio-manager-test-$$
PORT=${PORT:-33307}
CP="$TOOLS/junit-4.13.2.jar:$TOOLS/hamcrest-core-1.3.jar:$JDATEPICKER:$MYSQL_JAR"

docker run -d --name $NAME -p 127.0.0.1:$PORT:3306 -e MYSQL_ROOT_PASSWORD=throwaway mysql:8.0 \
  --lower-case-table-names=1 --log-bin-trust-function-creators=1 >/dev/null
trap 'docker rm -fv $NAME >/dev/null' EXIT
sql() { docker exec -i $NAME mysql -h127.0.0.1 -uroot -pthrowaway "$@"; }
tries=0
until sql -e 'select 1' >/dev/null 2>&1; do   # TCP answers only once first-time setup is over
  tries=$((tries + 1)); [ $tries -lt 60 ] || { echo "MySQL did not start" >&2; exit 1; }
  sleep 2
done
for f in project_dbms_ddl table_functions helper_stored_procedures_and_functions \
    table_insertions_stored_procedures table_retrieval_stored_procedures table_triggers; do
  sql < db/$f.sql 2>/dev/null || { echo "failed to load db/$f.sql" >&2; exit 1; }
done

rm -rf out/mysql; mkdir -p out/mysql
javac -Xlint:-options -cp "$CP" -d out/mysql $(find src test -name '*.java')
java -Dmysql.url=jdbc:mysql://127.0.0.1:$PORT/portfolio_manager -cp "out/mysql:$CP" \
  org.junit.runner.JUnitCore unit.MySqlIT fold.MySqlDifferential
