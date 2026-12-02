FROM ubuntu:24.04

ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
    bash ca-certificates build-essential cmake ninja-build make pkg-config \
    python3 python3-venv python3-pip nodejs npm perl ruby php-cli lua5.4 \
    curl wget git jq unzip zip file xz-utils tar \
    autoconf automake libtool meson \
    && rm -rf /var/lib/apt/lists/*

RUN useradd --uid 65534 --no-create-home --shell /usr/sbin/nologin runner \
    && mkdir -p /workspace /tmp \
    && chown -R 65534:65534 /workspace /tmp

USER 65534:65534
WORKDIR /workspace
