#!/usr/bin/env bash
# =====================================================================
#  Corre DENTRO da VM (o gcp-setup.sh chama-o sozinho, com sudo).
#  1.ª vez: pede as chaves e cria o deploy/.env (os outros segredos são gerados aqui).
#  Sempre: (re)constrói e arranca a base de dados, o backend, o HTTPS e o TURN.
# =====================================================================
set -euo pipefail
cd "$(dirname "$0")"
DEPLOY_DIR="$(pwd)"

say() { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }

# Docker (normalmente já foi instalado pelo arranque da VM)
if ! command -v docker >/dev/null; then
  say "A instalar o Docker"
  curl -fsSL https://get.docker.com | sh
fi

IP="${VM_PUBLIC_IP:-$(curl -s -H 'Metadata-Flavor: Google' \
  http://metadata.google.internal/computeMetadata/v1/instance/network-interfaces/0/access-configs/0/external-ip)}"
DASHED="${IP//./-}"
API_DOMAIN="api.$DASHED.sslip.io"

ask()    { local v; read -rp "$1" v; printf '%s' "$v"; }
secret() { local v; read -rsp "$1" v; echo >&2; printf '%s' "$v"; }

if [[ ! -f .env ]]; then
  say "Configuração (só desta vez). As chaves que escreves não aparecem no ecrã."
  echo "Deixa em branco o que não tiveres agora (podes editar depois: sudo nano $DEPLOY_DIR/.env)."
  echo

  GEMINI_API_KEY="$(secret 'Chave do Gemini (GEMINI_API_KEY): ')"
  B2_PUBLIC_KEY_ID="$(ask 'Backblaze — keyID do bucket PÚBLICO: ')"
  B2_PUBLIC_APP_KEY="$(secret 'Backblaze — applicationKey do bucket PÚBLICO: ')"
  B2_PRIVATE_KEY_ID="$(ask 'Backblaze — keyID do bucket PRIVADO: ')"
  B2_PRIVATE_APP_KEY="$(secret 'Backblaze — applicationKey do bucket PRIVADO: ')"
  MAIL_USER="$(ask 'Gmail que envia os emails (ex.: ingenium@gmail.com): ')"
  MAIL_PASSWORD="$(secret 'Palavra-passe de app desse Gmail (16 letras): ')"
  MAIL_PASSWORD="${MAIL_PASSWORD// /}"

  echo
  echo "Domínio(s) do frontend que podem falar com a API."
  echo "Por defeito aceita qualquer projecto *.vercel.app e o localhost (bom para começar)."
  ORIGINS="$(ask 'Enter para aceitar, ou escreve os teus (separados por vírgula): ')"
  ORIGINS="${ORIGINS:-https://*.vercel.app,http://localhost:3000}"

  umask 077
  cat > .env <<EOF
# Gerado por vm-setup.sh em $(date -u +%F). NÃO partilhar este ficheiro.
API_DOMAIN="$API_DOMAIN"
VM_PUBLIC_IP="$IP"
ALLOWED_ORIGINS="$ORIGINS"

DB_NAME="ingenium"
DB_USER="ingenium"
DB_PASSWORD="$(openssl rand -hex 24)"

JWT_SECRET="$(openssl rand -hex 48)"

GEMINI_API_KEY="$GEMINI_API_KEY"
GEMINI_CHAT_MODEL="gemini-3.6-flash"

B2_PUBLIC_KEY_ID="$B2_PUBLIC_KEY_ID"
B2_PUBLIC_APP_KEY="$B2_PUBLIC_APP_KEY"
B2_PRIVATE_KEY_ID="$B2_PRIVATE_KEY_ID"
B2_PRIVATE_APP_KEY="$B2_PRIVATE_APP_KEY"

MAIL_USER="$MAIL_USER"
MAIL_PASSWORD="$MAIL_PASSWORD"

TURN_USERNAME="ingenium"
TURN_CREDENTIAL="$(openssl rand -hex 16)"
TURN_URLS="turn:$IP:3478?transport=udp,turn:$IP:3478?transport=tcp"

JAVA_OPTS="-Xmx1g -XX:MaxMetaspaceSize=256m -XX:+UseG1GC"
EOF
  chmod 600 .env
  say ".env criado"
else
  say "Já existe .env: mantenho as tuas chaves"
fi

say "A construir e arrancar (a 1.ª vez demora 5-10 min: o Maven descarrega tudo)"
docker compose up -d --build

# cópia de segurança diária às 03:00
CRON="0 3 * * * bash $DEPLOY_DIR/backup.sh >/dev/null 2>&1"
{ crontab -l 2>/dev/null | grep -v 'deploy/backup.sh' || true; echo "$CRON"; } | crontab -

say "À espera que a API responda em https://$API_DOMAIN/api/health ..."
for i in $(seq 1 60); do
  if curl -fsS "https://$API_DOMAIN/api/health" >/dev/null 2>&1; then
    say "API no ar: https://$API_DOMAIN"
    curl -s "https://$API_DOMAIN/api/health"; echo
    exit 0
  fi
  sleep 10
done

echo
echo "A API ainda não respondeu. Vê o que se passa com:"
echo "  cd $DEPLOY_DIR && sudo docker compose logs --tail=100 api"
exit 1
