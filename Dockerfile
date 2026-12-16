# syntax=docker/dockerfile:1
# Base images are the Docker Official Images, pulled from their Amazon ECR Public copy so
# builds do not depend on Docker Hub availability or rate limits.

# ---- Build -----------------------------------------------------------------
FROM public.ecr.aws/docker/library/eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle
COPY config config
COPY core core
COPY server server
ARG TIEPLATE_BUILD_NUMBER=0
ARG GITHUB_SHA=unknown
ENV TIEPLATE_BUILD_NUMBER=${TIEPLATE_BUILD_NUMBER} GITHUB_SHA=${GITHUB_SHA}
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew :server:installDist -Ptieplate.skipAndroid=true --no-daemon --console=plain

# ---- Run -------------------------------------------------------------------
FROM public.ecr.aws/docker/library/eclipse-temurin:21-jre
LABEL org.opencontainers.image.source="https://github.com/lobojoel2003/Tieplate" \
      org.opencontainers.image.licenses="AGPL-3.0-only"
RUN groupadd --system --gid 10001 tieplate && useradd --system --uid 10001 --gid tieplate --home /opt/tieplate tieplate
COPY --from=build /src/server/build/install/tieplate-server /opt/tieplate
USER tieplate
ENV PORT=8080
EXPOSE 8080
ENTRYPOINT ["/opt/tieplate/bin/tieplate-server"]
CMD ["serve"]
