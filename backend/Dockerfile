# ==========================================
# STAGE 1: The Builder
# Uses a heavy JDK image containing Maven to compile the code.
# ==========================================
FROM maven:3.9.6-eclipse-temurin-21 AS builder
WORKDIR /app

# Step 1: Copy only the pom.xml first
COPY pom.xml .

# Step 2: Download all dependencies.
# Docker caches this layer. If you change your Java code but not your pom.xml,
# Docker skips this time-consuming download step on the next build.
RUN mvn dependency:go-offline -B

# Step 3: Copy the actual source code and compile it
COPY src ./src
# We skip tests here assuming they were run in the CI/CD pipeline (e.g., GitHub Actions)
RUN mvn clean package -DskipTests

# ==========================================
# STAGE 2: The Runtime
# Uses a minimal JRE (Java Runtime Environment) image to run the compiled code.
# ==========================================
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Security Best Practice: Never run the application as the root user.
# We create a restricted 'spring' user group and user.
RUN addgroup -S spring && adduser -S spring -G spring
USER spring:spring

# Copy the compiled .jar file from the 'builder' stage into this tiny container.
# Artifact name follows pom.xml: tatkal-booking-backend-0.0.1-SNAPSHOT.jar
COPY --from=builder /app/target/tatkal-booking-backend-0.0.1-SNAPSHOT.jar app.jar

# Document that this container listens on port 8080
EXPOSE 8080

# The command to execute when the container starts up in AWS
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-jar", "app.jar"]

