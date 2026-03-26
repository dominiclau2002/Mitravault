## syntax=docker/dockerfile:1.7

FROM maven:3.9.9-eclipse-temurin-17 AS deps
WORKDIR /app
COPY pom.xml .
# Resolve and cache dependencies first. Re-runs only when pom.xml changes.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -DskipTests dependency:go-offline

FROM deps AS build
WORKDIR /app
COPY src ./src
# Reuse Maven cache from deps stage for faster incremental builds.
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -B -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/client-service-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
USER 10001
HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
  CMD ["sh", "-c", "kill -0 1"]
ENTRYPOINT ["java","-jar","/app/app.jar"]
