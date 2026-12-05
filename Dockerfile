# Build stage
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN mvn -q -DskipTests package

# Runtime stage
# JDK, not JRE: the Temurin JRE image omits the jdk.random module, and SimulatedPartnerClient
# needs its L64X128MixRandom algorithm (startup fails without it).
FROM eclipse-temurin:21-jdk-jammy
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/target/salary-advance-*.jar /app/app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
