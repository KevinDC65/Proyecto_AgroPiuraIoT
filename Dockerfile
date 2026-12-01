# =====================================================================
# AgroPiura IoT - Dockerfile multi-stage (JDK 25 build / JRE 25 runtime)
# =====================================================================

FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Copiar wrapper y descriptor primero para aprovechar la caché de dependencias
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline

# Copiar código fuente y generar propiedades desde plantillas sin secretos
COPY src/ src/
RUN cp src/main/resources/application.properties.example src/main/resources/application.properties \
    && cp src/main/resources/application-prod.properties.example src/main/resources/application-prod.properties \
    && ./mvnw -B package -DskipTests

FROM eclipse-temurin:25-jre AS runtime
WORKDIR /app

# Usuario sin privilegios y carpeta de logs con permisos de escritura
# (chmod 777 en /app/logs para compatibilidad con UIDs aleatorios de Heroku)
RUN groupadd --system agropiura \
    && useradd --system --gid agropiura --home-dir /app --shell /sbin/nologin agropiura \
    && mkdir -p /app/logs \
    && chown -R agropiura:agropiura /app \
    && chmod 777 /app/logs \
    && if ! command -v curl >/dev/null 2>&1; then \
         apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*; \
       fi

COPY --from=build --chown=agropiura:agropiura /workspace/target/AgroPiuraIoT-*.jar /app/app.jar
COPY --chown=agropiura:agropiura docker-entrypoint.sh /app/docker-entrypoint.sh
RUN chmod +x /app/docker-entrypoint.sh

USER agropiura
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
    CMD curl -fsS http://localhost:${PORT:-8080}/login >/dev/null || exit 1

ENTRYPOINT ["/app/docker-entrypoint.sh"]
