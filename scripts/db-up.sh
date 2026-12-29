#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
docker compose up -d --wait --wait-timeout 240 mssql
docker compose exec -T mssql /bin/bash -c '
  SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" /opt/mssql-tools18/bin/sqlcmd \
    -S localhost -U sa -C -b \
    -Q "IF DB_ID(N'\''cacher'\'') IS NULL CREATE DATABASE cacher;"
'
echo 'MSSQL hazır: localhost:1433 / cacher / sa / Cacher123! (yalnızca yerel geliştirme)'
