FROM eclipse-temurin:21-jdk-jammy AS build
ARG APP_MODULE=api
WORKDIR /app
COPY backend/ ./
RUN ./gradlew --no-daemon --max-workers=2 ":${APP_MODULE}:bootJar" \
    && cp "${APP_MODULE}"/build/libs/*.jar /app.jar

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --create-home --uid 10001 interview
WORKDIR /app
COPY --from=build /app.jar ./app.jar
USER interview
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
