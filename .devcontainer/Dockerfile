# Dev container for codync-spot (service `dev` in compose.yaml). Everything is pinned.
#
# Base: Eclipse Temurin JDK 21 on Ubuntu 24.04 (Docker Hub, official image).
#   tag eclipse-temurin:21.0.9_10-jdk-noble, digest pinned below.
# Android SDK zips: Google's SDK repository, https://dl.google.com/android/repository/
#   (index: repository2-3.xml). The sha1 values are the ones Google publishes
#   in that index; the sha256 values were computed on 2026-12-09 from the same files.
#   Same SDK as upstream Codync apps/android CI: platform 37.0, build-tools 37.0.0.
FROM eclipse-temurin@sha256:f3f6ba56a9ab68c1e99310d3b06bd1279ed03db00c581d8e22bb2e65d6ce8fa4

ENV ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk
ENV PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/37.0.0:$PATH

RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip ca-certificates curl \
 && rm -rf /var/lib/apt/lists/*

# cmdline-tools + platform-tools straight from zips: name | sha1 (Google) | sha256
ARG SDK_URL=https://dl.google.com/android/repository
RUN set -eu; cd /tmp; \
  fetch() { \
    curl -fsSL --retry 5 --retry-all-errors -o "$1" "$SDK_URL/$1"; \
    echo "$2  $1" | sha1sum -c -; \
    echo "$3  $1" | sha256sum -c -; \
  }; \
  fetch commandlinetools-linux-17093898_latest.zip 004febf4fc1c08a429c3a8bb9811ce5b48c69652 c71a5ad028f8cd0ed744b0876beb0007f93d082a7ba3e215685bb2b6420da9d3; \
  fetch platform-tools_r37.0.4-linux.zip           ea47cb02c83c6194957d618fe62c3d68bccd7f38 dc3b78d8707b2163a510bc6a4715315e7735df71282d5112544fceeb96ad9ec8; \
  mkdir -p $ANDROID_HOME/cmdline-tools $ANDROID_HOME/build-tools $ANDROID_HOME/platforms; \
  unzip -q commandlinetools-linux-17093898_latest.zip && mv cmdline-tools $ANDROID_HOME/cmdline-tools/latest; \
  unzip -q platform-tools_r37.0.4-linux.zip -d $ANDROID_HOME; \
  rm -f /tmp/*.zip; \
  chmod -R a+rX $ANDROID_HOME
# Accept SDK licenses (writes $ANDROID_HOME/licenses). `yes` ends with SIGPIPE, so ignore its status.
RUN (yes || true) | sdkmanager --licenses > /tmp/lic.log 2>&1 || (tail -20 /tmp/lic.log; exit 1); rm /tmp/lic.log
# Platform + build-tools through sdkmanager, so Gradle sees them as installed (package.xml).
# These ids are exact versions; sdkmanager checks each zip against the sha1 in Google's index:
#   build-tools_r37_linux.zip  sha1 70954e99f4c3d9d46ee70fa32624672fe7cd6ebe
#   platform-37.0_r02.zip      sha1 ed8ebf7f8822a4de5686d427f237d2fa30ff7410
RUN sdkmanager --install "platforms;android-37.0" "build-tools;37.0.0" \
 && test "$(grep Pkg.Revision $ANDROID_HOME/platforms/android-37.0/source.properties)" = "Pkg.Revision=2" \
 && chmod -R a+rX $ANDROID_HOME

# Dev user with the host user's uid/gid, so files in the bind mount stay owned by you.
# The base image already has `ubuntu` (1000); replace it.
ARG USER_UID=1000
ARG USER_GID=1000
RUN userdel -r ubuntu 2>/dev/null || true; \
    groupadd -g $USER_GID dev && useradd -m -u $USER_UID -g $USER_GID -s /bin/bash dev; \
    mkdir -p /gradle /home/dev/.android /locks; \
    chown dev:dev /gradle /home/dev/.android /locks
# Tools the dev scripts use inside the container (util-linux gives flock).
RUN apt-get update && apt-get install -y --no-install-recommends git util-linux \
 && rm -rf /var/lib/apt/lists/*
ENV GRADLE_USER_HOME=/gradle IN_DEVCONTAINER=1
USER dev
WORKDIR /workspace
