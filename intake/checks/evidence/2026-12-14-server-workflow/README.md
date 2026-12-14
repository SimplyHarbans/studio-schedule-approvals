# Authenticated workflow · observed verification

These files record a local run on 14 December 2026. They identify the executable JAR and source inputs that were tested. They are not a hosted CI result, a production customer deployment or an independent security certification.

## Java tests

[java-tests.json](java-tests.json) records **33 tests, zero failures, zero errors and zero skips**:

| Suite | Tests | Focus |
| --- | ---: | --- |
| DraftServiceTest | 13 | Grounding, malformed output, fallback, actual Spring AI client request/response boundary |
| StaffFlowTest | 3 | Form login, session, CSRF and reviewed intake provenance |
| WorkspaceHttpTest | 7 | Anonymous/wrong-role denial, CSRF, forged authority fields, fractional input denial, foreign case access, draft provenance, scoped framing, interrupted reply and export |
| WorkspaceServiceTest | 10 | Approval revisions, atomic booking, overlapping concurrency, idempotent races, file reopen, invoice holds and close |

The two concurrency tests use a two-party `CyclicBarrier`, separate worker threads and JDBC connections. The overlapping attempts produce one successful booking, one conflict and one SQL reservation. Two simultaneous retries of the same operation return the same reference and revision, with one response identified as a replay.

[guest-adapter.json](guest-adapter.json) records the accompanying JavaScript adapter journey. It exercises the normal and interrupted flows, a different room and duration, overlap denial, retry stability and validation. Its final histories contain six events/six revisions and eleven events/ten revisions respectively; the interruption adds an event without introducing a second booking action. This is a guest-model parity check, not server-authentication evidence.

The local command was:

```sh
mvn --offline --batch-mode --no-transfer-progress -Dmaven.compiler.release= -Dmaven.compiler.source=21 -Dmaven.compiler.target=21 verify
```

The workspace's minimal Java 21 installation lacks `ct.sym`; the explicit source/target flags were used to compile against that same Java 21 installation. The checked-in GitHub Actions workflow uses a full Temurin 21 installation and ordinary `mvn verify`. Dependencies were resolved from Maven Central before the offline run. No statement here implies that GitHub Actions ran.

## Killed-process proof

[restart-proof.json](restart-proof.json) is the actual output of:

```sh
python3 checks/restart-proof.py --jar target/intake-1.0.0.jar --output target/restart-proof.json
```

The harness started the JAR with a temporary persistent database, authenticated via the real login form, booked through a deliberately interrupted confirmation, and checked access from a second authenticated identity. It then killed the process with SIGKILL; the observed exit code was **-9**. A fresh Java process reopened the same H2 file and returned the original booking, revision and audit events. Retrying the same operation did not add a second booking event. It then held two matching but incorrect invoice amounts, blocked closing, corrected the synthetic records, closed and exported the case.

The receipt contains seven passed assertions, including authenticated JavaScript module delivery with executable MIME types and same-origin framing restricted to the two local comparison panels, start/end timestamps, the JAR SHA-256 and per-file source SHA-256 values. `checkoutHead` identifies the locally restored snapshot used as a precursor; `checkoutHasChanges` makes explicit that the tested additions were present in the working tree. Use the content hashes to compare this evidence to a later published revision.

The matching [completed case](completed-case.json) is the exact HTTP export body from the proof. Its SHA-256 is recorded as `exportSha256` in the receipt. It contains fictional request details and can be checked independently of the Java implementation.

[independent-review.json](independent-review.json) records the separate Python workspace reviewer accepting that exact exported body. The input SHA-256 matches the restart receipt; the result also records the checker’s source SHA-256. The reviewer uses its own tariff and lifecycle rules. Its PASS means internal consistency of this unsigned synthetic export; it does not authenticate a musician, certify a payment or establish who created an arbitrary file.

The model was disabled in this workflow proof. The musician's approval, external calendar and billing records were synthetic. The process, authentication, HTTP requests, SQL decisions, file writes, kill and restart were real. The Dockerfile was not executed in this run.
