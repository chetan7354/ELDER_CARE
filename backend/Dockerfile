FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app
WORKDIR /app
COPY --from=build /src/target/api-*.jar /tmp/app.jar
# Faster start-up (matters on small free hosts that restart often):
# 1. Unpack the jar so classes load from plain files.
# 2. Class-data sharing: a training run loads every class once, then exits at "context refreshed"
#    and saves them in app.jsa. Later starts map that file instead of parsing classes again.
#    The training run needs no database: Flyway, JDBC metadata and background jobs are switched off.
RUN java -Djarmode=tools -jar /tmp/app.jar extract --destination /app/release && rm /tmp/app.jar \
 && cd /app/release \
 && DATABASE_URL=jdbc:postgresql://127.0.0.1:1/training-only \
    APP_SECURITY_JWT_SECRET=training-only-not-a-real-secret-0123456789 \
    java -XX:+UseSerialGC -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh \
      -Dspring.flyway.enabled=false -Dapp.jobs.enabled=false -Dspring.jpa.hibernate.ddl-auto=none \
      -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
      -Dspring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect \
      -Xlog:cds=off -Xlog:cds+dynamic=off -jar app.jar \
 && test -s app.jsa
USER app
WORKDIR /app/release
EXPOSE 8080
# JAVA_OPTS lets small hosts (e.g. a 512 MB free instance) tune memory without rebuilding.
# TieredStopAtLevel=1: compile only with the quick compiler. Measured on one CPU core: start-up
# 13.5 s → 7.7 s alone, 4.7–5.2 s with class-data sharing. Peak speed is slightly lower, which is
# fine at this traffic; remove it on a big always-on server.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:TieredStopAtLevel=1"
ENTRYPOINT ["sh", "-c", "exec java -XX:SharedArchiveFile=app.jsa $JAVA_OPTS -jar app.jar"]
