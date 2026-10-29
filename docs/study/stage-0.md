# Stage 0 — Bootstrap and conventions

## What each dependency is for

- **spring-boot-starter-web** — REST controllers, embedded Tomcat, Jackson JSON.
- **spring-boot-starter-data-jpa** — Spring Data repositories and Hibernate ORM.
- **spring-boot-starter-security** — Authentication/authorization filter chain.
- **spring-boot-starter-validation** — Jakarta Bean Validation (`@Valid`, constraints).
- **spring-boot-starter-actuator** — Ops endpoints; we expose only `health` and `info`.
- **mysql-connector-j** — JDBC driver for MySQL 8.
- **flyway-core / flyway-mysql** — Versioned SQL migrations applied on startup.
- **jjwt-api / jjwt-impl / jjwt-jackson** — Issue and parse HS256 JWTs.
- **h2 (test)** — In-memory DB in MySQL mode for slice/repository tests.
- **spring-boot-starter-test / spring-security-test** — JUnit 5, MockMvc, Mockito, security test helpers.

## What a Spring Boot starter is

A starter is a curated dependency BOM plus auto-configuration. You declare one artifact (e.g. `spring-boot-starter-web`) and get the libraries and sensible defaults needed for that concern, without wiring each transitive jar by hand.

## What `@SpringBootApplication` combines

It is a shortcut for `@Configuration` + `@EnableAutoConfiguration` + `@ComponentScan`. The main class becomes a configuration source, Boot auto-configures beans from the classpath, and components under `com.example.salaryadvance` are discovered.

## Why `ddl-auto: validate`

Schema ownership belongs to Flyway SQL. Hibernate only checks that entity mappings match the live schema. If they diverge, the app fails fast at startup instead of silently mutating production tables.

## Why profiles exist

`dev` points at MySQL and local `.env` secrets; `test` uses H2 with `create-drop` and a fixed JWT secret. Same code, different environment wiring, so secrets and DB choices never leak into the default `application.yml`.

## Interview questions

**Q1: What is a Spring Boot starter?**  
A curated set of dependencies plus auto-configuration for one concern (web, JPA, security). Declaring the starter pulls the right jars and default beans without manual wiring.

**Q2: Why use `ddl-auto: validate` with Flyway?**  
Flyway owns schema changes as versioned SQL. Validate makes Hibernate refuse to start if entities disagree with that schema, preventing accidental table rewrites.

**Q3: What does `@SpringBootApplication` do?**  
It marks the entry point as a configuration class, enables auto-configuration from the classpath, and component-scans the base package (and below) for Spring beans.
