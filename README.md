[![Ticket Service CI](https://github.com/sandor95/ticket-service/actions/workflows/master.yml/badge.svg)](https://github.com/sandor95/ticket-service/actions/workflows/master.yml)

## Futtatás

*A fejlesztés eredetileg Linux-on történt; a Spring Boot 4.1 / Java 25 upgrade óta a build Windows-on is ellenőrzött.*

### Követelmények

- **Java 25** (JDK, például Eclipse Temurin 25)
- **Docker** a lokális infrastruktúrához és az integrációs tesztekhez (Testcontainers)
- Maven telepítése nem szükséges: a repository a Maven Wrappert (`./mvnw`, Maven 3.10.2) tartalmazza

Fő verziók: Spring Boot 4.1, Spring Framework 7, Jackson 3, Hibernate 7, MySQL 9.7 (LTS), RabbitMQ 4.4.

### Előkészületek

A projekt dokumentációjában ismertetett infrastruktúra lokális felépítéséhez a `tools` mappában ki kell adni a `docker compose up` parancsot, mely egy MySQL 9.7 adatbázist épít fel (első indításkor csak az adatbázisokat, a felhasználókat és a jogosultságokat hozza létre, `tools/database/init.sql`), e mellett pedig egy RabbitMQ 4.4 broker-t is.

A sémákat a service-ek maguk hozzák létre és frissítik induláskor Flyway-jel (`src/main/resources/db/migration`, [ADR-0010](specs/adr/0010-database-migrations-with-flyway.md)), a `DB_ADMIN` felhasználóval (`FLYWAY_USER`, `FLYWAY_PASSWORD`). A default adatokat (`src/main/resources/db/seed`) a core-api és a partner csak a `local` profillal tölti be, ezért lokálisan ezzel a profillal kell indítani őket (`--spring.profiles.active=local`).

**Egyszeri teendő:** ha a lokális adatbázis még a régi init szkriptekkel épült fel (Flyway előtt), egyszer újra kell építeni, különben a Flyway nem indul el nem üres, migrációs történet nélküli sémán:

```bash
cd tools
docker compose down -v
docker compose up
```

### API-k indítása

Az api-k elő vannak készítve a "dockeresítésre", azonban ez "nice to have" feature volt a fejlesztés alatt, mivel a lokális használathoz mellékes extra lett volna. Ebből kifolyólag az api-k "kézihajtényosak":
- IDEA-ból indítva: `build` -> `run`
- terminálból indítva: `./mvnw clean install -DskipTests`, majd `java -jar path/to/target/*.jar` (Java 25-tel)

### Swagger UI

- core-api: http://localhost:8081/swagger-ui/index.html
- main-api: http://localhost:8082/swagger-ui/index.html
- ticket-api: http://localhost:8083/swagger-ui/index.html
- partner-api: http://localhost:8084/swagger-ui/index.html

### Lokális build

A gyökérben lévő `build.sh` a Maven Wrapperrel buildel, csak a projekt saját Maven beállításaival (a gépen beállított `MAVEN_ARGS`, `MAVEN_OPTS` és `~/.mavenrc` nem jut el a buildig), alapból offline:

```bash
export TS_JAVA_HOME=/c/java/openjdk-25.0.2   # egyszer, például a ~/.bashrc-ben; vagy --java-home
export TS_MAVEN_REPO=/c/maven/repository2    # opcionális lokális Maven repository; vagy --maven-repo
./build.sh                                   # clean verify: unit és integrációs tesztek, dokumentáció
./build.sh --online                          # ha új függőséget kell letölteni
./build.sh clean verify -Pno-docker          # Docker nélkül
./build.sh clean install -DskipTests         # csak a jar-ok
./build.sh --help
```

## Tesztek

- Unit és contract tesztek: `./mvnw clean test`
- Integrációs tesztek is: `./mvnw clean verify`. A `testcontainers` taggel jelölt IT-k Dockerben futtatnak MySQL-t és RabbitMQ-t; Docker nélkül a `-Pno-docker` profil kihagyja őket (a GitHub CI így fut).
- A contract tesztek a `src/test/resources/contract` alatti JSON-okkal rögzítik az API-k viselkedését; ezek az upgrade regressziós hálója.

AI agentek a `ticket-build` skillen keresztül buildelnek (`.claude/skills/ticket-build`), amely csak a projekt saját Maven beállításait használja.

## Build időben használt tool-ok

### Checkstyle

A formai ellenőrzés be van kötve a maven `validate` fázisába, így egyetlen komponens sem fordul le helytelenül formázott forráskóddal.

Futtatás: `./mvnw clean checkstyle:check`


### JaCoCo

A JaCoCo egy tesztminőség mérésre használt eszköz, mely képes törni a buildet, ha minőség egy adott szint alá esik. A tool erőssége az elágazások és az általános lefedettség mérése. A plugin a test fázisban fut meg, így a unit tesztek futtatása után készít riportot.  

Futtatása: `./mvnw clean test`

Riport: `target/reports/jacoco/index.html`


### Pit test

A pit test egy olyan tool, ami a forráskód mutálásával (módosításával) ellenőrzi a tesztek minőségét, pl.: eltávolít egyes, logikailag fontos sorokat, metódus paramétereket cserél null-ra, negálja a feltételeket. Működése a mutálás után egyszerű, ha nem törik el legalább egy teszt, akkor alacsonyabb értékelést kapnak a tesztek. Futtatása igen erőforrásigényes, így nem célszerű a unit tesztek futásával egy fázisba bekötni.

Futtatása: `./mvnw clean test-compile org.pitest:pitest-maven:mutationCoverage`

Riport: `target/reports/pitest/index.html`


### AsciiDoctor

A projekt dokumentáció AsciiDoc formátumban íródott, melyekből az AsciiDoctor generál html-t. 

Futtatása: `./mvnw clean generate-resources -pl docs`

Kimenet: `docs/target/docs/documentation/`


## Egyéb tool-ok

### draw.io

Az infrastruktúra diagramja [draw.io-ban](https://app.diagrams.net/) van ábrázolva.

Könyvtár: `docs/architecture`


### Postman

A fejlesztői tesztekhez használt Postman kérések exportálásra kerültek és megtalálhatóak a tools mappa latt.

Állomány: `tools/ticket_service_requests.postman_collection_v2_1.json`


### RabbitMQ

A felépített jegyfoglaló szimulációban egy nagyon fapados naplózás is helyet kapott. Az api-k és a napló consumer között egy message broker található, melynek számos előnye van.

Config: `tools/rabbit_mq`

### MySQL

A microservice-k sémái egy közös MySQL db-ben találhatók, ami local fejlesztésre megfelelő,
más környezetekben dedikált DB-re lenne szüksége minden microservice-nek.

Config: `tools/database`