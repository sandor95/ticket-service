# T-25 plan: OpenAPI contract-first REST APIs

- Status: draft, version 6
  - Version 1: the user decided Q25-1 to Q25-4 (2026-12-04).
  - Version 2: fixes the gaps of [validation.md](validation.md).
  - Version 3: scope refined by the user (2026-12-07): a specification, a generated server side and a generated client side are mandatory for every REST API (main-api included), and every specification declares every possible response code with its body. Changed: §1, D25-4, new D25-11 to D25-13, §5.1, §5.2, steps 1 and 4, §8, §9, new §10 (open questions Q25-5, Q25-6).
  - Version 4 (2026-12-07): fixes the gaps V3-G1 to V3-G20 of [validation.md](validation.md) (validation of version 3); new open question Q25-7.
  - Version 4.1 (2026-12-07): Q25-5 (unify on `ProblemDetail`) and Q25-6 decided by the user (4.3); draft design 5.5; new open question Q25-8.
  - Version 5 (2026-12-07): Q25-8 decided (a), inside T-25. Changed: D25-1 (success answers only), D25-4 error bodies, 5.1 pass-through, framework and `produces` rows, Q25-7, 5.5, steps 1, 4.d, 6, §7, §8. Not validated.
  - Version 6 (2026-12-07): fixes the gaps V5-G1 to V5-G15 of [validation.md](validation.md) (validation of version 5).
  - Pending for version 7 (2026-12-08): Q25-1 revised by the user: T-30 (`/v1` paths) is done inside T-25. There are no consumers and no data to keep yet, so the specifications use `/v1` paths from the start, with no transition period and no old paths served in parallel; an ADR supersedes the path part of ADR-0008. Not yet built into the sections below.
- Date: 2026-12-04
- Source: [TODO.md T-25](../../TODO.md) (critical)
- Door:
  - The development process (contract-first, where the specifications live, how clients get them) is hard to reverse, so it needs an ADR (step 2).
  - The wire contract of the success answers does not change: their contract files pass unchanged. The error answers change on purpose to `ProblemDetail` (Q25-5, Q25-8), with the user's approval. Each provider switches on its own and can be reverted in the order of §7.
  - Path versioning (`/v1`) is T-30.

## 1. Goal and scope

Goal: every REST provider has a versioned OpenAPI specification as the single source of its contract. Server interfaces and models are generated from it, the client libraries are generated from the same file, and generated types stay at the boundaries. A provider change that drifts from its clients no longer compiles or fails a test.

Mandatory requirements (user, 2026-12-07):

- **R1:** every REST API has an OpenAPI specification, and both its server side and its client side are generated from it. No exception per provider: main-api, which has no client library today, gets one.
- **R2:** the specification declares every response code each operation can answer, each with its body (schema and media type) or explicitly without a body. Sources to cover: controllers, exception advices, servlet filters, `BaseExceptionHandler` and the framework's own answers. No `default` response and no free-form body (D25-11).

In scope:

- the four REST providers (partner, core-api, ticket-api, main-api);
- the four client libraries: the existing `lib/partner-api-client`, `lib/core-api-client`, `lib/ticket-api-client` and a new `lib/main-api-client` (D25-12);
- the consumers' use of the generated client models;
- the springdoc annotations;
- the documentation and tools that read the API documents.

Out of scope:

- any change of a path, status code, header or field, and of an error body beyond the `ProblemDetail` switch (a contract change needs the product owner and gets its own TODO); an inconsistency that R2 makes visible is documented as it is and recorded as such a TODO;
- switching the system tests (`app/system-test`, `Api`) to the generated clients: they test the wire on purpose, with raw HTTP (D25-12);
- `/v1` paths (T-30);
- journal-api, which has no business REST API; the RabbitMQ message contract stays as it is.

## 2. Current state (checked on 2026-12-04, corrected after validation)

| Provider | Endpoints | Peculiarities |
|---|---|---|
| partner | `GET /getEvents`, `GET /getEvent/{id}`, `POST /hold\|confirm\|cancel/event/{eventId}/seat/{seatCode}` | See the bullets below the table. |
| core-api | `POST /token/validate/{userId}`, `POST /pay`, `GET /pay/{transactionId}`, `POST /pay/{transactionId}/void`, `POST /pay/{transactionId}/refund` | The token is read through `UserTokenHeader.read(HttpServletRequest)` (`x-user-token`, lower case and one line only, ADR-0013; missing or another case means 10050, a repeated header 10051). No Bean Validation; `PaymentController.hasInvalidParameter` answers 10104. Statuses 200, 400, 401, 409, 500 with four body types: `PaymentResponseDTO`, `PaymentStatusDTO`, `TokenValidationResultDTO`, `ErrorMessage`. `currency` is the `Currency` enum (documented as string); an unknown value answers 400 `ErrorMessage`. |
| ticket-api | `POST /reserve/event/@{eventId}/seat/@{seatCode}?userid&cardid`, `GET /partner/event/all?userid`, `GET /partner/event/{id}?userid` | The token via `UserTokenHeader` (ADR-0013). A literal `@` in the path. Statuses 200, 202, 400, 401, 404 (20001), 409, 500, 503. The event endpoints return the partner client's generated models. |
| main-api | `GET /events/all?userid`, `GET /events/{id}/details?userid`, `POST /reservation?eventid&seatcode&userid&cardid` | Returns the ticket-api client's models. Passes every ticket-api and core-api error status and body through as a raw string relabelled `application/json` (`MainApiExceptionHandler:47-56`). A transport failure, or a 5xx without `errorCode`, becomes 202 20999 on `/reservation` only (`ReservationController:71-75`); on the event endpoints a transport failure answers 500 `ErrorMessage` (message `Error`), and a ticket-api 500 `{message, id}` is passed through. |

Partner details:

- `eventId` and `seatCode` are strings parsed in code, so `"abc"` answers 422 90001, not 400.
- Required headers `x-api-name` and `x-transaction-id`; the 1-64 character check applies to `x-transaction-id` and runs in code.
- Authentication is `ApiKeyFilter` (`x-api-name`, `x-api-key`, a 401 body written by the filter).
- `DataDTO<T>` is generic.
- Timestamps are epoch-millisecond `Long`s.
- The partner `swagger.json` is hand-trimmed: it has no `x-api-name` parameter, and the client sends that header through `defaultHeader`.

**Generated client models used beyond controllers (BAS-API-001 MUST):**

- ticket-api: `ReservationServiceImpl`, `ReservationSettlement` (`StatusEnum`), `SeatGateway`, `PartnerGateway`, `EventQueryController`, `EventQueryService(Impl)`, `EventConverter` use `partner.client.model`;
- ticket-api: `CommonServiceImpl` (`TokenValidationResultDTO`), `ReconciliationHandler` (`PaymentStatusDTO`), `PaymentGateway` and `PaymentRequestMapper` use `core.api.client.model` (since `2551a3f`, 2026-12-03; added to this list on 2026-12-09);
- main-api: its controllers return the ticket client models, and `common/TokenValidationServiceImpl` uses `core.api.client.model` (`TokenValidationResultDTO`).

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
  - `docs/frontend/frontend-brief.md` (committed on 2026-12-07; its section 4.5 already tells the frontend to expect the `ProblemDetail` error bodies and the static specification).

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
- **T-27 (MapStruct):** the boundary mappings are handwritten by default and MapStruct mappers if T-27 landed first; the plan does not depend on it. Update 2026-12-07: T-27 has landed on `feature/todo-23-27-28-29`; structural boundary mappings follow [knowledge/engineering/mapstruct-mappers.md](../../knowledge/engineering/mapstruct-mappers.md).
- **T-28 (trace id):**
  - The header is handled by a filter and an interceptor, not by operation signatures, so the specifications do not list it.
  - Both plans touch the `*ClientConfiguration` classes and partner's `ApiKeyFilter` area: a merge-order matter, not a dependency.
- **T-23 (header case):** done on 2026-12-08, revised the same day by ADR-0013 ([strict-header-report.md](../todo-23-header-case/strict-header-report.md)): only one lower-case `x-user-token` line is read; another case answers 10050, a repeated header 10051.
  - A generated interface that declares the header as `@RequestHeader` would read it case-insensitively and join repeated lines again. Each provider step keeps `UserTokenHeader.read(HttpServletRequest)`: for example the specification documents the header, the generator is told not to put it into the method signature, and the implementation reads the request.
  - The contract tests `shouldTreatNonLowerCaseTokenHeaderAsMissing*` and `shouldRejectRepeatedTokenHeaderAsInvalid*` (core-api, main-api, ticket-api) and `HeaderCaseSystemIT` stay and must pass against the generated interfaces.

## 4. Decisions

### 4.1 Decided

| ID | Decision | Source |
|---|---|---|
| D25-1 | The wire contract of the **success** answers stays as it is: their contract files pass unchanged, and openapi-diff compares every specification with its code-first baseline for them. The **error** answers change on purpose to `ProblemDetail` (Q25-5, Q25-8, 5.5): their contract files are rewritten and reviewed one by one, and the gate treats them as an approved incompatible change (5.3). Statuses do not change. | TODO T-25, CLAUDE.md; user, 2026-12-07 |
| D25-2 | Server generation options and packages: see below. | KB RES-OPENAPI-002, MAVEN-GENERATION-003, adapted to Boot 4 |
| D25-3 | Client generation stays `java`, `restclient`, with the current options; `inputSpec` reads the provider's file by relative path (Q25-2). | user |
| D25-4 | Generated types never cross a boundary: see below. | BAS-API-001 (MUST), validation G2, G3 |
| D25-5 | springdoc stays enabled. `documentationProvider=springdoc` puts the springdoc annotations on the generated interfaces, so the runtime `/v3/api-docs` and Swagger UI are derived from the specification and keep working for every current reader. The hand-written springdoc annotations are removed (section 5.4). | validation G1 |
| D25-6 | Specifications are OpenAPI 3.0.3; the file name is `<api>-api-v<major>.yaml`; `info.version` is the contract version (`1.0.0`), independent of the application version. | RES-OPENAPI-001 |
| D25-7 | The provider modules add an exclusion of the generated packages (`hu/otp/**/generated/**`, Pitest `hu.otp.**.generated.*`). The existing pattern exclusions (`*Controller*`, `*Exception*`, `*Gateway*`, ...) stay unchanged in T-25: removing them is a separate decision, not a step-3 side effect. The mappers are new classes and are counted. The client libraries keep skipping JaCoCo and Pitest (D25-12). | MAVEN-COVERAGE-001, V3-G13 |
| D25-8 | Naming is preserved, so client code and the client contract tests keep compiling with only import changes: schema names (`EventDTO`, `SeatDTO`, `TicketStatusDTO`, ...); inline enums stay inline (`TicketStatusDTO.StatusEnum`); operation ids stay the current springdoc ids; parameter order stays the current one. Tags may change and rename the API classes; the client wrappers follow. | validation G4, N1 |
| D25-9 | `currency` is a schema `enum` (`[HUF]`). An unknown value then fails deserialization with 400, as today (its body becomes a `ProblemDetail` with the provider's commit, 5.5). The baseline documents it as `string`; the normalization commit (step 4.a) records that the code already accepted only the enum values, so the narrowing is not a behavior change. | validation G13 |
| D25-10 | Journal and log texts are built from application DTOs, never from generated models, so their `toString()` and the stored journal rows do not change. A test per affected place asserts today's journal text. | validation G11 |
| D25-11 | Complete responses (R2): every operation lists every status it can answer, with a named schema and media type per status, or a response without `content` when there is no body. `default` responses, free-form bodies (`type: object` without properties) and `*/*` media types are forbidden. Every error status uses the provider's one `ProblemDetail` schema with `application/problem+json` (5.5); its required fields are `type`, `title` and `status`, the extension properties are optional and listed, and `additionalProperties: false` closes it. Success schemas are closed the same way. With one error schema, no `oneOf` is expected; if one is still needed, its branches must be disjoint. | user, 2026-12-07; V3-G7, V5-G12 |
| D25-12 | Every provider has a generated client library (R1): `lib/main-api-client` is new, generated from main-api's specification with the D25-3 options and covered by client contract tests (WireMock with main-api's contract files) like the other three. No production module consumes it today; its consumers are external callers and later Java callers. The system tests keep raw HTTP on purpose (fault injection, other reseller, direct `/pay`); the ADR records that. Like the other three client libraries, it skips JaCoCo and Pitest (`lib/*-client/pom.xml:96-108`); its hand-written wrapper is covered by the client contract tests. | user, 2026-12-07; V3-G13 |
| D25-13 | Completeness is enforced per provider by four checks. (1) **Response validation:** every contract-test response is validated against the specification (operation, status, media type, body schema); request validation is off, because contract tests send invalid requests on purpose. (2) **Manifest:** `src/test/resources/contract/<svc>/responses.yaml` lists (operationId, status, media type, schema, contract file); a test fails if a declared response has no manifest row, if a row names no declared response, or if the validator of (1) recorded a pair that is not in the manifest. It aggregates over every contract test class (a JUnit `TestExecutionListener`), and non-REST files (`journal-message.json`) are not in it. (3) **Generated negative cases:** per operation, each required parameter missing, each typed parameter mistyped, a wrong `Content-Type` on body operations and an unacceptable `Accept`; each must answer a declared response. This covers reachable answers nobody wrote a test for. (4) **Real-server cases:** answers that MockMvc cannot show (the `/error` dispatch after `sendError`, mapping-level 406/415 per Q25-7) run in a `RANDOM_PORT` test per provider. Tool for (1): spike item h. | user, 2026-12-07; V3-G3, G4, G5, G14, G20 |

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
- **Rule:** no import of `*.client.model` or `*.generated.model` outside the controller, mapper, gateway, wrapper, exception advice and servlet filter classes. It is checked by a grep in step 5, and ArchUnit is not added.
- **The application DTOs** (`PaymentStatusDTO`, `TokenValidationResultDTO`, `PaymentRequestDTO`, ...) stay as application types under their names. They live in other packages than the generated models with the same simple names; the mappers use the generated ones fully qualified.
- **Error bodies (changed in version 5, Q25-5, Q25-8):** every error answer is an `org.springframework.http.ProblemDetail` (5.5). Each specification declares one `ProblemDetail` schema (RFC 9457 fields plus the extension properties of 5.5); the server and client generation map it to Spring's class with `schemaMappings` and `importMappings` (`ProblemDetail=org.springframework.http.ProblemDetail`), so no model is generated for it and both sides use the same type (spike item j). The hand-written error DTOs (`ErrorMessage` in `lib/common`, `PartnerErrorDTO`, `ErrorCodeResponseDTO`) are deleted.
- **`BaseExceptionHandler` (V3-G12, simplified in version 5):** it builds `ProblemDetail` itself, so it stays non-generic in `lib/common` and needs no factory. Its five subclasses (core-api, main-api, partner, and two in ticket-api) and `SeatHoldExceptionHandler` build `ProblemDetail` through one helper in `lib/common` that sets `type`, `title` and the extension properties.
- **Journal texts (V3-G9, D25-10):** an advice that journals its body builds an application value first, journals that value's text, then maps it to the generated model. Affected: `MainApiExceptionHandler:43` (Lombok `ErrorMessage` format), `:66` (`ErrorCodeResponseDTO` record format), `CoreApiExceptionHandler` (`PaymentResponseDTO`). A test per place asserts today's journal text.
- **`ApiKeyFilter` (V3-G11):** it writes a `ProblemDetail` (401, `errorCode` 90401, `application/problem+json`) through the application's `JsonMapper`, with the same helper.
- **Exception, listed in the ADR:** main-api's pass-through body is the downstream `ProblemDetail` as received, a raw string; its schema is the shared `ProblemDetail` schema. Its media type is kept as received (`application/problem+json`), no longer relabelled to `application/json`.

### 4.2 Decided by the user (2026-12-04)

| ID | Question | Decision |
|---|---|---|
| Q25-1 | Path versioning (`/v1`) | Decided 2026-12-04: not in this TODO; recorded as T-30. The paths stay (ADR-0008); the version is in the file name and `info.version`. **Revised 2026-12-08 by the user: T-30 is done inside T-25 (`/v1` paths from the start, no transition); to be built into version 7.** |
| Q25-2 | How a client library gets its provider's specification | The client's `inputSpec` reads the provider's file by relative path (`../../app/<svc>/src/main/resources/openapi/<svc>/<svc>-api-v1.yaml`). Single source, no copy, no drift; the deviation from MAVEN-GENERATION-001 is recorded in the ADR. |
| Q25-3 | Migration granularity | One commit per provider, including its client library and the consumer adaptations, in the order partner, core-api, ticket-api, main-api. |
| Q25-4 | Bean Validation in the generated interfaces | `useBeanValidation=false`; the business checks stay in code and answer with today's error codes. |

### 4.3 Decided by the user (2026-12-07)

| ID | Question | Decision |
|---|---|---|
| Q25-5 | Two body shapes for one status (`ErrorMessage`, `ProblemDetail`, Boot `/error` JSON, `success`/`errorCode` DTOs). Unify them? | **Unify.** Every error answer uses `org.springframework.http.ProblemDetail` (RFC 9457, `application/problem+json`). This is a contract change of every error answer (product owner: the user); done inside T-25 (Q25-8). Design in 5.5. |
| Q25-6 | `lib/main-api-client` has no production consumer: library only, or switch the system tests to it? | Library only; the system tests stay raw HTTP (D25-12). |
| Q25-8 | Where the `ProblemDetail` unification happens | **(a) Inside T-25:** each provider's specification is written with `ProblemDetail` error answers from the start. D25-1 is narrowed to the success answers; the error contract files are rewritten and reviewed one by one. |

## 5. Design notes

### 5.1 Peculiarities

| Peculiarity | Handling in the specification and code |
|---|---|
| `x-user-token` from a header map | An optional header parameter on every operation that reads it; missing still gives 10050 in code. |
| Partner `ApiKeyFilter` | Two `apiKey` security schemes (`x-api-name`, `x-api-key`) and a `401` response with `ProblemDetail` on every operation; the filter stays. |
| Partner `x-api-name` read by the controllers | A required header parameter on hold, confirm and cancel. The generated client methods then take it. `PartnerClient` passes the constant and the configuration drops its `defaultHeader("x-api-name")`. `x-api-key` stays a default header. A client contract test asserts that each header is sent exactly once. |
| Partner `eventId` as string | `type: string` path parameters, so `"abc"` still answers 422 90001. |
| ticket-api literal `@` in the path | Kept. Spike item c. If the generator or the mapping rejects it, that operation keeps a hand-written mapping and the ADR records it. |
| Several response bodies per operation | Declared per status. The generated method returns `ResponseEntity<SuccessType>`; error bodies come from the advices (D25-4). main-api's runtime-chosen status and ticket-api's 202 from its advice work with `useResponseEntity`. |
| main-api pass-through errors | No `default` response (D25-11). Every status main-api can pass through is listed per operation (the union of what ticket-api and core-api token validation answer, plus main-api's own answers); since every downstream error is a `ProblemDetail`, each such status has the one `ProblemDetail` schema, so no `oneOf` is needed. The two kinds of operations still differ in status (§2): `/reservation` answers 202 20999 for a transport failure or a 5xx without `errorCode` (a success-shaped body, not an error); the event endpoints answer 500 `ProblemDetail` for a transport failure and pass ticket-api's 500 and 503 through. Finiteness assumption, recorded in the ADR: no proxy answer (502, 504) between the services and no version skew; no downstream 3xx (V3-G19). The full inventory (operation × status × source) is written in step 4.a for main-api. |
| Framework answers | Every advice loses its `basePackages` (5.5), so it also handles the exceptions raised before a handler is selected; then every framework answer (missing or mistyped parameter or header, unreadable body, 404, 405, 406, 415, `HttpMessageNotWritable`) is a `ProblemDetail` with `application/problem+json`, whatever the request `Accept` is (5.5 sets the media type). Inferred from the Spring advice selection (a null handler matches an advice without selectors) and the V3 bytecode check; verified end-to-end by spike item i on a running server. Partner's missing-header 400 (`SeatHoldExceptionHandler`) becomes a `ProblemDetail` too. Each reachable answer is declared on its operation. Unknown paths (404), undeclared methods (405), implicit `HEAD` and `OPTIONS`, the Tomcat answers (malformed URL, oversized header) and the actuator endpoints are not operation responses and are not declared; the ADR records them as transport-level answers. |
| `produces`/`consumes` of the generated interfaces (V3-G1) | The spring generator writes `produces` and `consumes` on every mapping (`JavaSpring/api.mustache:264-267`); today's mappings have neither. A wrong `Content-Type` or an unacceptable `Accept` is then rejected at handler mapping instead of in the advice. With the global advices of 5.5 the answer is still the same status (415 or 406) with a `ProblemDetail`, so no custom template is expected (Q25-7, to be confirmed by spike item a). |
| Filter answers | Partner `ApiKeyFilter` 401 on every partner operation, a `ProblemDetail` written by the filter with `instance` set from the request URI (outside MVC nothing fills it, V5-G11). |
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

- A separate, reviewed commit removes from the baseline what the code never produces, for example advice-level responses attached to every operation the advice cannot reach, and rewrites `*/*` media types to the media type actually produced.
- Each removal or rewrite names the code line or the run test that proves it. The absence of a test is never a proof: untested is not unreachable (V3-G15).
- openapi-diff treats an added or removed media type on an existing response as incompatible (from its source, not run; V3-G8). Spike item f runs the gate on exactly these deltas (`*/*` to `application/json` on the success responses; the error responses follow the approved baseline below). If it flags them, the normalized baseline carries the rewritten media types, and any remaining exemption is listed in the gate configuration with its proof.
- **Approved error-body change (V5-G2):** the code-first baseline has today's error bodies, so a specification with `ProblemDetail` can never pass the gate against it. Per provider: (1) the normalized code-first baseline is committed; (2) a separate commit edits only the baseline's error responses to the `ProblemDetail` schema and `application/problem+json`, referencing the user's decision Q25-5/Q25-8; (3) the gate runs the specification against (2). The error-body change stays in contract version 1 (`-api-v1.yaml`, `info.version` `1.0.0`): it is an approved exception to the version bump of 5.3, because no external consumer exists besides this repository's services; the ADR records it.
- The baseline is an input, not the completeness reference: springdoc does not see the filter, the framework answers or the passed-through statuses. The specification adds those responses (adding a response is compatible for openapi-diff), and D25-13 proves completeness.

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

### 5.5 Unified error body: `ProblemDetail` (Q25-5, Q25-8)

- **Type:** `org.springframework.http.ProblemDetail`, Spring's implementation of RFC 9457 (2023, obsoletes RFC 7807). There is no newer standard; Spring 7 keeps it, and `ErrorResponse` / `ErrorResponseException` are its throwing side. Jackson support: `ProblemDetailJacksonMixin` in spring-web 7.0.11 writes the extension properties at the top level; spike item j checks it with Jackson 3 on the server and the `restclient` side.
- **Media type:** `application/problem+json` on every 4xx and 5xx, also when the request `Accept` is `application/json` (the helper sets the content type explicitly; spike item i).
- **Fields:** `type` (a stable URI per error, for example `urn:ticket-service:error:10050`), `title`, `status` (the HTTP status), `detail`, `instance` (request path); extension properties:
  - `errorCode`: today's numeric codes, unchanged and still at the top level, so the code tables, `RemoteErrorCode.read`, `TicketApiAnswer.hasErrorCode` and the system tests' `errorCode` check keep working;
  - the transaction id under today's name per provider: `transactionId` in ticket-api and main-api, `paymentTransactionId` in core-api (V5-G8); a `null` value today stays an explicit `null` (the mixin writes extension properties `NON_EMPTY`, so spike item j decides whether the helper must force nulls, or the contract files state the field as absent);
  - `errorId` wherever today's body has an `id`: the generic 500 and the 400 of an invalid argument or an unreadable body (V5-G8).
  - `paymentStatus` on core-api's 409 of void and refund. Today that body is `PaymentStatusDTO` (`{status, errorCode, paymentTransactionId}`, `void-conflict-paid.json`) with the payment status in `status` (also `refund-conflict-not-found.json`, ...), which collides with the `ProblemDetail` `status` field (the HTTP status). `RemoteErrorCode.readStatus` reads `paymentStatus` (with the tolerant fallback below).
- **Removed from error bodies:** `success: false`, `message`, `id`, and the payment-status meaning of `status`. Success bodies keep their shape, `success: true` included (out of scope).
- **2xx answers stay as they are:** the 202 pending answer (20999 with `transactionId`) is not an error; RFC 9457 is for error answers.
- **One source per provider (V5-G1, V5-G15):** every advice, `ApiKeyFilter` and `SeatHoldExceptionHandler` build `ProblemDetail` through one helper in `lib/common`. The exception resolver takes the **first** applicable advice that has any matching method, not the most specific method across advices, so only one advice per application becomes global: the `BaseExceptionHandler` subclass with the lowest precedence (core-api `CoreApiExceptionHandler`, main-api `MainApiExceptionHandler`, partner `PartnerExceptionHandler`, ticket-api `TicketApiExceptionHandler`). It loses its `basePackages` and also handles mapping-level exceptions (404, 405, 406, 415). The specific advices (`SeatHoldExceptionHandler`, `ReservationExceptionHandler`) keep their `basePackages`, and `ReservationExceptionHandler` no longer extends `BaseExceptionHandler`, so it does not inherit `@ExceptionHandler(Exception.class)` and cannot take another advice's exceptions; its fallback is the global advice. A test per application sends each advice's exceptions from each controller and asserts the answering advice.
- **Framework answers (V5-G12):** the global advice overrides `handleExceptionInternal`, so the `ProblemDetail`s of `ResponseEntityExceptionHandler` go through the helper too: a project `type` and `title`, no `errorCode` (none exists for them), `application/problem+json`.
- **Invariant of the 500 answers (V5-G6):** main-api answers 202 for a ticket-api 5xx without `errorCode` (`TicketApiAnswer.hasErrorCode`). So the generic 500 carries `errorId` and never `errorCode`; ticket-api's `PARTNER_UNAUTHORIZED` 500 (`ReservationError:27`) carries `errorCode` 20999 and no `errorId`. A main-api contract test covers both.
- **Client side (V5-G3):** the generated `restclient` code never decodes error bodies, and its `ApiClient` mapper has no `ProblemDetailJacksonMixin`, so `getResponseBodyAs(ProblemDetail.class)` would drop the extension properties. Consumers keep reading error bodies as a JSON tree (`RemoteErrorCode`), with `errorCode` and `paymentStatus` at the top level. "Same type on both sides" holds for the specification and the server, not for the client's error path.
- **springdoc (V5-G9):** springdoc introspects Spring's `ProblemDetail` class and shows a `properties` map instead of the extension properties, so the runtime `/v3/api-docs` differs from the specification for every error response. Accepted and documented (spike item g checks the success responses only); `springdoc.override-with-generic-response=false` keeps the global advice from adding generic responses.
- **Consumers:** ticket-api reads `errorCode` and `paymentStatus` from the `ProblemDetail` of partner and core-api; main-api passes `application/problem+json` through unchanged.
- **Rollout (multi-pod, mixed versions during a deploy; V5-G4, V5-G5):**
  - `BaseExceptionHandler` is shared by all four providers, so switching it would switch them all in the first commit. Step 3 adds the helper and an opt-in hook with today's bodies as default; each provider opts in in its own commit, and the old path is removed in step 5.
  - The only reader that needs a tolerant form is `RemoteErrorCode.readStatus` in ticket-api: it reads `paymentStatus` and falls back to a textual `status`. No production code reads `success` or `message` of an error body; `errorCode` stays at the top level, so the other readers need no change.
  - Required deploy order: ticket-api with the tolerant `readStatus` before core-api's switch (the reconciler and the request flow read the 409 of void and refund). Conservative order for the rest: ticket-api before partner, main-api before ticket-api.
  - The fallback in `readStatus` is removed in a separate release, after every pod in every environment runs the switched core-api (step 5b). Before that, a revert of core-api is safe; after it, a revert of core-api is a forward fix.
- **Journal texts (V5-G7):** built from the application value as in D25-4, not from the `ProblemDetail`, so the journal rows of each provider's own errors do not change. Exception, accepted and recorded in the ADR: main-api journals the raw downstream body of a passed-through error (`MainApiExceptionHandler.handleDownstreamError`), so that row changes when ticket-api or core-api switches.
- **Affected (V5-G10, V5-G14):** the error contract files (4xx and 5xx only): core 13 of 24, partner 9 of 16, ticket 16 of 21, main 7 of 13. Not touched: the 200 and 202 files that carry `errorCode` or `success: false` (core `token-invalid.json` and `payment-status-*`, ticket `reserve-pending.json`, main `reservation-pending.json` and `reservation-no-answer.json`). Step 4.d lists the rewritten files by name in the commit description. Also the Postman error examples and the AsciiDoc error tables; the system tests' `Answer` already accepts a `ProblemDetail` (it reads the top-level `errorCode`, and a missing `success` counts as false), and the client contract tests stub `application/json` and assert by code, so both need at most a media-type update.
- **`instance` in main-api's pass-through (V5-G11):** a passed-through `ProblemDetail` carries ticket-api's or core-api's request path. main-api keeps it as received (pass-through means unchanged); the ADR records it.

## 6. Steps

Every build goes through `ticket-build` in a subagent. ITs need Docker.

**Step 1: spike on partner and one ticket-api operation (scratch branch, nothing merged).** Generate the server interfaces from draft specifications with D25-2 and check:

- (a) where `@RequestMapping` lands with `interfaceOnly` (`requestMappingMode`), and the `produces`/`consumes` it writes: the 406 and 415 answers before and after, on a real server (Q25-7);
- (b) the header parameters and the security schemes;
- (c) the `@` path;
- (d) `date-time` and `ZonedDateTime` against `reserve-success.json`;
- (e) Enforcer `dependencyConvergence` with the generator's runtime dependencies;
- (f) openapi-diff 2.1.7 on Java 25, run on the deltas of 5.2: the media type rewrite and the approved error-body baseline (V5-G2);
- (g) that `documentationProvider=springdoc` produces a runtime `/v3/api-docs` equal to the specification for the success responses (the `ProblemDetail` difference is accepted, 5.5);
- (h) the MockMvc response validator (D25-13) on Spring Boot 4, Jackson 3 and Java 25, including `application/problem+json`, response-only validation, the literal `@` path template, and Enforcer `dependencyConvergence` next to Jackson 3 (`swagger-request-validator` is built on Jackson 2 and is not in the local repository yet); fallback: a small validator on `com.networknt:json-schema-validator` (already in the local repository) in test scope;
- (i) the actual framework answers of one partner and one ticket-api operation on a running server: missing parameter, mistyped parameter, missing header, wrong `Content-Type`, wrong `Accept`, each with `Accept` absent, `*/*` and `application/json`; status, media type and body.
- (j) `ProblemDetail` through `schemaMappings` in the spring and `restclient` generators; its Jackson 3 serialization on the server (extension properties at the top level, explicit `null`s under `NON_EMPTY`); and a client round trip that reads `errorCode` and `paymentStatus` from the raw body (V5-G3).

Done when: the results are written into this plan.

**Step 2: ADR.**

- `specs/adr/NNNN-openapi-contract-first.md` (the next free number; add the index row) with:
  - R1, R2, D25-1 to D25-13, Q25-1 to Q25-7 and the spike results;
  - the body exceptions (D25-4) and the transport-level answers that are not declared (5.1), with the finiteness assumption of main-api's pass-through;
  - the deviations from the KB (Boot 4 options, `restclient`, the relative `inputSpec`);
  - the error-body exceptions (D25-4);
  - the change procedure (5.3);
  - rollback.
- It is written after the spike, so nothing in it changes after acceptance.
- Done when: the product owner accepts it.

**Step 3: shared build setup.**

- `lib/common`: the `ProblemDetail` helper and an opt-in hook in `BaseExceptionHandler`, with today's bodies as default, so nothing changes until a provider opts in (V5-G4).

- Changes:
  - the server execution template in `app/pom.xml` `pluginManagement`;
  - `openapi-diff-maven` in `app/pom.xml` `pluginManagement`;
  - JaCoCo and Pitest exclusions per D25-7.
- Done when: `ticket-build all` is green with no behavior change.

**Step 4: per provider, in the order partner, core-api, ticket-api, main-api.** One commit per provider (Q25-3).

**4.a Specification and baseline.**

- Capture and normalize the baseline (5.2) in its own reviewed commit before the provider commit.
- Write `src/main/resources/openapi/<svc>/<svc>-api-v1.yaml` from the baseline and the code, per 5.1, D25-8 and D25-11.
- Response inventory: per operation, a table in the commit description of every status, its source (controller, advice, filter, `BaseExceptionHandler`, framework, downstream) and its body schema, built from the code, not only from the baseline.
- Done when: the specification validates (the generator's `validateSpec`), openapi-diff against the approved baseline (5.2) reports nothing incompatible, and the specification contains no `default` response, free-form body or `*/*` media type (a grep).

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

- The success contract files stay unchanged. The error contract files are rewritten to `ProblemDetail` (5.5), each reviewed against the old file: same status, same `errorCode`, same transaction id under its provider's name (5.5); `instance` and `errorId` are compared by pattern, not by value.
- The existing test classes change only in wiring, imports and the response-validation hook: `@Import` of the mappers (TEST-REST-001), and the fixtures use the application DTOs or JSON.
- The token header cases of ADR-0013 (`shouldTreatNonLowerCaseTokenHeaderAsMissing*`, `shouldRejectRepeatedTokenHeaderAsInvalid*`) stay unchanged and pass against the generated interfaces.
- New (D25-13): the response validation hook, the manifest `responses.yaml` and its test, the generated negative cases, and the `RANDOM_PORT` real-server test.
- New contract files for the declared responses no contract file covers today (expected: the framework answers, some passed-through statuses of main-api, partner 401 per operation). They record today's behavior; adding them is not a contract change, but the product owner is informed of the list.
- Done when: every success contract file of the provider passes unchanged, every rewritten error contract file passes, and the four D25-13 checks are green.

**4.e Client library.**

- `inputSpec` per Q25-2; the `swagger.json` is deleted.
- The wrapper follows the new API class names; partner's `x-api-name` handling per 5.1.
- main-api (D25-12): new module `lib/main-api-client` (generation, a thin wrapper like the others, client contract tests reading main-api's contract files), added to `lib/pom.xml`.
- Done when: the client contract tests pass, with only import or wiring changes for the existing clients; the new main-api client is covered by its own client contract tests (no JaCoCo or Pitest gate, D25-12).

**4.f Consumers.**

- The consumers of this client map its models at their gateways or wrappers (D25-4):
  - partner: ticket-api;
  - core-api: ticket-api and main-api;
  - ticket-api: main-api.
- This is the largest work item, in ticket-api above all: services, `ReservationSettlement` and tests move from `partner.client.model` to ticket-api application models, under the 97% JaCoCo and Pitest gates. The core-api client models move too: in ticket-api `CommonServiceImpl` (token check) and `ReconciliationHandler` (payment status) read them outside a gateway; in main-api `TokenValidationServiceImpl` does (§2).
- Done when: the grep rule of D25-4 holds for the consumer.

**4.g Gate.**

- openapi-diff runs in the provider's `verify` phase.
- Done when: `ticket-build all` with Docker is green.

**Step 5: clean-up.**

- Remove the opt-in hook and the old error-body path of `BaseExceptionHandler`.
- Step 5b, a separate release after every pod in every environment runs the switched core-api: remove the `status` fallback of `RemoteErrorCode.readStatus` (5.5).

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
- `docs/frontend/frontend-brief.md`: the descriptor table (section 4.1) points to the static main-api specification instead of `/v3/api-docs` and the removed `swagger.json` files; the error body description (sections 4.2 and 4.3) shows the `ProblemDetail` shape; section 4.5 drops the T-25 row.
- The Postman error examples and the AsciiDoc error tables show `ProblemDetail` (5.5); the system tests' `Answer` reads the `ProblemDetail` body.
- `TODO.md`: T-25 done.
- Done when: the documentation review finds no statement that contradicts the code.

**Step 7: verification.** `ticket-build all` with Docker, the system tests, then Pitest.

## 7. Rollout and rollback

- **Rollout:** each provider ships alone. Its success answers are unchanged (D25-1 and the gate); its error answers switch to `ProblemDetail`, so the deploy order of 5.5 applies: the consumer (with its tolerant reader) before the provider. Mixed versions are compatible only in that order.
- **Rollback:**
  - Deploy order of a revert: the provider first, then its consumers. After step 5b, a revert of core-api is a forward fix (5.5).
  - Revert the provider's commit. It holds the provider, its client library and the consumer adaptations (Q25-3).
  - Providers migrated later depend on the earlier ones' client names, so revert in reverse order: main-api, ticket-api, core-api, partner.
  - D25-8 keeps the client names stable, which limits a revert to the reverted provider.
- **No database or message change.**

## 8. Verification (Definition of Done)

- The ADR is accepted.
- Every REST controller implements a generated interface from a versioned specification under `src/main/resources/openapi/`.
- Every REST provider, main-api included, has a client library generated from its specification (R1).
- Every specification declares every possible response with its body (R2): no `default`, no free-form body; the D25-13 validation and coverage tests are green for every provider.
- The contract-change TODOs that R2 made visible are recorded in `TODO.md`.
- The greps of step 5 are empty; no hand-written error DTO is left; every error answer is a `ProblemDetail` built by the `lib/common` helper; the only body not built by the provider itself is main-api's pass-through (ADR).
- openapi-diff finds no incompatible change against the normalized baselines.
- Every success contract file passes unchanged; every error answer is a `ProblemDetail` and its contract file was reviewed against the old one (same status, `errorCode`, `transactionId`); no hand-written error DTO is left; the tolerant readers are removed.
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
| A global advice resolves exceptions without a handler; one global advice per application keeps the advice order correct | verified in bytecode (V5 validation), not run | Spike item i; the per-application advice test of 5.5. |
| The generated `produces`/`consumes` change the 406 and 415 answers | mechanism verified, end-to-end not run | Spike item a; Q25-7. |
| The `ProblemDetail` mixin writes extension properties `NON_EMPTY`, so explicit `null`s may disappear | suspected | Spike item j; contract files state absent or null explicitly. |
| A MockMvc response validator that supports Boot 4 and Jackson 3 exists | not checked | Spike item h; fallback in item h. |
| The new contract files for undeclared responses and the main-api client are extra work | known | Estimate driver next to 4.f. |
| The runtime `/v3/api-docs` shows Spring's `ProblemDetail` shape, not the specification's | suspected (springdoc introspection) | Accepted and documented (5.5). |

## 10. Open questions (versions 3 and 4)

| ID | Question | Recommendation |
|---|---|---|
| Q25-7 | The generated interfaces declare `produces`/`consumes` (V3-G1), which moves the 406 and 415 rejections from the advice to the handler mapping. Keep the wire with a custom template, or accept? | Expected to need no decision: with the global `ProblemDetail` advices (5.5) the status and body stay the same. Spike item a confirms it; if it does not, a custom `api.mustache` without `produces`/`consumes` is the fallback. |
