# ═══════════════════════════════════════════════════════════════
#  Stage 1 — Build
# ═══════════════════════════════════════════════════════════════
FROM eclipse-temurin:21-jdk-alpine AS builder

WORKDIR /build

# Cache dependency layer (only re-downloads when pom.xml changes)
COPY pom.xml .
RUN mvn dependency:go-offline -B --no-transfer-progress 2>/dev/null || true

COPY src ./src
RUN mvn package -DskipTests -B --no-transfer-progress

# Extract layered JAR for optimised Docker layer caching
RUN java -Djarmode=layertools \
    -jar target/mcp-connector-*.jar extract \
    --destination target/extracted

# ═══════════════════════════════════════════════════════════════
#  Stage 2 — Runtime
# ═══════════════════════════════════════════════════════════════
FROM eclipse-temurin:21-jre-alpine AS runtime

# Non-root user
RUN addgroup -S queriai && adduser -S queriai -G queriai
USER queriai

WORKDIR /app

# Copy layers in dependency-frequency order (best cache hit ratio)
COPY --from=builder --chown=queriai:queriai /build/target/extracted/dependencies/          ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/spring-boot-loader/    ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/application/           ./

# MCP service port
EXPOSE 8083

# JVM tuning:
#   -XX:+UseContainerSupport   → honour K8s cgroup limits
#   -XX:MaxRAMPercentage=75.0  → use 75% of pod RAM for heap
#   -XX:+UseZGC                → low-latency GC (important for DB query latency)
#   -Xss256k                   → reduce thread stack (many virtual threads)
ENV JAVA_OPTS="-XX:+UseContainerSupport \
               -XX:MaxRAMPercentage=75.0 \
               -XX:+UseZGC \
               -Xss256k \
               -Djava.security.egd=file:/dev/./urandom"

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
  CMD wget -qO- http://localhost:8083/actuator/health | grep -q '"status":"UP"' || exit 1
