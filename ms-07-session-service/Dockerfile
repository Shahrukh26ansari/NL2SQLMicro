FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn dependency:go-offline -B --no-transfer-progress 2>/dev/null || true
COPY src ./src
RUN mvn package -DskipTests -B --no-transfer-progress
RUN java -Djarmode=layertools -jar target/session-service-*.jar extract --destination target/extracted

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S queriai && adduser -S queriai -G queriai
USER queriai
WORKDIR /app
COPY --from=builder --chown=queriai:queriai /build/target/extracted/dependencies/          ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/spring-boot-loader/    ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=queriai:queriai /build/target/extracted/application/           ./

EXPOSE 8087
EXPOSE 5704

# Session service is memory-moderate (50K sessions × ~1KB avg = ~50MB)
# plus JVM overhead. 512Mi limit is comfortable.
ENV JAVA_OPTS="-XX:+UseContainerSupport \
               -XX:MaxRAMPercentage=75.0 \
               -XX:+UseZGC \
               -Djava.security.egd=file:/dev/./urandom"

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
  CMD wget -qO- http://localhost:8087/actuator/health | grep -q '"status":"UP"' || exit 1
