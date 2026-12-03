# Build the jar first:  ./mvnw clean package -DskipTests
# Then (inside Minikube's Docker):  docker build -t <service-name>:1.0 .
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY target/*.jar app.jar
# Use at most 75% of the container's memory limit for the Java heap.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
