# Throwaway Codync host for end-to-end tests. Never point it at real hosts.
# Base: python:3.12-slim-bookworm (Docker Hub official), digest pinned.
FROM python@sha256:44cf1793efa7c7a476bb0f2cff81443f4a072c90c1cb127e2924933daa3e8c64

# Source: https://github.com/leepokai/Codync/releases/tag/v2.58.3
# sha256 = the "digest" GitHub shows for the asset (checked 2026-12-09).
ARG CODYNC_VERSION=v2.58.3
ARG HOST_SHA256=68a1ca86ad6a68e91c2eb05934266446dd2a666e6389c073fecadcafbe7a0122
# host/tests/fake_agent.py at the same tag (Apache-2.0).
ARG FAKE_AGENT_SHA256=47c566e1af08b02a40cdb8e878d9b629301497a02cf1d56b590c489767f01ce2

RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates curl \
 && rm -rf /var/lib/apt/lists/*
RUN set -eu; cd /tmp; \
  curl -fsSL --retry 5 --retry-all-errors -o host.tgz \
    https://github.com/leepokai/Codync/releases/download/$CODYNC_VERSION/codync-host-linux-x86_64.tar.gz; \
  echo "$HOST_SHA256  host.tgz" | sha256sum -c -; \
  tar xzf host.tgz; mv codync-host-linux-x86_64 /opt/codync; rm host.tgz; \
  ln -s /opt/codync/codync-host /usr/local/bin/codync-host; \
  curl -fsSL --retry 5 --retry-all-errors -o /opt/fake_agent.py \
    https://raw.githubusercontent.com/leepokai/Codync/$CODYNC_VERSION/host/tests/fake_agent.py; \
  echo "$FAKE_AGENT_SHA256  /opt/fake_agent.py" | sha256sum -c -

# Same isolation env as upstream's test host (host/tests/common/src/lib.rs).
ENV CODYNC_HOME=/data \
    CODYNC_AGENT_CHECKS=off \
    CODYNC_VAULT=folder \
    CODYNC_AGENT_SHIMS=off
COPY testhost-entrypoint.sh /entrypoint.sh
COPY testhost-admin.py /opt/testhost-admin.py
# 19222: the host's API and /channel. 19223: testhost-admin.py, the helper ./dev/testhost calls
# from the dev container (pair, approve, fake-bot, token, logs), since the host's own CLI and its
# control API work only on the host's loopback.
EXPOSE 19222 19223
ENTRYPOINT ["/entrypoint.sh"]
