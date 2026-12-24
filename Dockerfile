# syntax=docker/dockerfile:1

# ---- Build ----
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app

# Dependencies first, so they stay cached while only the code changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

COPY src/ src/
# Tests need a MySQL server; they run before pushing, not here.
RUN ./mvnw -B -q package -DskipTests && cp target/*.jar app.jar

# ---- Run ----
FROM eclipse-temurin:17-jre
WORKDIR /app

RUN useradd --system --uid 1001 wallet
COPY --from=build /app/app.jar app.jar
USER wallet

# Fits the JVM inside Render's free 512 MB instance.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -Xss512k -XX:TieredStopAtLevel=1"
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
