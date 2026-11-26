# 0003. Clean architecture: multi-module back end, enforced by the compiler and architecture tests

- Status: proposed
- Date: 2026-11-26
- Door: one-way (module structure is expensive to change once code exists)

## Context

T-05 requires clean architecture; P-05 defines its rules. The product owner allows a multi-module build. KB MAVEN-MODULE-001 allows modules for real ownership, dependency or release boundaries: the dependency rule of clean architecture is such a dependency boundary. P-02 still requires a single deployable back end.

## Decision

1. **One deployable, several Maven modules.** A root aggregator POM (`pom` packaging, parent `spring-boot-starter-parent`) and these leaf modules:

   | Module | Contains | May depend on |
   |---|---|---|
   | `tickr-domain` | entities, value objects, domain services, domain exceptions | JDK only |
   | `tickr-application` | use cases, inbound ports, outbound ports | `tickr-domain`; the minimal transaction-annotation dependency (exact allowance decided in the plan) |
   | `tickr-adapter-web` | OpenAPI contract, generated server interfaces, controllers, web mappers | `tickr-application`, `tickr-domain`, web framework |
   | `tickr-adapter-persistence` | persistence entities, repositories, outbound port implementations, schema migrations | `tickr-application`, `tickr-domain`, persistence framework |
   | `tickr-bootstrap` | Spring Boot main class, wiring configuration, executable artifact, architecture and integration tests | all modules |

2. **Inside each module**, packages are capability first: `<root>.<capability>.domain`, `<root>.<capability>.application.port.in`, `<root>.<capability>.adapter.in.web`, and so on. The root package is decided in the plan.
3. **The compiler enforces** layer direction: the domain cannot see the application or adapters, the application cannot see adapters, and the two adapters cannot see each other.
4. **Maven Enforcer** (`bannedDependencies`) in `tickr-domain` bans framework, persistence and serialisation libraries, and in `tickr-application` bans everything except the allowed transaction annotation dependency, so a framework cannot leak in through a transitive dependency.
5. **Architecture tests** (ArchUnit, JUnit 5) in `tickr-bootstrap` cover what modules cannot:
   - one capability reaches into another capability's domain or adapter instead of its inbound port;
   - packages named `util`, `common`, `helper` or `impl`;
   - a controller calls more than one use case or touches a repository directly;
   - package cycles.
6. **Versions and plugins** are managed only in the root POM; leaf modules declare only what they use (KB: MAVEN-MODULE-001).

## Alternatives

| Option | Pros | Cons |
|---|---|---|
| **Multi-module + Enforcer + ArchUnit** (chosen) | layer direction is a compile error; framework leaks are a build error; capability rules still tested | 6 POMs; slightly longer build; coverage needs aggregation |
| Single module + ArchUnit only | simplest build | layer violations are found only when tests run |
| One module per capability and layer | strongest isolation | module count grows with every capability; too heavy for one deployable |

## Consequences

- The domain model has no persistence annotations, so persistence entities and domain objects are mapped explicitly in `tickr-adapter-persistence` (BAS-COMMON-004).
- JaCoCo coverage is aggregated in `tickr-bootstrap` (`report-aggregate`) for the P-06 target.
- Checkstyle configuration lives once at the root and applies to every module (ADR-0004).
- A targeted module build needs `-am` (also-make) until modules are installed; the full reactor is verified before a change is done.

## Verification

- A deliberate import from `tickr-domain` to a framework type fails compilation or Enforcer in the plan of slice 001.
- Architecture tests green in every `./mvnw verify`.
