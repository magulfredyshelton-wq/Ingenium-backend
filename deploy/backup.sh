#!/usr/bin/env bash
# Cópia de segurança diária da base de dados (guarda os últimos 7 dias).
# Agendar:  crontab -e  →  0 3 * * * /home/$USER/Ingenium-Beckend-main/deploy/backup.sh
set -euo pipefail
cd "$(dirname "$0")"
source .env
mkdir -p backups
docker compose exec -T db pg_dump -U "$DB_USER" -d "${DB_NAME:-ingenium}" -Fc > "backups/ingenium-$(date +%F).dump"
find backups -name 'ingenium-*.dump' -mtime +7 -delete