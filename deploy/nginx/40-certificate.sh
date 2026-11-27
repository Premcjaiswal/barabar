#!/bin/sh
# Runs once as the Nginx container starts (the image runs everything in /docker-entrypoint.d).
set -eu

/usr/local/bin/use-certificate.sh

# Certificates are renewed by the certbot container. Twice a day, pick up whatever it has
# renewed and have Nginx reload; a reload with an unchanged certificate costs nothing.
(
    while :; do
        sleep 43200
        /usr/local/bin/use-certificate.sh && nginx -s reload || true
    done
) &
