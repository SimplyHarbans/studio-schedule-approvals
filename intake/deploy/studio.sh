#!/usr/bin/env bash
# One private, single-node rehearsal environment. Never print a password during setup.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
state="${XDG_CONFIG_HOME:-$HOME/.config}/timbre"
mkdir -p "$state"
creds="$state/credentials"
case "${1:-help}" in
  password)
    test -t 1 || { echo "Use the interactive terminal to reveal the password." >&2; exit 1; }
    test -f "$creds" || { echo "Start the studio first." >&2; exit 1; }
    sed -n 's/^TIMBRE_PASSWORD=//p' "$creds"
    exit ;;
  stop) docker stop timbre-studio; exit ;;
  status) docker inspect -f '{{.State.Status}} {{.State.Health.Status}}' timbre-studio; exit ;;
  start|rebuild) ;;
  *) echo 'Usage: bash intake/deploy/studio.sh start|status|password|stop|rebuild'; exit 2 ;;
esac
for attempt in {1..30}; do
  if docker info >/dev/null 2>&1; then break; fi
  sleep 2
done
docker info >/dev/null
if [[ ! -f "$creds" ]]; then
  if docker volume inspect timbre-records >/dev/null 2>&1; then
    echo "Existing volume without its credentials. Restore $creds before starting." >&2
    exit 1
  fi
  { echo "TIMBRE_PASSWORD=$(openssl rand -hex 24)"
    echo "TIMBRE_DATABASE_PASSWORD=$(openssl rand -hex 24)"
  } > "$creds"
fi
if [[ "$1" == rebuild ]] || ! docker container inspect timbre-studio >/dev/null 2>&1; then
  docker build -t timbre-studio:local .
  if docker container inspect timbre-studio >/dev/null 2>&1; then
    docker stop timbre-studio
    docker rm timbre-studio
  fi
  secure=true
  if [[ "${CODESPACES:-false}" != true ]]; then secure=false; fi
  docker run -d --name timbre-studio --env-file "$creds" \
    --env SERVER_SERVLET_SESSION_COOKIE_SECURE="$secure" \
    --publish 127.0.0.1:8080:8080 --volume timbre-records:/var/lib/studio \
    --volume timbre-models:/var/cache/models --security-opt no-new-privileges \
    --cap-drop ALL --pids-limit 512 timbre-studio:local
else
  docker start timbre-studio
fi
echo 'Preparing the studio. The first start downloads a model.'
for attempt in {1..180}; do
  if curl -fs http://127.0.0.1:8080/readyz >/dev/null; then
    echo 'Studio ready. Open port 8080. Staff name: coordinator'
    echo 'Run bash intake/deploy/studio.sh password in your own terminal.'
    exit 0
  fi
  [[ $(docker inspect -f '{{.State.Running}}' timbre-studio) == true ]] || break
  sleep 3
done
echo 'Studio did not become ready. Inspect docker logs timbre-studio locally.' >&2
exit 1
