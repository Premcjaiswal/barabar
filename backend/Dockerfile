# The Barabar API. Built from the repository root:
#   docker build -f backend/Dockerfile -t barabar-backend backend
# Tests are not run here; CI runs them before anything is deployed.

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
# Dependencies first, so they are cached until pom.xml changes.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests && cp target/barabar-*.jar /build/app.jar

FROM eclipse-temurin:21-jre
RUN groupadd --system barabar && useradd --system --gid barabar --no-create-home barabar
WORKDIR /app
COPY --from=build /build/app.jar app.jar
USER barabar
# The image only ever runs as production. Every setting comes from the environment, and the
# application stops at start-up if one is missing (application-prod.yml).
ENV SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60 -Duser.timezone=UTC"
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
    CMD curl --fail --silent --max-time 4 http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
