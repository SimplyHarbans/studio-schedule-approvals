#!/usr/bin/env bash
# Synthetic run, disposable credentials, no external inference key.
set -euo pipefail
export TIMBRE_PASSWORD="$(openssl rand -hex 24)"
export TIMBRE_DATABASE_PASSWORD="$(openssl rand -hex 24)"
name="timbre-check-$RANDOM"
trap 'docker rm -vf "$name" >/dev/null || true' EXIT
docker run --detach --name "$name" --publish 127.0.0.1:8080:8080 \
  --env TIMBRE_PASSWORD --env TIMBRE_DATABASE_PASSWORD --cap-drop ALL --security-opt no-new-privileges --pids-limit 512 \
  --env SERVER_SERVLET_SESSION_COOKIE_SECURE=false timbre:review
for i in {1..120}; do
  if curl -fs http://127.0.0.1:8080/readyz >/dev/null; then break; fi
  if [[ $(docker inspect --format '{{.State.Running}}' "$name") != true || $i == 120 ]]; then
    docker logs "$name" 2>&1 | tail -60
    exit 1
  fi
  sleep 3
done
digest=$(docker exec "$name" sha256sum /var/cache/models/manifests/registry.ollama.ai/library/qwen2.5/1.5b | cut -d' ' -f1)
mkdir -p target
docker logs "$name" 2>&1 | grep -Ei "inference compute|library=cpu|load_backend|Ollama manifest|system info|CPU buffer|model loaded" | tail -12 || true
python3 checks/live/evaluate.py --base-url http://127.0.0.1:8080 --model-digest "$digest" --min-correct 4 --output target/live-evaluation.json
if [[ "${TIMBRE_CHECK_BROWSER:-false}" == true ]]; then node checks/console.cjs; fi
