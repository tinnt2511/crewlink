# syntax=docker/dockerfile:1
FROM eclipse-temurin:25-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q -DskipTests package && cp target/*.jar app.jar

FROM eclipse-temurin:25-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /app/app.jar app.jar
# CLI `crew` (trong container dùng chủ yếu: `crew upgrade`)
COPY crew /usr/local/bin/crew
RUN chmod +x /usr/local/bin/crew
ENV SERVER_PORT=8088
EXPOSE 8088
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=10 \
  CMD curl -fs http://localhost:8088/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
