# Timbre · Authenticated studio workspace

A rehearsal coordinator follows a request from an English or Norwegian message through room selection, a musician’s recorded approval, a durable reservation and invoice review. A room change needs a new approval. An interrupted confirmation can be recovered without reserving twice. Two billing records agreeing with each other still fail if they differ from the accepted price.

The authenticated workspace runs on **Java 21, Spring Boot 4.2.0, Spring Security, Spring AI 2.1.0, JDBC and a file-backed H2 database**. Sign in at `/login`. The intake console at `/` hands reviewed requests to `/workspace/`. The public browser guest edition remains a separately labelled simulation. Cases created in the authenticated service are saved on the server and survive sign-out, a browser refresh and process restart.

## Start with a private instance

[Create a GitHub Codespace](https://codespaces.new/SimplyHarbans/studio-schedule-approvals) or use a Linux machine with Docker, bash, curl and OpenSSL. Codespaces uses your GitHub account and its compute and storage allowance. Check your budget before starting and stop the instance when finished. Leave port 8080 private.

Codespaces runs the first command automatically. From the repository root on your own machine, run it once. The first build downloads Java dependencies and a CPU model. Allow several minutes.

```bash
bash intake/deploy/studio.sh start
bash intake/deploy/studio.sh status
bash intake/deploy/studio.sh password
```

When healthy, open **Ports → 8080** in a browser in Codespaces or [open the local console](http://127.0.0.1:8080/). Sign in as **coordinator** with the password shown only in your interactive terminal. Use fictional messages. Run the four sample checks before creating a draft, then try an English request and a cancellation. Expand the trace, correct a field and save. Follow the request into the server workspace.

The launcher creates separate random staff and database passwords under `~/.config/timbre/credentials` by default. Protect and back up that file separately from the stopped database. Use `bash intake/deploy/studio.sh stop` to stop the container and `rebuild` after code changes. Docker volumes survive a container replacement on the same engine. Treat a Codespace as disposable. Export evidence before deleting or rebuilding the environment.

## Run the Java service without Docker

Install a full JDK 21 and Maven 3.9+. From the repository root, build the application and choose a local password. The application requires at least 12 characters and at most 72 UTF-8 bytes; there is no default password.

```bash
cd intake
mvn --batch-mode --no-transfer-progress verify
read -rsp 'Choose a local staff password: ' TIMBRE_PASSWORD
export TIMBRE_PASSWORD
java -jar target/intake-1.0.0.jar
```

Open [the local workspace](http://127.0.0.1:8080/workspace/) and sign in as `coordinator`. The default listener is loopback only. Use fictional messages. Manual intake works immediately; a model is optional.

To demonstrate isolation with a second login, set `TIMBRE_SECOND_PASSWORD` before starting the application and sign in as `coordinator-two` in another browser profile. The same password rules apply. Each identity owns a separate synthetic studio calendar and case list. Signing out does not delete cases.

The database defaults to `./data/timbre.mv.db`, relative to the process working directory. Start from the same directory to reopen it. `TIMBRE_DATABASE_URL` can specify a different persistent path. Schema initialization only creates missing tables and indexes; it contains no drop, truncate or seed-reset operation. For a local backup, stop the application and copy the database file before restarting. Do not run two application processes against this embedded database file.

### Container

The [Dockerfile](Dockerfile) packages Java 21 and Ollama with a non-root entry point. The launcher binds only to loopback, drops capabilities and keeps Ollama inside the container. Model files live in `/var/cache/models`, case state in `/var/lib/studio`. Startup checks the manifest and warms the model before launching the JVM. A failed initial pull or digest check blocks startup. Later provider errors leave manual review available.

For a persistent private deployment, run one replica behind HTTPS with private ingress and the two mounted volumes. Set independent `TIMBRE_PASSWORD` and `TIMBRE_DATABASE_PASSWORD` secrets. The image expects secure cookies by default. Only the local HTTP launcher and test harness turn them off. Forward port 8080 or set `PORT`. Probe `/readyz` for web readiness and use the signed-in evaluation to check inference. A healthy listener alone says nothing about model quality. Avoid public exposure without an access gateway, abuse controls and a data retention policy.

## Complete a case

1. **Create a request.** Supply a title, fictional musician, message, date, start, duration, group size and access need. Confirm the reviewed details. The dashboard can hold several requests; open any saved case to continue.
2. **Choose a room.** Eligibility combines capacity and step-free access. Availability checks the requested date and the entire interval, including partially overlapping reservations. The server catalog stores prices in integer minor units. For example, `54000` represents NOK 540.00.
3. **Record the musician’s approval.** The coordinator records the approving musician’s name. The approval refers to one immutable quote ID. Replacing the room or simply issuing a new quote clears the earlier approval.
4. **Reserve and recover.** Booking commits the reservation, case revision and history together. The client retains a UUID for that intent. The optional interrupted-reply scenario returns HTTP 503 after the commit. Reopen the case or retry the same operation: the server returns the original booking without another write. A different operation ID cannot create a second booking for the case.
5. **Compare billing.** Enter the synthetic register and invoice amounts. Each must match the accepted quote. If a Cedar booking is approved at NOK 540, two records both showing NOK 330 stay on hold. Applying the synthetic correction restores the accepted amount.
6. **Close and export.** Closing requires matching billing records. The finished case stays read-only and remains visible with its history and a JSON export. Dashboard totals are calculated from that identity’s persisted records.

Alder holds three people and uses stairs; Birch holds six with step-free access; Cedar holds eight with step-free access. Hourly prices are NOK 120, 165 and 270. Starts are half-hour slots from 08:00, with a finish by 23:00; supported durations are 60, 90, 120 and 180 minutes. Dates are validated calendar dates between 2020 and 2100 so historical synthetic scenarios remain reproducible.

Every booked case can open the independently built React booking and Angular finance panels through a `timbre.handoff.v2` snapshot. The verified framework builds are included at `/comparison/index.html`, so this path stays within the authenticated local application and works without a public website. The snapshot carries the actual room, date, time, duration and prices, including null amounts for billing that has not been reviewed. It excludes the musician’s identity and original message. These panels are read-only comparisons; reopen them after changing a saved case. The authenticated workspace remains the place to record authoritative decisions. The older version 1 snapshots remain supported by the comparison panels.

## Where the forward deployed engineering work is visible

The customer problem is losing the approved agreement across a busy coordinator’s booking and finance tools. The implementation translates that ambiguity into explicit business rules, failure recovery and evidence:

| Operational problem | Implemented behaviour | Evidence |
| --- | --- | --- |
| A new quote reuses an old consent | Every quote has a new ID; approval is invalidated | Service tests reject obsolete quotes, even at the same price |
| Two staff requests race for one room | A database workspace row lock serializes interval checks and inserts | Barrier-started concurrent test yields one booking and one conflict |
| A response disappears after the write | Stable operation ID recovers the original reservation | HTTP test and killed-process proof use the same ID with an old revision |
| Register and invoice agree on the wrong price | Three-way comparison includes the accepted quote | Two NOK 330 records fail against an approved NOK 540 |
| A caller submits another owner or a forged price | Identity comes from the security principal; API rejects unknown fields | Authenticated HTTP tests cover owner, state, price and export boundaries |
| An AI suggestion is mistaken or unavailable | Review is mandatory; manual intake remains available | Grounding, fallback and session-bound draft tests |

The server workflow is the implementation of these rules. The [API contract](WORKSPACE-API.md), [transaction service](src/main/java/studio/timbre/WorkspaceService.java), [schema](src/main/resources/schema.sql) and tests make the decisions reviewable.

## Security and transaction boundary

Spring Security authenticates configured staff, protects all workspace routes and requires CSRF tokens for mutations. API authentication failures return 401. Browser requests use a 15-minute idle session and an HttpOnly, SameSite Strict session cookie. Every case lookup and write includes the authenticated owner; a foreign case ID returns 404 for read, mutation and export, including recovery attempts.

The application denies embedding by default. Only the authenticated React and Angular child-document paths under `/comparison/booking/` and `/comparison/invoice/` allow same-origin framing. Their scripts and styles remain restricted to the same origin. The comparison shell, login and workspace continue to deny framing. The framework runtime assets have a build manifest; their canonical source remains in the portfolio’s `studio-workspace` project.

The API accepts intent fields only. It never accepts an owner, approved price, reservation snapshot or audit history from the client. New-case retries compare a server fingerprint of the request. Every state-changing command carries an expected revision. Stale commands return 409, except an exact retry of an already committed booking, which returns that saved result without changing its history.

A SQL transaction locks the current identity’s workspace row before checking overlap, inserting a reservation and updating its case. The database also enforces one reservation per case and one operation ID per owner. This is deliberately a single-process embedded pilot, with independent synthetic calendars per identity. It does not implement a shared multi-role studio tenancy model.

## Spring AI intake

The optional interpretation path uses Spring AI `ChatClient` with structured output and a local Ollama model. The model can propose group size, access and a time; it has no booking, billing or database tools. A server-side validator checks the original message for matching evidence and ambiguity. Human review is required before any request is created. The latest draft ID is bound to the authenticated session and identity. A replaced draft or a draft from another session or identity cannot be reused. Editing the message or suggested fields changes the saved intake source to `manual`.

The currently evaluated interpretation vocabulary supports group sizes 1–8, explicit access phrases and the exact times 10:00 or 13:00. The workspace also accepts other supported times through manual review. A timeout, unavailable model, malformed response or uncertain evidence returns the user to that path.

With Ollama listening locally on `127.0.0.1:11434`, install the desired model yourself and start the application with:

```sh
ollama pull qwen2.5:1.5b
TIMBRE_OLLAMA_ENABLED=true TIMBRE_OLLAMA_MODEL=qwen2.5:1.5b java -jar target/intake-1.0.0.jar
```

See the existing [paired model evaluation](checks/eval/) for synthetic inputs, observed results and scoring. These are historical runs of the intake component; they do not establish reliability on unobserved customer messages. The Java tests exercise the actual Spring AI client against a controlled HTTP endpoint, independently of model quality. No live model is required for the durable workflow verification.

### Inspect a decision

[Two roles](src/main/java/studio/timbre/Interpretation.java) share one model. The proposer returns typed values. [Java](src/main/java/studio/timbre/DraftService.java) aligns them to source phrases and rejects ambiguous or unsupported input before spending a second call. The reviewer gets the original message with a different prompt and no proposal. Its output must agree. Correlated errors remain possible. Neither role can write a booking. The last requested draft wins even when a slower earlier response arrives late.

Each role has a 25-second deadline. There is one provider slot, held until the actual call ends. A busy or timed-out provider returns control to staff. [Session telemetry](src/main/java/studio/timbre/DraftTelemetry.java) exposes the last 32 decisions at `GET /api/observability`. It includes trace IDs, status, elapsed time by stage, model calls and nearest-rank server p95. No prompts, candidates or user names are included. Logout clears the window. Reviewed cases persist separately.

### Reproduce the live gate

From `intake/` with port 8080 free and Docker installed, run the same disposable CPU workflow as CI.

```bash
docker build -t timbre:review .
bash checks/live/container-check.sh
```

The [evaluator](checks/live/evaluate.py) signs in with a random password, checks CSRF-protected exports and matches each draft ID with a four-stage trace. It requires all 16 cases to finish, at least four correct drafts among eight clear requests, zero wrong fields, zero unsafe drafts and zero outages. The threshold is a demo regression check. Eight clear examples cannot establish field reliability. See `target/live-evaluation.json` for the fixture hash, model manifest, outcomes, provider attempts and end-to-end timings. [CI](../.github/workflows/intake.yml) also installs Chromium to exercise the handoff.

## Verify the deployed behaviour

```sh
mvn --batch-mode --no-transfer-progress verify
python3 checks/restart-proof.py --jar target/intake-1.0.0.jar --output target/restart-proof.json
```

The Java suite covers session/CSRF protection, untrusted input, approval expiry, stale revisions, overlapping reservations, simultaneous duplicate operations, date/capacity/access checks, three-way billing and database reopen. Concurrency tests release two worker threads from a `CyclicBarrier` into separate JDBC connections and assert the saved reservation count.

The Python proof starts the actual executable JAR with a temporary file database and random local credentials. It logs in over HTTP, reserves through an interrupted response, verifies a second account cannot access the case, kills the Java process without a shutdown hook, starts a fresh process against the same file, and recovers the same booking and history. It then reconciles, corrects, closes and exports the case. Its receipt includes the exact JAR SHA-256, input-source hashes, timestamps and assertion results. The exact exported HTTP body is retained as `target/completed-case.json`, with its SHA-256 in the receipt, for independent validation. It never calls a customer system.

The [GitHub Actions workflow](../.github/workflows/intake.yml) runs both commands on a full Temurin 21 JDK and retains the test reports and restart receipt. A checked-in workflow is not evidence that a hosted CI run has completed; use the Actions run for the published revision when available.

The [observed local verification](checks/evidence/2026-12-14-server-workflow/) includes the 33-test result and the successful SIGKILL/restart receipt, with exact content hashes and the local compiler caveat.

## Pilot boundaries

The server owns authentication, persistence, prices, quote/approval binding, atomic reservation, retry recovery and case history. Musician consent is recorded by a coordinator; there is no independent musician login or verified signature. The calendar is a synthetic room ledger, and register/invoice values are synthetic data entered by the operator. Correcting them does not update an external billing provider or charge anyone. JSON exports are owner-authorized snapshots and are not independently signed attestations.

Before a real studio deployment, implement its identity provider and shared tenant roles, authenticated musician consent, calendar and billing adapters, operational backups and monitoring, migration discipline, and measured acceptance with staff. The embedded database, explicit conflict simulation and manually configured local accounts define the scope of this reference implementation.
