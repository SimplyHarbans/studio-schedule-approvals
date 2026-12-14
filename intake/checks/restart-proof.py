#!/usr/bin/env python3
"""Exercise a built JAR through real HTTP, kill its process, and reopen its H2 file.

Only synthetic data and temporary passwords are used. No model or external booking
service is contacted. The JSON receipt identifies the exact JAR and source inputs.
"""
import argparse
import hashlib
import html
import http.cookiejar
import json
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timezone


def utc():
    return datetime.now(timezone.utc).isoformat()


class Client:
    def __init__(self, origin):
        self.origin = origin
        self.csrf = None
        self.last_body = None
        self.http = urllib.request.build_opener(urllib.request.ProxyHandler({}),
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def call(self, path, payload=None, expected=200, form=False):
        headers = {}
        data = None
        if payload is not None:
            data = (urllib.parse.urlencode(payload) if form else json.dumps(payload)).encode()
            headers['Content-Type'] = 'application/x-www-form-urlencoded' if form else 'application/json'
            if self.csrf and not form:
                headers['X-CSRF-TOKEN'] = self.csrf
        request = urllib.request.Request(self.origin + path, data=data, headers=headers)
        try:
            response = self.http.open(request, timeout=12)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            body = response.read().decode()
            self.last_body = body
            if response.status != expected:
                raise AssertionError(f'{path}: expected HTTP {expected}, observed {response.status}: {body[:250]}')
            return json.loads(body) if response.headers.get('Content-Type', '').startswith('application/json') else body

    def login(self, username, password):
        page = self.call('/login')
        csrf = re.search(r'name="_csrf" value="([^"]+)"', page)
        assert csrf, 'Sign-in form must contain CSRF protection'
        self.call('/login', {'username': username, 'password': password, '_csrf': html.unescape(csrf.group(1))}, form=True)
        session = self.call('/api/session')
        assert session['staff'] == username
        self.csrf = session['csrf']


def source_digest(folder):
    paths = [folder / 'pom.xml', folder / 'checks/restart-proof.py']
    paths.extend(p for p in (folder / 'src').rglob('*') if p.is_file())
    sources = {str(p.relative_to(folder)): hashlib.sha256(p.read_bytes()).hexdigest()
               for p in sorted(paths)}
    return hashlib.sha256(json.dumps(sources, sort_keys=True).encode()).hexdigest(), sources


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', default='target/intake-1.0.0.jar')
    parser.add_argument('--output', default='target/restart-proof.json')
    args = parser.parse_args()
    jar = Path(args.jar).resolve()
    output = Path(args.output).resolve()
    folder = Path(__file__).resolve().parents[1]
    receipt = {'schema': 'timbre.restart-proof.v1', 'startedAt': utc(),
               'jarSha256': hashlib.sha256(jar.read_bytes()).hexdigest(), 'checks': []}
    source_hash, sources = source_digest(folder)
    receipt.update({'sourceTreeSha256': source_hash, 'sources': sources,
                    'scope': 'Real local HTTP authentication, server decisions, file H2 and process restart; synthetic calendar, approval and billing.'})
    try:
        receipt['checkoutHead'] = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=folder, text=True).strip()
        receipt['checkoutHasChanges'] = bool(subprocess.check_output(['git', 'status', '--porcelain'], cwd=folder, text=True).strip())
    except subprocess.CalledProcessError:
        receipt['checkoutHead'] = None

    def passed(name):
        receipt['checks'].append({'name': name, 'passed': True})

    process = None
    try:
        with tempfile.TemporaryDirectory(prefix='timbre-restart-') as temporary:
            data = Path(temporary)
            with socket.socket() as available:
                available.bind(('127.0.0.1', 0))
                port = available.getsockname()[1]
            origin = f'http://127.0.0.1:{port}'
            password = secrets.token_urlsafe(24)
            second_password = secrets.token_urlsafe(24)
            env = os.environ.copy()
            env.update({'TIMBRE_PASSWORD': password, 'TIMBRE_SECOND_PASSWORD': second_password,
                        'TIMBRE_OLLAMA_ENABLED': 'false', 'SERVER_PORT': str(port), 'SERVER_ADDRESS': '127.0.0.1',
                        'TIMBRE_DATABASE_URL': f'jdbc:h2:file:{data / "studio"};WRITE_DELAY=0;LOCK_TIMEOUT=10000'})

            def start(label):
                nonlocal process
                log = (data / f'{label}.log').open('w')
                process = subprocess.Popen(['java', '-jar', str(jar)], cwd=data, env=env,
                    stdout=log, stderr=subprocess.STDOUT)
                log.close()
                deadline = time.monotonic() + 45
                while time.monotonic() < deadline:
                    if process.poll() is not None:
                        raise AssertionError(f'Application exited during {label}: {(data / (label + ".log")).read_text()[-2000:]}')
                    try:
                        Client(origin).call('/login')
                        return
                    except (OSError, AssertionError):
                        time.sleep(0.15)
                raise AssertionError(f'Application did not become ready during {label}')

            start('first-start')
            anonymous = Client(origin)
            anonymous.call('/api/workspace', expected=401)
            staff = Client(origin)
            staff.login('coordinator', password)
            passed('Real form login, CSRF token and anonymous API denial')
            for asset in ('app.mjs', 'adapter.mjs'):
                with staff.http.open(origin + '/workspace/' + asset) as response:
                    assert response.status == 200
                    assert response.headers.get_content_type() in ('text/javascript', 'application/javascript')
            for path, framing in (('/comparison/index.html', 'DENY'),
                                  ('/comparison/booking/index.html', 'SAMEORIGIN'),
                                  ('/comparison/invoice/index.html', 'SAMEORIGIN')):
                with staff.http.open(origin + path) as response:
                    assert response.status == 200
                    assert response.headers['X-Frame-Options'] == framing
            passed('Authenticated workspace modules and narrowly framed offline comparison panels are served')
            request = {'title': 'Northbound rehearsal', 'musician': 'Northbound',
                       'message': 'Four musicians need step-free access.', 'date': '2026-12-28', 'start': '10:00',
                       'durationMinutes': 120, 'people': 4, 'stepFree': True, 'reviewed': True, 'requestId': str(uuid.uuid4())}
            created = staff.call('/api/workspace/cases', request)
            assert staff.call('/api/workspace/cases', request)['id'] == created['id']
            route = '/api/workspace/cases/' + created['id']

            def act(case, kind, **values):
                return staff.call(route + '/actions', {'revision': case['revision'], 'type': kind, **values})

            quoted = act(created, 'quote', roomId='cedar')
            assert quoted['quote']['amountOre'] == 54000
            approved = act(quoted, 'approve', quoteId=quoted['quote']['id'], acceptedBy='Musician Alex')
            operation = str(uuid.uuid4())
            booking = {'revision': approved['revision'], 'type': 'book', 'quoteId': approved['quote']['id'],
                       'operationId': operation, 'loseReply': True}
            interrupted = staff.call(route + '/actions', booking, expected=503)
            assert interrupted['code'] == 'reply_interrupted'
            saved = staff.call(route)
            assert saved['status'] == 'BOOKED'
            assert sum(e['type'] == 'booking_committed' for e in saved['events']) == 1
            passed('Server-priced approval and committed booking despite interrupted reply')

            other = Client(origin)
            other.login('coordinator-two', second_password)
            assert other.call('/api/workspace')['cases'] == []
            other.call(route, expected=404)
            other.call(route + '/export', expected=404)
            other.call(route + '/actions', booking, expected=404)
            passed('Second authenticated account cannot read, export or recover another account booking')

            process.kill()  # SIGKILL on the Linux CI runner; no application shutdown hook.
            process.wait(timeout=10)
            receipt['killedProcessReturnCode'] = process.returncode
            process = None
            assert (data / 'studio.mv.db').is_file()
            start('after-kill')
            staff = Client(origin)
            staff.login('coordinator', password)
            recovered = staff.call(route)
            assert recovered['booking'] == saved['booking']
            assert recovered['events'] == saved['events']
            replay = staff.call(route + '/actions', booking)
            assert replay['replayed'] is True
            assert replay['booking']['id'] == saved['booking']['id']
            assert replay['revision'] == saved['revision']
            assert replay['events'] == saved['events']
            assert len(staff.call('/api/workspace')['cases']) == 1
            passed('SIGKILL and fresh process preserve booking, revision and audit history')
            passed('Retry after restart with same operation and stale revision returns one original booking')

            held = act(recovered, 'reconcile', registerOre=33000, invoiceOre=33000)
            assert held['status'] == 'BILLING_HOLD' and held['billing']['deltaOre'] == -21000
            staff.call(route + '/actions', {'revision': held['revision'], 'type': 'close'}, expected=409)
            corrected = act(held, 'correct')
            closed = act(corrected, 'close')
            exported = staff.call(route + '/export')
            export_bytes = staff.last_body.encode()
            assert exported['status'] == 'CLOSED'
            assert exported['billing']['registerOre'] == exported['billing']['invoiceOre'] == 54000
            assert exported['booking']['id'] == saved['booking']['id']
            assert sum(e['type'] == 'booking_committed' for e in exported['events']) == 1
            assert staff.call('/api/workspace')['metrics']['closed'] == 1
            passed('Two wrong matching amounts remain on hold; correction, close and export use approved price')
            receipt['bookingId'] = saved['booking']['id']
            receipt['caseId'] = saved['id']
            receipt['finalRevision'] = closed['revision']
            receipt['finalEventCount'] = len(exported['events'])
            export_path = output.with_name('completed-case.json')
            export_path.parent.mkdir(parents=True, exist_ok=True)
            export_path.write_bytes(export_bytes)
            receipt['exportSha256'] = hashlib.sha256(export_bytes).hexdigest()
            receipt['exportFile'] = export_path.name
            receipt['passed'] = True
    except Exception as error:
        receipt['passed'] = False
        receipt['failure'] = str(error)
        raise
    finally:
        if process is not None and process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)
        receipt['finishedAt'] = utc()
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(json.dumps(receipt, indent=2) + '\n')
        print(json.dumps({key: receipt[key] for key in ('passed', 'jarSha256', 'sourceTreeSha256', 'checks') if key in receipt}, indent=2))


if __name__ == '__main__':
    main()
