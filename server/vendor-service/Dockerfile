# syntax=docker/dockerfile:1.7
# Build context: the server/ directory (the service needs platform-commons until it is published to a registry).
#   docker build -f vendor-service/Dockerfile -t mvm/vendor-service .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY platform-commons platform-commons
RUN --mount=type=cache,target=/root/.m2 cd platform-commons && ./mvnw -q -B install -DskipTests
COPY vendor-service vendor-service
RUN --mount=type=cache,target=/root/.m2 cd vendor-service && ./mvnw -q -B package -DskipTests \
    && cp target/vendor-service-*.jar /src/app.jar

FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build --chown=app:app /src/app.jar app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
