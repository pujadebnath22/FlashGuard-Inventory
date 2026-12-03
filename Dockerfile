# syntax=docker/dockerfile:1.7
# Multi-stage build: compile and package with Maven, then run the layered jar on a JRE-only image
# as an unprivileged user. Tests are not run here; CI runs them (./mvnw verify) before building.

FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /build
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -q dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -q -DskipTests package \
    && java -Djarmode=tools -jar target/flashguard-inventory.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre-noble
# curl is used only by the HEALTHCHECK below.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 flashguard \
    && useradd --system --uid 10001 --gid flashguard --no-create-home --shell /usr/sbin/nologin flashguard
WORKDIR /opt/flashguard
# Least-frequently-changing layers first, so dependency layers are reused between builds.
COPY --from=build /build/extracted/dependencies/ ./
COPY --from=build /build/extracted/spring-boot-loader/ ./
COPY --from=build /build/extracted/snapshot-dependencies/ ./
COPY --from=build /build/extracted/application/ ./
USER 10001:10001
# 8080 = API, 8081 = management (health, info, prometheus); publish 8081 only to trusted networks.
EXPOSE 8080 8081
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=3 \
    CMD curl -fsS http://127.0.0.1:8081/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", \
    "org.springframework.boot.loader.launch.JarLauncher"]
