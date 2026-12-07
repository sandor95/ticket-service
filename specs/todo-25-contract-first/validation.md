# T-25 plan validation (2026-12-04)

The plan was reviewed adversarially by an independent reviewer (subagent), with read-only access to the code, the knowledge base and the library bytecode. I then re-checked the marked items in the code.

Status legend:

- **V:** verified by the reviewer.
- **V2:** re-checked by me.
- **S:** suspected.

## Gaps

| # | Sev. | Plan part | Gap | Fix to the plan | Status |
|---|---|---|---|---|---|
| G1 | blocker | D25-5, 4.d | `springdoc.api-docs.enabled=false` also switches off Swagger UI: `SpringDocConfiguration` is conditional on that property, and `SwaggerConfig` depends on it. Files under `src/main/resources/openapi/` are not a static location, so `/openapi/<file>` answers 404. Unlisted consumers of `/v3/api-docs` and Swagger UI: the Postman "OpenAPI yml" request (`tools/…postman_collection_v2_1.json:593`), `README.md:35-40`, AsciiDoc `:51`, `ApiKeyFilterTest:70`. | Pick one and record it in the ADR: (a) keep springdoc and point `swagger-ui.url` at the spec; the runtime document then comes from the generated interfaces. (b) Serve the YAML as a static resource and remove springdoc. List every consumer in step 6. | V, V2 (Postman) |
| G2 | major | D25-4, steps 4, 5 | ticket-api uses partner client models beyond its controllers. It breaks BAS-API-001 (a MUST): generated types become domain types. Affected: `ReservationServiceImpl`, `ReservationSettlement`, `SeatGateway`, `PartnerGateway`, `EventQueryService(Impl)`, `EventConverter`. | Add a mapping at the gateway boundary to ticket-api's step, with its services, tests and Pitest work, or record an ADR exception and a follow-up TODO. | V, V2 |
| G3 | major | D25-4, step 5, DoD | "No hand-written transport DTO" has no scope. Services and exceptions return transport DTOs (`PaymentStatusDTO`, `TokenValidationResultDTO`, `PaymentRequestDTO`). The advices return hand-written error bodies, and `ErrorMessage` lives in `lib/common`, where per-service generated models cannot be used. | List every DTO with a decision (keep as application DTO, rename, or replace). Decide whether the advices build generated error models. Record `ErrorMessage` as an exception in the ADR. | V |
| G4 | major | step 4, done when | "Every contract test passes unchanged" cannot hold. `@WebMvcTest` slices need the mappers imported (`@Import`), and the test fixtures import DTOs that step 5 deletes. The client tests compile against generated names (`EventDTO`, `SeatDTO`, `TicketStatusDTO.StatusEnum`, wrapper signatures). | Reword to "contract files unchanged; test classes change only in wiring and imports". Add a rule that schema names, inline enums and operation parameter order are preserved. | V |
| G5 | major | step 3 | A root `pluginManagement` execution is merged into every module that declares the plugin. The three client libraries would then also run the server execution. | Put the server execution template in `app/pom.xml` `pluginManagement`, or keep only shared configuration at the root. | V (Maven inheritance) |
| G6 | major | step 3, D25-1, D25-6 | The baseline is not reproducible: springdoc 3.1.1 emits OpenAPI 3.1 by default, while the plan specifies 3.0.3. The advice-level responses and `*/*` media types make the diff noisy. The capture method, profile and server URL are not fixed. Capturing all baselines in step 3 goes stale if T-29 lands first. | Capture per provider inside its own step 4, with `springdoc.api-docs.version=openapi_3_0`, through a committed test that writes the file. Normalize in a separate, reviewed commit, where each removed entry cites a contract test. | V (version), S (noise) |
| G7 | major | §3, steps 5, 6 | There is no procedure for an approved incompatible change. T-29's `integer` to `number` would fail `failOnIncompatible`, and "last released file" is undefined. | Define how the baseline advances: replaced in the same commit, with a reference to the product owner's approval. Define what "released" means. | V |
| G8 | major | steps 1, 2 | An accepted ADR is immutable (`specs/adr/README.md`), but step 2 writes its results into the ADR. | Run the spike before the ADR, or keep the ADR `proposed` until after step 2. Add the ADR index row. | V |
| G9 | minor | D25-5, step 5, DoD | The springdoc leftovers are scoped three different ways. Unlisted: `@OpenAPIDefinition` on the application classes (8 hits), `@Schema` on DTOs, `BaseExceptionHandler` and its `provided` springdoc dependency, springdoc in the client libraries, journal-api and system-test. | One list and one wording. | V, V2 |
| G10 | minor | §7 | Rollback assumes one commit per provider, while Q25-3 allows a small series. Reverting partner after ticket-api breaks ticket-api's mappers. | State "one commit per provider; revert in reverse order". | V |
| G11 | minor | — | The journal text embeds DTO `toString()` (`PaymentController.createJournalContent`, `CoreApiExceptionHandler`, `TokenValidationController`, `MainApiExceptionHandler`). Generated models print multi-line `class X {…}`, so the stored journal rows change. | Keep the format explicitly, or record the change. | V |
| G12 | minor | §5 partner | The partner `swagger.json` has no `x-api-name` parameter; it is hand-trimmed, not raw springdoc output. Declared in the spec, it adds a client method parameter and `ApiKeyAuth` to `ApiClient`. | `PartnerClient` passes the constant; add a test that the header is sent once. | V/S |
| G13 | minor | — | `currency` is an enum in Java and a string in the documentation. An unknown value answers 400 `ErrorMessage` today. | Decide between `string` plus a mapper that keeps the 400, and `enum`, which narrows the request in openapi-diff. | V |
| G14 | minor | §5 | `required: [success]` does not guarantee a value: generated models serialize nulls anyway. The same applies to partner `SeatDTO.reserved`. | The mapper guarantees the value; the schema only documents it. | V |
| G15 | minor | §2, §3 | Factual errors: ticket-api also answers 404 (20001) and 500. core-api has a fourth body type (`TokenValidationResultDTO`). "1-64" applies only to `x-transaction-id`. T-23 also concerns ticket-api's `@RequestHeader Map`, and closing T-23 needs a differently cased header test. | Correct the text; add the T-23 test to the step 4 of each provider that closes it. | V |
| N1 | nit | D25-2, D25-7 | The package `...<service>.api.generated` is ambiguous. Pitest needs class-glob syntax (`hu.otp.**.generated.*`). `skipIfSpecIsUnchanged` and `generateModelDocumentation=false` (MAVEN-GENERATION-003) are missing. | Name the packages; use the right glob; add the options. | V |
| N2 | nit | — | Overlap with T-28 in `*ClientConfiguration` and `ApiKeyFilter`. It is a merge-order issue, not a dependency. | Note it in §3. | V |
| N3 | nit | 4.a, 5, 6 | Missing done-when criteria: spec validation, grep patterns, documentation. | Add them. | V |

## Claims confirmed

- No reactor cycle; a relative `inputSpec` needs no build order.
- No root `pluginManagement`; Enforcer and Checkstyle run at `validate`.
- The client generator options.
- The contract test mechanism and file counts (24/16/21/13).
- The endpoints, the literal `@` path, the query names.
- The pass-through models and main-api's 202 20999.
- No `/v1` anywhere.
- Today's DTOs serialize nulls the same way the generated models do.
- main-api already serializes `OffsetDateTime` against the contract files, which lowers the risk of spike item (d).

## Resolution (plan version 2, 2026-12-04)

Every gap is addressed in [plan.md](plan.md) version 2:

| Gaps | Where in version 2 |
|---|---|
| G1 | D25-5: springdoc stays and documents the generated interfaces; spike item g; step 6 |
| G2 | D25-4 outbound rule; step 4.f |
| G3 | D25-4 (application DTOs and error-body exceptions); §2 inventory |
| G4 | D25-8; step 4.d |
| G5 | D25-2 (template in `app/pom.xml`) |
| G6 | §5.2 |
| G7 | §5.3 |
| G8 | steps 1 and 2 swapped |
| G9 | §5.4; step 5 greps |
| G10 | §7 |
| G11 | D25-10 |
| G12 | §5.1 partner `x-api-name` |
| G13 | D25-9 |
| G14 | §5.1 always-present fields |
| G15 | §2; §3 T-23; step 4.d |
| N1-N3 | D25-2, D25-7, D25-8; §3 T-28; done-when criteria in steps 4.a to 6 |

## Validation of version 3 (2026-12-07)

Version 3 added the user's requirements R1 (specification, generated server and generated client for every REST API) and R2 (every response code with its body). An independent reviewer (subagent) checked it against the code, spring-webmvc 7.0.11 bytecode and the openapi-generator 7.28.0 templates, read-only. I re-checked G1 (template lines, package-scoped advices), G6, G9 and G13 in the code.

| # | Sev. | Plan part | Gap | Fix in version 4 | Status |
|---|---|---|---|---|---|
| V3-G1 | blocker | D25-1, 5.1 | The generated interfaces write `produces`/`consumes` (`JavaSpring/api.mustache:264-267`); today's mappings have none. A wrong `Content-Type` or `Accept` is then rejected at handler mapping, where no package-scoped advice applies, and answers Boot `/error` JSON instead of 415 `ProblemDetail`: a wire change. | 5.1 row; spike item a; Q25-7 (recommended: custom template without `produces`/`consumes`). | V, V2 (mechanism); S (end-to-end) |
| V3-G2 | major | 5.1 | The `ProblemDetail` inference is partly wrong: partner hold/confirm/cancel answer a missing header with 400 `ErrorMessage` (`SeatHoldExceptionHandler`); mapping-level answers skip the advices; the `ProblemDetail` media type depends on `Accept`. | 5.1 row rewritten per source; spike item i. | V |
| V3-G3 | major | D25-13 | MockMvc does not run the `/error` dispatch, so `sendError` answers have no body there. | D25-13 check 4 (`RANDOM_PORT`). | V |
| V3-G4 | major | D25-13 | Nothing proves "reachable ⊆ declared"; coverage per (operation, status) ignores `oneOf` branches and media types. | D25-13 check 3 (generated negative cases); manifest per (operation, status, media type, branch). | V |
| V3-G5 | major | D25-13 | The coverage mechanism is undesigned: contract files carry no operation or status, one file serves several operations, pairs span several test classes. | D25-13 check 2 (manifest `responses.yaml`, aggregating listener). | V |
| V3-G6 | major | §2, 5.1 | main-api: 202 20999 only on `/reservation`; the event endpoints answer 500 `ErrorMessage` for a transport failure and pass ticket-api 500/503 through; every passed body is relabelled `application/json`; the union is finite only under assumptions. | §2 corrected; 5.1 row; inventory in step 4.a; assumption in the ADR. | V, V2 |
| V3-G7 | major | D25-11, 5.1 | `oneOf` needs exactly one matching branch; `{success:false,errorCode}` also matches open success schemas. The `restclient` generator falls back to a merged POJO without `x-is-one-of-interface`. | D25-11 (closed, disjoint branches; split dual-use schemas); spike item b. | V (schemas), S (generator) |
| V3-G8 | major | 5.2 | openapi-diff flags added or removed media types on an existing response, so `*/*` rewrites and an added `problem+json` would fail the gate. | 5.2; spike item f. | S |
| V3-G9 | major | D25-4, D25-10 | Advices journal the `toString()` of their bodies (`MainApiExceptionHandler:43`, `:66`, `CoreApiExceptionHandler`); generated models would change the journal rows. | D25-4 journal rule. | V, V2 |
| V3-G10 | minor | D25-4 rule | Advices and filters import generated models, so the step 5 grep would fail by design. | Allowlist extended. | V |
| V3-G11 | minor | D25-4 | main-api's pass-through raw string and the `ApiKeyFilter` constant are not generated models. | ADR exception (b); `ApiKeyFilter` writes the generated model, byte-for-byte test. | V |
| V3-G12 | minor | D25-4 | The factory signature is unspecified: five subclasses, main-api's typed override, `SeatHoldExceptionHandler` outside the hierarchy. | `BaseExceptionHandler<E>`; SeatHold rule. | V |
| V3-G13 | major | D25-7, D25-12 | The client libraries skip JaCoCo and Pitest; "under the 97% gates" for the new client contradicts that. D25-7's pattern does not match client packages, and removing today's excludes could break step 3. | D25-7 (existing excludes stay); D25-12 (new client skips the gates like the others). | V, V2 |
| V3-G14 | minor | D25-13 | `swagger-request-validator` is not in the local repository, validates requests by default, is Jackson 2 based; the `@` path needs a check. | Spike item h; request validation off; fallback `networknt`. | V/S |
| V3-G15 | minor | 5.2 | Removing "statuses no contract test can produce" conflicts with R2. | Proof must be a code line or a run test. | V |
| V3-G16 | minor | 5.1 | main-api's copied downstream schemas can drift unnoticed. | `$ref` to the downstream specification files. | V |
| V3-G17 | minor | step 2 | The ADR content list misses R1, R2, D25-11 to 13, Q25-5 to 7. | Extended. | V |
| V3-G18 | minor | §8, 4.d | "Test classes change only in wiring and imports" contradicts the new hooks and tests. | Reworded. | V |
| V3-G19 | minor | §1 | Actuator, implicit `HEAD`/`OPTIONS`, downstream 3xx not addressed. | 5.1: transport-level, recorded in the ADR. | V |
| V3-G20 | nit | 4.d | `contract/main/journal-message.json` is a RabbitMQ message. | Excluded from the manifest. | V |

Claims confirmed: `BaseExceptionHandler` overrides only the invalid-argument and unreadable-body handlers (400 `ErrorMessage`) and answers 500 `ErrorMessage`; the other framework exceptions answer `ProblemDetail` and no `problemdetails` property is set; `lib/common` `ErrorMessage` is used only by `BaseExceptionHandler`, `MainApiExceptionHandler` and `SeatHoldExceptionHandler`; main-api passes every downstream status through on all operations; `ApiKeyFilter` writes its own 401 JSON; a relative `inputSpec` for `lib/main-api-client` creates no reactor cycle; openapi-generator 7.28.0 is in the local repository.

Resolution: plan version 4 addresses every gap; new open question Q25-7. Version 4 itself is not re-validated.

## Validation of version 5 (2026-12-07)

Version 5 moved every error answer to `ProblemDetail` inside T-25 (Q25-5, Q25-8). An independent reviewer (subagent) checked it read-only against the code and the spring-webmvc 7.0.11, spring-web 7.0.11, Spring Boot 4.1.3 and openapi-generator 7.28.0 jars. I re-checked G1 (advice hierarchy and priorities), G6 (`PARTNER_UNAUTHORIZED` 500) and G8 (core 409 body) in the code.

| # | Sev. | Plan part | Gap | Fix in version 6 | Status |
|---|---|---|---|---|---|
| V5-G1 | blocker | 5.5 | The resolver takes the first applicable advice with any matching method. Global, `ReservationExceptionHandler` (`@Priority(3)`, extends `BaseExceptionHandler`, so it has `Exception.class`) would take `PartnerRejectedException` from the event endpoints before `TicketApiExceptionHandler` (`@Priority(5)`): 404 20001 and 503 20404 would become 500. | One global advice per application (the base subclass with the lowest precedence); specific advices keep `basePackages`; `ReservationExceptionHandler` stops extending `BaseExceptionHandler`; an advice-routing test. | V, V2 |
| V5-G2 | blocker | 4.a, 5.2, 5.3 | The gate compares against the code-first baseline, so the `ProblemDetail` error answers can never pass; 5.3 would demand a major version. | Approved baseline commit for the error responses; contract version stays 1 as a recorded exception. | V (plan), S (exact verdict) |
| V5-G3 | major | D25-4, 5.5 | The generated `ApiClient` mapper has no `ProblemDetailJacksonMixin` and `restclient` never decodes error bodies, so the extension properties would be lost through `ProblemDetail.class`. | Consumers read error bodies as a JSON tree; spike j does a client round trip. | V |
| V5-G4 | major | Q25-3, 5.5 | `BaseExceptionHandler` is shared: switching it switches all four providers in the first commit. | Opt-in hook in step 3; removed in step 5. | V |
| V5-G5 | major | 5.5, §7, step 5 | Tolerant-reader removal and revert order unsafe; only `readStatus` needs a tolerant form. | Step 5b as a separate release; revert order provider first; `readStatus` named. | V |
| V5-G6 | major | 5.5 | main-api's 202 depends on a ticket-api 5xx without `errorCode`; an `errorCode` on the generic 500 would break it. | Invariant and a main-api contract test. | V, V2 |
| V5-G7 | major | D25-10, 5.5 | main-api journals the raw downstream body, so that row changes. | Accepted, recorded in the ADR. | V |
| V5-G8 | major | 5.5, 4.d | core-api uses `paymentTransactionId`; the 409 body has three fields; the 400 bodies also carry `id`. | Name per provider; `errorId` wherever `id` exists today. | V, V2 |
| V5-G9 | major | spike g, D25-5 | springdoc shows Spring's `ProblemDetail` shape, not the extension properties. | Accepted; spike g narrowed; `override-with-generic-response=false`. | S |
| V5-G10 | minor | 5.5 | File counts included 200 and 202 files. | Corrected (13, 9, 16, 7); untouched files named. | V |
| V5-G11 | minor | 5.5 | `instance` is not filled outside MVC; `NON_EMPTY` may drop nulls; main-api exposes downstream `instance`. | Filter sets `instance`; spike j; pass-through kept, ADR. | V/S |
| V5-G12 | minor | 5.1, D25-11 | Framework `ProblemDetail`s have no `errorCode`; required fields unspecified. | Required `type`, `title`, `status`; `handleExceptionInternal` through the helper. | V |
| V5-G13 | minor | many | Leftovers of earlier versions (`oneOf`, `PartnerErrorDTO`, unchanged error bodies, 97% gates of the client, spike order); TODO.md wording. | Cleaned up. | V |
| V5-G14 | nit | step 6 | System-test `Answer` and client contract tests already tolerate `ProblemDetail`. | Downgraded to a media-type update. | V |
| V5-G15 | nit | 5.5 | A global `SeatHoldExceptionHandler` would take every missing header of partner. | Keeps `basePackages` (G1). | V |

Claims confirmed: Spring Boot 4.1.3 registers `ProblemDetailJacksonMixin` on the server's `JsonMapper`; the mixin uses annotations Jackson 3 still reads; a global advice resolves exceptions without a handler; error answers ignore the generated `produces` and fall back to `application/problem+json`, so Q25-7 is expected to need no template; the `status` collision exists only in core-api's 409 of void and refund; the error-body readers are `RemoteErrorCode`, `TicketApiAnswer` and main-api's pass-through; ticket-api must be deployed before core-api's switch.

Resolution: plan version 6 addresses every gap. Version 6 itself is not re-validated.
