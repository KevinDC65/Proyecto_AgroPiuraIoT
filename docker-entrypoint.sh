#!/bin/sh
set -e

# Convierte automáticamente DATABASE_URL de Heroku/Render/Railway
# (postgres://usuario:clave@host:puerto/bd) en DB_URL, DB_USER y DB_PASSWORD
# con sslmode=require cuando DB_URL no fue definida explícitamente.
if [ -z "${DB_URL:-}" ] && [ -n "${DATABASE_URL:-}" ]; then
    rest="${DATABASE_URL#postgres://}"
    rest="${rest#postgresql://}"

    creds="${rest%@*}"
    host_and_db="${rest##*@}"

    export DB_USER="${creds%%:*}"
    export DB_PASSWORD="${creds#*:}"

    sslmode="${DB_SSLMODE:-require}"
    case "$host_and_db" in
        *\?*) export DB_URL="jdbc:postgresql://${host_and_db}&sslmode=${sslmode}" ;;
        *)    export DB_URL="jdbc:postgresql://${host_and_db}?sslmode=${sslmode}" ;;
    esac
fi

JAVA_OPTS="${JAVA_OPTS:--XX:MaxRAMPercentage=75.0}"
PORT="${PORT:-8080}"

# shellcheck disable=SC2086
exec java $JAVA_OPTS -Dserver.port="${PORT}" -jar /app/app.jar "$@"
