# ── Stage 1: Build Kotlin/JS web app ──────────────────────────────────────────
FROM eclipse-temurin:25-jdk AS web-builder

# FEED_VERSION is baked into the web bundle (CLIENT_VERSION) at build time. Docker
# ARGs are scoped per-stage, so it must be re-declared here — without it the web
# build falls back to git/scripts (neither is in this stage's context) and ships a
# bogus version even when the server binary reports the right one.
ARG FEED_VERSION=0.0.0-dev

WORKDIR /repo
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle/ gradle/
COPY shared/ shared/
COPY web/ web/
# The yarn lock pins the npm build toolchain (webpack, etc.). Without it Kotlin/JS
# resolves every package fresh; with it, a lock that no longer matches the build's
# dependencies fails :kotlinStoreYarnLock instead of silently re-resolving.
COPY kotlin-js-store/ kotlin-js-store/
# Stub out :app so Gradle's project-directory check passes without the Android SDK.
RUN mkdir -p app && touch app/build.gradle.kts
# fingerprintWebDistribution assembles the cache-busted bundle (content-hashed JS +
# CSS, with index.html rewritten) under web/build/dist/js/fingerprinted.
RUN FEED_VERSION="${FEED_VERSION}" ./gradlew :web:fingerprintWebDistribution --no-daemon

# ── Stage 2: Build Rust server binary ─────────────────────────────────────────
FROM rust:1.100.0 AS rust-builder

WORKDIR /app

# FEED_VERSION is baked into the binary at compile time via option_env!().
# Pass it at build time: docker build --build-arg FEED_VERSION=$(./scripts/version.sh) .
ARG FEED_VERSION=0.0.0-dev

# Copy manifests first; this layer is cached as long as dependencies don't change.
COPY server/Cargo.toml server/Cargo.lock ./
RUN mkdir src && echo 'fn main() {}' > src/main.rs && \
    cargo build --release

# Build the real binary (only this layer re-runs when source or FEED_VERSION changes).
#
# The `touch` is load-bearing. The step above compiled a placeholder `fn main() {}`, and
# the real sources copied in below keep their (older) checkout mtimes, so cargo's
# freshness check can conclude the placeholder is up to date and skip the build
# ("Finished ... in 0.17s", no "Compiling server") — silently shipping a binary that
# exits 0 with no output. Do not try to prevent that by deleting target/release/deps/*:
# cargo 1.100 no longer uses that layout, which is how this broke in v0.11.6. Bumping
# the mtime works independently of cargo's on-disk layout.
COPY server/src ./src
RUN touch src/main.rs && FEED_VERSION="${FEED_VERSION}" cargo build --release

# ── Stage 3: Runtime image ────────────────────────────────────────────────────
FROM debian:bookworm-slim

RUN apt-get update && apt-get install -y --no-install-recommends \
        ca-certificates \
        libsqlite3-0 \
    && rm -rf /var/lib/apt/lists/*

RUN groupadd --gid 1001 feed && \
    useradd --uid 1001 --gid feed --shell /bin/sh --no-create-home feed

WORKDIR /app
COPY --from=rust-builder /app/target/release/server /usr/local/bin/server
COPY --from=web-builder /repo/web/build/dist/js/fingerprinted /app/web
RUN mkdir -p /app/data && chown -R feed:feed /app

USER feed

VOLUME ["/app/data"]
EXPOSE 3000
ENV RUST_LOG=info
# Emit structured JSON logs in the container so journald entries are jq-queryable.
ENV LOG_FORMAT=json
CMD ["server"]
