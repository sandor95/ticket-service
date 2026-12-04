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
