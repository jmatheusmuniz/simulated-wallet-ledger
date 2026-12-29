# Stage 1: build the Angular production bundle
FROM node:24-alpine AS frontend-build
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# Stage 2: build the Spring Boot executable jar
FROM eclipse-temurin:25-jdk-alpine AS backend-build
WORKDIR /backend
COPY backend/.mvn ./.mvn
COPY backend/mvnw backend/pom.xml ./
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw \
    && ./mvnw --batch-mode --no-transfer-progress dependency:go-offline
COPY backend/src ./src
RUN ./mvnw --batch-mode --no-transfer-progress package -DskipTests \
    && find target -maxdepth 1 -name '*.jar' ! -name '*.original' -exec cp {} /backend/app.jar \;

# Stage 3: minimal non-root runtime serving API + Angular SPA
FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app
COPY --from=backend-build /backend/app.jar /app/app.jar
COPY --from=frontend-build /frontend/dist/frontend/browser /app/static
RUN chown -R app:app /app
USER app

ENV PORT=8080 \
    SPRING_WEB_RESOURCES_STATIC_LOCATIONS=file:/app/static/,classpath:/static/ \
    APP_SPA_INDEX_LOCATION=file:/app/static/index.html

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -qO- "http://127.0.0.1:${PORT}/actuator/health" | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java -XX:MaxRAMPercentage=65.0 -XX:InitialRAMPercentage=25.0 -Djava.security.egd=file:/dev/./urandom -jar /app/app.jar"]
