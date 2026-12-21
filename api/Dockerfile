FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
# Tests need a database, so they run outside the image build (see README).
RUN mvn -B -q package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/api.jar api.jar
USER 1000
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "api.jar"]
