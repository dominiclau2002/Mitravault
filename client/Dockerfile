FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app
# Copy pom first and download deps in separate layer (cached until pom changes)
COPY pom.xml .
RUN mvn -q -B dependency:resolve
# Copy source and build (only this layer re-runs when code changes)
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/client-service-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/app.jar"]
