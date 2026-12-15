# Timbre Studio staff workspace

A coordinator reviews the request, offers a room and records the musician’s approval. The server checks availability and the accepted price before reserving the room. When the confirmation goes missing, the desk can recover the original booking without making a second reservation. All records are fictional.

[Run the authenticated service](../../../../../README.md) · [Review the transaction rules](../../../java/studio/timbre/WorkspaceService.java) · [Inspect the API](../../../../../WORKSPACE-API.md)

## What runs where

This page uses the Spring adapter. The authenticated service owns each staff member’s cases, prices, approval history and reservations. The intake console can propose fields using Spring AI. A person reviews the request. A model cannot approve an offer or book a room.

The [public guest demo](https://simplyharbans.github.io/workspace/#/demo) runs separately in browser storage. It has a guided journey, recorded examples and different presentation code. The two versions share the booking rules and case export format. They do not share accounts or live data.

## Recovery and billing

The desk keeps an operation ID before submitting a booking. If the reply disappears, it can look up that ID or repeat the same operation. A revised room offer requires fresh approval.

In the example, a coordinator first offers Birch at NOK 330. A conflict forces a move to Cedar at NOK 540. The musician approves the new price. If both the invoice and register still show NOK 330, the desk holds the case. Filling the price fields does not sign off the work. The coordinator must compare both amounts against the accepted offer.

## Inspect the evidence

- [HTTP and session tests](../../../../../src/test/java/studio/timbre/WorkspaceHttpTest.java) exercise the staff API.
- [Transaction tests](../../../../../src/test/java/studio/timbre/WorkspaceServiceTest.java) cover overlapping reservations and retries.
- [Process restart check](../../../../../checks/restart-proof.py) stops the server after a booking, then checks the recovered record after restart.
- [React and Angular](https://github.com/SimplyHarbans/simplyharbans.github.io/tree/main/studio-workspace) compare a read-only snapshot. They cannot change the booking.
- The [independent Python verifier](https://github.com/SimplyHarbans/timbre-acceptance/tree/master/workspace-review) checks the full closed case against a separate tariff. A pass establishes internal consistency. The coordinator records consent and the application makes no external payment.

The [adapter test](adapter-journey.test.mjs) runs the local guest rules from this directory with `node adapter-journey.test.mjs`. Use the service tests above for authentication, concurrent requests and database persistence.
