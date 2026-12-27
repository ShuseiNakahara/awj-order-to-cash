# Build context: repository root (the OpenAPI contract is bundled into the jar).
#   docker build -f api-server/Dockerfile -t awj/o2c-api .
FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /src
COPY api-server/pom.xml api-server/pom.xml
RUN mvn -B -q -f api-server/pom.xml dependency:go-offline
COPY api/openapi.yaml api/openapi.yaml
COPY api-server/src api-server/src
RUN mvn -B -q -f api-server/pom.xml -DskipTests package

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app
COPY --from=build /src/api-server/target/o2c-api-*.jar /app/o2c-api.jar
USER 10001
EXPOSE 8080 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/o2c-api.jar"]
