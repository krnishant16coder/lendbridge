# syntax=docker/dockerfile:1

# ---------- dependency resolution layer (shared by build and test stages) ----------
FROM maven:3.9-eclipse-temurin-21 AS deps
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

# ---------- build stage: produces the executable Spring Boot jar ----------
FROM deps AS build
COPY src ./src
RUN mvn -B -DskipTests package

# ---------- test stage: used by `docker compose run --rm backend-test` ----------
FROM deps AS test
COPY src ./src
RUN mvn -B -q test-compile
CMD ["mvn", "-B", "test"]

# ---------- runtime stage: slim JRE image, non-root user ----------
FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S lendbridge && adduser -S -G lendbridge lendbridge
WORKDIR /app
COPY --from=build /build/target/lendbridge-backend-*.jar /app/app.jar
RUN mkdir -p /app/storage && chown -R lendbridge:lendbridge /app
USER lendbridge
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
