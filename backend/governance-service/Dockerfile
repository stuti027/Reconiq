# Build and run through docker-compose.phase8.yml. The audit signing key is mounted at run time, never copied in.

# Stage 1: compile and package with Maven (dependencies cached in their own layer).
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# Stage 2: only the JRE and the jar; no Maven, no source code.
FROM eclipse-temurin:17.0.15_6-jre-noble
RUN groupadd --system app && useradd --system --gid app --uid 10001 --no-create-home app
WORKDIR /app
# Where docker-compose.phase8.yml mounts the audit checkpoint. A new volume takes over this owner.
RUN mkdir -p /var/lib/reconiq/audit-checkpoint && chown app:app /var/lib/reconiq/audit-checkpoint
COPY --from=build /src/target/governance-service-*.jar app.jar
USER app
EXPOSE 8092
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
