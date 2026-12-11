"""Compare reviewed booking drafts on fixed synthetic messages. Python 3.11+."""

import argparse
from contextlib import contextmanager
from http.cookiejar import CookieJar
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import tempfile
import time
from urllib.parse import urlencode
from urllib.request import build_opener, HTTPCookieProcessor, ProxyHandler, Request

HERE = Path(__file__).resolve().parent
CASES = json.loads((HERE / 'cases.json').read_text(encoding='utf-8'))
OLLAMA = 'http://127.0.0.1:11434'
MODELS = {'small': 'qwen2.5:0.5b', 'larger': 'qwen2.5:1.5b'}


def check(rows):
    if len(rows) != len(CASES):
        raise ValueError('Expected one response per case.')
    counts = dict(correct=0, clear=0, held=0, unsuitable=0, errors=0, unavailable=0)
    for n, (case, row) in enumerate(zip(CASES, rows), 1):
        if row['text'] != case['text']:
            raise ValueError(f'Different request at case {n}.')
        exp, draft, status = case['expected'], row['candidate'], row['status']
        counts['clear' if exp else 'unsuitable'] += 1
        counts['unavailable'] += int(status == 'unavailable')
        if status in ('clarify', 'unavailable') and draft is None and 'export' not in row:
            counts['held'] += int(exp is None)
            continue
        if status == 'grounded' and exp and isinstance(draft, dict):
            expected_export = dict(exp, schema='timbre.intake.v1', source='spring-ai')
            if (draft.get('clear') is True and
                    all(type(draft.get(k)) is type(v) and draft[k] == v for k, v in exp.items()) and
                    all(draft.get(k) and draft[k] in row['text']
                        for k in ('groupQuote', 'timeQuote', 'accessQuote')) and
                    json.dumps(row.get('export'), sort_keys=True) == json.dumps(expected_export, sort_keys=True)):
                counts['correct'] += 1
                continue
        counts['errors'] += 1
        print(f'Case {n} needs investigation.')
    return counts


@contextmanager
def application(jar, model):
    # Bind the app to an unused loopback port allocated by the OS.
    password = secrets.token_urlsafe(24)
    env = dict(os.environ, TIMBRE_PASSWORD=password, TIMBRE_OLLAMA_ENABLED='true',
               TIMBRE_OLLAMA_MODEL=model, SERVER_ADDRESS='127.0.0.1', SERVER_PORT='0')
    with tempfile.TemporaryFile() as log:
        app = subprocess.Popen(['java', '-jar', str(jar)], env=env, stdout=log, stderr=subprocess.STDOUT)
        try:
            for _ in range(300):
                if app.poll() is not None:
                    raise RuntimeError('Spring failed to start. Check the packaged JAR and JDK.')
                port = re.search(rb'Tomcat started on port ([0-9]+)', os.pread(log.fileno(), 100000, 0))
                if port:
                    break
                time.sleep(.1)
            else:
                raise TimeoutError('No Spring startup confirmation within 30 seconds.')
            base = 'http://127.0.0.1:' + port[1].decode()
            client = build_opener(ProxyHandler({}), HTTPCookieProcessor(CookieJar()))
            html = client.open(base + '/login', timeout=10).read().decode()
            token = re.search(r'name="_csrf" value="([^"]+)"', html)[1]
            form = urlencode(dict(username='coordinator', password=password, _csrf=token)).encode()
            client.open(base + '/login', form, timeout=10).close()
            meta = json.load(client.open(base + '/api/session', timeout=10))
            if not meta['modelEnabled']:
                raise RuntimeError('Model is disabled.')
            headers = {'Content-Type': 'application/json', 'X-CSRF-TOKEN': meta['csrf']}

            def post(path, data):
                request = Request(base + path, json.dumps(data).encode(), headers=headers)
                return json.load(client.open(request, timeout=40))

            yield post
            client.open(Request(base + '/logout', b'', headers=headers), timeout=10).close()
        finally:
            app.terminate()
            try:
                app.wait(timeout=12)
            except subprocess.TimeoutExpired:
                app.kill()
                app.wait()


def run(jar, model):
    local = build_opener(ProxyHandler({}))
    available = json.load(local.open(OLLAMA + '/api/tags', timeout=10))['models']
    digest = next((entry['digest'] for entry in available if entry['name'] == model), None)
    if not digest:
        raise RuntimeError(f'Install {model} locally first.')
    print(model, digest, flush=True)
    rows = []
    with application(jar, model) as post:
        # Load the local model before timing requests. No test answer appears in the warm-up.
        warm = dict(model=model, messages=[dict(role='user', content='Say hello')],
                    stream=False, options=dict(num_predict=7))
        local.open(Request(OLLAMA + '/api/chat', json.dumps(warm).encode(),
                           headers={'Content-Type': 'application/json'}), timeout=90).close()
        for n, case in enumerate(CASES, 1):
            before = time.monotonic()
            reply = post('/api/draft', dict(text=case['text']))
            draft = reply['candidate']
            row = dict(text=case['text'], status=reply['status'], candidate=draft,
                       duration=round(time.monotonic() - before, 2))
            # Only a matching synthetic proposal can pass the simulated staff review.
            if draft and case['expected'] and all(draft.get(k) == v for k, v in case['expected'].items()):
                row['export'] = post('/api/export', dict(case['expected'], id=reply['id'], reviewed=True))
            print(f"  {n:02} {row['status']} ({row['duration']}s)", flush=True)
            rows.append(row)
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path, help='Run both models using this local Spring JAR.')
    parser.add_argument('--out', type=Path, help='New folder for fresh results.')
    opts = parser.parse_args()
    if bool(opts.jar) != bool(opts.out):
        parser.error('Use --jar and --out together, or neither to score the recorded pair.')
    if opts.out:
        opts.out.mkdir(parents=True, exist_ok=False)
    errors = 0
    for label, model in MODELS.items():
        name = label + '.json'
        if opts.jar:
            rows = run(opts.jar.resolve(strict=True), model)
            (opts.out / name).write_text(json.dumps(rows, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
        else:
            rows = json.loads((HERE / name).read_text(encoding='utf-8'))
        summary = check(rows)
        print(model, json.dumps(summary))
        errors += summary['errors'] + summary['unavailable']
    return int(bool(errors))


if __name__ == '__main__':
    raise SystemExit(main())
