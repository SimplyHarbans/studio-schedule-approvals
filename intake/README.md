# Timbre · Staff intake and rehearsal desk

Studio staff receive English and Norwegian messages. A group can accept a room before a competing booking arrives. The coordinator needs to preserve the actual agreement through a room change, an interrupted confirmation and a disagreement with finance.

This local application combines Spring Boot 4.2.0, Spring Security and [Spring AI 2.1.0](https://spring.io/blog/2026/11/20/spring-ai-2-1-0-GA-available-now/) on Java 21. The staff login and draft review run on the server. The simulated booking desk runs in that same tab. The [public desk](https://simplyharbans.github.io/desk/) accepts the same brief as a file. It runs independently of this local Java process.

[Watch the 55-second staff walkthrough](https://simplyharbans.github.io/desk/staff/). The recording uses Qwen2.5 1.5B locally. Select **Invoice hold** at 0:34 to see two billing records agree on a price the band no longer owes.

## Start the service

From the repository root, with JDK 21 and Maven 3.9+ installed, use Bash to choose a local demonstration password of 12–72 ASCII characters. The service binds to loopback and stops during startup if no password is supplied.

```bash
cd intake
mvn clean verify
read -rsp 'Choose a local staff password: ' TIMBRE_PASSWORD
echo
export TIMBRE_PASSWORD
java -jar target/intake-1.0.0.jar
```

Open [the local inbox](http://127.0.0.1:8080/) and sign in as `coordinator`. Manual review works immediately. Use fictional messages only.

With Docker, set the same environment variable and run these commands from this directory for the manual route. The published port is bound to the host loopback interface.

```sh
docker build -t timbre-intake .
docker run --rm -p 127.0.0.1:8080:8080 -e SERVER_ADDRESS=0.0.0.0 -e TIMBRE_PASSWORD timbre-intake
```

## Follow a case in three minutes

1. Choose **Norsk**, then **Prepare draft**. In manual mode, enter four musicians, 10:00 and required step-free access. Review the message before confirming. When information is missing, ask the group before proceeding.
2. **Continue to desk** transfers only the reviewed brief within the tab. Alternatively, **Download reviewed brief** exports the file below for import into a separate desk. Neither action reserves a room.
3. Confirm the fields and accept Birch at NOK 330 as the simulated musician. Let another band take Birch. Try declining Cedar to end with no booking, or accept the new NOK 540 quote.
4. **Book and lose the reply**. Reload, recover and retry. Confirm the booking ID stays the same. Choose **Both use the other price**. Finance agrees with itself but misses NOK 210 of the approved price. Correct the invoice, sign off and download the completed case.
5. Compare the result with the [independent Python check](https://github.com/SimplyHarbans/timbre-acceptance/tree/master/case-review). Use **Intake & sign out** and then **Sign out** to end the session and remove the active tab’s trial history. Download any cases you want to keep first.

## Enable local inference

See [the paired evaluation](checks/eval/) for the 11 synthetic inputs, observed results and a repeatable scoring command. The service held all five unsuitable requests with either model. Qwen 1.5B correctly drafted five of six clear requests. The rules in the [browser trial](https://simplyharbans.github.io/desk/#ai) covered six after tuning on these cases. Keep those rules as the default and evaluate the model in parallel on new examples.

With Ollama running on the same machine at `127.0.0.1:11434`, stop the Java process, then run the following in the same Bash session. The model is optional and the service never pulls it automatically. Use the native Java route so both processes share the loopback interface.

```sh
ollama pull qwen2.5:0.5b
TIMBRE_OLLAMA_ENABLED=true TIMBRE_OLLAMA_MODEL=qwen2.5:0.5b java -jar target/intake-1.0.0.jar
```

Try **Six musicians**. The small model is useful for exercising the integration. Its reliability is insufficient for unattended intake. To reproduce the stronger of the two tested models, pull `qwen2.5:1.5b` and set that model name instead.

- [Interpretation](src/main/java/studio/timbre/Interpretation.java) sends one message to Ollama. Spring AI ChatClient requests structured output for rehearsal intent, group size, access and time. The model has no tools to reserve a slot, set a price or invoice a group.
- [DraftService](src/main/java/studio/timbre/DraftService.java) independently finds verbatim evidence in the original text. It checks a single numeric group size from 1 to 8 with a supported noun, one exact 10:00 or 13:00 time and an explicit access phrase. It withholds suggestions on disagreement, unsupported wording and several common ambiguity or cancellation signals. These checks cover a narrow vocabulary. Staff still decide what the message means.
- Missing models, a 25-second read timeout or malformed replies send the case to manual review. A disabled model makes no inference request. Text is never part of the exported brief.
- [IntakeController](src/main/java/studio/timbre/IntakeController.java) associates the latest draft ID with the authenticated staff session. The operator must confirm all fields. The server assigns `spring-ai` only when final values match the grounded proposal. Edits yield `manual`. The file is unsigned and any receiving system must treat its contents as unverified.

```json
{"schema":"timbre.intake.v1","people":6,"stepFree":false,"start":"13:00","source":"spring-ai"}
```

## Verify and decide whether to expand

`mvn clean verify` includes Spring Security form login, session boundary, CSRF, logout, stale draft, provenance and bilingual grounding tests. A controlled HTTP server verifies the actual Spring AI request schema, response conversion and invalid-output fallback. That test exercises the client independently of model quality.

To rerun the [browser journey](checks/staff-flow.cjs), start the JAR with Ollama off. In a second shell with Node.js and the same `TIMBRE_PASSWORD` set, run the following from this directory.

```sh
npm install --no-save --package-lock=false playwright
npx playwright install chromium
node checks/staff-flow.cjs
```

**Pilot boundary.** There is one local staff identity, a 15-minute idle session timeout, and no external studio calendar or payment system. The server protects the intake endpoints and desk files. The simulation in the browser can be edited locally, and its exported history cannot establish who authorised a real charge. Never treat the browser as an access-control boundary. Deployment with real users would need tenant identities, durable server-side decisions, an independent consent channel and controlled integration with the studio’s calendar and billing service.

Start by comparing drafts against staff decisions in parallel. Track missed escalations, field corrections and handling time by language, and tie every closed case to one reservation and the accepted price. A duplicate booking or unapproved charge should stop the pilot.
