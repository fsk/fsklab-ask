# syntax=docker/dockerfile:1
# Build context: repository root

FROM node:20-alpine AS frontend
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM maven:3.9.9-eclipse-temurin-21 AS backend
WORKDIR /build
COPY backend/pom.xml .
RUN mvn -q -B dependency:go-offline
COPY backend/src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:21-jre-jammy AS runtime
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl fontconfig \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system ask \
    && useradd --system --gid ask --home-dir /app ask \
    && mkdir -p /app/uploads /app/frontend \
    && chown -R ask:ask /app

WORKDIR /app
COPY --from=backend /build/target/ask-backend.jar /app/ask-backend.jar
COPY --from=frontend --chown=ask:ask /frontend/dist/ /app/frontend/

ENV FRONTEND_DIR=/app/frontend \
    UPLOAD_DIR=/app/uploads \
    SERVER_PORT=8080 \
    JAVA_OPTS="-Xms128m -Xmx768m -XX:MaxMetaspaceSize=192m -Djava.awt.headless=true"

USER ask
EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --retries=5 \
  CMD curl -fsS http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/ask-backend.jar"]
