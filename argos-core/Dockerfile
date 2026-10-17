# Build the jar first: ./gradlew :argos-core:bootJar
FROM eclipse-temurin:25-jre

RUN useradd --system --no-create-home argos
WORKDIR /app
COPY build/libs/argos-core.jar app.jar

USER argos
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
