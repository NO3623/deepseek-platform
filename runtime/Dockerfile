# DeepSeek Harness runtime image.
# One container hosts exactly one harness session and speaks JSON-RPC on stdio.

FROM node:24-slim

ARG DSH_VERSION=0.2.2-rc.1
ARG NPM_REGISTRY=https://registry.npmmirror.com
ARG DEBIAN_MIRROR=http://mirrors.aliyun.com

ENV NPM_CONFIG_REGISTRY=${NPM_REGISTRY} \
    NPM_CONFIG_FUND=false \
    NPM_CONFIG_AUDIT=false \
    PNPM_HOME=/usr/local/bin \
    NARB_DISABLE_NATIVE_CACHE=1

RUN sed -i \
    -e "s|http://deb.debian.org/debian-security|${DEBIAN_MIRROR}/debian-security|g" \
    -e "s|http://deb.debian.org/debian|${DEBIAN_MIRROR}/debian|g" \
    /etc/apt/sources.list.d/debian.sources \
    && apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates tini \
    && rm -rf /var/lib/apt/lists/*

RUN npm install -g pnpm@10 "@deepseek-ai/dsh@${DSH_VERSION}"

# Pre-initialize the sdk profile once at build time so sessions never need the
# network just to bootstrap. The entrypoint copies this template into DSH_HOME.
ENV DSH_HOME=/opt/dsh-template \
    DSH_MAX_TOKENS_AS_SUCCESS=true \
    HOME=/root
RUN mkdir -p /opt/dsh-template \
    && (timeout 90 dsh --profile sdk </dev/null >/tmp/init.log 2>&1 || true) \
    && cat /tmp/init.log \
    && test -f /opt/dsh-template/profiles/sdk/package.json \
    && rm -f /opt/dsh-template/.credentials.yaml /opt/dsh-template/.anonymous-user-id \
    && chmod -R a+rX /opt/dsh-template

# Runtime state must live in the mounted volume, never in the image layer.
ENV DSH_HOME=/data/dsh-home \
    HOME=/tmp

COPY entrypoint.sh /usr/local/bin/entrypoint.sh
COPY opencode-go.patch.yml /opt/dsh-platform/opencode-go.patch.yml
RUN chmod 0755 /usr/local/bin/entrypoint.sh

WORKDIR /workspace
USER 1000:1000

ENTRYPOINT ["/usr/bin/tini", "--", "/usr/local/bin/entrypoint.sh"]
CMD ["--profile", "sdk"]
