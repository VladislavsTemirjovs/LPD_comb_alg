# Tower Defense optimizer — one image with the Spring Boot backend and the Vue UI (served from /).
#
# The image contains NO Timefold Enterprise license. Supply it when the container starts, either
#   -e TIMEFOLD_LICENSE="$(cat timefold-license.pem)"                      (the PEM text), or
#   -v /path/timefold-license.pem:/run/secrets/timefold-license.pem:ro      (TIMEFOLD_LICENSE_PATH points there).
# Without a license the server still starts and solves (checked 2026-12-28: same optimum on xs-8x8) and Timefold
# logs no license line; Enterprise-only features are then not licensed. With the license the log confirms it.
#
# Build:  docker build -t tower-defense-optimizer .
# Run:    docker compose up            (reads TIMEFOLD_LICENSE_PATH from .env, see docker-compose.yml)

# --- 1. UI ---------------------------------------------------------------------------------------------------------
FROM node:22-alpine AS ui
WORKDIR /ui
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# --- 2. backend jar (the UI goes into classpath:/static) -----------------------------------------------------------
FROM eclipse-temurin:21-jdk AS backend
WORKDIR /src
COPY backend/mvnw backend/pom.xml ./
COPY backend/.mvn .mvn
RUN sed -i "s/\r$//" mvnw && chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY backend/src src
COPY --from=ui /ui/dist src/main/resources/static
# tests need the license, so they run outside the image build (./mvnw test)
RUN ./mvnw -B -q -DskipTests package && cp target/backend-*.jar /app.jar

# --- 3. runtime ----------------------------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre
RUN groupadd --system td && useradd --system --gid td --home-dir /app td \
    && mkdir -p /app /data/cache && chown -R td:td /app /data
WORKDIR /app
COPY --from=backend --chown=td:td /app.jar app.jar
USER td
# precomputed wave/pair tables (S4/S5/S8) are written here; mount a volume to keep them across restarts
ENV TD_CACHE_DIR=/data/cache \
    TIMEFOLD_LICENSE_PATH=/run/secrets/timefold-license.pem \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"
VOLUME /data/cache
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -qO- http://localhost:8080/actuator/health >/dev/null 2>&1 || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
