# syntax=docker/dockerfile:1
# Build context is the repository root:  docker build -f booking-service/Dockerfile .

# ---- build stage: compile only this module (and its parents) with the Maven Wrapper ----
# Base images are pinned (Dependabot proposes updates: .github/dependabot.yml)
FROM eclipse-temurin:24.0.2_12-jdk AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
# Maven needs every module's pom.xml to read the reactor
COPY common/pom.xml common/
COPY api-gateway/pom.xml api-gateway/
COPY event-service/pom.xml event-service/
COPY seat-service/pom.xml seat-service/
COPY booking-service/pom.xml booking-service/
COPY payment-service/pom.xml payment-service/
COPY ticket-service/pom.xml ticket-service/
COPY identity-service/pom.xml identity-service/
COPY common/src common/src
COPY booking-service/src booking-service/src
# The cache mount keeps downloaded dependencies between builds of all services
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -pl booking-service -am package -DskipTests

# ---- runtime stage: small JRE image, non-root user ----
FROM eclipse-temurin:24.0.2_12-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /workspace/booking-service/target/booking-service-0.1.0-SNAPSHOT.jar app.jar
USER app
EXPOSE 8083
# Readiness on the actuator port: MANAGEMENT_SERVER_PORT in docker compose, otherwise the service port
HEALTHCHECK --interval=10s --timeout=5s --start-period=40s --retries=12 \
    CMD wget -qO- "http://localhost:${MANAGEMENT_SERVER_PORT:-8083}/actuator/health/readiness" | grep -q UP || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
