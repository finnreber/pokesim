# ---- web app ----
FROM node:22-alpine AS web
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend ./
RUN npm run build

# ---- build stage ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
COPY --from=web /web/dist ./src/main/resources/static
RUN mvn -B -q package -DskipTests
# Unpacked, the libraries load much faster than from inside one big jar.
RUN mv target/*.jar app.jar && java -Djarmode=tools -jar app.jar extract --destination unpacked

# ---- runtime stage ----
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 1001 pokesim
COPY --from=build /app/unpacked ./
# Rehearse a start, without a database, and save the classes it loaded (class data sharing). On a tenth of a CPU, which is what
# a free host gives, this and the unpacking cut the start from almost 4 minutes to about 1. A slower start fails the deploy.
RUN java -XX:+UseSerialGC -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh \
    -Dspring.flyway.enabled=false -Dspring.jpa.hibernate.ddl-auto=none \
    -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
    -Dspring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect -jar app.jar
USER pokesim
EXPOSE 8080
# TieredStopAtLevel=1: compile quickly rather than thoroughly.
ENTRYPOINT ["java", "-XX:SharedArchiveFile=app.jsa", "-XX:TieredStopAtLevel=1", "-jar", "app.jar"]
