# CPU-only demonstration. Build from intake/ using the JDK supplied by the builder.
FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
RUN mvn --batch-mode --no-transfer-progress -DskipTests package

FROM ollama/ollama:0.9.6 AS inference
FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl ca-certificates tini libgomp1 \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 studio && useradd --uid 10001 --gid studio --create-home studio \
    && mkdir -p /opt/studio /var/lib/studio /var/cache/models && chown studio:studio /var/lib/studio /var/cache/models
COPY --from=inference /bin/ollama /usr/bin/ollama
COPY --from=inference /usr/lib/ollama/ /usr/lib/ollama/
COPY --from=build --chmod=0644 /build/target/intake-1.0.0.jar /opt/studio/app.jar
COPY --chmod=0644 deploy/start.sh /opt/studio/start.sh
ENV TIMBRE_MODEL_SHA256=65ec06548149b04c096a120e4a6da9d4017ea809c91734ea5631e89f96ddc57b OLLAMA_MODELS=/var/cache/models OLLAMA_HOST=127.0.0.1:11434 OLLAMA_NUM_PARALLEL=1 OLLAMA_MAX_LOADED_MODELS=1 \
    TIMBRE_OLLAMA_MODEL=qwen2.5:1.5b TIMBRE_OLLAMA_ENABLED=true SERVER_ADDRESS=0.0.0.0 \
    TIMBRE_DATABASE_URL="jdbc:h2:file:/var/lib/studio/timbre;WRITE_DELAY=0;LOCK_TIMEOUT=10000" \
    SERVER_SERVLET_SESSION_COOKIE_SECURE=true JAVA_TOOL_OPTIONS="-Xms128m -Xmx480m"
WORKDIR /opt/studio
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=4s --start-period=240s --retries=3 CMD curl -fsS http://127.0.0.1:${PORT:-8080}/readyz >/dev/null || exit 1
ENTRYPOINT ["/usr/bin/tini","--","bash","/opt/studio/start.sh"]
