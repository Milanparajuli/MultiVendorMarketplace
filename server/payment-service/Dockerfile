# syntax=docker/dockerfile:1.7
# Build context: the server/ directory (the service needs platform-commons until it is published to a registry).
#   docker build -f payment-service/Dockerfile -t mvm/payment-service .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY platform-commons platform-commons
RUN --mount=type=cache,target=/root/.m2 cd platform-commons && ./mvnw -q -B install -DskipTests
COPY payment-service payment-service
RUN --mount=type=cache,target=/root/.m2 cd payment-service && ./mvnw -q -B package -DskipTests \
    && cp target/payment-service-*.jar /src/app.jar

FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build --chown=app:app /src/app.jar app.jar
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
