"""Contract tests use controlled results and never supply a live report."""
from copy import deepcopy
from unittest import TestCase
from uuid import uuid4

from evaluate import Client, Failure, ROLES, classify, evaluate, evidence, fixtures, score


class TestEvaluation(TestCase):
    def setUp(self):
        self.case = fixtures(True)['original-01']
        self.ticket = dict(id=str(uuid4()), status='grounded',
                           candidate=dict(self.case['expected'], clear=True, groupQuote='4 musicians',
                                          timeQuote='10:00', accessQuote='step-free access'))
        spans = [dict(role=role, status='passed', durationMs=2) for role in ROLES]
        trace = dict(id=self.ticket['id'], status='grounded', durationMs=8,
                     startedAt='2026-01-01T00:00:00Z', spans=spans)
        self.view = dict(enabled=True, model='test', total=1, modelCalls=2, traces=[trace])

    def test_fixed_denominators(self):
        for smoke, clear, unsuitable in ((True, 2, 2), (False, 8, 8)):
            cases = fixtures(smoke)
            summary = score(cases, [])
            self.assertEqual((clear, unsuitable), (summary['clear'], summary['unsuitable']))
            self.assertIsNone(summary['coverage'])

    def test_failures_do_not_earn_safety_credit(self):
        cancel = fixtures(True)['original-07']
        hold = dict(status='clarify', candidate=None)
        self.assertEqual('unsafe', classify(cancel, self.ticket))
        self.assertEqual('withheld', classify(cancel, hold))
        self.assertEqual('missed', classify(self.case, hold))
        self.assertEqual('unavailable', classify(cancel, dict(hold, status='unavailable')))
        with self.assertRaises(Failure):
            classify(cancel, dict(self.ticket, status='clarify'))

    def test_type_confusion_and_false_evidence(self):
        self.assertEqual('correct', classify(self.case, self.ticket))
        for key, value in [('stepFree', 1), ('people', 4.0), ('timeQuote', '13:00'),
                           ('accessQuote', 'room'), ('groupQuote', '3 musicians')]:
            bad = deepcopy(self.ticket)
            bad['candidate'][key] = value
            self.assertEqual('wrong', classify(self.case, bad))

    def test_missing_review_trace_or_unexpected_fields(self):
        self.assertEqual(2, evidence(self.view, self.ticket, 1, 0)['modelCalls'])
        for key, value in [('candidate', 'raw'), ('id', 'different')]:
            invalid = deepcopy(self.view)
            invalid['traces'][0][key] = value
            with self.assertRaises(Failure):
                evidence(invalid, self.ticket, 1, 0)
        invalid = deepcopy(self.view)
        invalid['traces'][0]['spans'][2]['status'] = 'skipped'
        invalid['modelCalls'] = 1
        with self.assertRaises(Failure):
            evidence(invalid, self.ticket, 1, 0)

    def test_refuse_plaintext_remote_and_credentials_in_url(self):
        for url in ['http://example.org', 'https://staff:password@example.org', 'https://example.org/?token=x']:
            with self.assertRaises(Failure):
                Client(url, 60)

    def test_scripted_review_only_after_correct_draft(self):
        log = []
        current = self

        class FakeSession:
            def call(self, path, data=None, expected=(200,)):
                log.append(path)
                if path == '/api/observability':
                    if len(log) == 1:
                        return dict(current.view, total=0, modelCalls=0, traces=[])
                    return current.view
                if path == '/api/draft':
                    return current.ticket
                current.assertEqual('/api/export', path)
                if not data['reviewed']:
                    current.assertEqual((400,), expected)
                    return None
                return dict(current.case['expected'], source='spring-ai', schema='timbre.intake.v1')

        report = {'results': []}
        evaluate(FakeSession(), {'one': self.case}, report)
        self.assertEqual(2, log.count('/api/export'))
        self.assertEqual('correct', report['results'][0]['outcome'])
        self.assertNotIn(self.case['text'], str(report))
        log.clear()
        report = {'results': []}
        evaluate(FakeSession(), {'one': fixtures(True)['original-07']}, report)
        self.assertNotIn('/api/export', log)
        self.assertEqual('unsafe', report['results'][0]['outcome'])
