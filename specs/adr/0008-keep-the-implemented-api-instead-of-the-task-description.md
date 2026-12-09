# 0008. Keep the implemented API instead of the task description's

- Status: accepted (product owner, 2026-12-02); partner part superseded by [0009](0009-reserve-a-seat-with-hold-pay-confirm.md): `POST /reserve/...` is replaced by `/hold`, `/confirm` and `/cancel`
- Date: 2026-12-02
- Door: one-way (public API of main-api, the partner contract used by ticket-api)

## Context

The task description (`docs/backend-feladat/Jegy szolgáltatás.pdf`) sketches the endpoints of the API module and of the partner, with sample JSON files. The implementation differs from it in paths, parameters, headers, response fields and the timestamp format (TODO T-12, T-13; found in the smoke test of 2026-12-02). Every existing caller (generated clients, contract tests, the Postman collection) uses the implemented interface.

The description is itself inconsistent: the partner's `SeatId` is a `Long`, while every sample seat id is a string such as `"S1"`.

## Decision

The implemented interface stays; the deviation is documented here and in the AsciiDoc documentation. The error codes of the task description are kept as specified.

### main-api (client-facing)

| Task description | Implemented |
|---|---|
| `GET /getEvents` | `GET /events/all?userid={userId}` |
| `GET /getEvent` with `EventId` | `GET /events/{eventId}/details?userid={userId}` |
| `POST /pay` with `EventId`, `SeatId`, `CardId` | `POST /reservation?eventid={eventId}&seatcode={seatCode}&userid={userId}&cardid={cardId}` |
| header `User-Token` | header `x-user-token` |
| answer: `success`, generated `reservationId` | answer: `success`, `errorCode`, `transactionId` (UUID), `eventName`, `seatCode`, `startTime`, `endTime` |

Reasons:

- The user id is explicit, so main-api validates that the token belongs to that user (the token encodes the user id).
- Seat ids are strings in the partner data (`S1` ... `S10`), so the seat is addressed by its code.
- The transaction id ties together the payment in core-api and the reservation in ticket-api; the partner's reservation id is an internal detail of the partner.

### partner (called by ticket-api only)

| Task description | Implemented |
|---|---|
| `GET /getEvent` with `EventId` | `GET /getEvent/{eventId}` |
| `POST /reserve` with `EventId`, `SeatId` | `POST /reserve/event/{eventId}/seat/{seatCode}` |
| `startTimeStamp`, `endTimeStamp` as strings in seconds | numbers in milliseconds since the epoch |
| no authentication specified | headers `x-api-name`, `x-api-key` (see the AsciiDoc documentation) |

`GET /getEvents` and the `data` / `success` envelope follow the description.

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| **Keep and document** (chosen) | no change for any caller; no migration | differs from the letter of the task description |
| Align with the task description | matches the description word for word | breaks every caller, the generated clients and about 20 contract files; the partner part cannot be matched exactly (`SeatId: Long` versus `"S1"`) |
| Offer both interfaces for a transition | callers migrate at their own pace | two contracts to maintain and test |

## Consequences

- The AsciiDoc documentation lists the implemented endpoints next to the task description's.
- A later alignment needs a new ADR that supersedes this one, with versioned paths or a transition period.

## Verification

- The contract tests under `app/*/src/test/resources/contract/` pin the implemented interface.
- The Postman collection `tools/ticket_service_requests.postman_collection_v2_1.json` uses the same paths.
