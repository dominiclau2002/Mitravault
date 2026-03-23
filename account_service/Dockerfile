FROM eclipse-temurin:21-jdk-ubi9-minimal

COPY / /usr/src/account-service
WORKDIR /usr/src/account-service

RUN chmod +x gradlew && ./gradlew clean bootJar --no-daemon

EXPOSE 8080

CMD ["sh", "-c", "java -jar build/libs/*.jar"]
