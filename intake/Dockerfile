FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
COPY src ./src
RUN mvn --batch-mode --no-transfer-progress verify

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/intake-1.0.0.jar /app/intake.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/intake.jar"]
