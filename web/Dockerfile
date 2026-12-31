# Single static Caddy web container serving both:
#   - /         -> /srv/site
#   - /app/     -> /srv/webapp (Kotlin/Wasm SPA)
#
# Build from repository root:
#   docker build -f web/Dockerfile -t vabotham-web .
#
# Configure healthcheck path to `/healthz`.

FROM eclipse-temurin:25-jdk AS builder
ARG VABOTHAM_CLERK_PUBLISHABLE_KEY
ARG VABOTHAM_API_BASE_URL
ARG VABOTHAM_ACCOUNT_PORTAL_URL
ARG VABOTHAM_REQUIRE_PROD=true
ENV VABOTHAM_CLERK_PUBLISHABLE_KEY=${VABOTHAM_CLERK_PUBLISHABLE_KEY} \
    VABOTHAM_API_BASE_URL=${VABOTHAM_API_BASE_URL} \
    VABOTHAM_ACCOUNT_PORTAL_URL=${VABOTHAM_ACCOUNT_PORTAL_URL} \
    VABOTHAM_REQUIRE_PROD=${VABOTHAM_REQUIRE_PROD}
WORKDIR /workspace
COPY . .
RUN apt-get update && apt-get install -y --no-install-recommends nodejs python3 && rm -rf /var/lib/apt/lists/*
RUN chmod +x ./gradlew ./tools/dev/build-webapp.sh \
    && ./tools/dev/build-webapp.sh

FROM caddy:2-alpine AS runtime
COPY web/Caddyfile /etc/caddy/Caddyfile
COPY web/smoke_caddy.sh /tmp/smoke_caddy.sh
COPY web/site /srv/site
COPY --from=builder /workspace/app/webApp/build/webapp /srv/webapp
RUN rm -f /srv/site/_headers /srv/site/_redirects /srv/webapp/_headers /srv/webapp/_redirects \
    && sh /tmp/smoke_caddy.sh /etc/caddy/Caddyfile \
    && rm -f /tmp/smoke_caddy.sh

EXPOSE 8080
CMD ["caddy", "run", "--config", "/etc/caddy/Caddyfile", "--adapter", "caddyfile"]
