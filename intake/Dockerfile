FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
COPY src ./src
RUN mvn --batch-mode --no-transfer-progress verify

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/intake-1.0.0.jar /app/intake.jar
RUN mkdir /app/data && chown 10001:10001 /app/data
ENV SERVER_ADDRESS=0.0.0.0
ENV TIMBRE_DATABASE_URL="jdbc:h2:file:/app/data/timbre;WRITE_DELAY=0;LOCK_TIMEOUT=10000"
USER 10001:10001
VOLUME ["/app/data"]
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/intake.jar"]

