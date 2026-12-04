# FEAT-01 merge review: Java and configuration

Date: 2026-12-04. Diff: `master...feature/feat-01-reservation` at `c23531a`. Scope: production Java, configuration, migrations, build files and test code of every module. Read-only: nothing was built or run for this review; the green runs are those recorded in [dod.md](dod.md).

Yardstick: the knowledge base rules (agent behavior, Java code, architecture, resource files, Maven, tests), the project conventions of `CLAUDE.md`, and the plan ([plan.md](../plan.md) 7.8). Rule IDs are the knowledge base IDs.

Severity: **blocker** (must not merge), **major** (fix before merge or record an explicit decision), **minor** (follow-up in `TODO.md`), **nit**. *Verified* means the code was read again after the reviewer pass; *reported* means one reviewer read it and nobody re-checked it.

## Verdict

No blocker. Merge after the five items of [Fix before merge](#fix-before-merge); everything else can follow as `TODO.md` items.

| # | Item | Why before merge | Size |
|---|---|---|---|
| 1 | [R1](#r1--osiv-is-on-in-every-jpa-service) `spring.jpa.open-in-view: false` in four services | a knowledge base MUST; under a slow partner the pool runs dry | 4 lines + one IT |
| 2 | [R2](#r2--a-parallel-pay-with-the-same-transaction-id-can-answer-10110-for-a-debited-payment) re-read the stored payment on a refused lock | a client can be told "nothing debited" for a debited payment | ~8 lines + unit test |
| 3 | [R3](#r3--usable-admin-credentials-as-defaults-in-the-base-configuration) no usable `FLYWAY_*` defaults in `application.yml` | a knowledge base MUST; admin of all four schemas | 4 files + local profiles + `Landscape` |
| 4 | [R4](#r4--partner-rollout-window-can-sell-a-seat-twice) partner release rule or legacy-tolerant `isSold()` | double sale during a rolling update | decision + 1 line or doc |
| 5 | [R5](#r5--configuration-through-value-without-validation) at least `batch-size >= 1` checked at startup | `batch-size: 0` stops hold expiry cluster-wide | small; the full record is a follow-up |

## Fix before merge

### R1 – OSIV is on in every JPA service

- **Severity:** major. **Status:** verified (no `open-in-view` in any `application*.yml`; the partner logged the OSIV warning in the compose smoke).
- **Where:** `app/{core-api,partner,ticket-api,journal-api}/src/main/resources/application.yml`.
- **Rule:** BAS-RUNTIME-002 (MUST `spring.jpa.open-in-view=false` for JPA services); intent of I7; multi-pod NFR.
- **Opinion:** I7 is formally kept (no transaction spans a remote call), but with OSIV the request-scoped `EntityManager` keeps the connection it got for the purchase-lock insert until the HTTP request ends. A ticket-api purchase can run 4 × 40 s = 160 s of remote calls; ten such requests on one pod empty the default Hikari pool (10). The 11th waits 30 s, fails with `CannotCreateTransactionException` (500), and main-api turns it into 202 20999 without a `transactionId` although nothing was stored. The reconciler of that pod starves too. The connection hold is inferred from the framework defaults, not measured.
- **Fix:**

```yaml
spring:
  jpa:
    open-in-view: false
```

  Then remove the workaround comment on `Reservation.java:56-57` (`updatable = false` exists because OSIV keeps the entity managed between transactions) or confirm it is still needed. Proof: an IT with N parallel purchases against a slow WireMock partner that asserts Hikari's active connections stay at most 1 per request phase.

### R2 – a parallel `/pay` with the same transaction id can answer 10110 for a debited payment

- **Severity:** major. **Status:** verified.
- **Where:** [PaymentLockServiceImpl.java:57-67](../../../app/core-api/src/main/java/hu/otp/ticket/service/core/api/payment/PaymentLockServiceImpl.java#L57-L67) together with [PaymentServiceImpl.java:27-45](../../../app/core-api/src/main/java/hu/otp/ticket/service/core/api/payment/PaymentServiceImpl.java#L27-L45).
- **Rule:** plan 3.2 (a stored PAYMENT row answers its stored outcome), plan 3.3 and I9; ARCH-MSG-003 (idempotency).
- **Opinion:** requests A and B carry transaction id T and both read "no row". A takes the lock; B's insert hits the unique key and lands in `refused()`, which only asks `isActive(T)`. If A commits PAID and unlocks in between, B answers 409 10110 (`CARD_PAYMENT_IN_PROGRESS`), which plan 3.3 classifies as a definite "nothing debited". ticket-api sends one `/pay` per transaction id today, so it is not reachable from the current caller; any retrying caller reaches it. **Decision (2026-12-04):** checked as not reachable in normal operation (random transaction id per purchase, one `/pay` per id, no retry, the reconciler never calls `/pay`), so not fixed before merge; tracked as `TODO.md` T-26.
- **Fix:**

```java
String lockOwner;
try {
    lockOwner = lockService.lock(transactionId, request.cardId(), request.userId());
} catch (PaymentException refused) {
    Optional<Payment> storedMeanwhile = paymentRepository.findByPaymentTransactionId(transactionId);
    if (storedMeanwhile.isPresent()) {
        return outcome(storedMeanwhile.get());
    }
    throw refused;
}
```

  Unit test: the lock refuses, the repository returns no row first and a PAID row second; the answer is the PAID payment.

### R3 – usable admin credentials as defaults in the base configuration

- **Severity:** major. **Status:** verified.
- **Where:** `application.yml` of core-api (line 23-24), partner (13-14), ticket-api (23-24), journal-api (11-12): `${FLYWAY_USER:DB_ADMIN}`, `${FLYWAY_PASSWORD:DB_ADMIN_123}`.
- **Rule:** RES-CONFIG-002 (credentials MUST NOT have usable defaults), RES-CONFIG-003, JAVA-CONFIG-001.
- **Opinion:** the password authenticates on every database built from `tools/database/init.sql`, and that user has all privileges on all four schemas. A deployment that forgets the variables does not fail; it runs DDL as the shared admin (blast radius: every schema). The system tests depend on this default silently: [Landscape.java:136-139](../../../app/system-test/src/test/java/hu/otp/ticket/service/system/Landscape.java#L136-L139) passes only `DATABASE_*`.
- **Fix:**

```yaml
# application.yml
spring:
  flyway:
    user: ${FLYWAY_USER}
    password: ${FLYWAY_PASSWORD}

# application-local.yml (new for ticket-api and journal-api)
spring:
  flyway:
    user: ${FLYWAY_USER:DB_ADMIN}
    password: ${FLYWAY_PASSWORD:DB_ADMIN_123}
```

  `Landscape` and the IT configuration pass `FLYWAY_USER` and `FLYWAY_PASSWORD` explicitly; the compose and README instructions name the `local` profile for every service. The older `DATABASE_PASSWORD` and `MQ_PASSWORD` defaults follow the same pattern (pre-existing, same fix, can be a follow-up).

### R4 – partner rollout window can sell a seat twice

- **Severity:** major (one-way door: a rollout). **Status:** verified.
- **Where:** [V2__ticket_hold_sale_history_and_shedlock.sql:1,12-16](../../../app/partner/src/main/resources/db/migration/V2__ticket_hold_sale_history_and_shedlock.sql), [Ticket.java:56-62](../../../app/partner/src/main/java/hu/otp/partner/common/model/Ticket.java#L56-L62).
- **Rule:** I1; ADR-0010 ("compatible with the previous application version"); DECISION-004.
- **Opinion:** V2 backfills `SOLD_TX_ID` once. The V2 comment says `/reserve` "keeps working until it is removed in a later version", but the same branch removes it, so the expand and contract steps ship in one release. During a rolling partner update an old pod still serves `/reserve` and sets only `RESERVATION_ID`. Such a seat has `SOLD_TX_ID` null, so `isSold()` is false; the new pre-check no longer rejects on `reserved`, `/hold` succeeds and `/confirm` sells it again (two buyers, I1 broken). ticket-api has a deployment rule (impl-P3a D3); the partner has none.
- **Fix (pick one, then fix the V2 comment in a new migration or in `knowledge/`; V2 itself is applied and stays):**
  - Release rule: stop every `/reserve` caller (the old ticket-api) before the partner rollout; write it into the AsciiDoc release order ([R14](#minor)) and `knowledge/`.
  - Or tolerate legacy writes in code (`isHeld()` and `isSoldTo()` keep using `soldTxId`; a hold of such a seat answers 90010):

```java
public boolean isSold() {
    return soldTxId != null || reservationId != null;
}
```

  - Or a V3 backfill run after no old pod is left:

```sql
UPDATE TICKET SET SOLD_CALLER = 'TICKET-API', SOLD_TX_ID = CONCAT('legacy-', RESERVATION_ID)
WHERE RESERVATION_ID IS NOT NULL AND SOLD_TX_ID IS NULL;
```

  My recommendation: the code change (it also fixes [B10](#nit) `EventConverter`) plus the release rule.

### R5 – configuration through `@Value` without validation

- **Severity:** major (the batch-size part), minor (the rest). **Status:** verified for the partner loop.
- **Where:**
  - partner [HoldExpiryJob.java:19,30-36](../../../app/partner/src/main/java/hu/otp/partner/hold/HoldExpiryJob.java#L30-L36), `SeatHoldService.java:50`, partner `SchedulerConfiguration.java:13-15`;
  - ticket-api [Reconciler.java:43-46](../../../app/ticket-api/src/main/java/hu/otp/ticket/service/ticket/api/reconciler/Reconciler.java#L43-L46), `ReconcilerJob.java:17-19`, ticket-api `SchedulerConfiguration.java:15`;
  - core-api `PaymentLockServiceImpl.java:32,38`, `PaymentProcessor.java:37-39`;
  - clients `CoreApiClientConfiguration.java:69-71`, `TicketApiClientConfiguration.java:22-24`.
- **Rule:** JAVA-CONFIG-001 (one validated `@ConfigurationProperties` owner per key group; cross-field rules fail startup), RES-CONFIG-002, ARCH-SCHED-001.
- **Opinion:** defaults are written two or three times (YAML, `@Value`, annotation placeholder), so a renamed key silently falls back. The safety of I10 and I12 rests on cross-field rules that nothing checks: `min-age > 4 × (connect + read)`, `round-budget + 4 × (connect + read) < lock-at-most-for`, `lock-at-least-for < interval`, `lock TTL > processing timeout`. Concrete failures:
  - partner `batch-size: 0`: `LIMIT 0` returns 0, `cleared == batchSize` stays true, the `do/while` never ends; after `lockAtMostFor` the next pod takes the lock and hangs too, so holds never expire.
  - core-api `PAYMENT_LOCK_TTL=500ms`: `ttl.toSeconds()` is 0, the lock is born expired.
  - an operator raises `CORE_API_READ_TIMEOUT` to 60 s (documented as an independent knob): startup succeeds, I12 silently stops holding.
- **Fix before merge (minimum):** fail startup on `batchSize < 1` in partner and ticket-api. **Follow-up:** one record per group, for example:

```java
@Validated
@ConfigurationProperties("reconciler")
public record ReconcilerProperties(@DefaultValue("PT60S") Duration interval,
                                   @DefaultValue("PT3M") Duration minAge,
                                   @DefaultValue("50") @Positive int batchSize,
                                   @DefaultValue("PT7M") Duration roundBudget,
                                   @DefaultValue("20") @Positive int alertAttempts,
                                   @DefaultValue("PT10M") Duration lockAtMostFor,
                                   @DefaultValue("PT30S") Duration lockAtLeastFor) {

    public ReconcilerProperties {
        if (lockAtLeastFor.compareTo(interval) >= 0) {
            throw new IllegalArgumentException("reconciler.lock-at-least-for must be shorter than reconciler.interval");
        }
    }
}
```

  The rules that need the client timeouts (`min-age`, `round-budget + 4 × call < lock-at-most-for`) go into a small startup check bean that reads both records. The `@SchedulerLock` placeholders stay but lose their own defaults. The same pattern for `partner.expiry-job`, `partner.hold-duration` (positive, whole seconds), `core-api.payment` (`lockTtl >= 1s`, `lockTtl > processingTimeout`) and the two client libraries.

## Major, can follow (record the decision)

| ID | Class / file:line | Rule | Opinion | Recommended fix | Status |
|---|---|---|---|---|---|
| R6 | ticket-api `Reconciler.java:59-73`, `ReconcilerJob.java:18-19`, `application.yml:55-57`; `ExternalJournalService.java:26` | ARCH-SCHED-001, plan 1 | a round can outlive `lockAtMostFor` (10 min): the plan counts only REST calls. Each journal send is a synchronous `convertAndSend`, and no service sets `spring.rabbitmq.connection-timeout` (amqp default 60 s); one row writes up to 4 entries; the JDBC URL has no `socketTimeout`. Black-holed broker: last row at 6:59 + 160 s REST + 4 × 60 s journal → about 13:40; a second pod starts at 10:00 and I12 breaks (rows stay safe through the version check) | bound the waits (`spring.rabbitmq.connection-timeout: 5s`, `socketTimeout` in the JDBC URL); better, lock per row: `LockExtender.extendActiveLock(rowLockAtMostFor, Duration.ZERO)` before each row, `lockAtMostFor` = one row's worst case | verified (no `connection-timeout`, no `socketTimeout` in any yml); the 60 s is from amqp defaults |
| R7 | core-api `PaymentController.java:97-127` | SEC-REST-001 intent, COMM-005 (missing NFR) | `GET /pay/{tx}`, `POST /pay/{tx}/void`, `POST /pay/{tx}/refund` have no caller authentication. The transaction id is returned to the end client and is the payment id, so a client that can reach core-api can refund a confirmed purchase and keep the seat | caller authentication (`x-api-name`/`x-api-key` as at the partner, or mTLS); at minimum ingress restricted to ticket-api with a NetworkPolicy, recorded in an ADR (contract change, one-way door) | reported; depends on the deployment network |
| R8 | system-test [InstanceSystemIT.java:74-96](../../../app/system-test/src/test/java/hu/otp/ticket/service/system/InstanceSystemIT.java#L74-L96) (S23) | TEST-SETUP, TEST-TIME | `second` is sent only after `first.join()` (≈ L + 1.5 s). `PAYMENT_LOCK.EXPIRES_AT` is a second-precision `TIMESTAMP` written as `NOW() + INTERVAL 3 SECOND`, so the lock lives 2.0–3.0 s; `second` passes a cold core-b and can arrive after expiry → 200 instead of 409 10110. Flaky under load | warm up core-b, send `second` before joining `first` (other event, so no purchase-lock conflict) — code below | verified |
| R9 | system-test `InstanceSystemIT.java:54-72` (S22) | TEST-TIME | `first` must answer within ticket-a's 1.5 s read timeout while the `CardPause` is held until `second` finished its whole cold request on the just-started ticket-b → `first` becomes 202, `assertSuccess` fails | warm up ticket-b with a request that stores nothing (event 1 → 400 20011); release the pause when the 10110 rejection is stored, not after the full answer | reported |
| R10 | system-test `InstanceSystemIT.java:98-111` (S24) | TEST-ASSERT; I12 | nothing proves pod B's reconciler ran or competed; the test also passes with B's scheduler off, and mostly without ShedLock | collect `SHEDLOCK.LOCKED_BY` of `ticket-api-reconciler` while waiting and assert both pods held it; exclusivity stays with `ReconcilerTwoInstancesIT` | reported |
| R11 | system-test `RequestFlowSystemIT.java:356-372` (line 360, S19) | TEST-SETUP (fixed sleep as synchronization) | `Waits.pause(Timing.SLOW.dividedBy(2))` assumes getEvent reaches the proxy within 400 ms after 4 hops | `Waits.until("the pre-check reached the partner", Duration.ofSeconds(5), () -> Landscape.PARTNER_FAULTS.count("GET", "/getEvent/.*") == 1);` | reported |

R8 fix:

```java
@Test
void s23CoreApiDyingDuringPaymentShouldBlockTheCardOnlyUntilTheLockExpires() {
    Landscape.CORE_B.start();
    CompletableFuture<Answer> first;
    try (CardPause runningPayment = new CardPause("C0003")) {
        first = Timeline.meanwhile(() -> api.reserveAt(Landscape.TICKET_A, User.U3000, Data.E2));
        awaitPaymentLock("C0003");
        Landscape.kill(Landscape.CORE_A);
    }
    Landscape.CORE_FAULTS.forwardTo(Landscape.CORE_B);
    Answer second = api.reserveAt(Landscape.TICKET_A, User.U3000, Data.E3).assertError(409, 10110);
    String transactionId = first.join().assertPending().transactionId();
    // unchanged from here
}
```

  This removes the 1.5 s wait for `first`'s read timeout from the window. If it still flakes, warm up core-b's payment path directly (a `/pay` of an unknown card against core-b) before the `CardPause`.

## Minor

| ID | Class / file:line | Rule | Opinion | Recommended fix | Status |
|---|---|---|---|---|---|
| R12 | ticket-api `PaymentGateway.java:20`, `SeatGateway.java:18`, `PartnerGateway.java:18`, `ReservationSettlement.java:26`, `ReservationServiceImpl.java:38`, `Reconciler.java:19`; `CoreApiClient.java:15` | ARCH-TX-001, I7 | `NOT_SUPPORTED` suspends an outer transaction, which keeps its connection and row locks during a 40 s call; a future `@Transactional` caller breaks I7 silently | `@Transactional(propagation = Propagation.NEVER)` on the classes that call remotely, plus one test that calls inside a transaction and expects `IllegalTransactionStateException` | reported |
| R13 | ticket-api `ReservationController.java:84,104-114`, `ReservationSettlement.java:83-89`, `CommonServiceImpl.java:72-82`, `application.yml:8-14` | BAS-RUNTIME-002 (timeouts for every dependency), RES-CONFIG-006 | journal sends block the request path up to the AMQP connection timeout; plan 1 sizes main-api's 300 s and `RECONCILER_MIN_AGE` from REST calls only. Broker down + longest path → the reconciler deletes the lock of a running request, main-api answers 202 for a decided 400 | same timeouts as R6; add the journal time to plan 1, or send after the answer is decided (async or outbox) | reported |
| R14 | `docs/documentation/ticket_service_documentation.adoc` (settings table, ~182-200); journal-api `QueueListener.java:25` | DECISION-004, COMM-004 | the release order (journal-api gets `RECONCILIATION` first; ticket-api V2 with no old pod; R4 for partner) is only in the plan change log; an old journal-api drops the new enum silently; `FLYWAY_USER`/`FLYWAY_PASSWORD` are not in the settings table | a "Release order" section and the `FLYWAY_*` rows in the AsciiDoc | reported |
| R15 | ticket-api `ReservationError.java:27`, `PartnerErrorMapper.java:34-35`, `ReservationServiceImpl.java:68-69`; main-api `ReservationController.java:71-75` | plan 3.5, JAVA-ERROR-003 | a partner 401 in the pre-check answers 500 20999 (nothing stored, so a definite failure); main-api passes it through as 500. A 401 at the hold step gives 503 20404. The 500 is fixed by the master contract `reserve-partner-unauthorized.json` | map it to 503 20404 (T-17's own done criterion) after product owner approval of the contract change, or record the 500 in the plan; add to T-17 | reported |
| R16 | ticket-api `ReservationServiceImpl.java:65-66,84`, `PartnerGateway.java:31-36` | plan step 1 | a partner 200 `{success:false}` becomes 400 20001 "unknown event"; the debug log says "query was successful" | `PartnerGateway` raises `PARTNER_NOT_AVAILABLE` when `success` is not true; add to T-17 | reported |
| R17 | ticket-api `ReservationExceptionHandler.java:27-28`, `ReservationServiceImpl.java:131-173` | JAVA-ERROR-001, JAVA-LOG-001 | 202, 400, 409 and 503 are decided outcomes but each logs WARN with a stack trace and the `WebRequest` description (client IP, session, user). A partner outage floods the log | minimal: `log.info("Reservation answered [{}] {} {}", ex.getTransactionId(), ex.getReservationError().status.value(), ex.getReservationError().errorCode);` structural: a typed `PurchaseAnswer` result instead of exceptions | reported |
| R18 | ticket-api `ReservationServiceImpl.java:61-96`, `ReservationDTO.java` | JAVA-NAME-003, immutability | `checkSeatAvailable` fills price and event data into the mutable DTO, and `reserve` silently depends on it; without the check `/pay` goes with amount null → 10104 → CANCELLING, client 400 20999 | `SeatOffer preCheck(PurchaseRequest)` and `Reservation reserve(PurchaseRequest, SeatOffer)` with records | reported |
| R19 | ticket-api `V2__reservation_status_history_and_lock_owner.sql:8-10,22-26`; `ReservationServiceImpl.java:178,194-195` | RES-SQL-001 | `EVENT_START`, `EVENT_END`, `HOLD_EXPIRES_AT` are `TIMESTAMP(0)`: a repeated 200 can show a different `startTime` than the first (ms rounded), and an event after 2038-01-19 fails the PENDING insert → 409 20012 forever | V4 to `DATETIME(3)` (UTC by convention) before production data exists; V2 stays | reported |
| R20 | ticket-api `Reconciler.java:64-70` | ARCH-SCHED-001, DECISION-005 | the loop ignores interrupts; a SIGTERM during a busy round ends in SIGKILL, `finally` never unlocks, every rolling update can pause the reconciler for 10 min (ADR-0011 counts it only for a dead pod) | `if (Thread.currentThread().isInterrupted()) { break; }` in the loop; `spring.task.scheduling.shutdown.await-termination: true` with a period below the grace period; R6's per-row lock caps the rest | reported, inference |
| R21 | ticket-api `Reconciler.java:87-90` | JAVA-ERROR-001 | `catch (RuntimeException)` treats a database outage as a bad row: each row waits 30 s for Hikari and logs a stack trace until the budget ends (≈ 14 per round) | `catch (DataAccessResourceFailureException \| CannotCreateTransactionException ex) { throw ex; }` before the generic catch, one WARN per round | reported |
| R22 | ticket-api `Reconciler.java:77-82`, `ReconciliationHandler.java:57`, `ReservationSettlement.java:79-90` | operator signal quality | the alert fires before the outcome is known (a row settled on attempt 20 still alerts); some rows write two ERROR entries per round | `boolean settled = handler.handle(reservation); if (!settled && reservation.getAttempts() >= alertAttempts) { journal.alert(...); }` | reported |
| R23 | ticket-api `Reconciler.java:71`; partner `HoldExpiryJob.java:37` | ARCH-SCHED-001, JAVA-LOG-001 | no duration, no Micrometer timer or counters; INFO "0 of 0" every minute; `handled` counts rows that only waited | `Timer` per round, counters per outcome, DEBUG when nothing is due | verified (log lines) |
| R24 | partner `HoldExpiryJob.java:30-38`, `SeatHoldService.java:163-172` | ARCH-SCHED-001 | no round budget (the reconciler has one); one failing row rolls back its batch and, ordered by `HOLD_EXPIRES_AT`, fails first every round (head-of-line blocking) | stop after a budget below `lockAtMostFor`; on a batch failure log ERROR and retry the batch row by row | reported |
| R25 | partner `TicketRepository.java:26-32` (dead `:15-22`) | correctness | `findSeatIdByCode` takes `MIN(S.ID)` over every `SEAT` with that code; `SEAT_CODE` is not unique and not event-scoped → wrong 90002 or `NOTHING_TO_CANCEL` once a second event has an `S1` | event-scoped query below; delete the dead `findByEventIdAndSeatId` | reported |
| R26 | partner `ApiKeyFilter.java:43-44`, `SeatHoldController.java:43,57,71` | security (identity = authenticated principal) | the caller name is read from the raw header twice; a repeated `x-api-name` is comma-joined for the controller (`"TICKET-API,X"`), an identity no key authenticated; > 50 chars → 500 | the filter sets `request.setAttribute(AUTHENTICATED_CALLER, name)`; the controller takes `@RequestAttribute(AUTHENTICATED_CALLER) String caller` | reported, the comma-join is inferred |
| R27 | partner `TicketHistoryRecorder.java:29-30` | JAVA-LOG-001 | the caller-supplied cancel `reason` (may contain `\n`) and `x-transaction-id` are logged raw → forged log lines | reject ISO control characters in the controller (`InvalidSeatRequestException`) | reported |
| R28 | core-api `PaymentLockServiceImpl.java:57-59`, `PaymentStatusServiceImpl.java:80,98-100`, `PaymentController.java:135-141` | JAVA-ERROR-001, JAVA-VALIDATION-001 | every `DataIntegrityViolationException` is read as a conflict and its cause dropped; `cardId` > 10 chars → 409 10110 forever, transaction id of 201–255 chars → void stores it, `/pay` answers 10110 forever; the core-api counterpart of T-18 | validate lengths and ranges at the boundary (400 10104); log `ex` in `refused`; treat only a unique-key violation as a conflict | reported; the MySQL 1406 → DIVE mapping is inferred |
| R29 | core-api `PaymentServiceImpl.java:41-43` | JAVA-ERROR-001; counterpart of T-20 | a failing unlock after a committed PAID turns the answer into 500 and hides `process`'s own exception | `finally { try { lockService.unlock(transactionId, lockOwner); } catch (DataAccessException ex) { log.error("Payment lock of {} not released; it expires after its TTL", transactionId, ex); } }` | verified |
| R30 | core-api `PaymentStatusServiceImpl.java:55-64,68-72` | plan 3.2 | row read, then lock read: a PAID commit in between answers NOT_FOUND; ends correctly via void 409, but costs a round trip | read the lock first, then the row (`/pay` writes the row before it deletes the lock) | reported |
| R31 | core-api `V2__payment_status_and_lock_expiry.sql:5-18` | RES-SQL-001 | DDL and a full-table `UPDATE` in one script: MySQL DDL is not transactional, a failed UPDATE leaves V2 half applied (manual repair); next-key locks block old pods' inserts; no `CHECK` on `STATUS` | V2 is applied, so: record the manual-repair procedure in `knowledge/`; future migrations split DDL and backfill and add the `CHECK` in a new version | reported |
| R32 | core-api and partner `application-local.yml:1-3`, `db/seed/V1_1__seed_data.sql` | RES-CONFIG-001 | a versioned seed in a profile-only location: a database seeded with `local` and started without it fails ("applied migration 1.1 not resolved locally"); the reverse fails as out-of-order | `spring.flyway.ignore-migration-patterns: "*:missing"` in the base config, or a repeatable `R__seed_data.sql` with idempotent inserts | reported |
| R33 | `lib/core-api-client/pom.xml:83-88` (`configOptions`) | DECISION-004, RES-OPENAPI-002 | a new core-api status makes the generated `fromValue` throw; every status, void and refund answer becomes "unknown" and the reconciler waits forever (I10) | `<enumUnknownDefaultCase>true</enumUnknownDefaultCase>` and an explicit `UNKNOWN_DEFAULT_OPEN_API` branch with an ERROR journal entry | reported |
| R34 | core-api `PaymentStatus.java:3-10`, `PaymentServiceImpl.java:54` | JAVA-DATA-001, ARCH-LAYER-002 | the persistence enum also carries the API-only `IN_PROGRESS` and `NOT_FOUND`, which forces the `default` branch | separate stored and API status enums; exhaustive switch without `default` | verified (`default` at line 54) |
| R35 | core-api `PaymentStatusServiceImpl.java:112-133` | correctness | refund ignores the update counts of `credit` and `markRefunded`; `PAYMENT.CARD_ID` has no FK, so a missing card marks REFUNDED with no credit; the PAID branch relies on stale detached state | `if (bankCardRepository.credit(...) != 1) { throw new IllegalStateException(...); }`; an explicit `RefundResult` | reported |
| R36 | `pom.xml` (root), `app/ticket-api/pom.xml:63-80`, `app/partner/pom.xml:37-44`, `app/system-test/pom.xml:28-33` | MAVEN-MODULE-001 | ShedLock and WireMock versions repeated in leaf POMs; the root has no `dependencyManagement` | import `shedlock-bom` and manage `wiremock-standalone` in the root; drop leaf `<version>` | reported |
| R37 | `app/system-test/pom.xml:19-40`, `app/pom.xml`, `ServiceContainer.java:113` | MAVEN-MODULE-001 | the suite reads `../<service>/target/*.jar`; only module order puts it after the services. With `-T` or `-pl app/system-test` it tests stale jars; it also inherits webmvc, actuator, the MySQL driver | test-scoped dependencies on the service jars (exclusions `*:*`), or move the module under a parent that does not add service dependencies | reported |
| R38 | system-test `LostAnswerSystemIT.java:27`, `AbnormalStateSystemIT.java:184`, `Data.java:30-54`, `Invariants.java:38-41,78-81`, `Timeline.java:20` | TEST-SETUP, TEST-ASSERT | journal checks count every row of a type without a transaction filter and without waiting for the async path; `reset` never removes E4 and restores only seat 1; I3–I5 scan all tickets, so one failed S26 fails every later test; `meanwhile` futures outlive a failed test | filter by transaction id with `Waits.until`; `DELETE FROM TICKET WHERE EVENT_ID > 3` and `DELETE FROM EVENT WHERE ID > 3` in `reset`; join or cancel futures in `@AfterEach` | reported |
| R39 | system-test [Invariants.java:49-50](../../../app/system-test/src/test/java/hu/otp/ticket/service/system/Invariants.java#L49-L50) | TEST-ASSERT (cannot fail) | I11 checks `EXPIRES_AT > NOW()` after `awaitSettled` (≥ 5 s) while the scenario TTL is 3 s, so a never-released lock has always expired | in tests without a killed core pod assert `SELECT COUNT(*) FROM PAYMENT_LOCK` = 0 | verified |
| R40 | core-api `PaymentScenarioIT.java:24-25,113-130,133-149,171-191` | TEST-SETUP, TEST-ASSERT | the "own cards" comment is false (C0003–C0006 shared); a 60 s lock leaks on a failed assertion and fails parallel S22; s23 TTL 2 s on second precision; the parallel test passes with a broken lock | `try/finally` for the lock; TTL 5 s; rename the parallel test to what it proves or assert `before - balance == sum of PAID` | reported |
| R41 | ticket-api `PaymentGatewayTest.java:160-183`; `CoreApiClientContractTest` | TEST-ASSERT (consumer drift) | the 409 classification uses hand-written JSON; `void-conflict-paid.json`, `pay-in-progress.json`, `pay-voided.json`, `pay-refunded.json`, `refund-conflict-not-found.json`, partner `hold-sold.json`, `cancel-nothing-to-cancel.json` are checked only on the provider side | stub these provider files in the client contract tests, as `void-conflict-in-progress.json` already is | reported |
| R42 | core-api, no test of `V2__payment_status_and_lock_expiry.sql` | one-way door data migration | ticket-api has `ReservationMigrationIT`; core-api's backfill of `STATUS`, `UPDATED_AT`, `EXPIRES_AT` is tested only by the manual DoD run | `CoreMigrationIT`: migrate to target 1, insert PAYMENT rows with and without `ERROR_CODE` and a lock row, migrate, assert | reported |
| R43 | ticket-api `StubbedRemoteSupport.java:127-132` | TEST-ASSERT | `awaitCall` gives up after 10 s silently; the test then fails with a misleading message or NPE | `if (calls(url) == 0) { throw new AssertionError("no call to " + url + " within 10 s"); }` | reported |
| R44 | ticket-api `ReservationTransitionIT.java:142-158` | test name vs content | the "parallel" writers start without a latch, so it duplicates the sequential test | start both behind a `CountDownLatch` as `ReconcilerTwoInstancesIT.runAtOnce` does | reported |
| R45 | system-test `RequestFlowSystemIT.java:333-345`, `Data.java:115-119` (S15) | TEST-TIME | the token is valid 0.8–1.0 s (second precision); both validations must fit; cold pods miss it | token valid 2 s, delay getEvent and hold 1.2 s each | reported |
| R46 | ticket-api [ReservationServiceImplTest.java:70-74](../../../app/ticket-api/src/test/java/hu/otp/ticket/service/ticket/api/reservation/ReservationServiceImplTest.java#L70-L74) | TEST-MOCK-001 (no `lenient`), TEST-SETUP | `lenient()` stubs in `@BeforeEach`, unverified in most tests; changed lock arguments return null and the tests stay green | stub per test and verify | verified |
| R47 | `TODO.md` T-17, T-18, T-20, T-21; `ReconcilerTwoInstancesIT.java:157-165` | project convention (known defects characterized by marked tests) | no open defect has a test marked `// characterizes current behavior, known defect`; `tryLock` swallows the T-19 outcome with only a NOTE | add or mark the characterization tests (T-21: a 409 10107 from `/pay` writes `payment rejected 10107`) | reported |

R25 query:

```java
@Query(value = """
        SELECT T.SEAT_ID FROM TICKET T JOIN SEAT S ON S.ID = T.SEAT_ID
        WHERE T.EVENT_ID = :eventId AND S.SEAT_CODE = :seatCode""", nativeQuery = true)
Optional<Long> findSeatId(@Param("eventId") Long eventId, @Param("seatCode") String seatCode);
```

## Nit

| ID | Class / file:line | Opinion and fix |
|---|---|---|
| B10 | partner `EventConverter.java:71` | a second definition of seat state; `.reserved(ticket.isSold() \|\| ticket.isHeld())` (follows R4) |
| B11 | partner `hold/*` importing `reservation.*` | after `/reserve` the `reservation` package serves only seat operations; move to `hold` when next touched |
| B12 | partner `Ticket.java:14-16`, `SeatHoldService.java:78-83,108-113` | hold/sale invariants kept by setter sequences; `ticket.hold(caller, tx, expiresAt)`, `ticket.sell(caller, tx, reservationId)` |
| B14 | partner `SeatHoldController.java:87` | `toUpperCase()` depends on the locale; `toUpperCase(Locale.ROOT)` |
| B9 | `lib/partner-api-client/swagger.json:449-456` | `maxLength: 255` on `reason` but no server constraint; `@NotBlank @Size(max = 255)` with `@Valid`, `ErrorMessage` schema on the 400s |
| C11/D12 | ticket-api `ReservationSettlement.java:60,80-82`, `ReconciliationJournal.java:29-30` | `log.error(content)` with a concatenated message; `log.error("Reservation {} needs attention: {}", txId, problem)` |
| C12 | ticket-api `RepeatedRequestAnswer.java:31-36`, `ReservationServiceImpl.java:147,161` | `default` in enum switches; list the cases, throw `IllegalStateException` for statuses that are never stored |
| C13 | ticket-api packages | `PartnerGateway` in `reservation` vs `remote`; `RemoteErrorCode`, `PartnerErrorMapper` in `common`; `RemoteOutcome` in `model`; main-api `TicketApiAnswer` in `controller` (ARCH-PACKAGE-001) |
| C14 | ticket-api `RemoteOutcome.java` | kind plus two nullable fields; a sealed interface (`Success<T>`, `Rejected(Integer code)`, `Unknown`) |
| C17 | ticket-api `ReservationLockServiceImpl.java:30` | `unlock` at `SERIALIZABLE` takes a gap lock when the row is gone; `READ_COMMITTED`, include it in T-19 |
| C18 | ticket-api `RemoteCall.java:25-42` | successful calls are not logged; one INFO per call (name, status, outcome, duration) |
| D13 | ticket-api `ReconciliationJournal.java:38` | `Util.sysdate()` is the pod clock, plan 1 says database clock (JAVA-TIME-002); project-wide provider |
| D14 | ticket-api `ReservationRepository.java:46` | the non-terminal status list duplicated in native SQL; `STATUS IN (:statuses)` from `ReservationStatus.nonTerminal()` |
| D16 | ticket-api `ReconcilerJob.java:10` | name after the action: `ReconcileReservationsJob` |
| A14 | core-api `persistentlayer/BankCardGateway.java`, `PaymentGateway.java` | dead since the refactoring; `BankCardGateway.save` is the removed lost-update pattern; delete both |
| A16 | core-api `PaymentStatusService(Impl)`, `PaymentLockService(Impl)`; `PaymentStatusServiceImpl.java:32,90` | single-implementation interfaces (ARCH-INTERFACE-001); `deleteExpired` bypasses `PaymentLockService` |
| A17 | core-api `PaymentLockServiceImpl.java:36` | the NOTE claims no deadlock under READ COMMITTED; InnoDB still takes next-key locks on duplicate checks; reword |
| A18 | core-api `PaymentError.java:14,17,27-32` | `SERVER_ERROR` (10106) maps to 400 and is the silent fallback of `of()`; unknown stored code → `IllegalStateException`; `CARD_NOT_FOUND` unused |
| A19 | core-api `PaymentProcessor.java:70-74` | card via a filtered fetch join on `User.cards` (orphanRemoval) inside a flushing transaction; `bankCardRepository.findByCardIdAndUserId` |
| E17 | ticket-api `ReconcilerTwoInstancesIT.java:92` | exclusivity counted from "Reconciler round:" lines in stdout; say why in a NOTE or count `runRound` calls through a spy |
| E18 | changed tests | missing `// given`/`// when`/`// then` in the system-test and partner/core ITs; `s8...Should...` names; wildcard static imports (`SeatHoldScenarioIT:3`, `PaymentScenarioIT:3`, `SeatHoldContractTest:5`); `get(0)` instead of `getFirst()`; magic values (`ReconcilerIT:134`, `SeatHoldScenarioIT:232`); JSON asserted by substring (`PaymentScenarioIT:320-330`) |
| D2 | ticket-api [application-scenario.yml:12-18](../../../app/ticket-api/src/main/resources/application-scenario.yml#L12-L18) | `min-age PT5S` < 4 × (1 s + 1.5 s) and `round-budget 7 s` + 10 s > `lock-at-most-for 10 s`: the plan inequalities do not hold in the scenario profile. Accepted by product owner decision D2 and test-only; record the consequence in impl-P4 D2 (R8–R11 flakes may come from it) |

## Pre-existing on master (not caused by this branch)

| Item | Where | Note |
|---|---|---|
| `@Autowired` on constructors | core-api `PaymentController.java:54`, `CoreApiClient.java:23`, `PartnerClient.java:22`, `TicketApiClient.java:25-26` | the constructors are unchanged by this branch (checked); remove when next touched |
| journal text of the reservation | ticket-api `ReservationController.java:104-114` | user id under the `eventId` label, typo "Deatils", the whole DTO (card id included) in the journal |
| seed column swap | partner `db/seed/V1_1__seed_data.sql:27` | `RESERVATION_ID` and `EVENT_ID` swapped; works only while the event id is 1 |
| `x-user-token` case-sensitive | also ticket-api `ReservationController.java:66,74` | extends T-23, which names only core-api and main-api |
| `DATABASE_PASSWORD`, `MQ_PASSWORD` defaults | every `application.yml` | same fix as R3 |

## Already tracked in TODO.md

T-17 (pre-check partner answers; add R15 and R16), T-18 (length errors; R28 is its core-api counterpart), T-19 (unlock and stale lock race; add C17), T-20 (unlock failure; R29 is its core-api counterpart), T-21 (history reason of 10107), T-23 (header case; add ticket-api), T-24 (Postman).

## Checked and fine

- I7: no transaction spans a remote call in core-api, partner or ticket-api; the lock, status and attempt writes are short `READ_COMMITTED` transactions of their own; `ReservationFlowIT` proves it with `FOR UPDATE NOWAIT`.
- Money safety: balance changes are single conditional updates; refund locks the row; idempotency rests on the unique `PAYMENT_TRANSACTION_ID`, and a duplicate insert rolls back the debit.
- Status transitions: conditional update on status and `VERSION`, history row in the same transaction, in-memory state changes after commit (I12); `ReservationStatus.NEXT` matches plan 3.4.
- Time: lock expiry, stale-lock and expiry-job comparisons use the database clock only; `DatabaseClock` is time-zone independent; JDBC sessions are UTC.
- ShedLock: `usingDbTime()`, table from Flyway, `lockAtLeastFor < interval`, the jobs are proxied beans; the two-instance ITs start a real second context behind a latch.
- Partner: per-seat row lock on the unique key, `FOR UPDATE SKIP LOCKED` in the expiry job, constant-time API key compare, `/reserve` removed completely.
- Indexes exist for every new query; migrations are expand-only for the previous version (except R4); Flyway versions come from the Boot BOM.
- No card number, CVC or token in the changed logs or journal entries (except the pre-existing DTO dump above); no new Javadoc; new comments carry the `NOTE:` prefix.
- Test infrastructure: pinned container images, `Waits.until` with timeouts, no `@Disabled`, fixed instants in unit tests.

## Not verified

- R1: the connection hold under OSIV is inferred from the framework defaults, not measured.
- R6, R13: the 60 s AMQP connection timeout is the client library default, not reproduced.
- R7: whether anything other than ticket-api can reach core-api in the target deployment.
- R26: Spring's comma-join of a repeated header; R28: MySQL error 1406 arriving as `DataIntegrityViolationException`; R19: fractional rounding of `TIMESTAMP(0)`.
- R8–R11, R40, R45: flake risk from reading the timing; the recorded M7 system-test run passed.
- Whether any non-local database exists that predates Flyway (needs a baseline at version 1).
