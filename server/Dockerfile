# Liora's home server (docs/server.md). Gradle builds it first, so the image only needs Java:
#   ./gradlew :server:installDist && docker build -t liora-server server
#
# Ubuntu rather than Alpine: the SQLite that Liora bundles needs glibc.
FROM eclipse-temurin:21-jre-noble

LABEL org.opencontainers.image.title="Liora server" \
      org.opencontainers.image.description="Your own server for Liora, the workout tracker" \
      org.opencontainers.image.source="https://github.com/Tidesx3/LioraTracker"

COPY build/install/liora-server /opt/liora
RUN mkdir /data && chown 1000:1000 /data

ENV PATH="/opt/liora/bin:${PATH}" \
    LIORA_DATA=/data \
    LIORA_PORT=5467 \
    JAVA_OPTS="-XX:+UseSerialGC -XX:MaxRAMPercentage=50"

USER 1000:1000
WORKDIR /data
VOLUME /data
EXPOSE 5467

# There's no curl in here, but bash can open a connection by itself.
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --start-interval=2s \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/${LIORA_PORT} && printf 'GET /health HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n' >&3 && grep -q '^HTTP/1.1 200' <&3"]

# The start script hands over to Java, which so gets Docker's stop signal and closes its databases.
ENTRYPOINT ["liora-server"]
