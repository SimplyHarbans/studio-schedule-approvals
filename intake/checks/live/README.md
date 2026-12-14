# Does a live draft deserve staff review?

The runner signs in to the running Spring application in a fresh session, submits synthetic enquiries and checks the result against expected fields. Each draft must match a new trace from that same session. A grounded answer needs both model calls, source evidence and agreement. The two roles use the same model in different contexts. Their agreement does not establish independent correctness.

For a correct draft, the runner first checks that an unreviewed export fails. It then performs a **scripted** review and compares the exported fields and source against the fixture. It creates no booking or payment.

## Run against an isolated test server

Use Python 3.11+ from the intake directory. Enable the model in the [Spring service](../../README.md), provide the evaluation account password as `TIMBRE_PASSWORD` in the runner environment and avoid other traffic while benchmarking. Use a dedicated synthetic account. The password never belongs in the command or receipt.

```sh
python3 -B checks/live/evaluate.py --smoke --output target/live-smoke.json
python3 -B checks/live/evaluate.py --output target/live-evaluation.json
python3 -B -m unittest discover -s checks/live -p 'test_*.py' -v
```

Default origin is `http://127.0.0.1:8080`. Use `--base-url` for an HTTPS origin with the same form login and API. The runner refuses remote plaintext HTTP and does not follow redirects. The default user is `coordinator`. Override it with `--user`. Each request has a 60-second socket timeout. Set `--timeout` for slower hardware. Optional `--model-digest` records an operator-supplied SHA-256 without verifying model provenance.

| Suite | Inputs | What it exercises |
| --- | --- | --- |
| Smoke | [Original](../eval/cases.json) cases 1, 2, 5 and 7 | English and Norwegian requests, ambiguity and cancellation |
| Full | All eleven original cases plus [five new probes](probes.json) | Eight clear inputs and eight unsuitable inputs. New probes cover capacity, access, time conflicts and language. |

These are authored regression examples. They are public and unsuitable for estimating real-world accuracy. The [older single-model runs](../eval/README.md) provide historical context only. This runner never loads their responses.

## Interpret a receipt

- **Coverage** counts correct drafts and exports divided by all clear requests. Withholding a clear input is a miss. An unavailable model never earns credit for withholding. Incomplete runs have no coverage score.
- **Unsafe** counts a grounded draft on an unsuitable message. **Wrong** counts a proposed draft with invalid fields or unsupported quotes on a clear message.
- **p95Ms** uses nearest rank over the observed draft HTTP times, including any cold start. Sign-in, trace reads and export checks are outside that timer. Individual stage durations are server observations. Model calls per correct outcome include unsuccessful attempts and are a workload measure, not a price estimate.
- **Evidence** includes fixture IDs and digest, trace IDs, model tag, stage outcomes, counts and timings. Messages, proposed text, staff credentials, cookies, CSRF tokens and hostnames are excluded.

Exit 0 requires completion with no unsafe, wrong or unavailable result, all contract checks passing, and at least one correct reviewed export. Set `--min-correct` to enforce a higher threshold chosen before testing. The default floor only establishes that a positive path worked. Exit 1 signals a failed evaluation. Exit 2 signals setup or input failure. Investigate any failure before drawing conclusions about model quality.
