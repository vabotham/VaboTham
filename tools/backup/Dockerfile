# syntax=docker/dockerfile:1

FROM postgres:18-bookworm

ARG TARGETARCH
ARG AGE_VERSION=1.4.0
ARG AGE_SHA256_AMD64=63d2f666efd5456eff86c956449ecb322f2b6eb6c5a5af4714ebb318650867cd
ARG AGE_SHA256_ARM64=2d6f8a8c3eb30f365103993601a71fce71e57eeccf6a4c43c42192f899eab436

RUN apt-get update \
    && apt-get install -y --no-install-recommends rclone ca-certificates curl \
    && rm -rf /var/lib/apt/lists/* \
    && case "${TARGETARCH:-amd64}" in \
         amd64) AGE_SHA256="$AGE_SHA256_AMD64" ;; \
         arm64) AGE_SHA256="$AGE_SHA256_ARM64" ;; \
         *) echo "Unsupported TARGETARCH: ${TARGETARCH}" >&2; exit 1 ;; \
       esac \
    && curl -fsSL "https://github.com/FiloSottile/age/releases/download/v${AGE_VERSION}/age-v${AGE_VERSION}-linux-${TARGETARCH:-amd64}.tar.gz" -o /tmp/age.tar.gz \
    && echo "${AGE_SHA256}  /tmp/age.tar.gz" | sha256sum -c - \
    && tar --no-same-owner -xzf /tmp/age.tar.gz -C /usr/local/bin --strip-components=1 age/age age/age-keygen \
    && rm -f /tmp/age.tar.gz

COPY tools/backup/backup.sh tools/backup/restore.sh tools/backup/verify-restore.sh /usr/local/bin/
RUN chmod 0755 /usr/local/bin/backup.sh /usr/local/bin/restore.sh /usr/local/bin/verify-restore.sh

USER postgres
ENTRYPOINT ["/usr/local/bin/backup.sh"]
CMD []
