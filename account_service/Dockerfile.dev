FROM eclipse-temurin:21-jdk-ubi9-minimal

COPY / /usr/src/account-service
WORKDIR /usr/src/account-service

RUN ./gradlew clean 

EXPOSE 8080

CMD ["./gradlew", "run"]

