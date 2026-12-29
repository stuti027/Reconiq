# Build and run through docker-compose.phase8.yml.
#
# This service has no login of its own. Do not publish its port: reporting-service is the way in, and it checks that the
# caller is a signed-in reviewer.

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
COPY --from=build /src/target/resolution-service-*.jar app.jar
USER app
EXPOSE 8085
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
