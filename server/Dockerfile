# syntax=docker/dockerfile:1

FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS builder
WORKDIR /workspace
COPY . .
RUN ./gradlew :server:installDist --no-daemon --console=plain

FROM eclipse-temurin:25-jre AS runtime
RUN useradd --system --uid 10001 --home-dir /app --create-home --shell /usr/sbin/nologin vabotham
WORKDIR /app
COPY --from=builder /workspace/server/build/install/server/ /app/
COPY --from=builder /workspace/LICENSE /workspace/NOTICE /app/
RUN chown -R vabotham:vabotham /app
USER vabotham
ENV PORT=3001
EXPOSE 3001
ENTRYPOINT ["/app/bin/server"]
