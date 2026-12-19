FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app

COPY pom.xml .
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app

ENV PORT=8080 SERVER_ADDRESS=0.0.0.0 APP_BIND_EARLY=true
EXPOSE 8080

COPY --from=build /app/target/*.jar app.jar
# Reduce JIT work during cold starts on CPU-limited instances.
ENTRYPOINT ["java", "-XX:TieredStopAtLevel=1", "-jar", "app.jar"]
