---
title: Writing a MapStruct mapper
date: 2026-12-07
status: decided
source: T-27 implementation (specs/todo-27-mapstruct/implementation-brief.md) and its build runs 2026-12-07
---

# Writing a MapStruct mapper

Structural mappings (field-by-field copies, renames, caller-supplied constants) use MapStruct; mappings with a business rule stay handwritten. Background and decisions: [specs/todo-27-mapstruct/implementation-brief.md](../../specs/todo-27-mapstruct/implementation-brief.md) (T-27).

## Build setup

- The root `pom.xml` manages `org.mapstruct:mapstruct` and runs the annotation processors in the order Lombok, `lombok-mapstruct-binding`, `mapstruct-processor`. The order matters: MapStruct must see the Lombok getters and builders.
- `mapstruct-processor` is never a module dependency. Every app module gets `org.mapstruct:mapstruct` through `lib/common`.
- `-Amapstruct.suppressGeneratorTimestamp=true` keeps the generated sources reproducible. javac warns "options were not recognized by any processor" in modules without a mapper; the warning is harmless.

## Shared configuration

Every mapper is `@Mapper(config = MapperDefaults.class)` (`lib/common`, `hu.otp.ticket.service.mapping`):

- Spring component, constructor injection;
- `unmappedTargetPolicy = ERROR`: every target property is mapped or explicitly `ignore = true`, so a new field fails the build instead of staying silently empty;
- `typeConversionPolicy = ERROR`: a lossy conversion (for example `BigDecimal` to `Long`) fails the build.

## No logic in generated code

- The JaCoCo and Pitest gates exclude the generated `*MapperImpl` classes. Anything copied into them is untested.
- Therefore `expression`, `defaultExpression` and `conditionExpression` are not used.
- Logic (time zone conversions, null handling) goes into `default` methods of the mapper interface. They are counted by the gates and get a `<Name>MapperTest` with full line and branch coverage. Example: `ReservationMapper.toBudapestTime`.
- `constant = "..."` and `ignore = true` are allowed. An `ignore = true` that is not obvious gets a `// NOTE:` comment, for example when it keeps a Lombok `@Builder.Default`.

## Naming and place

- `<Subject>Mapper`, next to its callers.
- Never in a `model` package, and never with `Error`, `Exception`, `Gateway`, `Controller`, `Configuration`, `Const` or `Mock` in the name: the gates exclude those patterns, and the mapper's default methods would escape coverage. That is why the mapper used by `PaymentGateway` is `PaymentRequestMapper`.

## Tests

- The callers' tests stay the behavior oracle; a mapper changes only their wiring:
  - Mockito unit test: `@Spy XMapper xMapper = new XMapperImpl();` next to the mocks, so `@InjectMocks` passes the real mapper;
  - hand-built object: pass `new XMapperImpl()` to the constructor;
  - `@WebMvcTest` slice: add `XMapperImpl.class` to `@Import`.
- A pure field mapping gets no dedicated test: the compile-time policies and the callers' tests cover it.

## Lombok specifics

- An entity with a plain `@Builder` on a `@SuperBuilder` parent (`DatabaseEntry`) has no `id` in its builder, so MapStruct does not ask for it.
- MapStruct builds through the Lombok builder when there is one; ignored targets keep their `@Builder.Default` values.
- Nested sources (`ticket.event.id`) are null-safe in the generated code, where a handwritten getter chain would throw.
