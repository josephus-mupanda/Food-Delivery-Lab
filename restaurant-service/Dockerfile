# ---------- Stage 1: build the jar with Maven ----------
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /app
# Copy pom.xml first and download the dependencies: Docker caches this layer until pom.xml changes.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# ---------- Stage 2: run the jar on a small JRE-only image (no Maven, no source code) ----------
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
# Do not run the application as root inside the container.
RUN addgroup -S spring && adduser -S spring -G spring
USER spring
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
