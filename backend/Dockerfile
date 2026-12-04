# The API, as a container: built from source, run as a non-root user on a JRE.
#
#   docker build -t autox-api backend/
#   docker run --env-file <your env file> -p 8080:8080 autox-api
#
# Configuration comes from environment variables only — there is no .env inside the image,
# and the loader that reads one locally finds nothing here and does nothing.
#
# Both base images are pinned by digest, as the scanner and MinIO are: a tag is a promise
# about what you will get, a digest is what you get. Dependabot proposes new digests.

# ---- build ----------------------------------------------------------------------------
# JDK 21, like the runtime image below and CI. Dependabot refreshes this tag's digest only:
# a new Maven or JDK in the tag is a deliberate upgrade (PR #24 moved it to JDK 27).
FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
WORKDIR /build

# Dependencies first, in their own layer, so a source change does not download them again.
COPY pom.xml .
RUN mvn -B --no-transfer-progress dependency:go-offline

# Tests are not run here: CI runs all of them, against real PostgreSQL and MinIO, before
# anything is deployed — and they need Docker, which a build container does not have.
# maven.test.skip rather than skipTests, so the test sources are not even compiled.
COPY src ./src
RUN mvn -B --no-transfer-progress -Dmaven.test.skip=true package \
 && cp target/autox-backend-*.jar app.jar \
 && java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# ---- run ------------------------------------------------------------------------------
# Alpine's Temurin JRE: no compiler, no Maven, no JDK tools, and it ships the fonts the
# demo photo painter needs. Java 21; moving to 25 is a migration, not a digest refresh.
FROM eclipse-temurin:21-jre-alpine@sha256:5d7689f47d670aca766b9503a70bccc2d73b4eb9221ae8f714ae958313c4ce70

# Alpine's own security fixes, applied at build time rather than waiting for Temurin to
# rebuild its image. Alpine publishes a fixed package in the stable branch days before the
# Temurin image that contains it: in October 2026 the image already had the fixed libexpat
# but not the fixed brotli-libs, which Alpine 3.24 had, and the scan below failed on it.
#
# The price is reproducibility. The digest above still fixes the JRE and the Alpine release
# (3.24), but the packages inside can now differ between two builds of the same commit, by
# whatever revisions Alpine shipped in between: security and bug fixes only, on a stable
# branch, never a new release. What actually shipped is the scanned image's own digest, not
# this file. A builder that caches layers keeps this one until the line above changes.
RUN apk upgrade --no-cache

# TEMPORARY — the eMudhra intermediate CA compromise (October 2026). Remove this step once
# the JRE image above is a Temurin 21.0.13 or later. That release drops this root itself,
# so the step then reports "already absent", which is the signal to delete it.
#
# Six TLS intermediates whose private keys were recovered chain to "emSign Root TLS CA - G3",
# which is not in this JRE's cacerts. But that root is cross-signed by "emSign ECC Root CA -
# G3", which is, and Java does not check revocation in a TLS handshake. So until this step,
# the API would accept a certificate made with any of those keys, for any host, Supabase
# included. Removing that one root is OpenJDK's interim advice (openjdk.org/emudhra); the
# others it names either are not in Temurin's cacerts or do not lead to these intermediates.
# Matched by SHA-256 fingerprint, not by alias, which Temurin spells differently across
# builds. Checked with the PKIX validator: see docs/weaknesses.md, R9.
RUN set -eu; \
    fingerprint='86:A1:EC:BA:08:9C:4A:8D:3B:BE:27:34:C6:12:BA:34:1D:81:3E:04:3C:F9:E8:A8:62:CD:5C:57:A3:6B:BE:6B'; \
    alias="$(keytool -list -v -cacerts -storepass changeit \
        | awk -v fp="$fingerprint" '/^Alias name: /{a=substr($0,13)} $1=="SHA256:" && $2==fp {print a}')"; \
    if [ -n "$alias" ]; then \
        keytool -delete -cacerts -storepass changeit -alias "$alias"; \
        echo "Removed emSign ECC Root CA - G3 ($alias) from cacerts"; \
    else \
        echo "emSign ECC Root CA - G3 already absent from cacerts: this step can be removed"; \
    fi; \
    if keytool -list -v -cacerts -storepass changeit | grep -q "SHA256: $fingerprint"; then \
        echo "emSign ECC Root CA - G3 is still in cacerts" >&2; exit 1; \
    fi

RUN addgroup -S -g 10001 autox && adduser -S -u 10001 -G autox -H -s /sbin/nologin autox
WORKDIR /app

# Least-often-changed first, so a code change ships one small layer.
COPY --from=build /build/extracted/dependencies/ ./
COPY --from=build /build/extracted/spring-boot-loader/ ./
COPY --from=build /build/extracted/snapshot-dependencies/ ./
COPY --from=build /build/extracted/application/ ./

USER 10001:10001

# Sized for a 512 MB container (Render's free instance), where the JVM's defaults are
# wrong in both directions: a quarter of memory for the heap is too little, and nothing
# bounds the rest. Measured with the demo seed running, which is the heaviest thing it does.
#   MaxRAMPercentage=55    ~280 MB of heap; the remainder is for metaspace, thread stacks,
#                          the code cache and the native buffers image decoding uses outside
#                          the heap. The container peaked at ~340 MB during the demo seed
#   MaxMetaspaceSize       a ceiling, so a leak fails here rather than in the kernel
#   ReservedCodeCacheSize  small, because of the next flag
#   TieredStopAtLevel=1    the quick compiler only. With a tenth of a CPU, the optimising
#                          compiler spends minutes of it during startup for gains a demo's
#                          traffic never collects
#   UseSerialGC            the collector with the least overhead, for one core
#   Xss512k                half the default stack per thread
#   ExitOnOutOfMemoryError die and be restarted, rather than limp on in a broken state
# Override the lot with JAVA_OPTS on a larger instance.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=55 -XX:MaxMetaspaceSize=192m -XX:ReservedCodeCacheSize=48m -XX:TieredStopAtLevel=1 -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError"

# The platform says which port to listen on. Render sets PORT (10000 unless changed);
# most platforms do the same. Without it, 8080.
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Dserver.port=\"${PORT:-8080}\" -jar /app/app.jar"]
