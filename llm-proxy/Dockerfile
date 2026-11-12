# syntax=docker/dockerfile:1

FROM maven:3.9-eclipse-temurin-17 AS build
ENV MAVEN_OPTS="-Xmx512m"
RUN cat > /root/.m2-settings.xml <<'EOF'
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
  <mirrors>
    <mirror>
      <id>aliyun</id>
      <mirrorOf>central</mirrorOf>
      <name>Aliyun Central mirror</name>
      <url>https://maven.aliyun.com/repository/public</url>
    </mirror>
  </mirrors>
</settings>
EOF
WORKDIR /src
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 \
    ok=0; for i in 1 2 3 4 5; do \
      mvn -B -ntp -s /root/.m2-settings.xml dependency:go-offline && { ok=1; break; }; \
      echo "Dependency download failed (attempt $i), retrying..."; sleep 10; \
    done; test "$ok" = 1
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 \
    ok=0; for i in 1 2 3; do \
      mvn -B -ntp -s /root/.m2-settings.xml -DskipTests package && { ok=1; break; }; \
      echo "Build failed (attempt $i), retrying..."; sleep 10; \
    done; test "$ok" = 1

FROM eclipse-temurin:17-jre
RUN getent group 1000 >/dev/null || groupadd --gid 1000 app; \
    getent passwd 1000 >/dev/null || useradd --uid 1000 --gid 1000 --create-home app
WORKDIR /app
COPY --from=build /src/target/dsh-llm-proxy-*.jar app.jar
USER 1000:1000
EXPOSE 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
