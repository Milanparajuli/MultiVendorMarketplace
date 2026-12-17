# syntax=docker/dockerfile:1.7
# Build context: the repository root (the service needs the shared libraries until they are published to a registry).
#   docker build -f communication-service/Dockerfile -t mvm/communication-service .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY shared-kernel shared-kernel
COPY shared-persistence shared-persistence
COPY shared-test shared-test
RUN --mount=type=cache,target=/root/.m2 for lib in shared-kernel shared-persistence shared-test; do \
        (cd $lib && ./mvnw -q -B install -DskipTests) || exit 1; done
COPY communication-service communication-service
RUN --mount=type=cache,target=/root/.m2 cd communication-service && ./mvnw -q -B package -DskipTests \
    && cp target/communication-service-*.jar /src/app.jar

FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app \
    && mkdir -p /var/lib/mvm/keys && chown app:app /var/lib/mvm/keys && chmod 700 /var/lib/mvm/keys
WORKDIR /app
COPY --from=build --chown=app:app /src/app.jar app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
