#!/bin/bash
set -euo pipefail
mkdir -p /opt/keycloak/data/import
cp /opt/keycloak/realm-seed/*.json /opt/keycloak/data/import/
exec /opt/keycloak/bin/kc.sh "$@"
