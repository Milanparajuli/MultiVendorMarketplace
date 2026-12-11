# syntax=docker/dockerfile:1.7
# Build context: the repository root (the service needs the shared libraries until they are published to a registry).
#   docker build -f payment-service/Dockerfile -t mvm/payment-service .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY shared-kernel shared-kernel
COPY shared-persistence shared-persistence
COPY shared-test shared-test
RUN --mount=type=cache,target=/root/.m2 for lib in shared-kernel shared-persistence shared-test; do \
        (cd $lib && ./mvnw -q -B install -DskipTests) || exit 1; done
COPY payment-service payment-service
RUN --mount=type=cache,target=/root/.m2 cd payment-service && ./mvnw -q -B package -DskipTests \
    && cp target/payment-service-*.jar /src/app.jar

FROM eclipse-temurin:25-jre
# The app user gets the host user's id so it can write to the mounted uploads/ folder (QR pictures).
ARG APP_UID=1000
ARG APP_GID=1000
RUN groupadd --system --non-unique --gid ${APP_GID} app && useradd --system --non-unique --uid ${APP_UID} --gid app --no-create-home app \
    && mkdir -p /app/uploads && chown app:app /app/uploads
WORKDIR /app
COPY --from=build --chown=app:app /src/app.jar app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
