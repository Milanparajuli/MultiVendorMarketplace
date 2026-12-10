# syntax=docker/dockerfile:1.7
# Build context: the repository root (the service needs the shared libraries until they are published to a registry).
#   docker build -f accounting-service/Dockerfile -t mvm/accounting-service .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY shared-kernel shared-kernel
COPY shared-persistence shared-persistence
COPY shared-test shared-test
RUN --mount=type=cache,target=/root/.m2 for lib in shared-kernel shared-persistence shared-test; do \
        (cd $lib && ./mvnw -q -B install -DskipTests) || exit 1; done
COPY accounting-service accounting-service
RUN --mount=type=cache,target=/root/.m2 cd accounting-service && ./mvnw -q -B package -DskipTests \
    && cp target/accounting-service-*.jar /src/app.jar

FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build --chown=app:app /src/app.jar app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
