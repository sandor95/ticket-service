# P5 validation: documentation and Postman collection

Date: 2026-12-03. Branch: `feature/feat-01-reservation`. Phase plan: [phases.md](../phases.md), P5. Plan sections: 1, 3, 4, 5.

## What changed

| Area | Change |
|---|---|
| AsciiDoc (`docs/documentation/ticket_service_documentation.adoc`) | ticket-api and partner module texts describe hold, pay, confirm and the callers (`x-api-name`, `x-api-key`, `x-transaction-id`); the error table lists every client answer of plan section 3.5 (200, 202, 400, 401, 409, 500, 503) with the meaning of 20999 by status; new tables of the partner codes (90001-90090, 90401) and the internal core-api codes (10107-10109); endpoint table: the partner `/reserve` is replaced by `/hold`, `/confirm`, `/cancel`. New chapter "Jegyfoglalás": request flow, hold and expiry job, reconciler, several instances, operational settings (environment variables and defaults, the `scenario` profile is for the system tests only), alerts and operator actions. |
| Postman (`tools/ticket_service_requests.postman_collection_v2_1.json`) | partner `Reserve seat` removed; `Hold seat`, `Confirm seat`, `Cancel seat` added; partner requests carry `x-api-name` and `x-api-key`; core-api `Payment status`, `Void payment`, `Refund payment` added and `Pay` carries `x-user-token`; collection variables (`partnerApiKey`, `userToken`, `userId`, `cardId`, `eventId`, `seatCode`, transaction ids). The reservation requests of ticket-api and main-api and the new partner requests have example responses taken from the contract files. Two broken requests fixed: ticket-api `Get event` called the partner port, ticket-api `Get events` had no token. |
| scenarios.md | `E3/S1` costs 3000 HUF, as in the seed (D9 of P4). The round reports of the plan validation are records of their simulation and stay unchanged. |

## V5 results

Review of the documentation against the code and the contract files, by grep over the controllers, the error enums, the `application.yml` files and the contract files.

| Check | Result |
|---|---|
| Every documented path exists | passed: partner `EventQueryController` (`/getEvents`, `/getEvent/{id}`) and `SeatHoldController` (`/hold`, `/confirm`, `/cancel`), core-api `PaymentController` (`/pay`, `/pay/{transactionId}`, `/void`, `/refund`), `/token/validate/{userId}`, ticket-api `/partner/event/all`, `/partner/event/{id}`, `/reserve/event/@{eventId}/seat/@{seatCode}`, main-api `/events/all`, `/events/{id}/details`, `/reservation`. |
| Every documented code exists with the documented status | passed: ticket-api `ReservationError` (20001, 20002, 20010, 20011, 20012, 20404, 20999 as 202, 400, 500, 503; passed-through 10050, 10051, 10100-10102, 10110), partner `ReservationError` (90001, 90002, 90010, 90011, 90090) and `ApiKeyFilter` (90401), core-api `PaymentError` (10104, 10105, 10107-10110). |
| Every new answer is documented | passed: each ticket-api `reserve-*.json` and main-api `reservation-*.json` contract file maps to a row of the error table. |
| Every documented setting exists with the documented default | passed: `HOLD_DURATION`, `EXPIRY_JOB_INTERVAL`, `EXPIRY_JOB_INITIAL_DELAY`, `PAYMENT_LOCK_TTL`, `RECONCILER_*`, `CORE_API_*`, `PARTNER_API_*`, `TICKET_API_*` in the services' `application.yml`. |
| Alerts | passed: `ERROR` journal entries of `Reconciler` (alert attempts), `ReconciliationHandler` (`HELD` row with a `REFUNDED` payment) and `ReservationSettlement` (cancel answered 90011, refused refund). |
| AsciiDoc build | `ticket-build docs`: BUILD SUCCESS, no Asciidoctor warning; the cross reference `<<jegyfoglalas>>` resolves. Log: `.build-logs/20261203-221110-docs.log`. |
| Postman collection | valid JSON (schema v2.1), LF line endings; the example bodies are the contract files. Not run against the compose landscape. |

## Open

- References to the partner `/reserve` remain in records that describe an earlier state: ADR-0008, ADR-0009 (context), the upgrade runbook, closed `TODO.md` items. They are not rewritten.
- `TODO.md` T-22: the Postman collection is to be run against the compose landscape.
- Feature DoD (phases.md section 5), not part of P5: the Flyway start against the previous phase's database and the compose smoke of the final flow are not yet recorded.
