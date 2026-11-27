#!/bin/sh
# Puts the certificate Nginx should use at /etc/nginx/tls: the Let's Encrypt one for $DOMAIN
# when it exists, otherwise a self-signed stand-in so that Nginx can start at all (it must be
# running to answer the challenge that gets the real certificate).
#
# Run when the container starts, again after a certificate is issued, and on every reload.
set -eu

: "${DOMAIN:?DOMAIN is not set}"
target=/etc/nginx/tls
live="/etc/letsencrypt/live/$DOMAIN"
mkdir -p "$target"

if [ -s "$live/fullchain.pem" ] && [ -s "$live/privkey.pem" ]; then
    cp -L "$live/fullchain.pem" "$target/fullchain.pem.new"
    cp -L "$live/privkey.pem" "$target/privkey.pem.new"
    echo "use-certificate: using the Let's Encrypt certificate for $DOMAIN"
elif [ -s "$target/fullchain.pem" ] && [ -s "$target/privkey.pem" ]; then
    echo "use-certificate: no Let's Encrypt certificate for $DOMAIN yet; keeping the stand-in"
    exit 0
else
    openssl req -x509 -nodes -newkey rsa:2048 -days 30 \
        -subj "/CN=$DOMAIN" -addext "subjectAltName=DNS:$DOMAIN" \
        -keyout "$target/privkey.pem.new" -out "$target/fullchain.pem.new" 2>/dev/null
    echo "use-certificate: no certificate for $DOMAIN yet; made a self-signed stand-in (browsers will warn)"
fi

chmod 600 "$target/privkey.pem.new"
mv "$target/privkey.pem.new" "$target/privkey.pem"
mv "$target/fullchain.pem.new" "$target/fullchain.pem"
