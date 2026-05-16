# syntax=docker/dockerfile:1.7

# ---- Build stage -----------------------------------------------------------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /app

# Cache dependencies — copy only the bits needed to resolve them first.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

# Copy sources and build the boot jar (skip tests; we run a separate smoke test).
COPY src/ src/
RUN ./mvnw -B -q -DskipTests package \
    && cp target/text-index-*.jar /app/app.jar

# ---- Runtime stage ---------------------------------------------------------
FROM eclipse-temurin:25-jdk
WORKDIR /app
COPY --from=build /app/app.jar app.jar

EXPOSE 8080
ENV JAVA_OPTS=""

ENTRYPOINT ["sh","-c","exec java $JAVA_OPTS -jar /app/app.jar"]
