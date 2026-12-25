#!/bin/sh
# Starts PostgreSQL (reachable only from inside this container), then the app.
set -e
rm -f "$PGDATA/postmaster.pid"
pg_ctl start -w -s -o "-c listen_addresses=127.0.0.1 -c unix_socket_directories=/tmp -c shared_buffers=32MB -c max_connections=20 -c fsync=off"

if [ "$1" = prepare ]; then
  createdb -h 127.0.0.1 -U payouts payouts
  java -XX:ArchiveClassesAtExit=/app/app.jsa -XX:+UseSerialGC -Dspring.context.exit=onRefresh -jar payout-api.jar
  pg_ctl stop -w -s
  exit
fi

export SERVER_PORT="${PORT:-8080}" SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=8 SERVER_TOMCAT_THREADS_MAX=40 PAYOUTS_WORKER_MAX_ATTEMPTS=4
exec java $JAVA_OPTS -jar payout-api.jar
