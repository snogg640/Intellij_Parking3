# Image du service : construite depuis les sources (aucun outil requis sur le poste à part Docker).
FROM maven:3.9-eclipse-temurin-17 AS construction
WORKDIR /src
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -q -B dependency:go-offline
COPY src src
# Les tests tournent à part (mvn test) : l'image ne fait qu'emballer.
RUN --mount=type=cache,target=/root/.m2 mvn -q -B package -DskipTests

FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 sirius
WORKDIR /app
COPY --from=construction /src/target/reservation-service-1.0.0.jar app.jar
USER sirius
EXPOSE 8082
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
