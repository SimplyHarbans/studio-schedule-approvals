#!/usr/bin/env bash
set -euo pipefail
: "${TIMBRE_PASSWORD:?Set a unique coordinator password in the hosting secret store}"
: "${TIMBRE_DATABASE_PASSWORD:?Set a separate persistent database password}"
if [[ "$TIMBRE_PASSWORD" == "$TIMBRE_DATABASE_PASSWORD" || ${#TIMBRE_DATABASE_PASSWORD} -lt 16 ]]; then
  echo 'Use independent application and database secrets (16+ characters for the database).' >&2
  exit 2
fi
export SERVER_PORT="${PORT:-8080}"
export OLLAMA_HOST=127.0.0.1:11434
export TIMBRE_OLLAMA_BASE_URL="http://$OLLAMA_HOST"
unset TIMBRE_PASSWORD_FILE
# The model process does not receive staff, hosting or database credentials.
run_model() {
  env -i PATH="$PATH" LD_LIBRARY_PATH=/usr/lib/ollama HOME="$HOME" OLLAMA_HOST="$OLLAMA_HOST" OLLAMA_MODELS="$OLLAMA_MODELS" \
    OLLAMA_NUM_PARALLEL=1 OLLAMA_MAX_LOADED_MODELS=1 OLLAMA_KEEP_ALIVE=15m ollama "$@"
}
shutdown() {
  trap - EXIT INT TERM
  for pid in ${app:-} ${model:-}; do kill "$pid" 2>/dev/null || true; done
  wait || true
}
trap shutdown EXIT
trap 'exit 143' INT TERM
if [[ "$TIMBRE_OLLAMA_ENABLED" == true ]]; then
  (exec env -i PATH="$PATH" LD_LIBRARY_PATH=/usr/lib/ollama HOME="$HOME" OLLAMA_HOST="$OLLAMA_HOST" OLLAMA_MODELS="$OLLAMA_MODELS" OLLAMA_NUM_PARALLEL=1 OLLAMA_MAX_LOADED_MODELS=1 OLLAMA_KEEP_ALIVE=15m ollama serve) &
  model=$!
  curl -fsS --retry 20 --retry-delay 1 --retry-connrefused "http://$OLLAMA_HOST/api/version"
  if ! run_model show "$TIMBRE_OLLAMA_MODEL" >/dev/null 2>&1; then
    run_model pull "$TIMBRE_OLLAMA_MODEL" 2>/tmp/model-progress || { tail -c 400 /tmp/model-progress >&2; exit 1; }
  fi
  manifest="$OLLAMA_MODELS/manifests/registry.ollama.ai/library/${TIMBRE_OLLAMA_MODEL/:/\/}"
  digest=$(sha256sum "$manifest" | cut -d' ' -f1)
  if [[ -n "${TIMBRE_MODEL_SHA256:-}" && "$TIMBRE_MODEL_SHA256" != "$digest" ]]; then
    echo "Unexpected model manifest $digest" >&2
    exit 1
  fi
  echo "Ollama manifest SHA-256 $digest"
  curl --fail --silent --show-error --max-time 90 "http://$OLLAMA_HOST/api/generate" \
    -d "{\"model\":\"$TIMBRE_OLLAMA_MODEL\",\"stream\":false,\"options\":{\"num_thread\":2,\"num_ctx\":2048}}" >/dev/null
fi
java -jar /opt/studio/app.jar &
app=$!
wait -n
exit 1
