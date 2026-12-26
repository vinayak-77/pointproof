# core-api for the app on localhost. Build context: the repository root (the engine packages schema/).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src/core-api
COPY core-api/gradlew core-api/settings.gradle.kts ./
COPY core-api/gradle gradle
# The cache mount keeps Gradle and the libraries between builds, so a rebuild after a code change is quick.
RUN --mount=type=cache,target=/root/.gradle ./gradlew --version
COPY schema /src/schema
COPY core-api ./
RUN --mount=type=cache,target=/root/.gradle ./gradlew :app:bootJar --no-daemon

FROM eclipse-temurin:21-jre
RUN useradd --system app
USER app
COPY --from=build /src/core-api/app/build/libs/app-0.0.1-SNAPSHOT.jar /app.jar
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "/app.jar"]
