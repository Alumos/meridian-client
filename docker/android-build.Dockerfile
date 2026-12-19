# Android build environment. Runs as linux/amd64 because Google ships aapt2 for Linux on x86_64 only;
# on Apple silicon Docker emulates it.
FROM --platform=linux/amd64 eclipse-temurin:17-jdk-noble

ARG CMDLINE_TOOLS_ZIP=commandlinetools-linux-17093898_latest.zip
ARG CMDLINE_TOOLS_SHA1=004febf4fc1c08a429c3a8bb9811ce5b48c69652
ARG GRADLE_VERSION=9.9.4
ARG GRADLE_SHA256=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b

ENV ANDROID_HOME=/opt/android-sdk
ENV PATH=/opt/gradle/bin:${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${PATH}

RUN apt-get update \
    && apt-get install -y --no-install-recommends unzip curl git \
    && rm -rf /var/lib/apt/lists/*

RUN curl -fsSLo /tmp/tools.zip "https://dl.google.com/android/repository/${CMDLINE_TOOLS_ZIP}" \
    && echo "${CMDLINE_TOOLS_SHA1}  /tmp/tools.zip" | sha1sum -c - \
    && mkdir -p "${ANDROID_HOME}/cmdline-tools" \
    && unzip -q /tmp/tools.zip -d /tmp/tools \
    && mv /tmp/tools/cmdline-tools "${ANDROID_HOME}/cmdline-tools/latest" \
    && rm -rf /tmp/tools /tmp/tools.zip

# Only used to generate the Gradle wrapper; builds run through ./gradlew.
RUN curl -fsSLo /tmp/gradle.zip "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" \
    && echo "${GRADLE_SHA256}  /tmp/gradle.zip" | sha256sum -c - \
    && unzip -q /tmp/gradle.zip -d /opt \
    && mv "/opt/gradle-${GRADLE_VERSION}" /opt/gradle \
    && rm /tmp/gradle.zip

# cmdline-tools 24 replaced sdkmanager with `android sdk` (no separate license step).
RUN android --no-metrics sdk install "platform-tools" "platforms;android-36" "platforms;android-37.1" "build-tools;36.0.0" \
    && rm -rf /root/.android/cache

WORKDIR /workspace
