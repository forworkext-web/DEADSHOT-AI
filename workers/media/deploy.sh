#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
if [ ! -f .env ]; then
  echo "Missing workers/media/.env. Copy .env.example and set a unique HMAC secret and this host's LAN IP." >&2
  exit 2
fi
set -a
. ./.env
set +a
[ "${#DEADSHOT_WORKER_SECRET}" -ge 32 ] && [ "$DEADSHOT_WORKER_SECRET" != "replace-with-a-unique-random-64-character-hex-secret" ] || { echo "Set a unique random DEADSHOT_WORKER_SECRET of at least 32 characters." >&2; exit 2; }
[ "$WORKER_DOMAIN" != "CHANGE_ME_TO_LAN_IP" ] || { echo "Set WORKER_DOMAIN to this Linux host's actual LAN IP or LAN hostname." >&2; exit 2; }
command -v openssl >/dev/null 2>&1 || { echo "OpenSSL is required to generate the local TLS certificate." >&2; exit 2; }
mkdir -p certs
if [ ! -s certs/worker.crt ] || [ ! -s certs/worker.key ]; then
  case "$WORKER_DOMAIN" in
    *:*) SAN="IP:$WORKER_DOMAIN" ;;
    [0-9]*.[0-9]*.[0-9]*.[0-9]*) SAN="IP:$WORKER_DOMAIN" ;;
    *) SAN="DNS:$WORKER_DOMAIN" ;;
  esac
  openssl req -x509 -nodes -newkey rsa:3072 -sha256 -days 3650 \
    -keyout certs/worker.key -out certs/worker.crt \
    -subj "/CN=$WORKER_DOMAIN" -addext "subjectAltName=$SAN"
  chmod 600 certs/worker.key
fi
docker compose --profile tls -f compose.yaml up -d --build
printf 'Worker services started. Checking local TLS health endpoint…\n'
curl --insecure --fail --silent --show-error --retry 30 --retry-connrefused --retry-delay 2 "https://$WORKER_DOMAIN/health"
PIN="$(openssl x509 -in certs/worker.crt -noout -fingerprint -sha256 | cut -d= -f2 | tr -d ':' | tr '[:upper:]' '[:lower:]')"
printf '\nLocal worker is ready. No public DNS, ACME account or vendor account was used.\n'
printf 'DEADSHOT Settings endpoint: https://%s\n' "$WORKER_DOMAIN"
printf 'TLS SHA-256 pin: %s\n' "$PIN"
printf 'Enter that endpoint and fingerprint in Settings, plus the same HMAC secret from .env.\n'
