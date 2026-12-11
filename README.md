# Copperline Studio · Schedule authorization

[Companion React example](https://github.com/SimplyHarbans/reactjs-) · [More studio projects](https://harbans-grewal.jocundkoi8192.chatgpt.site/#timbre)

A fictional studio lets coordinators propose moves to existing reservations and gives a second person the final say. This example shows how to enforce that rule at the scheduling service, where every write goes through the same checks.

## Run the example

Use JDK 17 or newer and Maven 3.9 or newer. From this repository root:

```sh
mvn clean verify
```

The tests are the executable demonstration. They create fictional bookings and establish authenticated subjects in Spring Security's context with no passwords or web server. Maven may download build dependencies on the first run.

## Follow a move

| Operation | Required authority | Effect |
| --- | --- | --- |
| Propose a move | `ROLE_COORDINATOR` | Records an immutable proposal for a booking revision and destination. |
| Approve and apply | `ROLE_APPROVER` | Applies the exact proposed move if a different subject approves and both the revision and destination are still valid. |

In the fixture, Ridge Meridian occupies the Live Room at 14:00–16:00. A coordinator proposes moving it to 16:00–18:00. The schedule changes only when an eligible approver applies the proposal. If a second proposal claims the same destination first, the later approval fails with the schedule intact. Room availability uses half-open intervals, so adjacent reservations can share a boundary.

`SecuredSchedule` reads the actor and exact authorities from `SecurityContextHolder` for each call. Missing, unauthenticated, anonymous and remember-me identities are rejected, as are identities without a stable subject name. A subject with both authorities still needs a different approver. `Schedule` enforces those rules and holds a single lock across validation and mutation. Successful approval increments the booking revision and consumes the proposal. Tests cover denied calls, stale proposals, overlap checks, replay and competing approvals.

## Scope

The example models moves for one studio, in local studio time, inside one JVM. State disappears on restart. It has no login provider, HTTP endpoint, durable audit log, rejection action or expiry policy for pending proposals. A production integration would need an authentication provider that supplies a canonical, immutable subject ID through `Authentication.getName()`, plus durable transactional storage to preserve the same checks across instances. The React example can be used independently.
