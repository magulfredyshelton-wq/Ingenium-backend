#!/usr/bin/env bash
# =====================================================================
#  Corre DENTRO da VM (o gcp-setup.sh chama-o sozinho, com sudo).
#  1.ª vez: pede as chaves e cria o deploy/.env (os outros segredos são gerados aqui).
#  RESET_KEYS=1: volta a pedir as chaves e actualiza o .env (o resto fica igual).
#  Sempre: acerta a senha da base de dados com o .env, (re)constrói e arranca tudo.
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

ask() { local v; read -rp "$1" v; printf '%s' "$v"; }

# Pede uma chave com confirmação do que chegou (sem mostrar o valor).
#   $1 nome da variável no .env   $2 texto   $3 secreta? (1/0)   $4 obrigatória? (1/0)
# Enter em branco mantém o valor que já estiver no .env.
read_key() {
  local name="$1" label="$2" hidden="$3" required="$4" current="" v
  current="$(grep -m1 "^$name=" .env 2>/dev/null | sed -E 's/^[^=]+="?//; s/"$//' || true)"
  [[ -n "$current" ]] && label="$label [Enter mantém o actual]"
  while true; do
    if [[ "$hidden" == "1" ]]; then read -rsp "$label: " v; echo >&2; else read -rp "$label: " v; fi
    v="$(printf '%s' "$v" | tr -d '\r\n' | sed -E 's/^[[:space:]]+//; s/[[:space:]]+$//')"
    if [[ "$v" == "saltar" ]]; then v=""; break; fi
    if [[ -z "$v" && -n "$current" ]]; then v="$current"; echo "   = mantém o actual" >&2; break; fi
    if [[ -n "$v" ]]; then echo "   ✓ recebido (${#v} caracteres)" >&2; break; fi
    if [[ "$required" == "0" ]]; then echo "   – fica em branco (opcional)" >&2; break; fi
    echo "   ✗ vazio — cola outra vez (ou escreve saltar)" >&2
  done
  printf -v "$name" '%s' "$v"
}

# grava/actualiza KEY="valor" no .env (sem estragar caracteres especiais)
set_env() {
  local key="$1" value="$2"
  touch .env
  KEY="$key" VALUE="$value" awk '
    BEGIN { k = ENVIRON["KEY"]; v = ENVIRON["VALUE"]; done = 0 }
    index($0, k "=") == 1 { print k "=\"" v "\""; done = 1; next }
    { print }
    END { if (!done) print k "=\"" v "\"" }
  ' .env > .env.tmp && mv .env.tmp .env
  chmod 600 .env
}

prompt_keys() {
  echo "Cola cada chave e carrega em Enter. As secretas não aparecem no ecrã (é normal):"
  echo "depois de cada uma aparece quantos caracteres chegaram."
  echo
  read_key GEMINI_API_KEY      "Chave do Gemini (GEMINI_API_KEY)"                1 1
  read_key B2_PUBLIC_KEY_ID    "Backblaze — keyID do bucket PÚBLICO"             0 1
  read_key B2_PUBLIC_APP_KEY   "Backblaze — applicationKey do bucket PÚBLICO"    1 1
  read_key B2_PRIVATE_KEY_ID   "Backblaze — keyID do bucket PRIVADO"             0 1
  read_key B2_PRIVATE_APP_KEY  "Backblaze — applicationKey do bucket PRIVADO"    1 1
  read_key MAIL_USER           "Gmail que envia os emails (opcional)"            0 0
  read_key MAIL_PASSWORD       "Palavra-passe de app desse Gmail (opcional)"     1 0
  MAIL_PASSWORD="${MAIL_PASSWORD// /}"
}

save_keys() {
  set_env GEMINI_API_KEY "$GEMINI_API_KEY"
  set_env B2_PUBLIC_KEY_ID "$B2_PUBLIC_KEY_ID"
  set_env B2_PUBLIC_APP_KEY "$B2_PUBLIC_APP_KEY"
  set_env B2_PRIVATE_KEY_ID "$B2_PRIVATE_KEY_ID"
  set_env B2_PRIVATE_APP_KEY "$B2_PRIVATE_APP_KEY"
  set_env MAIL_USER "$MAIL_USER"
  set_env MAIL_PASSWORD "$MAIL_PASSWORD"
}

if [[ ! -f .env ]]; then
  say "Configuração (só desta vez)"
  prompt_keys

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

GEMINI_CHAT_MODEL="gemini-3.6-flash"

TURN_USERNAME="ingenium"
TURN_CREDENTIAL="$(openssl rand -hex 16)"
TURN_URLS="turn:$IP:3478?transport=udp,turn:$IP:3478?transport=tcp"

JAVA_OPTS="-Xmx1g -XX:MaxMetaspaceSize=256m -XX:+UseG1GC"
EOF
  save_keys
  say ".env criado"
elif [[ "${RESET_KEYS:-0}" == "1" ]]; then
  say "Novas chaves (o resto do .env fica igual)"
  prompt_keys
  save_keys
  say ".env actualizado"
else
  say "Já existe .env: mantenho as tuas chaves"
fi

# sem Gmail, os códigos de verificação vão para o log (senão a API não arranca)
set -a; source .env; set +a
if [[ -z "${MAIL_USER:-}" && -z "${BREVO_API_KEY:-}" ]]; then
  set_env MAIL_LOG_CODES "true"
  echo "Aviso: sem Gmail configurado — os códigos de verificação ficam no log da API."
else
  set_env MAIL_LOG_CODES "false"
fi
set -a; source .env; set +a

# a base de dados guarda a senha da 1.ª vez: acerta-a com a do .env (evita erros de login)
say "Base de dados"
docker compose up -d db
for i in $(seq 1 30); do
  docker compose exec -T db pg_isready -U "$DB_USER" -d "$DB_NAME" >/dev/null 2>&1 && break
  sleep 2
done
docker compose exec -T db psql -q -U "$DB_USER" -d "$DB_NAME" \
  -c "ALTER USER \"$DB_USER\" PASSWORD '$DB_PASSWORD';" >/dev/null
echo "Senha da base de dados sincronizada com o .env"

say "A construir e arrancar (a 1.ª vez demora 5-10 min: o Maven descarrega tudo)"
docker compose up -d --build

# cópia de segurança diária às 03:00
CRON="0 3 * * * bash $DEPLOY_DIR/backup.sh >/dev/null 2>&1"
{ crontab -l 2>/dev/null | grep -v 'deploy/backup.sh' || true; echo "$CRON"; } | crontab -

say "À espera que a API arranque (normalmente 1-2 min; não carregues em Ctrl+C)"
for i in $(seq 1 60); do
  if curl -fsS "https://$API_DOMAIN/api/health" >/dev/null 2>&1; then
    echo
    say "API no ar: https://$API_DOMAIN"
    curl -s "https://$API_DOMAIN/api/health"; echo
    exit 0
  fi
  # se o contentor da API parou, não vale a pena esperar
  if [[ "$(docker compose ps --status exited -q api)" != "" ]]; then break; fi
  printf '.'
  sleep 10
done

echo
echo "A API ainda não respondeu. Últimas linhas do log:"
docker compose logs --tail=40 api || true
exit 1
