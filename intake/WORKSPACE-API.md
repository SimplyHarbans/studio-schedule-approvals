# Durable rehearsal workspace

All endpoints below require the staff session. POST requests carry the `X-CSRF-TOKEN` header from `GET /api/session`. Each staff identity owns a separate synthetic studio. The server supplies identity, room prices, quote IDs, booking IDs and audit entries. Send amounts as integers in minor units. For NOK 540.00, send `54000`. Approval means the coordinator records a musician's decision. It does not claim a customer signed in.

## HTTP contract

`GET /api/session` returns the existing `{staff,csrf,modelEnabled}`.

`GET /api/workspace` returns `{cases:[Case],metrics:{total,active,awaitingApproval,booked,onHold,closed,approvedOre},rooms:[Room],mode:"server",currency:"NOK"}`.

`GET /api/workspace/cases` returns the same workspace object.

`POST /api/workspace/cases` accepts `{title,musician,message,date,start,durationMinutes,people,stepFree,reviewed:true,draftId?:string,requestId?:UUID}` and returns a `Case`. Use a stable requestId for retries. Allowed durationMinutes values are 60,90,120,180. Start uses HH:mm on a half-hour boundary from 08:00, finishing by 23:00. Dates use YYYY-MM-DD. People is 1–8. All requests must be manually reviewed. Optional draftId binds to the latest `/api/draft` in that session and for that authenticated identity. The source is `spring-ai` only when both the original message and its reviewed values still match the grounded proposal. Otherwise source is `manual`.

`GET /api/workspace/cases/{id}` returns a `Case` including current room eligibility and availability.

`POST /api/workspace/cases/{id}/actions` accepts `{revision,type,...fields}` and returns a `Case`.

| type | Additional fields | Behavior |
| --- | --- | --- |
| quote | roomId | New server-priced proposal. Replaces any earlier approval. |
| approve | quoteId,acceptedBy | Records who the coordinator says accepted this exact proposal. |
| book | quoteId,operationId (UUID),loseReply? (boolean) | Atomically commits reservation and audit. Stable operationId makes retries safe. loseReply causes a deliberate HTTP 503 after the successful commit. GET or retry recovers the same booking. |
| reconcile | registerOre,invoiceOre | Compare two external synthetic records with the accepted quote. Does not change the booking price. |
| correct | none | BILLING_HOLD only. Apply the approved price to both synthetic records after a comparison has exposed a mismatch. Before a comparison, a UI shortcut may fill draft inputs but must not call this action. |
| close | none | Only allowed after both records match the approved price. |
| cancel | reason | Cancel an unbooked request. Booked cases cannot be silently cancelled. |
| simulate-conflict | none | Take the quoted slot with a competing synthetic band. Invalidates approval and returns to REQUESTED. Select another available room and approve again. |

The client must retain an operationId before sending `book`. A retry using the same operationId and quoteId returns the existing booking, even if the submitted revision is stale. Reusing an operationId for a different quote or case returns 409. Other stale revisions return 409. On a 409 reload the case. On an interrupted booking response GET the same case or retry the same operation.

`GET /api/workspace/cases/{id}/export` returns the full case as JSON with a download header. No browser state is accepted as authoritative.

Errors use `{code,message}` with 400 for invalid input, 404 for missing or other-owner case, 409 for stale/conflicting action, and 503 for the deliberately lost booking reply. Spring Security supplies 401/403 for session/CSRF failures.

## Case response

```json
{
  "id":"UUID","revision":1,"status":"REQUESTED","title":"Evening rehearsal",
  "musician":"Northbound","message":"We are four musicians...","date":"2026-12-18",
  "start":"10:00","durationMinutes":120,"people":4,"stepFree":true,"source":"manual",
  "createdAt":"ISO instant","updatedAt":"ISO instant","quote":null,"approval":null,
  "booking":null,"billing":null,"events":[],"rooms":[]
}
```

Statuses are `REQUESTED`, `QUOTED`, `APPROVED`, `BOOKED`, `BILLING_HOLD`, `READY`, `CLOSED`, `CANCELLED`.

Room fields are `{id,name,capacity,stepFree,hourlyOre,amountOre,available,eligible}`. Catalog IDs are `alder`, `birch`, `cedar`. Alder has 3 places and stairs at NOK 120/hour. Birch has 6 places and step-free access at NOK 165/hour. Cedar has 8 places and step-free access at NOK 270/hour. For a two-hour rehearsal the Birch and Cedar totals are NOK 330 and NOK 540.

Quote fields are `{id,roomId,roomName,amountOre,date,start,durationMinutes,createdAt}`.

Approval fields are `{quoteId,recordedBy,acceptedBy,at}`.

Booking fields are `{id,operationId,quoteId,roomId,roomName,date,start,durationMinutes,amountOre,at}`.

Billing fields are `{invoiceId,registerOre,invoiceOre,approvedOre,deltaOre,decision}`. Decision is `unreviewed`, `hold` or `matched`. A new booking has both external values null until review. deltaOre is `invoiceOre - approvedOre`, or null when unreviewed. Booking references use `B-` plus eight uppercase hex digits, with SQL uniqueness enforced. Invoice references use `I-` and the same suffix.

A repeated booking response includes `replayed:true`. The initial response and ordinary reads use `replayed:false`. A retry with `loseReply:true` still returns the original booking successfully.

Event fields are `{id,at,actor,type,detail}`. Identity and time are server-derived.

Request bodies reject unknown properties. There is no action to set an accepted price, owner, booking ID, decision history or status. Clear error copy is part of the API contract.
