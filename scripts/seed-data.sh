#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
# Run after the application has created the schema with Flyway.
docker compose exec -T mssql /bin/bash -c '
  SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" /opt/mssql-tools18/bin/sqlcmd \
    -S localhost -U sa -d cacher -C -b -f 65001
' < docs/seed-example.sql
