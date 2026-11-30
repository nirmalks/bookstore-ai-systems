#!/usr/bin/env bash
# Shell Script: scripts/seed-catalog-books.sh
# Idempotently seeds the catalog database with the 20 benchmark technical books

set -euo pipefail

CONTAINER_NAME="bookstore-ai-systems-catalog-db-primary-1"
DB_USER="postgres"
DB_NAME="bookstore_catalog_service_db"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SQL_FILE="${SCRIPT_DIR}/seed-catalog-books.sql"

echo "Seeding catalog database in container: ${CONTAINER_NAME}..."

if [ ! -f "${SQL_FILE}" ]; then
    echo "Error: SQL seed file not found at: ${SQL_FILE}" >&2
    exit 1
fi

docker exec -i "${CONTAINER_NAME}" psql -U "${DB_USER}" -d "${DB_NAME}" < "${SQL_FILE}"

echo "Successfully seeded catalog books!"
docker exec "${CONTAINER_NAME}" psql -U "${DB_USER}" -d "${DB_NAME}" -c "SELECT count(*) AS total_books FROM book;"
