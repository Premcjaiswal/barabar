#!/bin/bash
# A full dress rehearsal of the production stack on this machine: builds the real images,
# starts everything exactly as docker-compose.prod.yml describes, and proves from the outside
# that it behaves. Needs Docker, curl and openssl, and ports 80 and 443 free.
#
#   deploy/rehearse.sh          run, then remove everything again
#   deploy/rehearse.sh --keep   leave it running at https://localhost (emails: http://localhost:8025)
#
# Nothing here touches a real server. The secrets are random and thrown away afterwards.
set -uo pipefail
cd "$(dirname "$0")/.."

env_file=.env.rehearsal
# MSYS_NO_PATHCONV: Git Bash on Windows would otherwise rewrite the Linux paths handed to containers.
compose() { MSYS_NO_PATHCONV=1 docker compose -p barabar-rehearsal --env-file "$env_file" -f docker-compose.prod.yml -f deploy/compose.rehearsal.yml "$@"; }
base=https://localhost
curl_opts=(--silent --show-error --insecure --max-time 20)
failures=0
pass() { echo "  ok    $1"; }
fail() { echo "  FAIL  $1"; failures=$((failures + 1)); }

cat > "$env_file" <<EOF
DOMAIN=localhost
LETSENCRYPT_EMAIL=nobody@example.com
DB_PASSWORD=$(openssl rand -hex 24)
DB_ROOT_PASSWORD=$(openssl rand -hex 24)
JWT_SECRET=$(openssl rand -hex 48)
SMTP_HOST=mailpit
SMTP_PORT=1025
SMTP_USER=rehearsal
SMTP_PASSWORD=rehearsal
SMTP_STARTTLS_REQUIRED=false
MAIL_FROM=Barabar <no-reply@barabar.example.com>
GOOGLE_CLIENT_ID=
EOF

cleanup() {
    if [ "${1:-}" != "--keep" ]; then
        echo
        echo "Removing the rehearsal stack"
        # The backup files belong to the container that wrote them.
        compose exec -T backup sh -c 'rm -f /backups/barabar-*.sql.gz' >/dev/null 2>&1
        compose down --volumes --remove-orphans >/dev/null 2>&1
        rm -f "$env_file"
        rmdir backups 2>/dev/null
    else
        echo
        echo "Left running: $base (emails at http://localhost:8025)."
        echo "Remove it with: docker compose -p barabar-rehearsal --env-file $env_file -f docker-compose.prod.yml -f deploy/compose.rehearsal.yml down --volumes"
    fi
}

# An earlier rehearsal left running has a database made with that run's passwords.
compose down --volumes --remove-orphans >/dev/null 2>&1

echo "Building and starting the production stack"
if ! compose up --detach --build --wait --wait-timeout 300; then
    echo "The stack did not come up. Logs follow."
    compose logs --tail 80
    cleanup "${1:-}"
    exit 1
fi

echo
echo "== What a visitor sees =="
bash deploy/smoke-test.sh "$base" --insecure || failures=$((failures + 1))

echo
echo "== What must not be reachable =="
if curl --silent --max-time 4 --output /dev/null http://localhost:8080/actuator/health; then
    fail "the backend answers on port 8080 without going through Nginx"
else
    pass "the backend is not reachable directly"
fi
if (exec 3<>/dev/tcp/127.0.0.1/3306) 2>/dev/null; then
    fail "MySQL is reachable on port 3306"
else
    pass "MySQL is not reachable from outside the stack"
fi
published=$(compose ps --format '{{.Service}} {{.Ports}}' | grep -E '0\.0\.0\.0|\[::\]' | grep -v '^web ' || true)
if [ -z "$published" ]; then pass "only the web container publishes ports to the network"; else fail "unexpected published ports: $published"; fi
profile=$(compose logs backend 2>/dev/null | grep -c 'The following 1 profile is active: "prod"')
if [ "$profile" -ge 1 ]; then pass "the backend runs the production profile"; else fail "the backend is not on the production profile"; fi
if compose logs backend 2>/dev/null | grep -q "Seeded sample data"; then fail "development sample data was seeded"; else pass "no sample data was seeded"; fi
user=$(compose exec -T backend id -un 2>/dev/null | tr -d '\r')
if [ "$user" = "barabar" ]; then pass "the backend does not run as root"; else fail "the backend runs as \"$user\""; fi

echo
echo "== Real email, end to end =="
email="rehearsal-$(date +%s)@example.com"
password="rehearsal words to remember"
signup=$(curl "${curl_opts[@]}" -X POST -H 'Content-Type: application/json' \
    --cookie-jar /tmp/barabar-rehearsal-cookies --dump-header /tmp/barabar-rehearsal-headers \
    --data "{\"name\":\"Rehearsal\",\"email\":\"$email\",\"password\":\"$password\"}" "$base/api/v1/auth/register")
token=$(printf '%s' "$signup" | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')
if [ -n "$token" ]; then pass "a new account can register"; else fail "registration failed: $signup"; fi
cookie=$(grep -i '^set-cookie: barabar_refresh' /tmp/barabar-rehearsal-headers | tr -d '\r')
for flag in "HttpOnly" "Secure" "SameSite=Strict" "Path=/api/v1/auth"; do
    if printf '%s' "$cookie" | grep -qi "$flag"; then pass "the session cookie is $flag"; else fail "the session cookie is not $flag"; fi
done

link=""
for _ in 1 2 3 4 5 6 7 8 9 10; do
    id=$(curl --silent --max-time 10 "http://localhost:8025/api/v1/search?query=to:$email" | sed -n 's/.*"ID":"\([^"]*\)".*/\1/p' | head -n 1)
    if [ -n "$id" ]; then
        link=$(curl --silent --max-time 10 "http://localhost:8025/api/v1/message/$id" | grep -o 'https://localhost/verify-email#t=[A-Za-z0-9_-]*' | head -n 1)
        break
    fi
    sleep 1
done
if [ -n "$link" ]; then pass "the verification email was sent over SMTP, with a link to https://localhost"; else fail "no verification email arrived"; fi
verify=$(curl "${curl_opts[@]}" --output /dev/null --write-out '%{http_code}' -X POST -H 'Content-Type: application/json' \
    --data "{\"token\":\"${link##*#t=}\"}" "$base/api/v1/auth/verify-email")
if [ "$verify" = "204" ]; then pass "the emailed link verifies the address"; else fail "verifying returned $verify"; fi
circle=$(curl "${curl_opts[@]}" -X POST -H 'Content-Type: application/json' -H "Authorization: Bearer $token" \
    --data '{"name":"Rehearsal circle","icon":"sun"}' "$base/api/v1/circles")
if printf '%s' "$circle" | grep -q '"name":"Rehearsal circle"'; then pass "a circle can be created (the database is writable)"; else fail "creating a circle failed: $circle"; fi

echo
echo "== A visitor cannot choose the address they are counted under =="
# Sign-in is limited to 30 tries a minute per address. Every request below claims a different
# address in X-Forwarded-For. If Nginx passed that on, none would be refused.
refused=0
for i in $(seq 1 40); do
    code=$(curl "${curl_opts[@]}" --output /dev/null --write-out '%{http_code}' -X POST -H 'Content-Type: application/json' \
        -H "X-Forwarded-For: 203.0.113.$i" -H "Forwarded: for=203.0.113.$i" -H "X-Real-IP: 203.0.113.$i" \
        --data "{\"email\":\"nobody-$i@example.com\",\"password\":\"wrong wrong wrong\"}" "$base/api/v1/auth/login")
    if [ "$code" = "429" ]; then refused=$((refused + 1)); fi
done
if [ "$refused" -ge 5 ]; then pass "forged forwarding headers are ignored ($refused of 40 tries were rate limited)"; else fail "forged forwarding headers were believed (only $refused of 40 tries were limited)"; fi

echo
echo "== Backup and restore =="
if compose exec -T backup /bin/bash /usr/local/bin/backup.sh once; then pass "a backup was written"; else fail "the backup failed"; fi
mode=$(compose exec -T backup sh -c 'stat -c %a /backups/barabar-*.sql.gz | sort -u' | tr -d '\r')
if [ "$mode" = "600" ]; then pass "backup files are readable by their owner only"; else fail "backup files have mode $mode"; fi
latest=$(compose exec -T backup sh -c 'ls -1 /backups/barabar-*.sql.gz 2>/dev/null | tail -n 1' | tr -d '\r')
latest=${latest##*/}
if [ -n "$latest" ] && COMPOSE_PROJECT_NAME=barabar-rehearsal COMPOSE_ENV_FILES="$env_file" COMPOSE_FILE="docker-compose.prod.yml" bash deploy/restore.sh check "$latest"; then
    pass "the backup restores into a scratch database and matches"
else
    fail "the restore check failed"
fi
if compose exec -T backup sh -c "gzip -dc /backups/$latest | grep -q '$email'"; then pass "the backup holds the data just created"; else fail "the backup does not hold the account just created"; fi

rm -f /tmp/barabar-rehearsal-cookies /tmp/barabar-rehearsal-headers
cleanup "${1:-}"
echo
if [ "$failures" -eq 0 ]; then
    echo "REHEARSAL PASSED"
else
    echo "REHEARSAL FAILED: $failures problem(s)"
    exit 1
fi
