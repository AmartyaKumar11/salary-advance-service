# Decisions (not covered by SPEC.md)

- Spring Boot **3.5.16**: Initializr no longer offers 3.5.x; hand-wrote pom against newest 3.5 patch on Maven Central.
- jjwt **0.12.6**: newest 0.12.x release (SPEC pins 0.12.x, not 0.13).
- `spring.config.import: optional:file:.env[.properties]` in `application-dev.yml` so a plain KEY=value `.env` loads without exporting vars in the shell.

- Entity @Table(uniqueConstraints=...) on AdvanceRequest so H2 create-drop enforces the same unique key as Flyway for repository tests.
- equest_fingerprint uses columnDefinition=CHAR(64) so Hibernate validate matches Flyway CHAR (not VARCHAR).
