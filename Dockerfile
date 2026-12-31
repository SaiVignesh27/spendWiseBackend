FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
# Resolve dependencies in their own layer so source-only edits skip the download.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
# Tests run here on purpose: an image is only built from code whose tests pass.
RUN mvn -B -q package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system vekivo && useradd --system --gid vekivo --no-create-home vekivo
COPY --from=build /workspace/target/vekivo-api-0.1.0.jar app.jar
USER vekivo
# One JSON object per log line for Loki/Grafana; override with an empty value for plain text.
ENV LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash
EXPOSE 8080
# Size the heap to the container limit; die fast on OOM so the orchestrator restarts the instance.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
