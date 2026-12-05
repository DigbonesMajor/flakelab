# Two images from one build: "app" for the API and the analyzer, "lab" for the rerun lab, which
# also needs Maven and git because it builds and tests the code it investigates.

FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
RUN mvn -B -q package -DskipTests -Dspotless.check.skip=true \
 && java -Djarmode=tools -jar target/flakelab-*.jar extract --layers --launcher --destination /extracted

FROM eclipse-temurin:21-jre-noble AS app
RUN useradd --uid 10001 --create-home flakelab
WORKDIR /app
# least to most often changed, so a code change only rebuilds the last layer
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER 10001
EXPOSE 8080 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "org.springframework.boot.loader.launch.JarLauncher"]

FROM maven:3.9.11-eclipse-temurin-21 AS lab
RUN apt-get update \
 && apt-get install -y --no-install-recommends git \
 && rm -rf /var/lib/apt/lists/* \
 && useradd --uid 10001 --create-home flakelab
WORKDIR /app
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER 10001
# the maven image sets this for its own entrypoint, and mvn would read it as a goal
ENV MAVEN_CONFIG=""
EXPOSE 8080 8081
# the builds this pod starts need most of its memory, not FlakeLab itself
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=25", "org.springframework.boot.loader.launch.JarLauncher"]
