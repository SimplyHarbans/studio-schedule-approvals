#!/usr/bin/env bash
set -euo pipefail
work=$(mktemp -d)
export TIMBRE_PASSWORD="$(openssl rand -hex 24)"
export TIMBRE_DATABASE_URL="jdbc:h2:file:$work/browser;WRITE_DELAY=0"
java -jar target/intake-1.0.0.jar > "$work/server.log" 2>&1 &
app=$!
trap 'kill "$app" 2>/dev/null || true; wait "$app" || true; rm -rf "$work"' EXIT
curl -fs --retry 60 --retry-connrefused --retry-delay 1 http://127.0.0.1:8080/readyz
node checks/console.cjs
node checks/staff-flow.cjs
