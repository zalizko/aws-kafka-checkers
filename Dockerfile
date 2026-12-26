FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk AS build
ARG SERVICE
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.gradle \
    test -n "$SERVICE" \
    && ./gradlew --no-daemon --console=plain ":$SERVICE:bootJar" \
    && find "$SERVICE/build/libs" -name '*.jar' ! -name '*-plain.jar' -exec cp {} /app.jar \;

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app
COPY --from=build /app.jar /app/app.jar
USER app
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
