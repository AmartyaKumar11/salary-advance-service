# Setup: What to Install Before You Run Cursor

Do this first, about 30 to 45 minutes. Every item has a command that proves it works.

## 1. Required

| Tool | Version | Why | Verify |
|---|---|---|---|
| JDK | 21 (Eclipse Temurin, adoptium.net) | Compiles and runs the app | `java -version` and `javac -version` both print 21 |
| `JAVA_HOME` | points to the JDK 21 folder | Maven Wrapper needs it | `echo $JAVA_HOME` (macOS/Linux) or `echo %JAVA_HOME%` (Windows cmd) |
| Git | any recent | Commit after every stage | `git --version` |
| MySQL Server | 8.0 or newer | The database | `mysql --version`, or connect from MySQL Workbench |
| Cursor | latest | Builds the project | opens the folder, Agent mode available |

You do not need to install Maven. The project uses the Maven Wrapper: `./mvnw` on macOS/Linux, `mvnw.cmd` on Windows.

## 2. Create the database

Run in MySQL Workbench or the `mysql` shell as root:

```sql
CREATE DATABASE salary_advance CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'salary_app'@'localhost' IDENTIFIED BY 'change-this-dev-password';
GRANT ALL PRIVILEGES ON salary_advance.* TO 'salary_app'@'localhost';
FLUSH PRIVILEGES;
```

Verify: connect as `salary_app` and run `SHOW DATABASES;` to see `salary_advance`.

## 3. Environment variables

The app reads these. After Stage 0, copy `.env.example` to `.env` and fill it in. Dev values:

```
DB_URL=jdbc:mysql://localhost:3306/salary_advance?serverTimezone=UTC&allowPublicKeyRetrieval=true&useSSL=false
DB_USERNAME=salary_app
DB_PASSWORD=change-this-dev-password
JWT_SECRET=<at least 32 random bytes>
ADMIN_EMAIL=admin@example.com
ADMIN_PASSWORD=<a strong dev password>
```

Generate `JWT_SECRET`:
- macOS/Linux or Git Bash: `openssl rand -base64 48`
- Windows PowerShell: `[Convert]::ToBase64String((1..48 | % { Get-Random -Maximum 256 }))`

Spring Boot does not read a `.env` file on its own. Either set the variables in your terminal before running, or put this line in `application-dev.yml` so the file is imported:

```yaml
spring:
  config:
    import: optional:file:.env[.properties]
```

If you use that import, write `.env` as plain `KEY=value` lines with no `export`, no quotes. Docker Compose (Stage 6) reads `.env` natively.

PowerShell example for one terminal session:

```
$env:DB_URL="jdbc:mysql://localhost:3306/salary_advance?serverTimezone=UTC&allowPublicKeyRetrieval=true&useSSL=false"
$env:DB_USERNAME="salary_app"
```

## 4. Cursor extensions

- A Java language support extension (Language Support for Java by Red Hat, from the Extensions panel). If run and debug buttons are missing in Cursor, ignore them and run from the terminal: `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`.
- REST Client (publisher: humao), to run `requests.http`. Alternatives: Postman or Bruno.

## 5. Optional

- Docker Desktop, only for Stage 6. On Windows it needs virtualization enabled in BIOS and WSL 2. Skip it if you are behind on time.
- IntelliJ IDEA Community Edition: better Spring debugging and navigation than Cursor. Use it to read and run the code, and Cursor to generate it.

## 6. Spring Boot version: one decision to make

Pinned in the spec: **Spring Boot 3.5.x**. Reasons: the video and most interview material use 3.x APIs, and Cursor knows it best. Fact check as of today: 3.5 reached the end of open-source support on 2026-06-30, and the current line is 4.1 (released 2026-06). For a learning project this is fine, but say so if asked: "I built on 3.5 because it's what I was learning from; I know 4.x moved to Jackson 3 and modular starters."

Before you start the video, check which version it uses (the pom or start.spring.io screen shows it):

- Video uses 3.x: keep the spec as is.
- Video uses 4.x: in Stage 0 replace "Spring Boot 3.5.x" with "Spring Boot 4.1.x". Then expect Cursor to adjust several things itself: Jackson 3 package names (`tools.jackson`), renamed or modular starters and test annotations, Spring Security 7, JUnit 6. Tell it to follow the [Spring Boot 4.0 Migration Guide](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide) wherever a name differs from the spec.

## 7. Ready check

- [ ] `java -version` shows 21
- [ ] `git --version` works
- [ ] MySQL running; you can log in as `salary_app` and see `salary_advance`
- [ ] Cursor opens an empty `salary-advance` folder containing `SPEC.md`
- [ ] You know which Spring Boot version your video uses
- [ ] `JWT_SECRET` generated and stored in your password manager, not in the repo

## 8. Common failures

| Symptom | Likely cause | Fix |
|---|---|---|
| `JAVA_HOME is not defined correctly` | `JAVA_HOME` unset or points to a JRE | Point it at the JDK 21 folder, reopen the terminal |
| `Access denied for user` | Wrong credentials or host | Recreate the user (section 2), check `DB_USERNAME`/`DB_PASSWORD` |
| `Public Key Retrieval is not allowed` | MySQL 8 auth and JDBC URL | Keep `allowPublicKeyRetrieval=true` in the URL for local dev only |
| Flyway: `Found non-empty schema without schema history` | Tables created by hand earlier | Use a fresh empty `salary_advance` database |
| Hibernate: `Schema-validation: missing table` | Flyway did not run | Check `spring.flyway.enabled` and that the migration file path is `db/migration` |
| App refuses to start, JWT message | `JWT_SECRET` missing or under 32 bytes | Regenerate (section 3) |
| Port 8080 in use | Another process | Stop it, or set `SERVER_PORT=8081` |
