FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn dependency:go-offline -B --no-transfer-progress 2>/dev/null || true
COPY src ./src
RUN mvn package -DskipTests -B --no-transfer-progress
RUN java -Djarmode=layertools -jar target/config-server-*.jar extract --destination target/extracted

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S queriai && adduser -S queriai -G queriai

# Install git — needed by Spring Cloud Config Server to clone/pull the config repo
RUN apk add --no-cache git

USER queriai
WORKDIR /app

COPY --from=builder --chown=queriai:queriai /build/target/extracted/dependencies/          ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/spring-boot-loader/    ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/application/           ./

EXPOSE 8888

# Config Server is lightweight — small heap, mostly network I/O
ENV JAVA_OPTS="-XX:+UseContainerSupport \
               -XX:MaxRAMPercentage=70.0 \
               -XX:+UseZGC \
               -Djava.security.egd=file:/dev/./urandom"

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
  CMD wget -qO- http://localhost:8888/actuator/health | grep -q '"status":"UP"' || exit 1
