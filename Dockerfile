FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /workspace/target/agentdesk-1.0.0.jar app.jar
COPY policies ./policies
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
