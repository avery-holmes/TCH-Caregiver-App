# Preparation only. Review/pin image digests and hosted configuration before deployment.
FROM eclipse-temurin:21-jdk-jammy AS build
RUN apt-get update && apt-get install -y --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw
COPY src/ src/
RUN ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-jammy
RUN groupadd --gid 10001 tch && useradd --uid 10001 --gid 10001 --no-create-home tch
WORKDIR /app
COPY --from=build --chown=10001:10001 /build/target/tch-beta-service-0.1.0-SNAPSHOT.jar /app/service.jar
COPY --chown=0:0 --chmod=0444 trust/us-east-1-bundle.pem /app/rds-ca.pem
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -Djava.awt.headless=true"
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "/app/service.jar"]
