# FEAT-01 validation scenarios

Each scenario starts from the initial state below unless it says otherwise. Times are relative to `T0`. "Request" means a client call `POST /reservation` through main-api with ticket-api as `TICKET-API`; main-api passes ticket-api's answer through unchanged. Simulate strictly by [plan.md](plan.md), including its simulation conventions (section 7), from the scenario's first event until 60 minutes after it.

## Initial state

- partner: event `E2` starts at `T0 + 7 days`; event `E3` starts at `T0 + 14 days`; event `E4` starts at `T0 + 20 min`; event `E1` started at `T0 - 30 days`. Seats `S1` and `S2` of `E2`, seat `S1` of `E3` and seat `S1` of `E4` are `FREE`; price 2000 HUF, except `E3/S1`: 3000 HUF (the seed price). No history rows. Configured callers: `TICKET-API`, `OTHER-RESELLER`.
- core-api: user 2000 owns card `C0002` with balance 2000 HUF; user 1000 owns card `C0001` with balance 1000 HUF; user 3000 owns card `C0003` with balance 3000 HUF. All cards expire at `T0 + 3 years`. All tokens are valid while `NOW() < T0 + 90 min`. No `PAYMENT` rows.
- ticket-api: no `RESERVATION`, `RESERVATION_HISTORY` or `RESERVATION_LOCK` rows.
- core-api: no `PAYMENT_LOCK` rows; `PAYMENT_LOCK_TTL` is 60 s.
- Every service runs one instance unless the scenario names several (pods `A` and `B`); the instances of a service share its database and its job lock.
- All services are reachable unless the scenario says otherwise. An outage "for ticket-api" means ticket-api's calls fail; the service itself, its jobs and its other callers keep working.

## Scenarios

| ID | Name | Timeline |
|---|---|---|
| S1 | Happy path | `T0`: user 2000 requests `E2/S1` with card `C0002`. |
| S2 | Insufficient funds | `T0`: user 1000 requests `E2/S1` with card `C0001` (balance 1000 < 2000). |
| S3 | Card of another user | `T0`: user 2000 requests `E2/S1` with card `C0003`. |
| S4 | Seat already sold | Before `T0`, `OTHER-RESELLER` sold `E2/S1` (partner: `SOLD_TX_ID = tx-old`, `RESERVATION_ID = 900`, one `CONFIRM` history row). `T0`: user 3000 requests `E2/S1` with `C0003`. |
| S5 | Two buyers, same seat, same moment | `T0`: user 2000 (card `C0002`) and user 3000 (card `C0003`) request `E2/S1`; both pre-checks pass; user 3000's `PENDING` insert comes 5 ms after user 2000's has committed. |
| S6 | Payment answer lost, payment done | `T0`: user 2000 requests `E2/S1` with `C0002`. core-api debits and stores `PAID`, but its answer to ticket-api times out. |
| S7 | Payment request lost, arrives late | `T0`: user 2000 requests `E2/S1` with `C0002`. The `/pay` request is lost on the way to core-api; ticket-api's call fails after the 30 s read timeout. At `T0 + 6 min` the delayed original `/pay` request reaches core-api. |
| S8 | ticket-api crash after hold | `T0`: user 2000 requests `E2/S1` with `C0002`. The hold succeeds and the row is `HELD`; ticket-api crashes before calling `/pay` and restarts at `T0 + 1 min`. |
| S9 | ticket-api crash after payment | `T0`: user 2000 requests `E2/S1` with `C0002`. core-api answers success, but ticket-api crashes before writing `PAID`; it restarts at `T0 + 1 min`. |
| S10 | Partner down at confirm, seat resold | `T0`: user 2000 requests `E2/S1` with `C0002`; hold and payment succeed; the partner is unreachable for ticket-api from the confirm call (at `T0`) to `T0 + 40 min`. At `T0 + 35 min` `OTHER-RESELLER` holds and confirms `E2/S1` with its own transaction `tx-other` directly at the partner. |
| S11 | Partner down at confirm, seat still free | As S10, but nobody else buys `S1`. |
| S12 | Payment rejected, partner down at cancel | `T0`: user 1000 requests `E2/S1` with `C0001` (insufficient funds). The partner is unreachable for ticket-api from the cancel call (at `T0`) to `T0 + 45 min`. |
| S13 | Double click | `T0`: user 2000 sends a request for `E2/S1` with `C0002`; its `/pay` call takes 2 s. At `T0 + 50 ms` (while the first waits for `/pay`) the same user sends the same request again. |
| S14 | Hold answer lost | `T0`: user 2000 requests `E2/S1` with `C0002`. The partner stores the hold, but its answer to ticket-api times out. |
| S15 | Token expires during the purchase | `T0 + 89 min 59 s`: user 2000 requests `E2/S1` with `C0002`; the token check, the pre-check and the hold take 1 s together, so the `/pay` call runs at `T0 + 90 min` with an expired token and answers 401 10051. |
| S16 | Event already started | `T0`: user 2000 requests `E1/S1` with `C0002`. |
| S17 | Refund fails at first | As S10, but core-api is unreachable for ticket-api from `T0 + 40 min` to `T0 + 50 min` (so the first refund call fails). |
| S18 | Expiry job and confirm at the same moment | A concurrency check that starts from a given state, not from `T0`. State at `T0 + 30 min`: ticket-api row of user 2000 for `E2/S1` is `PAID` (transaction `tx-2000`, price 2000 debited from `C0002`, `UPDATED_AT = T0 + 26 min`, `ATTEMPTS = 6`); partner `S1` is held by `tx-2000` with `HOLD_EXPIRES_AT = T0 + 30 min`; all services are reachable. At `T0 + 30 min` the reconciler's confirm for `tx-2000` and the partner expiry job reach the `S1` row at the same moment. Simulate both orders: confirm locks first; expiry job locks first. Then continue by the plan until the row settles. |
| S19 | Seat sold between pre-check and hold | `T0`: user 3000 requests `E2/S1` with `C0003`. After ticket-api's pre-check and before its hold, `OTHER-RESELLER` holds and confirms `E2/S1` with `tx-other`. |
| S20 | Client repeats after a pending answer | As S6. At `T0 + 2 min` and again at `T0 + 10 min` user 2000 repeats the same request (`E2/S1`, `C0002`). |
| S21 | Client repeats while the earlier attempt is released | As S14. At `T0 + 1 min` and again at `T0 + 6 min` user 2000 repeats the same request (`E2/S1`, `C0002`). |
| S22 | Two purchases with one card at once | `T0`: user 3000 requests `E2/S1` with `C0003` (pod `A` of ticket-api); its `/pay` call takes 2 s. At `T0 + 1 s` the same user requests `E3/S1` with `C0003` (pod `B` of ticket-api). The user's balance is 3000 HUF. |
| S23 | core-api instance dies during a payment | `T0`: user 3000 requests `E2/S1` with `C0003`. core-api takes the payment lock, then its instance dies before the payment transaction commits (the debit rolls back); the `/pay` call of ticket-api times out. A second core-api instance keeps serving. At `T0 + 40 s` user 3000 requests `E3/S1` with `C0003`; at `T0 + 2 min` the user repeats that `E3/S1` request. |
| S24 | Reconciler round on two pods | As S6, with two ticket-api pods `A` and `B`. At every full minute both pods start the reconciler at the same moment; pod `A` takes the job lock first at `T0 + 4 min`, pod `B` at `T0 + 8 min`. |
| S25 | Expiry job on two pods, the lock holder dies | As S11, with two partner pods `A` and `B`. At `T0 + 30 min` pod `A` takes the expiry job lock and dies before clearing anything; pod `B` keeps running. |
| S26 | Event starts while the partner is down | `T0`: user 2000 requests `E4/S1` with `C0002`; hold and payment succeed; the partner is unreachable for ticket-api from the confirm call (at `T0`) to `T0 + 40 min`. `E4` starts at `T0 + 20 min`. |
| S27 | Another reseller uses the same transaction id | `T0`: user 2000 requests `E2/S1` with `C0002`; the `/pay` call takes 5 s. At `T0 + 1 s` (after the hold) `OTHER-RESELLER` sends `POST /cancel` and then `POST /confirm` for `E2/S1` with `x-transaction-id` equal to ticket-api's transaction id of this purchase. |
| S28 | Refund and payment of the same card at the same moment | As S10, but for user 3000 with card `C0003` (balance 3000 HUF, 1000 HUF after the payment). At `T0 + 40 min`, at the moment of the reconciler's refund, the same user's request for `E3/S1` with `C0003` reaches core-api's `/pay`. Check both orders: refund first; payment first. |
| S29 | Inconsistent data at cancel | A check of an abnormal state, starting at `T0`: ticket-api row of user 1000 for `E2/S1` is `CANCELLING` (transaction `tx-1000`, reason `payment rejected 10101`, `UPDATED_AT = T0 - 5 min`); core-api has `PAYMENT` `REJECTED` for `tx-1000`; but partner `S1` is `SOLD` to (`TICKET-API`, `tx-1000`) because of a manual database change. Simulate until `T0 + 15 min`. |
