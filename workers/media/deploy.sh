#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
if [ ! -f .env ]; then
  echo "Missing workers/media/.env. Copy .env.example and set a unique secret, real DNS name and ACME email." >&2
  exit 2
fi
set -a
. ./.env
set +a
[ "${#DEADSHOT_WORKER_SECRET}" -ge 32 ] && [ "$DEADSHOT_WORKER_SECRET" != "replace-with-a-unique-random-64-character-hex-secret" ] || { echo "Set a unique random DEADSHOT_WORKER_SECRET of at least 32 characters." >&2; exit 2; }
[ "$WORKER_DOMAIN" != "worker.example.com" ] || { echo "Set WORKER_DOMAIN to a DNS name pointing at this host." >&2; exit 2; }
[ "$ACME_EMAIL" != "admin@example.com" ] || { echo "Set ACME_EMAIL to the operator email for TLS issuance." >&2; exit 2; }
docker compose --profile tls -f compose.yaml up -d --build
printf 'Worker services started. Checking TLS health endpoint…\n'
curl --fail --silent --show-error --retry 30 --retry-connrefused --retry-delay 2 "https://$WORKER_DOMAIN/health"
printf '\nDeployment health check passed. Configure the same unique HMAC secret and HTTPS URL in DEADSHOT Settings.\n'
