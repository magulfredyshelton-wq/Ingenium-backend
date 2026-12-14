#!/usr/bin/env bash
# Cópia de segurança diária da base de dados (guarda os últimos 7 dias).
# As cópias ficam em /var/backups/ingenium (fora da pasta do código, que é substituída a cada actualização).
# O vm-setup.sh agenda isto sozinho às 03:00.
set -euo pipefail
cd "$(dirname "$0")"
source .env
DIR=/var/backups/ingenium
mkdir -p "$DIR"
docker compose exec -T db pg_dump -U "$DB_USER" -d "${DB_NAME:-ingenium}" -Fc > "$DIR/ingenium-$(date +%F).dump"
find "$DIR" -name 'ingenium-*.dump' -mtime +7 -delete
