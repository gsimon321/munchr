# Cloud Run / container build (JDK 21 in image; local dev may use JDK 17 via toolchain)
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /app
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY src ./src
RUN apt-get update && apt-get install -y --no-install-recommends unzip \
    && chmod +x ./gradlew \
    && ./gradlew installDist --no-daemon

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=build /app/build/install/munchr-api ./
ENV PORT=8080
EXPOSE 8080
ENTRYPOINT ["./bin/munchr-api"]
