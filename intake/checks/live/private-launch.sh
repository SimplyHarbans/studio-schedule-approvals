#!/usr/bin/env bash
# Only for isolated CI. Exercise the real postStartCommand in its secure-cookie mode.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true ]] || { echo "Use the private launch workflow."; exit 1; }
umask 077
temp=$(mktemp -d)
export XDG_CONFIG_HOME="$temp/config" CODESPACES=true
cleanup() {
  if [[ -n "${proxy:-}" ]]; then kill "$proxy" || true; fi
  rm -rf "$temp"
}
trap cleanup EXIT
node -e '
const cfg = require("./.devcontainer/devcontainer.json");
if(cfg.postStartCommand !== "bash intake/deploy/studio.sh start" ||
   JSON.stringify(cfg.forwardPorts)!=="[8080]") throw new Error("Update the launch contract");
'
bash intake/deploy/studio.sh start
test "$(docker port timbre-studio 8080/tcp)" = 127.0.0.1:8080
test "$(stat -c %a "$XDG_CONFIG_HOME/timbre/credentials")" = 600
# Synthetic TLS edge on this runner. No incoming network access.
openssl req -x509 -nodes -newkey rsa:2048 -days 1 -subj /CN=localhost \
  -addext subjectAltName=IP:127.0.0.1 -out "$temp/cert" -keyout "$temp/key" 2>/dev/null
node - "$temp" <<'NODE' &
const fs = require('node:fs'), https = require('node:https'), http = require('node:http');
const read = path => fs.readFileSync(process.argv[2]+'/'+path);
https.createServer({key:read('key'),cert:read('cert')},(req,res)=>{
  const backend=http.request({host:'127.0.0.1',port:8080,path:req.url,method:req.method,headers:req.headers},reply=>{
    res.writeHead(reply.statusCode,reply.headers);
    reply.pipe(res);
  });
  backend.on('error',()=>{res.writeHead(502);res.end();});
  req.pipe(backend);
}).listen(8443,'127.0.0.1');
NODE
proxy=$!
export SSL_CERT_FILE="$temp/cert"
base=https://127.0.0.1:8443
curl --retry 5 --retry-connrefused --retry-delay 1 --cacert "$temp/cert" -fs -D "$temp/headers" "$base/login" -o /dev/null
grep -qi '^set-cookie: TIMBRE_INTAKE=.*Secure' "$temp/headers"
grep -qi '^set-cookie: TIMBRE_INTAKE=.*HttpOnly' "$temp/headers"
curl --cacert "$temp/cert" -fs -D "$temp/redirect" "$base/" -o /dev/null
grep -Eqi '^location: (/login|https://127.0.0.1:8443/login)' "$temp/redirect"
export TIMBRE_PASSWORD=$(sed -n 's/^TIMBRE_PASSWORD=//p' "$XDG_CONFIG_HOME/timbre/credentials")
mkdir -p intake/target
python3 intake/checks/live/evaluate.py --base-url "$base" --smoke --output intake/target/private-smoke.json
bash intake/deploy/studio.sh stop
bash intake/deploy/studio.sh start
curl --cacert "$temp/cert" -fs "$base/readyz"
echo 'Private launcher, secure cookie, redirect, authenticated live smoke and restart passed.'
