#!/bin/bash
# Requests the first HTTPS certificate from Let's Encrypt. Run once on the server, from the
# folder that holds docker-compose.prod.yml and .env, after the stack is up and the domain's
# DNS record points at this server. Renewal afterwards is automatic.
#
#   deploy/issue-certificate.sh              the real certificate
#   deploy/issue-certificate.sh --staging    a test certificate, to try the set-up without
#                                            using up Let's Encrypt's weekly allowance
#
# Running this means you agree to the Let's Encrypt Subscriber Agreement
# (https://letsencrypt.org/repository/). LETSENCRYPT_EMAIL in .env receives expiry warnings.
set -euo pipefail

# MSYS_NO_PATHCONV: Git Bash on Windows would otherwise rewrite the Linux paths handed to containers.
compose() { MSYS_NO_PATHCONV=1 docker compose -f docker-compose.prod.yml "$@"; }
# Reads one setting from .env the way Docker Compose does. The file is not run as a shell
# script: a value such as MAIL_FROM=Barabar <no-reply@example.com> is valid for Compose and
# a syntax error for a shell.
setting() {
    local value
    value="$(grep -E "^$1=" .env | tail -n 1 | cut -d= -f2- | tr -d '\r')"
    value="${value#\"}"
    printf '%s' "${value%\"}"
}
DOMAIN="$(setting DOMAIN)"
LETSENCRYPT_EMAIL="$(setting LETSENCRYPT_EMAIL)"
: "${DOMAIN:?Set DOMAIN in .env}"
: "${LETSENCRYPT_EMAIL:?Set LETSENCRYPT_EMAIL in .env}"

extra=()
if [ "${1:-}" = "--staging" ]; then
    extra+=(--staging)
    echo "Requesting a STAGING certificate (browsers will not trust it)."
fi

compose run --rm --entrypoint certbot certbot certonly \
    --webroot -w /var/www/certbot \
    -d "$DOMAIN" \
    --email "$LETSENCRYPT_EMAIL" --agree-tos --no-eff-email --non-interactive \
    "${extra[@]}"

compose exec web /usr/local/bin/use-certificate.sh
compose exec web nginx -s reload
echo "Done. https://$DOMAIN now uses the new certificate."
