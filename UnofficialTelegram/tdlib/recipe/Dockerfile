# TDLib's own example/android/Dockerfile, changed: armeabi-v7a only, a fixed commit, stages that run side by side
FROM --platform=linux/amd64 ubuntu:24.04 AS tools
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -yq default-jdk g++ git gperf make perl php-cli unzip wget && rm -rf /var/lib/apt/lists/*
WORKDIR /home

FROM tools AS source
ARG COMMIT_HASH=61f2c63ee8aa0020f00d1d937b3eefb47a466767
RUN git init -q td && cd td && git fetch -q --depth 1 https://github.com/tdlib/td.git "$COMMIT_HASH" && git checkout -q FETCH_HEAD && git rev-parse HEAD

FROM tools AS openssl
ARG ANDROID_NDK_VERSION=23.2.8568313
COPY ./check-environment.sh ./fetch-sdk.sh ./
RUN ./fetch-sdk.sh SDK "$ANDROID_NDK_VERSION"
COPY ./build-openssl.sh ./
RUN ./build-openssl.sh SDK "$ANDROID_NDK_VERSION" openssl OpenSSL_1_1_1w ""

FROM openssl AS build
COPY --from=source /home/td td
ENV CMAKE_BUILD_PARALLEL_LEVEL=6
ARG ANDROID_API_LEVEL=26
RUN td/example/android/build-tdlib.sh SDK 23.2.8568313 openssl c++_static Java "$ANDROID_API_LEVEL" armeabi-v7a && rm -rf td/example/android/build-*

FROM scratch
COPY --from=build /home/td/example/android/tdlib/tdlib* /
