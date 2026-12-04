# T-25 plan: OpenAPI contract-first REST APIs

- Status: draft; the open questions of section 4.2 were decided by the user on 2026-12-04
- Date: 2026-12-04
- Source: [TODO.md T-25](../../TODO.md) (critical)
- Door:
  - The development process (contract-first, where the specifications live, how clients get them) is a decision that is hard to reverse, so it needs an ADR (step 1).
  - The wire contract does not change in this plan: every contract file passes unchanged. Each service can switch on its own, and a switched service can be reverted with a code revert.
  - Path versioning (`/v1`) would be a one-way door; it is a separate question (Q25-1).

## 1. Goal and scope

Goal: every REST provider has a versioned OpenAPI specification as the single source of its contract. Server interfaces and models are generated from it, and the client libraries are generated from the same file. A provider change that drifts from its clients no longer compiles, or fails a test.

In scope: the four REST providers (partner, core-api, ticket-api, main-api) and the three client libraries (`lib/partner-api-client`, `lib/core-api-client`, `lib/ticket-api-client`).

Out of scope:

- Changing any path, status code, error body, header or field. That would be a contract change and needs the product owner, so it gets its own TODO.
- `/v1` paths, unless Q25-1 decides otherwise.
- journal-api, which has no REST API. The RabbitMQ message contract stays as it is.

## 2. Current state (checked on 2026-12-04)

**Providers and endpoints:**

| Provider | Endpoints | Peculiarities |
|---|---|---|
| partner | `GET /getEvents`, `GET /getEvent/{id}`, `POST /hold\|confirm\|cancel/event/{eventId}/seat/{seatCode}` | `eventId` and `seatCode` are strings parsed in code (`"abc"` gives 422 90001, not 400). Required headers `x-api-name` and `x-transaction-id` (1-64 characters, checked in code). Authentication is `ApiKeyFilter` (`x-api-name`, `x-api-key`, 401 body written by the filter). The generic `DataDTO<T>` is used as `EventDataDTO` and `EventDetailsDataDTO`. Timestamps are epoch-millisecond `Long`s. |
| core-api | `POST /token/validate/{userId}`, `POST /pay`, `GET /pay/{transactionId}`, `POST /pay/{transactionId}/void`, `POST /pay/{transactionId}/refund` | The headers come in as `@RequestHeader Map` (`x-user-token`, missing means 10050 in code). No Bean Validation; `PaymentController.validateParameters` gives 10104. Statuses 200, 400, 401, 409, 500 with three body types (`PaymentResponseDTO`, `PaymentStatusDTO`, `ErrorMessage`). |
| ticket-api | `POST /reserve/event/@{eventId}/seat/@{seatCode}?userid&cardid`, `GET /partner/event/all?userid`, `GET /partner/event/{id}?userid` | A literal `@` in the path. Statuses 200, 202, 400, 401, 409, 503. The event endpoints return the partner client's generated models directly. `ZonedDateTime` fields. |
| main-api | `GET /events/all?userid`, `GET /events/{id}/details?userid`, `POST /reservation?eventid&seatcode&userid&cardid` | Returns the ticket-api client's models directly. Passes ticket-api's and core-api's error status and body through as a raw string (`MainApiExceptionHandler:47-56`). Maps transport failures to 202 20999. |

**Documentation and clients:**

- **springdoc** 3.1.1 derives `/v3/api-docs` from `@Operation` and `@ApiResponse` annotations on controllers and advices (`lib/common` `BaseExceptionHandler` too).
- **Client libraries:**
  - generate from a hand-kept `swagger.json` (OpenAPI 3.0.1, springdoc output) with openapi-generator 7.28.0: `java`, `library=restclient`, `useSpringBoot4`, `useJackson3`, `useJakartaEe`, `openApiNullable=false`, `generateSupportingFiles=true`;
  - the files already drift from the code (for example core `/pay` lists a 422 the code no longer produces);
  - the API class names come from springdoc tags (`PaymentControllerApi`, `SeatHoldControllerApi`, ...);
  - the wrappers (`CoreApiClient`, `PartnerClient`, `TicketApiClient`) and their configuration classes use them.

**Contract tests:**

- `@WebMvcTest(controllers = XController.class)` with MockMvc, comparing with JSONAssert `NON_EXTENSIBLE`.
- Files: core 24, partner 16, ticket 21, main 13.
- The client contract tests (WireMock) read the provider's contract files by relative path (`../../app/<svc>/src/test/resources/contract/...`).

**Build:**

- No `pluginManagement` or `dependencyManagement` in the root POM.
- Enforcer `dependencyConvergence` runs at `validate`.
- Checkstyle runs at `validate`, before generation, so generated code is not checked.
- JaCoCo and Pitest exclude `**/model/**` and `*Controller*` by pattern; nothing excludes `target/generated-sources` explicitly.

**Paths:** no `/v1` anywhere. ADR-0008 fixes the implemented paths and requires a new ADR with versioned paths or a transition period for a later alignment.

**KB rules:**

- **BAS-API-001:** contract-first is a MUST. Specifications live under `src/main/resources/openapi`. Interfaces and models are generated in `generate-sources`. Controllers stay thin. Generated types are mapped at the boundary and never become domain models.
- **RES-OPENAPI-001:**
  - the file name carries the API and the contract version;
  - explicit packages;
  - servers are generated without supporting files;
  - a change of required, enum, nullability, format, path or error wrapper needs a compatibility review.
- **RES-OPENAPI-002:**
  - server options `spring`, `interfaceOnly`, `useSpringBoot3`, `skipDefaultInterface`, `useJakartaEe`, `documentationProvider=springdoc`;
  - client `resttemplate`;
  - a copied downstream specification keeps the provider version in its file name and is never edited;
  - `/v1` paths.
- **MAVEN-GENERATION-001 to 003:** inputs come from the module's `src/main/resources`, output goes under `target/generated-sources`, one execution per contract with a stable id.
- **MAVEN-COVERAGE-001:** only generated code is excluded from coverage, with narrow patterns.
- **Test guideline §12:** test the controllers through the generated interface; do not test generated models.
- **Stale for this stack:** `useSpringBoot3` and `resttemplate` predate Boot 4. The project keeps `useSpringBoot4`, `useJackson3` and `restclient`, and the ADR records the deviation.

## 3. Independence from the other TODOs

This plan starts from the current `master` and needs no other TODO first.

- **T-29 (BigDecimal):** each specification describes the types the code has when the service is migrated: `integer` today, `number` if T-29 landed first. Neither order blocks the other. If T-29 lands later, it edits the specifications instead of `swagger.json`, as T-29's plan states.
- **T-27 (MapStruct):** the boundary mappings (step 4.c) are handwritten by default. If T-27 landed first, they are MapStruct mappers. The plan does not depend on it.
- **T-28 (trace id):** `x-trace-id` is handled by a filter and an interceptor, not by operation signatures, so the specifications do not list it. A specification may describe it as a documented optional header later; that changes no generated signature.
- **T-23 (header case):** the generated interfaces take headers as single `@RequestHeader` parameters, which ignore case. So the migration also fixes T-23 for the migrated controllers. T-23 stays open until all four services are migrated, or until it is fixed on its own; either order works.

## 4. Decisions

### 4.1 Decided

| ID | Decision | Source |
|---|---|---|
| D25-1 | The wire contract stays exactly as it is: every contract file passes unchanged, and every specification is compared against the code-first baseline with openapi-diff (no incompatible change). | TODO T-25, CLAUDE.md |
| D25-2 | Server generation: `spring`, `interfaceOnly=true`, `skipDefaultInterface=true`, `useSpringBoot4=true`, `useJackson3=true`, `useJakartaEe=true`, `documentationProvider=springdoc`, `useTags=true`, `useResponseEntity=true`, `openApiNullable=false`, `generateSupportingFiles=false`, explicit `apiPackage` and `modelPackage` (`...<service>.api.generated` and `...<service>.api.generated.model`), output under `target/generated-sources/openapi`. | KB RES-OPENAPI-002 adapted to Boot 4 |
| D25-3 | Client generation stays `java`, `restclient`, with the current options, and `inputSpec` points to the provider's specification (Q25-2 decides how). | this plan |
| D25-4 | Generated models are transport types only. Each provider maps them to its application DTOs in the controller layer (a `*TransportMapper` per controller). ticket-api and main-api stop returning the client models of their downstream service: each answer is mapped from the downstream client model to the service's own generated model. | BAS-API-001 |
| D25-5 | The served documentation is the static specification: `springdoc.api-docs.enabled=false` and `springdoc.swagger-ui.url=/openapi/<file>`. The springdoc annotations on controllers and advices are removed. | this plan |
| D25-6 | Specifications are OpenAPI 3.0.3, because openapi-diff has not confirmed 3.1 support. The file name is `<api>-api-v<major>.yaml` and `info.version` is the contract version (`1.0.0`), independent of the application version. | RES-OPENAPI-001 |
| D25-7 | Coverage: JaCoCo and Pitest exclude only the generated packages (`**/api/generated/**`), not hand-written code. This is MAVEN-COVERAGE-001, not a weakening of the gates; the mappers are counted. | KB |

### 4.2 Decided by the user (2026-12-04)

| ID | Question | Decision |
|---|---|---|
| Q25-1 | Path versioning (`/v1`, RES-OPENAPI-002). | Not in this TODO (recorded as T-30). Keep the paths (ADR-0008). The version is in the file name and `info.version`. `/v1` is a separate later decision with a transition period, recorded as a new TODO. Introducing it now would break every caller, the Postman collection and every client contract test, on top of a large refactoring. |
| Q25-2 | How a client library gets its provider's specification. | (a), as recommended: the client's `inputSpec` reads the provider's file directly by relative path (`../../app/<svc>/src/main/resources/openapi/...`). It is the single source with zero copy and zero drift, and it is the same coupling the client contract tests already have. The deviation from MAVEN-GENERATION-001 is recorded in the ADR. Alternatives: (b) the provider attaches the file as an artifact (`build-helper:attach-artifact`, classifier `openapi`) and the client unpacks it. This is KB-clean, but a client module can then only build after the provider's `package` phase, and `-pl` runs break. (c) A versioned copy in the client, compared with the provider file in a test. This follows RES-OPENAPI-002 literally, but has two files to keep equal. |
| Q25-3 | Migration granularity. | As recommended: one provider per commit (or a small series), in the order partner, core-api, ticket-api, main-api. Each step is deployable on its own, because the wire contract does not change. The alternative is one big change, which is harder to review and revert. |
| Q25-4 | Bean Validation in the generated interfaces. | As recommended: `useBeanValidation=false`. Optionality in the specifications mirrors today's behavior: the business checks stay in code and answer with today's error codes (10104, 90001, ...). With `true`, Spring rejects a missing field with `MethodArgumentNotValidException`, so the error body changes, which is a contract change. Constraints are still documented in the schemas (`required`, `minLength`, ...) only where the code already rejects with the same status and body; otherwise they go into the description. |

## 5. Design notes per peculiarity

| Peculiarity | Handling in the specification and code |
|---|---|
| `x-user-token` read from a header map | An optional header parameter `x-user-token` on every operation that reads it. The generated signature has `@RequestHeader(value = "x-user-token", required = false) String`. Missing still gives 10050 in code. |
| Partner `ApiKeyFilter` | Two `apiKey` security schemes (`x-api-name`, `x-api-key`) and a `401` response with `PartnerErrorDTO` on every operation. The filter stays and keeps answering before the controller. `x-api-name` is also a required header parameter where the controller reads it today. |
| Partner `eventId` as string | `type: string` path parameters, so a non-numeric value still reaches the code and answers 422 90001. |
| ticket-api literal `@` in the path | Kept as is (`/reserve/event/@{eventId}/seat/@{seatCode}`). The step 2 spike confirms that the generator and the Spring mapping accept it. If they do not, the controller keeps its hand-written mapping for that operation and the ADR records it. |
| Several response bodies per operation | All declared per status in the specification. The generated method returns `ResponseEntity<SuccessType>`; error bodies keep coming from the exception handlers, and the contract tests check them. |
| main-api pass-through errors | A `default` response with a free-form JSON body. The specification states that downstream bodies are passed through. |
| `ZonedDateTime` (ticket-api, main-api) | `format: date-time`. A `typeMappings` entry keeps `ZonedDateTime` if the step 2 spike shows that `OffsetDateTime` serializes differently. Contract tests decide. |
| Generic `DataDTO<T>` | Explicit `EventDataDTO` and `EventDetailsDataDTO` schemas with `success` and `data`. |
| `boolean success` (primitive, always present) | `required: [success]` in the response schemas, so the generated field is never omitted. |
| Operation ids and tags | Operation ids keep the current springdoc ids, so the generated client method names stay where possible. Tags name the new API classes (`PaymentApi`, `SeatHoldApi`, ...). The client wrappers follow the new names. |
| Controller class names | Kept, because the contract tests reference them in `@WebMvcTest(controllers = ...)`. |

## 6. Steps

Every build goes through `ticket-build` in a subagent. The first generation run needs `--online` only if a new artifact (openapi-diff plugin) is missing locally.

**Step 1: ADR.**

- `specs/adr/NNNN-openapi-contract-first.md` with:
  - D25-1 to D25-7 and Q25-1 to Q25-4 as decided;
  - the deviations from the KB (Boot 4 options, `restclient`, the Q25-2 choice);
  - the per-service rollout;
  - rollback by revert.
- Done when: the product owner accepts it.

**Step 2: spike on partner (throw-away branch or scratch module, nothing committed).**

- Generate the server interfaces from a draft partner specification with D25-2.
- Check:
  - (a) where `@RequestMapping` lands with `interfaceOnly` and `requestMappingMode`;
  - (b) the header and security parameters;
  - (c) the `@` path (ticket-api draft operation);
  - (d) `date-time` mapping and its serialization against `reserve-success.json`;
  - (e) Enforcer `dependencyConvergence` with the generator's runtime dependencies (`swagger-annotations`, `jakarta.validation-api`);
  - (f) openapi-diff 2.1.7 on Java 25 against a springdoc baseline.
- Done when: the final options are written into this plan and the ADR.

**Step 3: shared build setup.**

- Changes:
  - root `pluginManagement` for `openapi-generator-maven-plugin` (server execution template with D25-2) and `openapi-diff-maven`;
  - JaCoCo and Pitest exclusions for `**/api/generated/**` (D25-7);
  - a baseline file per provider, `src/test/resources/openapi-baseline/<svc>-code-first.json`, captured from the current code's `/v3/api-docs` by a one-off test or curl against compose, and committed.
- Done when: the build is unchanged in behavior.

**Step 4: per provider, in the order partner, core-api, ticket-api, main-api (Q25-3).** Each provider is its own commit and passes its own verification.

- **4.a Specification:** `src/main/resources/openapi/<svc>/<svc>-api-v1.yaml`, written from the baseline and the code, cleaned of the springdoc quirks (for example header parameters with `content` instead of `schema`). Every status and body the code produces is declared, and none that it does not produce.
- **4.b Generation:** one execution with id `<svc>-api-v1` in the provider POM.
- **4.c Controllers:** implement the generated interface; keep their class names; delete the springdoc annotations; map generated models to the application DTOs in a `*TransportMapper` (unit tested; counted for JaCoCo and Pitest).
- **4.d Documentation:** the static specification is served (D25-5). Partner's `ApiKeyFilter` opens the new static path.
- **4.e Client library:** `inputSpec` per Q25-2; the hand-kept `swagger.json` is deleted; the wrapper class follows the new API class names; the client contract tests pass unchanged.
- **4.f Consumers:**
  - partner client: ticket-api;
  - core client: ticket-api and main-api;
  - ticket client: main-api.

  The consumers adapt to the new client API class names. ticket-api (after its own step 4) and main-api map the downstream client models to their own generated models (D25-4).
- **4.g Compatibility gate:** openapi-diff from the baseline to the new specification finds no incompatible change (`failOnIncompatible=true`), as a build step.
- **Done when:** every contract test of the provider and of its client passes unchanged; `ticket-build all` with Docker is green.

**Step 5: clean-up.**

- No `swagger.json`, no hand-written transport DTO, and no springdoc annotation left; a grep check.
- The baseline files stay as the "previous version" of the openapi-diff gate. From now on, a specification change is checked against the last released file.

**Step 6: documentation and follow-ups.**

- AsciiDoc: replace the swagger.json workflow (`ticket_service_documentation.adoc:224,237`) with the contract-first workflow.
- `knowledge/`: how to change a contract (edit the specification, run the diff gate, get approval for an incompatible change).
- `TODO.md`: mark T-25 done (T-30 holds `/v1`); close T-23 if all its controllers were migrated.

**Step 7: verification.** `ticket-build all` with Docker, the system tests, then Pitest at the end of the TODO.

## 7. Rollout and rollback

- **Rollout:** each provider ships alone. Its wire behavior is unchanged (D25-1 and the openapi-diff gate), so the deploy order of services does not matter and mixed versions are compatible.
- **Rollback:** revert the provider's commit. The client library of a reverted provider must be reverted with it, because it generates from that provider's file. They are one commit (step 4.e), so one revert covers both.
- **No database or message change.**

## 8. Verification (Definition of Done)

- The ADR is accepted.
- Every REST controller implements a generated interface from a versioned specification under `src/main/resources/openapi/`.
- The client libraries are generated from those specifications.
- No `swagger.json`, hand-written transport DTO or springdoc controller annotation is left.
- openapi-diff finds no incompatible change against the code-first baseline.
- Every contract file passes unchanged.
- `ticket-build all` with Pitest is green.

## 9. Risks and unverified assumptions

| Item | Status | Handling |
|---|---|---|
| The generator output with `useSpringBoot4` and `useJackson3` (mapping placement, header parameters, `@` path, date-time) | documented options, output not seen | Step 2 spike. |
| Enforcer `dependencyConvergence` fails on the generator's runtime dependencies | plausible | Step 2 e: manage the versions in the root POM; never weaken the rule. |
| openapi-diff 2.1.7 runs on Java 25 and handles 3.0.3 | inferred | Step 2 f. Fallback: a test that compares the runtime document with the specification (springdoc on a test profile). |
| The pass-through mapping in ticket-api and main-api is the largest hidden work item (new mappers, tests, 97% gates) | known | Planned in 4.c and 4.f; it is the main estimate driver. |
| The springdoc baseline itself documents quirks (an extra 422) that the code does not produce | known | The specification follows the code and the contract tests. A baseline entry the code never produced is removed and noted in the commit, not treated as an incompatible change. |
| The KB options are stale for Boot 4 | known | The ADR records the deviation. A KB update proposal (project-independent) is a separate lessons-learned item. |
| Relative `inputSpec` path (Q25-2 a) couples the module layout | accepted if chosen | Documented in the ADR; the reactor builds the providers' files without a `package` dependency. |
