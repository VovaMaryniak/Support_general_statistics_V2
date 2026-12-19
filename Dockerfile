# --- Збірка ---
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# --- Запуск ---
FROM eclipse-temurin:21-jre
ARG APP_VERSION=dev
ENV APP_VERSION=$APP_VERSION
RUN useradd --system --create-home app
WORKDIR /app
COPY --from=build /src/target/support-stats.jar app.jar
USER app
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=60 -XX:+UseSerialGC -Xss512k"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
