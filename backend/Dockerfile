# ---- Build stage ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app

# Copy Maven wrapper and pom first for faster layer caching
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

# Copy source and build executable Spring Boot jar
COPY src ./src
RUN ./mvnw clean package -DskipTests -B

# ---- Run stage ----
FROM eclipse-temurin:21-jre AS run
WORKDIR /app
COPY --from=build /app/target/coldchain-guard-1.0.0.jar app.jar

EXPOSE 8000
ENV PORT=8000
ENTRYPOINT ["sh", "-c", "java -jar app.jar --server.port=${PORT:-8000}"]
