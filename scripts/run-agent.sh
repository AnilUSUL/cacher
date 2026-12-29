#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
: "${OPENROUTER_API_KEY:?OPENROUTER_API_KEY ortam değişkenini ayarlayın.}"
export CACHER_AGENT_MODEL="${CACHER_AGENT_MODEL:-z-ai/glm-5.3-flash}"
export CACHER_AGENT_ENABLED=true
exec ./gradlew bootRun --args='--server.address=127.0.0.1'
