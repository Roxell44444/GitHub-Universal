FROM debian:bookworm-slim

ARG TARGETARCH
ARG WASMTIME_VERSION=51.0.0

RUN set -eux; \
    apt-get update; \
    apt-get install -y --no-install-recommends ca-certificates curl xz-utils; \
    rm -rf /var/lib/apt/lists/*; \
    case "$TARGETARCH" in \
      amd64) \
        asset="wasmtime-v${WASMTIME_VERSION}-x86_64-linux.tar.xz"; \
        digest="a18020674fac4107f329bc9ed720ea9c88e4b30a61e8a527787bcce051123d32" ;; \
      arm64) \
        asset="wasmtime-v${WASMTIME_VERSION}-aarch64-linux.tar.xz"; \
        digest="a263f34aefad1b24ba4d9ca635ddfea415f4acfe3f3f1bb6d4525c34fc6a7397" ;; \
      *) echo "Unsupported CPU architecture for Wasmtime: $TARGETARCH" >&2; exit 1 ;; \
    esac; \
    curl --fail --location --retry 3 \
      "https://github.com/bytecodealliance/wasmtime/releases/download/v${WASMTIME_VERSION}/${asset}" \
      --output /tmp/wasmtime.tar.xz; \
    echo "${digest}  /tmp/wasmtime.tar.xz" | sha256sum --check -; \
    mkdir -p /tmp/wasmtime-unpack /usr/local/bin; \
    tar -xJf /tmp/wasmtime.tar.xz -C /tmp/wasmtime-unpack; \
    find /tmp/wasmtime-unpack -type f -name wasmtime -exec install -m 0755 {} /usr/local/bin/wasmtime \; -quit; \
    test -x /usr/local/bin/wasmtime; \
    rm -rf /tmp/wasmtime.tar.xz /tmp/wasmtime-unpack

USER 65534:65534
WORKDIR /workspace
ENTRYPOINT ["/usr/local/bin/wasmtime"]
CMD ["--version"]
