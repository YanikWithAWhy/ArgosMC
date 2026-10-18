# Build the jar first: ./gradlew :argos-core:bootJar
FROM eclipse-temurin:25-jre

RUN useradd --system --no-create-home argos && mkdir -p /app/data && chown argos /app/data
WORKDIR /app
COPY build/libs/argos-core.jar app.jar

USER argos
EXPOSE 8080
# /app/data holds the IP hash key; mount it as a volume and back it up apart from the database.
VOLUME /app/data
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
