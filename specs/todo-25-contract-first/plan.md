# T-25 plan: OpenAPI contract-first REST APIs

- Status: draft, version 2
  - Version 1: the user decided Q25-1 to Q25-4 (2026-12-04).
  - Version 2: fixes the gaps of [validation.md](validation.md).
- Date: 2026-12-04
- Source: [TODO.md T-25](../../TODO.md) (critical)
- Door:
  - The development process (contract-first, where the specifications live, how clients get them) is hard to reverse, so it needs an ADR (step 2).
  - The wire contract does not change: every contract file passes unchanged. Each provider switches on its own and can be reverted.
  - Path versioning (`/v1`) is T-30.

## 1. Goal and scope

Goal: every REST provider has a versioned OpenAPI specification as the single source of its contract. Server interfaces and models are generated from it, the client libraries are generated from the same file, and generated types stay at the boundaries. A provider change that drifts from its clients no longer compiles or fails a test.

In scope:

- the four REST providers (partner, core-api, ticket-api, main-api);
- the three client libraries (`lib/partner-api-client`, `lib/core-api-client`, `lib/ticket-api-client`);
- the consumers' use of the generated client models;
- the springdoc annotations;
- the documentation and tools that read the API documents.

Out of scope:

- any change of a path, status code, error body, header or field (a contract change needs the product owner and gets its own TODO);
- `/v1` paths (T-30);
- journal-api, which has no business REST API; the RabbitMQ message contract stays as it is.

## 2. Current state (checked on 2026-12-04, corrected after validation)

| Provider | Endpoints | Peculiarities |
|---|---|---|
| partner | `GET /getEvents`, `GET /getEvent/{id}`, `POST /hold\|confirm\|cancel/event/{eventId}/seat/{seatCode}` | See the bullets below the table. |
| core-api | `POST /token/validate/{userId}`, `POST /pay`, `GET /pay/{transactionId}`, `POST /pay/{transactionId}/void`, `POST /pay/{transactionId}/refund` | Headers come in as `@RequestHeader Map` (`x-user-token`; missing means 10050 in code). No Bean Validation; `PaymentController.hasInvalidParameter` answers 10104. Statuses 200, 400, 401, 409, 500 with four body types: `PaymentResponseDTO`, `PaymentStatusDTO`, `TokenValidationResultDTO`, `ErrorMessage`. `currency` is the `Currency` enum (documented as string); an unknown value answers 400 `ErrorMessage`. |
| ticket-api | `POST /reserve/event/@{eventId}/seat/@{seatCode}?userid&cardid`, `GET /partner/event/all?userid`, `GET /partner/event/{id}?userid` | Headers via `@RequestHeader Map`. A literal `@` in the path. Statuses 200, 202, 400, 401, 404 (20001), 409, 500, 503. The event endpoints return the partner client's generated models. |
| main-api | `GET /events/all?userid`, `GET /events/{id}/details?userid`, `POST /reservation?eventid&seatcode&userid&cardid` | Returns the ticket-api client's models. Passes ticket-api's and core-api's error status and body through as a raw string (`MainApiExceptionHandler:47-56`). Transport failures become 202 20999. |

Partner details:

- `eventId` and `seatCode` are strings parsed in code, so `"abc"` answers 422 90001, not 400.
- Required headers `x-api-name` and `x-transaction-id`; the 1-64 character check applies to `x-transaction-id` and runs in code.
- Authentication is `ApiKeyFilter` (`x-api-name`, `x-api-key`, a 401 body written by the filter).
- `DataDTO<T>` is generic.
- Timestamps are epoch-millisecond `Long`s.
- The partner `swagger.json` is hand-trimmed: it has no `x-api-name` parameter, and the client sends that header through `defaultHeader`.

**Generated client models used beyond controllers (BAS-API-001 MUST):**

- ticket-api: `ReservationServiceImpl`, `ReservationSettlement` (`StatusEnum`), `SeatGateway`, `PartnerGateway`, `EventQueryService(Impl)`, `EventConverter` use `partner.client.model`;
- main-api: its controllers return the ticket client models.

**Transport DTOs outside controllers:**

- service signatures: `PaymentStatusService` (`PaymentStatusDTO`), `TokenValidationService` (`TokenValidationResultDTO`), `PaymentService.pay(PaymentRequestDTO)`;
- exceptions: `PaymentStatusConflictException` carries a `PaymentStatusDTO`;
- advices build hand-written error bodies: `ErrorMessage` (`lib/common`), `PartnerErrorDTO`, `ErrorCodeResponseDTO` (ticket-api, main-api), `ReservationResponseDTO`, `PaymentResponseDTO`.

**Journal texts embed DTO `toString()`:** `PaymentController.createJournalContent`, `CoreApiExceptionHandler`, `TokenValidationController`, `MainApiExceptionHandler`.

**springdoc 3.1.1:**

- Annotations:
  - `@OpenAPIDefinition` on the application classes;
  - `@Operation`, `@ApiResponse` on controllers and advices (including `lib/common` `BaseExceptionHandler`, which has springdoc as `provided`);
  - `@Schema` on `PaymentRequestDTO`, `TokenValidationResultDTO`, partner `SeatDTO`.
- Dependencies: springdoc is `provided` in the client libraries, and `app/pom.xml` gives it to every app, journal-api and system-test included.
- springdoc emits OpenAPI 3.1 by default.
- Readers of `/v3/api-docs` and Swagger UI:
  - Postman "OpenAPI yml" (`tools/…postman_collection_v2_1.json:593`);
  - `README.md:35-40`;
  - AsciiDoc `:51`, `:224`, `:237`;
  - `ApiKeyFilterTest:70` (an open path);
  - the untracked `docs/frontend/frontend-brief.md`.

**Client libraries:**

- Generated from hand-kept `swagger.json` files (OpenAPI 3.0.1) with openapi-generator 7.28.0: `java`, `restclient`, `useSpringBoot4`, `useJackson3`, `useJakartaEe`, `openApiNullable=false`, supporting files on.
- The API class names come from tags.
- The java client generator orders required parameters first.

**Contract tests:**

- `@WebMvcTest(controllers = XController.class)` with MockMvc and JSONAssert `NON_EXTENSIBLE`.
- Files: core 24, partner 16, ticket 21, main 13.
- The test classes import the hand-written DTOs.
- The client contract tests (WireMock) read the provider's contract files by relative path and compile against the generated names (`EventDTO`, `SeatDTO`, `TicketStatusDTO.StatusEnum`, wrapper signatures).

**Build:**

- No `pluginManagement` or `dependencyManagement` in the root POM; Enforcer `dependencyConvergence` and Checkstyle run at `validate`.
- JaCoCo and Pitest exclude `**/model/**`, `*Controller*` and others by pattern.
- Module order: `app` before `lib`; no reactor cycle.

KB rules:

- **BAS-API-001**, **RES-OPENAPI-001/002**, **MAVEN-GENERATION-001 to 003** (inputs under the module's `src/main/resources`, output under `target/generated-sources`, one execution per contract with a stable id, `skipIfSpecIsUnchanged`, `generateModelDocumentation=false`), **MAVEN-COVERAGE-001**, test guideline §12, **TEST-REST-001**.
- The KB's `useSpringBoot3` and `resttemplate` predate Boot 4; the project keeps `useSpringBoot4`, `useJackson3` and `restclient`, and the ADR records the deviation.

## 3. Independence from the other TODOs

This plan starts from the current `master` and needs no other TODO first.

- **T-29 (BigDecimal):**
  - Each specification describes the types the code has when its provider is migrated, and each baseline is captured inside that provider's own step, so it is never stale.
  - If T-29 lands later, it changes the specifications as an approved incompatible change (section 5.3).
- **T-27 (MapStruct):** the boundary mappings are handwritten by default and MapStruct mappers if T-27 landed first; the plan does not depend on it.
- **T-28 (trace id):**
  - The header is handled by a filter and an interceptor, not by operation signatures, so the specifications do not list it.
  - Both plans touch the `*ClientConfiguration` classes and partner's `ApiKeyFilter` area: a merge-order matter, not a dependency.
- **T-23 (header case):**
  - Generated interfaces take single `@RequestHeader` parameters, which ignore case.
  - Each provider step that replaces a `@RequestHeader Map` (core-api, ticket-api, main-api) adds a contract test with a differently cased `X-User-Token`.
  - T-23 is closed when all three are migrated, or earlier on its own; either order works.

## 4. Decisions

### 4.1 Decided

| ID | Decision | Source |
|---|---|---|
| D25-1 | The wire contract stays as it is: every contract file passes unchanged, and every specification is compared with its code-first baseline by openapi-diff (no incompatible change). | TODO T-25, CLAUDE.md |
| D25-2 | Server generation options and packages: see below. | KB RES-OPENAPI-002, MAVEN-GENERATION-003, adapted to Boot 4 |
| D25-3 | Client generation stays `java`, `restclient`, with the current options; `inputSpec` reads the provider's file by relative path (Q25-2). | user |
| D25-4 | Generated types never cross a boundary: see below. | BAS-API-001 (MUST), validation G2, G3 |
| D25-5 | springdoc stays enabled. `documentationProvider=springdoc` puts the springdoc annotations on the generated interfaces, so the runtime `/v3/api-docs` and Swagger UI are derived from the specification and keep working for every current reader. The hand-written springdoc annotations are removed (section 5.4). | validation G1 |
| D25-6 | Specifications are OpenAPI 3.0.3; the file name is `<api>-api-v<major>.yaml`; `info.version` is the contract version (`1.0.0`), independent of the application version. | RES-OPENAPI-001 |
| D25-7 | JaCoCo and Pitest exclude only the generated packages (`hu/otp/**/generated/**`, Pitest `hu.otp.**.generated.*`). The mappers and the controllers' hand-written code are counted. | MAVEN-COVERAGE-001 |
| D25-8 | Naming is preserved, so client code and the client contract tests keep compiling with only import changes: schema names (`EventDTO`, `SeatDTO`, `TicketStatusDTO`, ...); inline enums stay inline (`TicketStatusDTO.StatusEnum`); operation ids stay the current springdoc ids; parameter order stays the current one. Tags may change and rename the API classes; the client wrappers follow. | validation G4, N1 |
| D25-9 | `currency` is a schema `enum` (`[HUF]`). An unknown value then fails deserialization with 400 `ErrorMessage`, exactly as today. The baseline documents it as `string`; the normalization commit (step 4.a) records that the code already accepted only the enum values, so the narrowing is not a behavior change. | validation G13 |
| D25-10 | Journal and log texts are built from application DTOs, never from generated models, so their `toString()` and the stored journal rows do not change. A test per affected place asserts today's journal text. | validation G11 |

D25-2 in detail:

- Generator `spring`, with:
  - `interfaceOnly=true`, `skipDefaultInterface=true`;
  - `useSpringBoot4=true`, `useJackson3=true`, `useJakartaEe=true`;
  - `documentationProvider=springdoc`, `useTags=true`, `useResponseEntity=true`;
  - `openApiNullable=false`, `useBeanValidation=false` (Q25-4);
  - `generateSupportingFiles=false`, `skipIfSpecIsUnchanged=true`, `generateModelDocumentation=false`.
- Packages: `<service base>.generated` and `<service base>.generated.model`, for example `hu.otp.ticket.service.core.api.generated` and `hu.otp.partner.generated`.
- Output under `target/generated-sources/openapi`.
- One execution per specification with the id `<svc>-api-v1`.
- The shared template is in `app/pom.xml` `pluginManagement`, not in the root. A root execution would be inherited by the client libraries, which declare the same plugin.

D25-4 in detail:

- **Inbound:** each controller maps the generated request and response models to the application DTOs in a `*TransportMapper`.
- **Outbound:** each consumer maps the downstream client models to its own application models in the gateway or wrapper that calls the client:
  - ticket-api: `PartnerGateway`, `SeatGateway`, `PaymentGateway`, the core token check;
  - main-api: the ticket and core client wrappers.
- **Rule:** no import of `*.client.model` or `*.generated.model` outside the controller, mapper, gateway and wrapper classes. It is checked by a grep in step 5, and ArchUnit is not added.
- **The application DTOs** (`PaymentStatusDTO`, `TokenValidationResultDTO`, `PaymentRequestDTO`, ...) stay as application types under their names. They live in other packages than the generated models with the same simple names; the mappers use the generated ones fully qualified.
- **Error bodies:** the advices keep building the hand-written error DTOs. The specifications document them with schemas of the same JSON shape, and the contract tests check them; they are not generated. `ErrorMessage` stays in `lib/common`. The ADR records both as the exception from "no hand-written transport DTO".

### 4.2 Decided by the user (2026-12-04)

| ID | Question | Decision |
|---|---|---|
| Q25-1 | Path versioning (`/v1`) | Not in this TODO; recorded as T-30. The paths stay (ADR-0008); the version is in the file name and `info.version`. |
| Q25-2 | How a client library gets its provider's specification | The client's `inputSpec` reads the provider's file by relative path (`../../app/<svc>/src/main/resources/openapi/<svc>/<svc>-api-v1.yaml`). Single source, no copy, no drift; the deviation from MAVEN-GENERATION-001 is recorded in the ADR. |
| Q25-3 | Migration granularity | One commit per provider, including its client library and the consumer adaptations, in the order partner, core-api, ticket-api, main-api. |
| Q25-4 | Bean Validation in the generated interfaces | `useBeanValidation=false`; the business checks stay in code and answer with today's error codes. |

## 5. Design notes

### 5.1 Peculiarities

| Peculiarity | Handling in the specification and code |
|---|---|
| `x-user-token` from a header map | An optional header parameter on every operation that reads it; missing still gives 10050 in code. |
| Partner `ApiKeyFilter` | Two `apiKey` security schemes (`x-api-name`, `x-api-key`) and a `401` response with `PartnerErrorDTO` on every operation; the filter stays. |
| Partner `x-api-name` read by the controllers | A required header parameter on hold, confirm and cancel. The generated client methods then take it. `PartnerClient` passes the constant and the configuration drops its `defaultHeader("x-api-name")`. `x-api-key` stays a default header. A client contract test asserts that each header is sent exactly once. |
| Partner `eventId` as string | `type: string` path parameters, so `"abc"` still answers 422 90001. |
| ticket-api literal `@` in the path | Kept. Spike item c. If the generator or the mapping rejects it, that operation keeps a hand-written mapping and the ADR records it. |
| Several response bodies per operation | Declared per status. The generated method returns `ResponseEntity<SuccessType>`; error bodies come from the advices (D25-4). main-api's runtime-chosen status and ticket-api's 202 from its advice work with `useResponseEntity`. |
| main-api pass-through errors | A `default` response with a free-form JSON body, described as passed through from downstream. |
| `date-time` | main-api already serializes the client's `OffsetDateTime` against its contract files. ticket-api's `ZonedDateTime` is checked in spike item d; `typeMappings` keep `ZonedDateTime` if needed. |
| Generic `DataDTO<T>` | Explicit `EventDataDTO` and `EventDetailsDataDTO` schemas. |
| Always-present fields (`success`, partner `SeatDTO.reserved`) | `required` in the schema for documentation. The mappers set the value, because generated models serialize a null either way. |

### 5.2 Baseline and compatibility gate

**Capture (in each provider's own step 4.a):**

- A committed test, `OpenApiBaselineCaptureIT`, in the provider's existing Testcontainers IT setup.
- It runs only when `-Dopenapi.capture=true` is set.
- It uses `springdoc.api-docs.version=openapi_3_0` and a fixed `servers` URL (`http://localhost`).
- It writes `src/test/resources/openapi-baseline/<svc>-api-code-first.json`.

**Normalization:**

- A separate, reviewed commit removes from the baseline what the code never produces, for example advice-level responses attached to every operation, `*/*` media types and statuses no contract test can produce.
- Each removal names the contract test or code line that proves it.

**Gate:**

- `openapi-diff-maven` 2.1.7 runs in `verify`: baseline as `oldSpec`, specification as `newSpec`, `failOnIncompatible=true`.
- If it does not run on Java 25 (spike item f), a test compares the two with the openapi-diff library.

### 5.3 Later contract changes

- **The baseline is the last approved contract.** A compatible change updates the specification and replaces the baseline file in the same commit.
- **An incompatible change** (for example T-29's `integer` to `number`) needs:
  - the product owner's approval;
  - a contract version bump (the file name's major version for a breaking change, `info.version` otherwise);
  - the baseline replaced in the same commit, with the approval referenced in the commit message.
- **"Released"** means merged into `master`. The project has no separate release line.

### 5.4 springdoc clean-up list

Removed:

- `@OpenAPIDefinition` on the four application classes; its content (title, description) moves to the specifications;
- `@Operation`, `@Parameter`, `@ApiResponse(s)` on controllers and advices, `BaseExceptionHandler` included;
- `@Schema` on the application DTOs;
- the `provided` springdoc dependency of `lib/common` and of the three client libraries, if nothing else uses it there.

Kept:

- the springdoc starter in the four REST apps (D25-5);
- the journal-api and system-test dependency is removed if they do not use it (`app/pom.xml` moves it to the four apps).

## 6. Steps

Every build goes through `ticket-build` in a subagent. ITs need Docker.

**Step 1: spike on partner and one ticket-api operation (scratch branch, nothing merged).** Generate the server interfaces from draft specifications with D25-2 and check:

- (a) where `@RequestMapping` lands with `interfaceOnly` (`requestMappingMode`);
- (b) the header parameters and the security schemes;
- (c) the `@` path;
- (d) `date-time` and `ZonedDateTime` against `reserve-success.json`;
- (e) Enforcer `dependencyConvergence` with the generator's runtime dependencies;
- (f) openapi-diff 2.1.7 on Java 25;
- (g) that `documentationProvider=springdoc` produces a runtime `/v3/api-docs` equal to the specification.

Done when: the results are written into this plan.

**Step 2: ADR.**

- `specs/adr/NNNN-openapi-contract-first.md` (the next free number; add the index row) with:
  - D25-1 to D25-10, Q25-1 to Q25-4 and the spike results;
  - the deviations from the KB (Boot 4 options, `restclient`, the relative `inputSpec`);
  - the error-body exceptions (D25-4);
  - the change procedure (5.3);
  - rollback.
- It is written after the spike, so nothing in it changes after acceptance.
- Done when: the product owner accepts it.

**Step 3: shared build setup.**

- Changes:
  - the server execution template in `app/pom.xml` `pluginManagement`;
  - `openapi-diff-maven` in `app/pom.xml` `pluginManagement`;
  - JaCoCo and Pitest exclusions per D25-7.
- Done when: `ticket-build all` is green with no behavior change.

**Step 4: per provider, in the order partner, core-api, ticket-api, main-api.** One commit per provider (Q25-3).

**4.a Specification and baseline.**

- Capture and normalize the baseline (5.2) in its own reviewed commit before the provider commit.
- Write `src/main/resources/openapi/<svc>/<svc>-api-v1.yaml` from the baseline and the code, per 5.1 and D25-8.
- Done when: the specification validates (the generator's `validateSpec`), and openapi-diff against the baseline reports nothing incompatible.

**4.b Generation.**

- One execution `<svc>-api-v1` in the provider POM.
- Done when: the interfaces and models are generated under `target`.

**4.c Controllers and mappers.**

- Controllers implement the generated interface and keep their class names.
- `*TransportMapper` classes map in both directions (D25-4), with unit tests at 100% line and branch coverage.
- The springdoc annotations are removed (5.4).
- The journal texts are kept (D25-10).
- Done when: the mappers are fully covered.

**4.d Contract tests.**

- The contract files stay unchanged.
- The test classes change only in wiring and imports: `@Import` of the mappers (TEST-REST-001), and the fixtures use the application DTOs or JSON.
- New for core-api, ticket-api and main-api: a request with `X-User-Token` (T-23).
- Done when: every contract file of the provider passes unchanged.

**4.e Client library.**

- `inputSpec` per Q25-2; the `swagger.json` is deleted.
- The wrapper follows the new API class names; partner's `x-api-name` handling per 5.1.
- Done when: the client contract tests pass, with only import or wiring changes.

**4.f Consumers.**

- The consumers of this client map its models at their gateways or wrappers (D25-4):
  - partner: ticket-api;
  - core-api: ticket-api and main-api;
  - ticket-api: main-api.
- This is the largest work item, in ticket-api above all: services, `ReservationSettlement` and tests move from `partner.client.model` to ticket-api application models, under the 97% JaCoCo and Pitest gates.
- Done when: the grep rule of D25-4 holds for the consumer.

**4.g Gate.**

- openapi-diff runs in the provider's `verify` phase.
- Done when: `ticket-build all` with Docker is green.

**Step 5: clean-up.**

- Greps that must return nothing:
  - `swagger.json` under `lib/`;
  - `io.swagger.v3.oas.annotations` outside `target/`;
  - `client.model` or `generated.model` imports outside the allowed classes (D25-4).
- Done when: all greps are empty.

**Step 6: documentation and tools.**

- The AsciiDoc (Hungarian): `:51`, `:224`, `:237`, the contract-first workflow and the change procedure (5.3).
- `README.md:35-40` (the Swagger UI links stay valid under D25-5; the text mentions the specification files).
- The Postman "OpenAPI yml" request stays valid (D25-5); its description names the specification file.
- `knowledge/`: how to change a contract.
- `ApiKeyFilterTest:70` stays valid.
- The untracked `docs/frontend/frontend-brief.md` is out of the repository; reported to the user.
- `TODO.md`: T-25 done; T-23 closed if all three providers were migrated.
- Done when: the documentation review finds no statement that contradicts the code.

**Step 7: verification.** `ticket-build all` with Docker, the system tests, then Pitest.

## 7. Rollout and rollback

- **Rollout:** each provider ships alone; its wire behavior is unchanged (D25-1 and the gate), so the deploy order does not matter and mixed versions are compatible.
- **Rollback:**
  - Revert the provider's commit. It holds the provider, its client library and the consumer adaptations (Q25-3).
  - Providers migrated later depend on the earlier ones' client names, so revert in reverse order: main-api, ticket-api, core-api, partner.
  - D25-8 keeps the client names stable, which limits a revert to the reverted provider.
- **No database or message change.**

## 8. Verification (Definition of Done)

- The ADR is accepted.
- Every REST controller implements a generated interface from a versioned specification under `src/main/resources/openapi/`.
- The client libraries are generated from those specifications.
- The greps of step 5 are empty; the remaining hand-written error bodies are the ADR's listed exceptions.
- openapi-diff finds no incompatible change against the normalized baselines.
- Every contract file passes unchanged; the test classes changed only in wiring and imports.
- `ticket-build all` with Pitest is green; the mappers have 100% coverage.

## 9. Risks and unverified assumptions

| Item | Status | Handling |
|---|---|---|
| The generator output with `useSpringBoot4` and `useJackson3` | documented options, output not seen | Spike items a to d. |
| Enforcer `dependencyConvergence` on the generator's runtime dependencies | plausible | Spike item e; versions managed in the root POM; the rule is never weakened. |
| openapi-diff on Java 25 | inferred | Spike item f; fallback: the library in a test. |
| The runtime `/v3/api-docs` from the generated interfaces equals the specification | inferred | Spike item g. |
| The consumer mapping in ticket-api (services, settlement, tests) is the largest hidden work item | known | Planned in 4.f; the main estimate driver. |
| Baseline normalization hides a real difference | process risk | A separate reviewed commit; every removal names its proof. |
| The relative `inputSpec` path couples the module layout | accepted (Q25-2) | Recorded in the ADR. |
