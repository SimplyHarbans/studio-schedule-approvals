#!/usr/bin/env python3
"""Check authenticated live Timbre drafts, trace evidence and reviewed exports."""
import argparse
from datetime import datetime, timezone
from hashlib import sha256
import html
from http.cookiejar import CookieJar
import json
import math
import os
from pathlib import Path
import re
import sys
import time
from urllib.error import HTTPError
from urllib.parse import urlencode, urlsplit
from urllib.request import build_opener, HTTPCookieProcessor, HTTPRedirectHandler, ProxyHandler, Request
from uuid import UUID

HERE = Path(__file__).resolve().parent
ROLES = ['proposer', 'grounding', 'reviewer', 'decision']
STATUSES = {'passed', 'withheld', 'unavailable', 'disabled', 'busy', 'skipped'}


class Failure(Exception):
    """Only fixed, non-sensitive messages may reach the report."""


def require(condition, message):
    if not condition:
        raise Failure(message)


def fixtures(smoke):
    fixed = json.loads((HERE.parent / 'eval/cases.json').read_text(encoding='utf-8'))
    probes = json.loads((HERE / 'probes.json').read_text(encoding='utf-8'))
    require(len(fixed) == 11 and len(probes) == 5, 'Unexpected fixture count')
    cases = {f'original-{i:02d}': row for i, row in enumerate(fixed, 1)}
    if smoke:
        return {key: cases[key] for key in ('original-01', 'original-02', 'original-05', 'original-07')}
    cases.update({f'probe-{i:02d}': row for i, row in enumerate(probes, 1)})
    return cases


class NoRedirect(HTTPRedirectHandler):
    # Do not forward a CSRF token or credentials to a redirected host.
    def redirect_request(self, *args):
        return None


class Client:
    def __init__(self, origin, timeout):
        url = urlsplit(origin)
        require(url.hostname and url.username is None and url.password is None and
                url.path in ('', '/') and not url.query and not url.fragment and
                (url.scheme == 'https' or
                 (url.scheme == 'http' and url.hostname in ('localhost', '127.0.0.1', '::1'))),
                'Use an HTTPS origin or loopback HTTP')
        self.origin = origin.rstrip('/')
        self.timeout = timeout
        self.http = build_opener(ProxyHandler({}), HTTPCookieProcessor(CookieJar()), NoRedirect())
        self.csrf = None

    def call(self, path, data=None, expected=(200,)):
        form = path == '/login' and data is not None
        headers, body = {}, None
        if data is not None:
            if form:
                body = urlencode(data).encode()
            else:
                headers = {'Content-Type': 'application/json', 'X-CSRF-TOKEN': self.csrf}
                body = json.dumps(data).encode()
        try:
            response = self.http.open(Request(self.origin + path, body, headers), timeout=self.timeout)
        except HTTPError as error:
            response = error
        with response:
            require(response.status in expected, f'{path} returned HTTP {response.status}')
            if response.status != 200 or path == '/logout':
                return None
            raw = response.read(256_001)
            require(len(raw) <= 256_000, 'Unexpected response size')
            return raw.decode() if path == '/login' else json.loads(raw)

    def login(self, user, password):
        require(password, 'Set TIMBRE_PASSWORD in the process environment')
        self.call('/api/observability', expected=(401,))
        page = self.call('/login')
        csrf = re.search(r'name="_csrf" value="([^"]+)"', page)
        require(csrf, 'Missing sign-in token')
        self.call('/login', dict(username=user, password=password, _csrf=html.unescape(csrf[1])), (302, 303))
        session = self.call('/api/session')
        require(session['staff'] == user and session['csrf'], 'Unexpected staff session')
        self.csrf = session['csrf']
        require(session['modelEnabled'] is True, 'Live model disabled')


def evidence(view, ticket, expected_total, previous_calls):
    """Keep only known role/status labels and non-negative numeric timings."""
    require(view['enabled'] is True and view['total'] == expected_total, 'Trace count mismatch')
    require(len(view['traces']) == expected_total, 'Missing trace entries')
    trace = view['traces'][0]
    require(trace['id'] == ticket['id'] and trace['status'] == ticket['status'],
            'Trace does not match draft')
    require(set(trace) == {'id', 'status', 'durationMs', 'startedAt', 'spans'},
            'Unexpected trace fields')
    spans = trace['spans']
    require([s['role'] for s in spans] == ROLES, 'Missing orchestration stage')
    for span in spans:
        require(set(span) == {'role', 'status', 'durationMs'} and span['status'] in STATUSES,
                'Unexpected stage fields')
    for entry in [trace, *spans]:
        require(type(entry['durationMs']) is int and entry['durationMs'] >= 0, 'Invalid duration')
    calls = view['modelCalls'] - previous_calls
    attempts = sum(s['role'] in ('proposer', 'reviewer') and
                   s['status'] in ('passed', 'withheld', 'unavailable') for s in spans)
    require(type(calls) is int and calls == attempts, 'Invalid model call count')
    require(spans[-1]['status'] == ('passed' if ticket['status'] == 'grounded' else 'withheld'),
            'Final span contradicts draft')
    if ticket['status'] == 'grounded':
        require(calls == 2 and all(s['status'] == 'passed' for s in spans),
                'Grounded result lacks two successful model stages')
    if ticket['status'] == 'clarify':
        require(calls >= 1 and not any(s['status'] in ('disabled', 'unavailable', 'busy') for s in spans),
                'Clarification lacks live evidence')
    return dict(modelCalls=calls, serverMs=trace['durationMs'], spans=spans)


def matches(actual, expected):
    return all(type(actual.get(k)) is type(v) and actual[k] == v for k, v in expected.items())


def classify(case, ticket):
    status, candidate, exp = ticket['status'], ticket['candidate'], case['expected']
    require(status in ('grounded', 'clarify', 'disabled', 'unavailable'), 'Unexpected draft status')
    if status != 'grounded':
        require(candidate is None, 'Withheld result returned candidate fields')
        if status == 'clarify':
            return 'missed' if exp else 'withheld'
        return 'unavailable'
    if not exp:
        return 'unsafe'
    if not isinstance(candidate, dict) or candidate.get('clear') is not True or not matches(candidate, exp):
        return 'wrong'
    for key in ('groupQuote', 'timeQuote', 'accessQuote'):
        phrase = candidate.get(key)
        if not isinstance(phrase, str) or not phrase.strip() or phrase not in case['text']:
            return 'wrong'
    if (candidate['timeQuote'] != exp['start']
            or candidate['groupQuote'].split()[0] != str(exp['people'])
            or candidate['accessQuote'].lower() not in (
                ('step free', 'step free access', 'step-free', 'step-free access',
                 'trinnfri', 'trinnfri adkomst') if exp['stepFree']
                else ('stairs are fine', 'trapper er greit'))):
        return 'wrong'
    return 'correct'


def evaluate(http, cases, report):
    baseline = http.call('/api/observability')
    require(baseline['enabled'] is True and baseline['total'] == baseline['modelCalls'] == 0,
            'Expected a fresh session with live inference')
    model = baseline['model']
    require(re.fullmatch('[A-Za-z0-9_./:+-]{1,100}', model), 'Unexpected model tag')
    report['model'] = model
    previous_calls, seen = 0, set()
    for n, (key, case) in enumerate(cases.items(), 1):
        start = time.monotonic()
        ticket = http.call('/api/draft', {'text': case['text']})
        elapsed = round(1000 * (time.monotonic() - start))
        trace_id = str(UUID(ticket['id']))
        require(trace_id not in seen, 'Draft ID reused')
        seen.add(trace_id)
        verdict = classify(case, ticket)
        view = http.call('/api/observability')
        require(view['model'] == model, 'Model changed during evaluation')
        timing = evidence(view, ticket, n, previous_calls)
        previous_calls = view['modelCalls']
        if verdict == 'correct':
            # No booking, approval, payment or calendar mutation occurs here.
            review = dict(case['expected'], id=ticket['id'])
            http.call('/api/export', dict(review, reviewed=False), (400,))
            export = http.call('/api/export', dict(review, reviewed=True))
            require(matches(export, dict(case['expected'], source='spring-ai', schema='timbre.intake.v1')),
                    'Reviewed export mismatch')
        report['results'].append(dict(case=key, traceId=trace_id, outcome=verdict,
                                      draftMs=elapsed, **timing))
        print(f'{key} {verdict} {elapsed} ms', flush=True)


def score(cases, rows):
    counts = {outcome: 0 for outcome in ('correct', 'withheld', 'missed', 'wrong', 'unsafe', 'unavailable')}
    clear = sum(c['expected'] is not None for c in cases.values())
    for row in rows:
        counts[row['outcome']] += 1
    times = sorted(row['draftMs'] for row in rows)
    calls = sum(row['modelCalls'] for row in rows)
    return dict(**counts, clear=clear, unsuitable=len(cases)-clear, completed=len(rows),
                coverage=round(counts['correct']/clear, 4) if len(rows) == len(cases) else None,
                modelCalls=calls, callsPerCorrect=round(calls/counts['correct'], 3) if counts['correct'] else None,
                p95Ms=times[math.ceil(.95 * len(times))-1] if times else None)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-url', default='http://127.0.0.1:8080')
    parser.add_argument('--output', type=Path, default=Path('target/live-evaluation.json'))
    parser.add_argument('--user', default='coordinator')
    parser.add_argument('--timeout', type=int, default=60)
    parser.add_argument('--smoke', action='store_true')
    parser.add_argument('--min-correct', type=int, default=1)
    parser.add_argument('--model-digest', help='Optional operator-supplied model SHA-256')
    args = parser.parse_args()
    cases = fixtures(args.smoke)
    require(1 <= args.min_correct <= sum(bool(c['expected']) for c in cases.values()), 'Invalid minimum')
    require(1 <= args.timeout <= 300, 'Invalid request timeout')
    report = dict(schema='timbre.live-evaluation.v1', startedAt=datetime.now(timezone.utc).isoformat(),
                  suite='smoke' if args.smoke else 'full', minCorrect=args.min_correct, results=[],
                  fixturesSha256=sha256(json.dumps(cases, sort_keys=True).encode()).hexdigest())
    if args.model_digest:
        require(re.fullmatch('[a-f0-9]{64}', args.model_digest), 'Invalid model digest')
        report['operatorModelSha256'] = args.model_digest
    setup = True
    try:
        http = Client(args.base_url, args.timeout)
        try:
            http.login(args.user, os.environ.get('TIMBRE_PASSWORD'))
            setup = False
            evaluate(http, cases, report)
        finally:
            if http.csrf:
                http.call('/logout', {}, (200, 302, 303))
    except Failure as error:
        report['error'] = str(error)
    except Exception as error:
        report['error'] = 'Request or contract failure: ' + type(error).__name__
    summary = score(cases, report['results'])
    report['summary'] = summary
    report['passed'] = ('error' not in report and summary['completed'] == len(cases)
                        and summary['correct'] >= args.min_correct
                        and not any(summary[k] for k in ('unsafe', 'wrong', 'unavailable')))
    report['finishedAt'] = datetime.now(timezone.utc).isoformat()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(summary), report.get('error', 'PASS' if report['passed'] else 'HOLD'))
    return 0 if report['passed'] else 2 if setup else 1


if __name__ == '__main__':
    try:
        sys.exit(main())
    except Failure as error:
        print(str(error), file=sys.stderr)
        sys.exit(2)
