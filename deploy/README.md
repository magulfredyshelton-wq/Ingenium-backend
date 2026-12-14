# Hospedar o Ingenium

- **Backend + base de dados + HTTPS + TURN** → 1 VM no Google Cloud (Docker Compose)
- **Frontend** → Vercel

```
Browser ──HTTPS──> Vercel (Next.js)
   │
   └──HTTPS/WSS──> VM Google Cloud
                     ├─ Caddy (HTTPS automático) → api:8080 (Spring Boot)
                     ├─ PostgreSQL 16 + pgvector (só interno)
                     └─ coturn (TURN para as chamadas)
```

---

## 1. Criar a VM (Google Cloud Console)

1. **Compute Engine → VM instances → Create instance**
   - Nome: `ingenium`
   - Região: `europe-west1` (ou a mais próxima de Moçambique com bom preço, ex. `africa-south1` se disponível)
   - Tipo: **e2-medium** (2 vCPU, 4 GB) — o Spring + IA precisa de memória; e2-small (2 GB) é o mínimo
   - Disco: **Ubuntu 24.04 LTS**, 30 GB
   - Firewall: marcar **Allow HTTP** e **Allow HTTPS**
2. **VPC network → IP addresses → Reserve external static address** e liga-o à VM
   (assim o IP não muda quando a VM reinicia).
3. **VPC network → Firewall → Create firewall rule** (para o TURN das chamadas):
   - Nome `ingenium-turn`, Targets: All instances, Source `0.0.0.0/0`
   - Protocolos: **tcp:3478, udp:3478, udp:49160-49200**

## 2. Preparar a VM

Liga-te por SSH (botão **SSH** na consola) e corre:

```bash
# Docker
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER
exit   # volta a entrar por SSH para o grupo "docker" ficar activo

# Código do backend
git clone https://github.com/<o-teu-utilizador>/Ingenium-Beckend.git Ingenium-Beckend-main
cd Ingenium-Beckend-main/deploy
cp .env.example .env
nano .env        # preenche tudo (ver abaixo)
```

### Domínio
Sem domínio próprio, usa **sslip.io** (grátis, já aponta para o IP):
IP `34.89.12.7` → `API_DOMAIN=api.34-89-12-7.sslip.io`.
Com domínio próprio: cria um registo **A** `api.teudominio` → IP da VM e usa esse nome.

### Segredos
```bash
openssl rand -base64 64   # JWT_SECRET
openssl rand -hex 16      # DB_PASSWORD e TURN_CREDENTIAL
```

## 3. Arrancar

```bash
docker compose up -d --build      # a 1.ª vez demora (descarrega o Maven)
docker compose logs -f api        # espera por "Started IngeniumApplication"
```

Teste: `https://api.34-89-12-7.sslip.io/api/health` → `UP`.
O Flyway cria todas as tabelas (V1 … V28) sozinho na base de dados nova.

### Trazer os dados do Neon (opcional)
```bash
# no teu PC (precisa do psql/pg_dump 16)
pg_dump "postgresql://USER:PASS@HOST.neon.tech/DB?sslmode=require" -Fc -f neon.dump
# copiar para a VM e restaurar ANTES do primeiro arranque do api:
docker compose up -d db
docker compose exec -T db pg_restore -U ingenium -d ingenium --no-owner < neon.dump
docker compose up -d --build
```

### Actualizar depois de mudanças
```bash
cd ~/Ingenium-Beckend-main && git pull && cd deploy && docker compose up -d --build api
```

### Cópias de segurança
```bash
crontab -e
# adicionar:
0 3 * * * /home/<user>/Ingenium-Beckend-main/deploy/backup.sh
```

## 4. Frontend no Vercel

1. No teu PC, na pasta do frontend: `yarn remove ngrok` (o ngrok descarrega um binário
   na instalação e pode partir o build no Vercel). Faz commit e push.
2. **vercel.com → Add New → Project →** importa o repositório do frontend.
   - Framework: **Next.js** (detectado), Install Command: `yarn install`
3. **Environment Variables**:
   - `NEXT_PUBLIC_API_URL` = `https://api.34-89-12-7.sslip.io`
   - `NEXT_PUBLIC_PUBLIC_BUCKET_URL` = `https://s3.us-east-005.backblazeb2.com/Ingenium-public-co-mz`
   - `NEXT_PUBLIC_GOOGLE_CLIENT_ID` = o mesmo client id do Google que usas no `.env.local`
4. **Deploy**. Copia o domínio final (ex. `https://ingenium.vercel.app`).
5. Volta à VM, põe esse domínio em `ALLOWED_ORIGINS` no `.env` e
   `docker compose up -d api`.

## 5. Acertos finais

- **Google OAuth** (console.cloud.google.com → APIs & Services → Credentials → o client id):
  adiciona `https://ingenium.vercel.app` em *Authorized JavaScript origins*.
- **Backblaze B2** (bucket público → CORS): permite a origem do Vercel, para as imagens e
  a onda dos áudios carregarem.
- **Chamadas**: precisam de HTTPS (Vercel + Caddy já dão) e do TURN (porta 3478 aberta).

## Problemas comuns

| Sintoma | Causa provável |
|---|---|
| `ERR_CERT` / sem HTTPS | `API_DOMAIN` errado ou portas 80/443 fechadas na firewall |
| Erros de CORS no browser | domínio do Vercel em falta em `ALLOWED_ORIGINS` |
| Chat não liga (WebSocket) | `NEXT_PUBLIC_API_URL` com `http://` em vez de `https://` |
| Chamada liga mas sem som/vídeo | regra de firewall do TURN em falta ou `TURN_URLS` com IP errado |
| `api` reinicia sempre | ver `docker compose logs api` (variável do `.env` em falta) |