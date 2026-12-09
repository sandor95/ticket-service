# Frontend brief: ticket-service web client

This brief is written for a coding agent that builds a browser frontend for ticket-service. It describes the backend as it is on `master` after the merge of branch `assessment/tribunal-2026-12-08` (2026-12-08): the reservation flow of FEAT-01 plus decimal money amounts (TODO T-29), the trace id (TODO T-28) and the strict user token header rule (TODO T-23, ADR-0013). The frontend must work against that backend **without any backend change**. Planned backend changes that the frontend must already tolerate are listed in section 4.5. All paths are absolute paths on the development machine; the repository root is `C:\projects\vibe\ticket-service`.

## 1. Goal

A web client in which a user can:

1. choose who they are (user id and token), see whether the token works;
2. list the events;
3. open an event and see its seats (price, free or taken);
4. buy a seat with a card id, and see the outcome, including a pending outcome that the user may ask again (asking again can start a new purchase, section 4.3).

## 2. Decisions already made

| Topic | Decision |
|---|---|
| Backend | Only main-api is called (`http://localhost:8082`). core-api, ticket-api and partner are internal services; the browser never calls them. No backend or contract change. |
| Cross-origin | main-api has no CORS configuration. The frontend's dev server proxies `/api/*` to `http://localhost:8082/*` (the `/api` prefix is stripped). The browser only ever talks to the dev server's origin. |
| Token | There is no login or token endpoint. The user enters (or picks from the seed list) a user id and its token; the token is refreshed by hand with the database command of section 5.3. |
| Card | There is no endpoint that lists a user's cards. The user types the card id (for example `C0002`); the seed cards are shown as a hint (section 6.2). |
| Stack, location | Free choice of the coding agent. Keep it outside the Maven build: do not add the frontend as a Maven module and do not touch `C:\projects\vibe\ticket-service\pom.xml` or the files under `C:\projects\vibe\ticket-service\app` and `C:\projects\vibe\ticket-service\lib`. |
| UI language | Hungarian (the seed data and the project documentation are Hungarian); code, comments and commit messages in English. |

## 3. Running the backend locally

Prerequisites: Docker Desktop, JDK 25 (`C:\java\openjdk-25.0.2`).

1. Infrastructure (MySQL 9.7 and RabbitMQ), from `C:\projects\vibe\ticket-service\tools`:
   ```powershell
   docker compose up -d
   ```
   Containers: `ts_dev_database` (MySQL, port 3306), `ts_rabbit` (RabbitMQ, ports 5672 and 15672). Compose file: `C:\projects\vibe\ticket-service\tools\docker-compose.yml`.
2. Build the services once (only through the project's build skill, see `C:\projects\vibe\ticket-service\CLAUDE.md`; never run Maven directly). The jars land in `C:\projects\vibe\ticket-service\app\<service>\target\<service>-1.0-SNAPSHOT.jar`.
3. Start the five services. On this machine every `java -jar` needs `-Djdk.net.unixdomain.tmpdir=C:/temp/jdk-uds` (the user home contains non-ASCII characters; without it a service stops at start with `Unable to establish loopback connection`; the folder must exist). core-api and partner need the `local` profile, which loads the seed data:

   | Service | Port | Extra arguments |
   |---|---|---|
   | core-api | 8081 | `--spring.profiles.active=local` |
   | main-api | 8082 | |
   | ticket-api | 8083 | |
   | partner | 8084 | `--spring.profiles.active=local` |
   | journal-api | 8080 | |

   ```powershell
   & C:\java\openjdk-25.0.2\bin\java.exe -Djdk.net.unixdomain.tmpdir=C:/temp/jdk-uds -jar C:\projects\vibe\ticket-service\app\core-api\target\core-api-1.0-SNAPSHOT.jar --spring.profiles.active=local
   ```
4. Each service migrates its own schema at start (Flyway) and loads the seed in the `local` profile only once, on an empty database.

Swagger UI of main-api while it runs: `http://localhost:8082/swagger-ui/index.html`.

## 4. REST API (main-api)

### 4.1 Descriptors

| Descriptor | Path or URL | Use |
|---|---|---|
| main-api OpenAPI (generated at runtime by springdoc) | `http://localhost:8082/v3/api-docs` | the API the frontend calls; generate types from it if you like (save a copy into the frontend project, the backend has no file of it until T-25, section 4.5) |
| main-api controllers | `C:\projects\vibe\ticket-service\app\main-api\src\main\java\hu\otp\ticket\service\main\api\controller\EventQueryController.java`, `C:\projects\vibe\ticket-service\app\main-api\src\main\java\hu\otp\ticket\service\main\api\controller\ReservationController.java` | parameters, headers, the 202 rule |
| main-api error handler | `C:\projects\vibe\ticket-service\app\main-api\src\main\java\hu\otp\ticket\service\main\api\exception\MainApiExceptionHandler.java` | 401 and 500 bodies, pass-through of ticket-api errors |
| main-api contract files (exact response bodies) | `C:\projects\vibe\ticket-service\app\main-api\src\test\resources\contract\main\` | expected bodies, listed in 4.3 |
| main-api contract test (status of each body) | `C:\projects\vibe\ticket-service\app\main-api\src\test\java\hu\otp\ticket\service\main\api\contract\MainApiContractTest.java` | which status goes with which body |
| ticket-api OpenAPI (static) | `C:\projects\vibe\ticket-service\lib\ticket-api-client\swagger.json` | schemas `EventDTO`, `EventDetailsDTO`, `SeatDTO`, `ReservationResponseDTO`, which main-api returns unchanged; removed by T-25 (section 4.5) |
| ticket-api contract files | `C:\projects\vibe\ticket-service\app\ticket-api\src\test\resources\contract\ticket\` | every reservation answer main-api passes through (`reserve-*.json`) |
| core-api and partner OpenAPI (static, reference only) | `C:\projects\vibe\ticket-service\lib\core-api-client\swagger.json`, `C:\projects\vibe\ticket-service\lib\partner-api-client\swagger.json` | not called by the frontend; removed by T-25 |
| Error table and flow (Hungarian) | `C:\projects\vibe\ticket-service\docs\documentation\ticket_service_documentation.adoc`, sections "Hibakezelés a modulok között" and "Jegyfoglalás" | meaning of every status and code |
| Postman collection | `C:\projects\vibe\ticket-service\tools\ticket_service_requests.postman_collection_v2_1.json`, folder "Main api requests" | working example requests |

### 4.2 Endpoints

Every call carries the header `x-user-token: <token>` and the query parameter `userid=<user id>`; the token must belong to that user.

| Operation | Method and path | Parameters | Success |
|---|---|---|---|
| `getAllEvents` | `GET /events/all` | `userid` | 200, array of `{eventId, title, location, startTimeStamp, endTimeStamp}`; the timestamps are epoch milliseconds |
| `getEvent` | `GET /events/{id}/details` | path `id` (event id), `userid` | 200, `{eventId, seats: [{id, price, currency, reserved}]}`; `id` is the seat code (`S1` to `S10`), `reserved: true` means sold or held; `price` is a JSON number (see 4.2.1) |
| `reserveSeat` | `POST /reservation` (no body) | `eventid`, `seatcode`, `userid`, `cardid` | 200, `{transactionId, eventName, seatCode, startTime, endTime, success: true, errorCode: null}`; `startTime` and `endTime` are ISO-8601 instants in UTC |

#### 4.2.1 Money amounts

`price` is a JSON number in plain notation without trailing zeros (`1000`, `1999.5`), positive, with at most 13 integer digits and at most the currency's fraction digits (HUF: 2, ISO 4217); ADR `C:\projects\vibe\ticket-service\specs\adr\0012-money-amounts-as-decimal.md`. Fractional prices are stored since the gate release of 2026-12-08 (ADR-0012 point 8), so the frontend must expect them; the seed prices are whole. Within these limits a JavaScript `number` holds every price exactly. Display it with `Intl.NumberFormat('hu-HU', {style: 'currency', currency})`, which shows the currency's own decimals; never compute totals with floating-point arithmetic.

Error body of every endpoint: `{success: false, errorCode}`; `reserveSeat` adds `transactionId` (may be null) and null event fields. An unexpected error answers 500 `{message, id}`.

#### 4.2.2 Trace id

Every main-api answer, errors and 202 included, carries the response header `x-trace-id`. The frontend may send its own `x-trace-id` request header; main-api keeps it if it matches `[A-Za-z0-9._-]{1,64}` and otherwise answers with a new UUID, so always read the id from the response. The backend writes this id into every log line of the purchase in every service; show it with a failed or pending purchase so the user can report it, next to the `id` of a 500 body. The supported setup is the same-origin dev proxy, which must pass both headers through: there is no CORS configuration, and a cross-origin client could read the header only if the backend sent `Access-Control-Expose-Headers: x-trace-id`.

### 4.3 Answers the UI must handle

| Status | `errorCode` | Meaning | UI behavior | Contract file |
|---|---|---|---|---|
| 200 | null | sale confirmed | success view with the transaction id, event name, seat, times | `reservation-success.json` |
| 202 | 20999 | outcome pending (lost answer, or no answer from ticket-api) | "a vásárlás eredménye még nem ismert" with a button to ask again; asking again means sending **the same request with the same parameters**. There is no read-only status query: asking again is a new purchase request, answered by the earlier purchase only while its row exists (see the note below the table). Never send a different seat or card while pending, and never ask again automatically. | `reservation-pending.json`, `reservation-no-answer.json` |
| 400 | 10100 | card is not the user's or does not exist | card error | ticket-api `reserve-rejected-card-not-owned.json` |
| 400 | 10101 | insufficient funds | card error | |
| 400 | 10102 | card expired | card error | |
| 400 | 20001, 20002 | event or seat does not exist | refresh the event | |
| 400 | 20010 | seat sold or held by another purchase, or the user's own earlier purchase of this seat is being refunded | refresh the seats | `reservation-rejected.json` |
| 400 | 20011 | event already started | sale closed | |
| 400 | 20999 | other payment rejection | generic rejection | |
| 401 | 10050 | token missing | go to the user and token panel | `token-missing.json` |
| 401 | 10051 | token expired or invalid, also at payment | go to the token panel, tell the user how to refresh the token (section 5.3) | `token-rejected.json` |
| 404 | 20001 | event not found (event details) | not-found view | `event-not-found.json` |
| 409 | 20012 | a purchase of this user for this event is still running (double click) | wait and show the earlier purchase; do not send again at once | ticket-api `reserve-purchase-in-progress.json` |
| 409 | 10110 | another payment with this card is running | try again later | ticket-api `reserve-card-payment-in-progress.json` |
| 503 | 20404 | partner unavailable | try again later | `partner-unavailable.json`, `reservation-partner-unavailable.json` |
| 503 | 20999 | core-api became unavailable between main-api's and ticket-api's token checks (rare; ticket-api's own answer) | try again later | ticket-api `reserve-core-unavailable.json` |
| 500 | 20999 or none | core-api unreachable at main-api's token check (every endpoint), ticket-api unreachable on `GET /events/...`, a configuration error, or an unexpected error; the body is `{message, id}` without `errorCode` | generic error with `id` if present; "the service is not available" is the usual cause locally | `unexpected-error.json` |

The 202 answer is the important one: the purchase may still end confirmed or cancelled; the backend's reconciler settles it within minutes. Show it as pending, never as failed.

Asking again after a 202 is answered from the earlier purchase's row, which exists only while that purchase is open or confirmed (`RepeatedRequestAnswer`):

| Earlier purchase | Answer to the same request |
|---|---|
| confirmed | 200 with the earlier transaction id |
| seat held or paid, outcome not settled | 202 20999 again |
| just accepted, or being cancelled | 409 20012 |
| payment being refunded (the seat was sold to someone else meanwhile) | 400 20010 |
| failed, cancelled or refunded: the row is deleted | **a new purchase starts**: new transaction id, new hold, new payment |
| never reached ticket-api (no answer, no transaction id) | a new purchase starts |

So once the earlier attempt has been settled as failed (its payment rejected, voided or refunded), asking again is a new purchase that holds the seat and debits the card again; the user may not expect that. The UI asks again only on the user's explicit action, after a confirmation that says so, and treats 409 20012 and 400 20010 after a 202 as "the earlier attempt is still being settled".

### 4.4 Timing

- A reservation takes a few hundred milliseconds normally, but main-api waits up to **300 s** for ticket-api (`TICKET_API_READ_TIMEOUT`). The browser request and the dev proxy must not time out earlier: set the proxy timeout to at least 310 s, show progress, and disable the buy button while the request runs.
- Prevent double submission in the UI; the backend also refuses it (409 20012).

### 4.5 Planned backend changes the frontend must tolerate

Recorded in `C:\projects\vibe\ticket-service\TODO.md`; none of them is implemented yet. Build the client so that it keeps working when they land:

| TODO | Change | What the frontend does now |
|---|---|---|
| T-25 | Contract-first OpenAPI (plan `C:\projects\vibe\ticket-service\specs\todo-25-contract-first\plan.md`): main-api gets a static specification under `app\main-api\src\main\resources\openapi\`, and the `lib\*\swagger.json` files are removed. **Every 4xx and 5xx body becomes a `ProblemDetail`** (RFC 9457, `application/problem+json`) with `errorCode` as an extension property; statuses stay; 200 and 202 bodies keep their shape. | Read the error code from the top-level `errorCode` of any error body, whatever the media type, and treat a missing `success` as `false`. Do not depend on `message` or `id` of the 500 body. Generate types from the static specification once it exists. |
| T-30 | Versioned paths (`/v1/...`), not decided yet. | Keep the base path in one constant. |

## 5. User and token

### 5.1 Token format and rules

- Header name: exactly `x-user-token`, in lower case, sent once (ADR-0013, `C:\projects\vibe\ticket-service\specs\adr\0013-user-token-header-lower-case-one-line.md`). Another case (`X-User-Token`) is treated as a missing token: 401 10050. Two `x-user-token` lines, in any case, answer 401 10051. `fetch` and axios send the name as written; keep it lower case in code and make sure the dev proxy neither renames nor duplicates it.
- The token is Base64 of `email&userId&deviceHash`. core-api accepts it if the token row exists, the user id in the token equals `userid`, the e-mail and the device belong to the user, and `VALID_TO` is in the future (`C:\projects\vibe\ticket-service\app\core-api\src\main\java\hu\otp\ticket\service\core\api\tokenvalidation\validator\UserTokenBusinessValidator.java`).
- The frontend cannot create a token; it only uses the seed tokens.

### 5.2 Seed tokens

From `C:\projects\vibe\ticket-service\app\core-api\src\main\resources\db\seed\V1_1__seed_data.sql`; local development data, not secrets.

| User id | Name | Token |
|---|---|---|
| 1000 | Teszt Aladár | `dGVzenQuYWxhZGFyQG90cG1vYmlsLmNvbSYxMDAwJkY2N0MyQkNCRkNGQTMwRkNDQjM2RjcyRENBMjJBODE3` |
| 2000 | Teszt Benedek | `dGVzenQuYmVuZWRla0BvdHBtb2JpbC5jb20mMjAwMCZGQURERkVBNTYyRjNDOTE0RENDODE5NTY2ODJEQjBGQw==` |
| 3000 | Teszt Cecília | `dGVzenQuY2VjaWxpYUBvdHBtb2JpbC5jb20mMzAwMCZFNjg1NjA4NzJCREIyREYyRkZFN0FEQzA5MTc1NTM3OA==` |
| 12000 | Teszt Dömötör | `dGVzenQuZG9tb3RvckBvdHBtb2JpbC5jb20mMTIwMDAmTEJVVzcwQjBIOUVSWlpZMVBJVEhPRTJVNzJXVTlYWVU=` |
| 20000 | Teszt Erika | `dGVzenQuZXJpa2FAb3RwbW9iaWwuY29tJjIwMDAwJkRNUEFHT0xPUVo3SlBYV0RLTUozTEVXVkVWMlYzMTZR` |
| 5500 | Űrményi-Vőfély Örs Üllő | `aW5rYWJiLmhhZ3lqdWstbWktYS10ZWxqZXMubmV2ZUBvdHBtb2JpbC5jb20mNTUwMCZDWVBBMFZBUkkyWU1XWkgwWlpGREdYM0ZWWkZOM1RaRw==` |

Put this list into a local configuration file of the frontend (for example a JSON file read by the user panel), not into component code, so that it can be removed when a real login exists.

### 5.3 Keeping the tokens valid

The seed sets `VALID_TO` to 90 minutes after the first start of core-api on an empty database. After that every call answers 401 10051. Refresh the tokens by hand (the database container must run; the command uses the admin user of `C:\projects\vibe\ticket-service\tools\.env`):

```powershell
docker exec ts_dev_database sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" CORE_DEV -e "UPDATE TOKEN SET VALID_TO = NOW() + INTERVAL 1 DAY"'
```

Not yet run on this machine; verify it once (a 10051 before and a working `GET /events/all` after). Repeat it when the tokens expire. The frontend must show, on 10051, a short hint that the token has expired and how to refresh it; it must not retry in a loop.

Check a token without the UI:

```powershell
curl.exe -s -H "x-user-token: <token>" "http://localhost:8082/events/all?userid=2000"
```

## 6. Seed data (for the UI and the manual tests)

All of it is created once, on an empty database, relative to that moment.

### 6.1 Events and seats

From `C:\projects\vibe\ticket-service\app\partner\src\main\resources\db\seed\V1_1__seed_data.sql`. Every event has seats `S1` to `S10`.

| Event id | Title | Start | Price per seat | Seats sold by the seed |
|---|---|---|---|---|
| 1 | Szilveszteri zártkörű rendezvény | 30 days before the seed (started: every purchase answers 20011) | 1000 HUF | S1, S6 to S10 |
| 2 | Májusi mulatság | 7 days after the seed | 2000 HUF | S2, S6 to S10 |
| 3 | Necc party | 14 days after the seed | 3000 HUF | S3, S6 to S10 |
| 4 | Esti Kornél - Itt maradtam a Budapest Parkban | 21 days after the seed | 4500 HUF | none |
| 5 | Bagossy Brothers Company | 28 days after the seed | 1500 HUF | none |

### 6.2 Cards

From `C:\projects\vibe\ticket-service\app\core-api\src\main\resources\db\seed\V1_1__seed_data.sql`. Show them as a hint next to the card id field.

| Card id | Owner (user id) | Balance |
|---|---|---|
| C0001 | 1000 | 1000 HUF |
| C0002 | 2000 | 2000 HUF |
| C0003 | 3000 | 3000 HUF |
| C0004 | 12000 | 16000 HUF |
| C0005 | 20000 | 22000 HUF |
| C0006 | 5500 | 234678 HUF |

Purchases change the balances and sell seats; a fresh seed needs `docker compose down -v` in `C:\projects\vibe\ticket-service\tools`, which **deletes the local database**: only with the developer's consent.

## 7. Screens

1. **User panel** (always visible): pick a seed user or type a user id and token; store them in `localStorage`; show the current user; a "check" button calls `GET /events/all` and shows OK, 10050 or 10051.
2. **Event list**: title, location, start and end in local time; an event whose start has passed is marked as started and has no buy action.
3. **Event details**: seat grid `S1` to `S10` with price and currency; a reserved seat is not selectable; a refresh button.
4. **Purchase**: selected seat, card id input (hint: the cards of section 6.2, the user's own card first), buy button; then one of: success, pending (with "ask again"), rejection with the message of section 4.3, error.
5. **Pending purchases**: keep the parameters of every 202 purchase (event, seat, card, user) in `localStorage` until it gets a final answer, so that the user can ask again after a reload.

## 8. Non-goals

- No change in the backend, the contract files, the database schema or the seed.
- No login, registration, card management or cancellation: the backend has no such operation.
- No direct call to core-api, ticket-api or partner.

## 9. Acceptance

The coding agent checks each row in the browser against the running backend and records the result:

| # | Steps | Expected |
|---|---|---|
| 1 | user 2000 with its token, "check" | OK |
| 2 | user 2000 with the token of user 3000 | 401 10051 shown, hint to the token panel |
| 3 | event list | five events, event 1 marked as started |
| 4 | event 2 details | S2 and S6 to S10 reserved |
| 5 | user 2000 buys event 5 `S1` with `C0002` | 200, success view; S1 reserved after refresh |
| 6 | the same user buys event 4 `S1` with `C0002` | 400 10101, card error |
| 7 | user 3000 buys event 5 `S2` with `C0002` | 400 10100 |
| 8 | buy a seat that another user bought meanwhile | 400 20010, seats refreshed |
| 9 | buy on event 1 | no buy action (or 400 20011 if forced) |
| 10 | double click on buy | one request only |
| 11 | stop the partner service, buy | 503 20404 message |
| 12 | expired tokens (before running 5.3) | 401 10051 with the refresh hint |

The 202 answer cannot be produced by hand without stopping services at the right moment; cover it with a unit or component test of the UI against the bodies of `reservation-pending.json` and `reservation-no-answer.json`.
