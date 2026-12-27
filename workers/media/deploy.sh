#!/usr/bin/env sh
set -eu
umask 077
cd "$(dirname "$0")"
if [ ! -f .env ]; then
  echo "Missing workers/media/.env. Copy .env.example and set this host's private LAN IP; the script generates the HMAC secret." >&2
  exit 2
fi
set -a
. ./.env
set +a
command -v openssl >/dev/null 2>&1 || { echo "OpenSSL is required to generate the HMAC secret and local TLS certificate." >&2; exit 2; }
if [ "${#DEADSHOT_WORKER_SECRET}" -lt 32 ] || [ "$DEADSHOT_WORKER_SECRET" = "replace-with-a-unique-random-64-character-hex-secret" ]; then
  DEADSHOT_WORKER_SECRET="$(openssl rand -hex 32)"
  if grep -q '^DEADSHOT_WORKER_SECRET=' .env; then
    sed -i "s/^DEADSHOT_WORKER_SECRET=.*/DEADSHOT_WORKER_SECRET=$DEADSHOT_WORKER_SECRET/" .env
  else
    printf '\nDEADSHOT_WORKER_SECRET=%s\n' "$DEADSHOT_WORKER_SECRET" >> .env
  fi
  chmod 600 .env
fi
chmod 600 .env
[ "$WORKER_DOMAIN" != "CHANGE_ME_TO_LAN_IP" ] || { echo "Set WORKER_DOMAIN to this Linux host's actual LAN IP or LAN hostname." >&2; exit 2; }
mkdir -p certs
if [ ! -s certs/worker.crt ] || [ ! -s certs/worker.key ] || [ ! -f certs/worker-domain ] || [ "$(cat certs/worker-domain)" != "$WORKER_DOMAIN" ]; then
  case "$WORKER_DOMAIN" in
    *:*) SAN="IP:$WORKER_DOMAIN" ;;
    [0-9]*.[0-9]*.[0-9]*.[0-9]*) SAN="IP:$WORKER_DOMAIN" ;;
    *) SAN="DNS:$WORKER_DOMAIN" ;;
  esac
  openssl req -x509 -nodes -newkey rsa:3072 -sha256 -days 3650 \
    -keyout certs/worker.key -out certs/worker.crt \
    -subj "/CN=$WORKER_DOMAIN" -addext "subjectAltName=$SAN"
  chmod 600 certs/worker.key
  printf '%s\n' "$WORKER_DOMAIN" > certs/worker-domain
fi
docker compose --profile tls -f compose.yaml up -d --build
printf 'Worker services started. Checking local TLS health endpoint…\n'
curl --insecure --fail --silent --show-error --retry 30 --retry-connrefused --retry-delay 2 "https://$WORKER_DOMAIN/health"
PIN="$(openssl x509 -in certs/worker.crt -noout -fingerprint -sha256 | cut -d= -f2 | tr -d ':' | tr '[:upper:]' '[:lower:]')"
printf '\nLocal worker is ready. No public DNS, ACME account or vendor account was used.\n'
printf 'DEADSHOT Settings endpoint: https://%s\n' "$WORKER_DOMAIN"
printf 'TLS SHA-256 pin: %s\n' "$PIN"
printf 'HMAC secret (paste into DEADSHOT Settings): %s\n' "$DEADSHOT_WORKER_SECRET"
printf 'Enter the endpoint, TLS fingerprint and HMAC secret in Settings.\n'
