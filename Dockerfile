# Stage 1: Build with Maven and JDK 17
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY examSeatX-backend/pom.xml .
RUN mvn dependency:go-offline -B
COPY examSeatX-backend/src ./src
RUN mvn clean package -DskipTests

# Stage 2: Run lightweight container
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
COPY --from=build /app/target/examSeatX-backend-1.0.0-SNAPSHOT.jar app.jar
EXPOSE 8080
ENV PORT=8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:TieredStopAtLevel=1", "-Djava.security.egd=file:/dev/./urandom", "-Dspring.jmx.enabled=false", "-jar", "app.jar"]

