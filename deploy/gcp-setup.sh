#!/usr/bin/env bash
# =====================================================================
#  Ingenium — cria tudo no Google Cloud e publica o backend.
#  Correr no Cloud Shell (console.cloud.google.com → botão >_ ), dentro
#  da pasta do repositório do backend:
#
#     bash deploy/gcp-setup.sh            # primeira vez: cria a VM e publica
#     bash deploy/gcp-setup.sh --update   # depois: envia o código novo e reconstrói
#     bash deploy/gcp-setup.sh --keys     # como --update, mas volta a pedir as chaves (Gemini, Backblaze, Gmail)
#
#  Cria: IP fixo, regras de firewall, VM Ubuntu com Docker, e na VM:
#  PostgreSQL 16 + pgvector, o backend Spring, HTTPS automático (Caddy) e TURN.
#  Mudar a zona/máquina:  ZONE=europe-west1-b MACHINE=e2-small bash deploy/gcp-setup.sh
# =====================================================================
set -euo pipefail

VM="${VM:-ingenium}"
ZONE="${ZONE:-africa-south1-a}"          # Joanesburgo: o mais perto de Moçambique
REGION="${ZONE%-*}"
MACHINE="${MACHINE:-e2-medium}"          # 2 vCPU, 4 GB
IP_NAME="${VM}-ip"
UPDATE=false
RESET_KEYS=0
[[ "${1:-}" == "--update" ]] && UPDATE=true
[[ "${1:-}" == "--keys" ]] && UPDATE=true && RESET_KEYS=1

say()  { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }
fail() { printf '\n\033[1;31mERRO: %s\033[0m\n' "$*"; exit 1; }

REPO_ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" \
  || fail "Corre o script dentro da pasta do repositório do backend (git clone ... && cd ...)."
[[ -f "$REPO_ROOT/Dockerfile" && -f "$REPO_ROOT/deploy/docker-compose.yml" ]] \
  || fail "Não encontrei o Dockerfile e o deploy/docker-compose.yml no repositório."

# ---------- projeto ----------
PROJECT="$(gcloud config get-value project 2>/dev/null || true)"
if [[ -z "$PROJECT" || "$PROJECT" == "(unset)" ]]; then
  gcloud projects list --format="table(projectId,name)"
  read -rp "ID do projeto do Google Cloud a usar: " PROJECT
  gcloud config set project "$PROJECT" >/dev/null
fi
say "Projeto: $PROJECT · zona: $ZONE · máquina: $MACHINE"

if ! $UPDATE; then
  say "A activar a API do Compute Engine (pode demorar 1-2 min na primeira vez)"
  gcloud services enable compute.googleapis.com

  say "IP fixo"
  if ! gcloud compute addresses describe "$IP_NAME" --region "$REGION" >/dev/null 2>&1; then
    gcloud compute addresses create "$IP_NAME" --region "$REGION"
  fi

  say "Firewall (80/443 para o site, 3478 e 49160-49200 para as chamadas)"
  gcloud compute firewall-rules describe ingenium-web >/dev/null 2>&1 || \
    gcloud compute firewall-rules create ingenium-web \
      --allow=tcp:80,tcp:443 --target-tags=ingenium --source-ranges=0.0.0.0/0
  gcloud compute firewall-rules describe ingenium-turn >/dev/null 2>&1 || \
    gcloud compute firewall-rules create ingenium-turn \
      --allow=tcp:3478,udp:3478,udp:49160-49200 --target-tags=ingenium --source-ranges=0.0.0.0/0
fi

IP="$(gcloud compute addresses describe "$IP_NAME" --region "$REGION" --format='value(address)')"
[[ -n "$IP" ]] || fail "Não há IP fixo. Corre primeiro sem --update."

if ! $UPDATE; then
  if ! gcloud compute instances describe "$VM" --zone "$ZONE" >/dev/null 2>&1; then
    say "A criar a VM $VM (Ubuntu 24.04, 30 GB)"
    gcloud compute instances create "$VM" \
      --zone "$ZONE" \
      --machine-type "$MACHINE" \
      --image-family ubuntu-2404-lts-amd64 --image-project ubuntu-os-cloud \
      --boot-disk-size 30GB --boot-disk-type pd-balanced \
      --tags ingenium \
      --address "$IP" \
      --metadata startup-script='#!/bin/bash
# instala o Docker e cria 2 GB de swap (folga para compilar com o Maven)
if ! command -v docker >/dev/null; then curl -fsSL https://get.docker.com | sh; fi
if [ ! -f /swapfile ]; then fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile && echo "/swapfile none swap sw 0 0" >> /etc/fstab; fi'
  else
    say "A VM $VM já existe: vou só publicar"
  fi

  say "À espera que a VM arranque e instale o Docker (2-4 min)..."
  for i in $(seq 1 40); do
    if gcloud compute ssh "$VM" --zone "$ZONE" --quiet --command 'docker --version' >/dev/null 2>&1; then
      break
    fi
    sleep 10
    [[ $i == 40 ]] && fail "A VM não respondeu. Tenta outra vez daqui a uns minutos com o mesmo comando."
  done
fi

say "A enviar o código (último commit) para a VM"
git -C "$REPO_ROOT" archive --format=tar.gz -o /tmp/ingenium.tar.gz HEAD
gcloud compute scp /tmp/ingenium.tar.gz "$VM":~/ingenium.tar.gz --zone "$ZONE" --quiet

say "A configurar e arrancar na VM (vai pedir as tuas chaves na primeira vez)"
gcloud compute ssh "$VM" --zone "$ZONE" --quiet -- -t "
  set -e
  # guarda o .env (segredos, só o root o lê) entre actualizações
  if sudo test -f ~/ingenium/deploy/.env; then sudo cp -p ~/ingenium/deploy/.env /root/ingenium.env; fi
  sudo rm -rf ~/ingenium
  mkdir -p ~/ingenium
  tar -xzf ~/ingenium.tar.gz -C ~/ingenium
  if sudo test -f /root/ingenium.env; then sudo mv /root/ingenium.env ~/ingenium/deploy/.env; fi
  sudo VM_PUBLIC_IP=$IP RESET_KEYS=$RESET_KEYS bash ~/ingenium/deploy/vm-setup.sh
"

DASHED="${IP//./-}"
say "Pronto!"
cat <<EOF

  Backend:      https://api.$DASHED.sslip.io
  Teste:        https://api.$DASHED.sslip.io/api/health

  No Vercel (Settings → Environment Variables):
    NEXT_PUBLIC_API_URL = https://api.$DASHED.sslip.io

  Actualizar depois de um git push:   bash deploy/gcp-setup.sh --update
  Mudar as chaves:                     bash deploy/gcp-setup.sh --keys
  Ver os logs:   gcloud compute ssh $VM --zone $ZONE -- 'cd ~/ingenium/deploy && sudo docker compose logs -f api'
EOF
