FROM eclipse-temurin:27-jdk-alpine AS build
WORKDIR /app

# The wrapper and build files first, so dependencies are only downloaded again when they change.
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN ./gradlew dependencies --no-daemon --quiet

COPY src src
# Tests run in CI, not here: the integration tests need Docker themselves.
RUN ./gradlew bootJar --no-daemon

FROM eclipse-temurin:27-jre-alpine
WORKDIR /app
RUN adduser -S -u 10001 app
COPY --from=build /app/build/libs/*.jar app.jar
USER app
# Listens on $PORT when the host sets one (Render does), otherwise 8080.
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=90s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1:${PORT:-8080}/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
