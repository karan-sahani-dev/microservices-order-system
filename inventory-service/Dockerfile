FROM eclipse-temurin:17-jre

# Root ke bajaye alag system user se chalana
RUN groupadd --system app && useradd --system --gid app --no-create-home app

WORKDIR /app
COPY target/inventory-service-0.0.1-SNAPSHOT.jar app.jar

USER app
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
