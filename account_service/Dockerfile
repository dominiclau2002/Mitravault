FROM eclipse-temurin:21-jdk-ubi9-minimal

COPY / /usr/src/account-service
WORKDIR /usr/src/account-service

RUN chmod +x gradlew && ./gradlew clean bootJar --no-daemon
RUN chown -R 1001:0 /usr/src/account-service

EXPOSE 8080

USER 1001
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
  CMD ["sh", "-c", "kill -0 1"]

CMD ["sh", "-c", "java -jar build/libs/*.jar"]
