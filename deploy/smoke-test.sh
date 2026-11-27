#!/bin/bash
# Checks a running deployment from the outside, the way a visitor's browser sees it.
# Changes nothing on the server. Needs only curl.
#
#   deploy/smoke-test.sh https://barabar.example.com
#   deploy/smoke-test.sh https://localhost --insecure     (a rehearsal with a self-signed certificate)
set -uo pipefail
# Header names and values are compared without regard to case.
shopt -s nocasematch

base="${1:-}"
if [ -z "$base" ]; then
    echo "usage: deploy/smoke-test.sh https://<domain> [--insecure]" >&2
    exit 2
fi
base="${base%/}"
host="${base#https://}"
curl_opts=(--silent --show-error --max-time 20)
if [ "${2:-}" = "--insecure" ]; then
    curl_opts+=(--insecure)
fi

failures=0
pass() { echo "  ok    $1"; }
fail() { echo "  FAIL  $1"; failures=$((failures + 1)); }

# check "<what>" "<actual>" "<expected substring>"
check() {
    if [[ "$2" == *"$3"* ]]; then pass "$1"; else fail "$1 (expected \"$3\", got \"${2:0:200}\")"; fi
}
status_of() { curl "${curl_opts[@]}" --output /dev/null --write-out '%{http_code}' "$@"; }
headers_of() { curl "${curl_opts[@]}" --output /dev/null --dump-header - "$@" | tr -d '\r'; }
header() { printf '%s\n' "$1" | grep -i "^$2:" | head -n 1; }

echo "Transport"
redirect=$(curl "${curl_opts[@]}" --output /dev/null --write-out '%{http_code} %{redirect_url}' "http://$host/overview?x=1")
check "plain HTTP redirects to HTTPS" "$redirect" "301 https://$host/overview?x=1"
spoofed=$(curl "${curl_opts[@]}" --output /dev/null --write-out '%{redirect_url}' -H "Host: evil.example" "http://$host/")
check "the redirect ignores a forged Host header" "$spoofed" "https://$host/"
if [ "${2:-}" != "--insecure" ]; then
    if curl --silent --max-time 20 --output /dev/null "$base/"; then pass "the certificate is valid and trusted"; else fail "the certificate is not trusted"; fi
fi

echo "The web app"
page=$(headers_of "$base/")
check "the home page loads" "$(printf '%s\n' "$page" | head -n 1)" "200"
check "HSTS" "$(header "$page" strict-transport-security)" "max-age=31536000"
csp=$(header "$page" content-security-policy)
check "CSP: scripts only from the site itself and Google sign-in" "$csp" "script-src 'self' https://accounts.google.com/gsi/client;"
check "CSP: cannot be framed" "$csp" "frame-ancestors 'none'"
check "CSP: default is the site itself" "$csp" "default-src 'self'"
if printf '%s' "$csp" | grep -q "script-src[^;]*unsafe"; then fail "CSP allows unsafe scripts"; else pass "CSP: no inline scripts or eval"; fi
check "no MIME sniffing" "$(header "$page" x-content-type-options)" "nosniff"
check "no framing" "$(header "$page" x-frame-options)" "DENY"
check "no referrer" "$(header "$page" referrer-policy)" "no-referrer"
check "permissions policy" "$(header "$page" permissions-policy)" "camera=()"
check "the page is not cached stale" "$(header "$page" cache-control)" "no-cache"
if [ -n "$(header "$page" server | grep -E '[0-9]')" ]; then fail "the Server header gives a version away"; else pass "no server version in headers"; fi
check "a deep link is answered by the web app" "$(status_of "$base/privacy")" "200"
asset=$(curl "${curl_opts[@]}" "$base/" | grep -o '/assets/[^"]*\.js' | head -n 1)
if [ -n "$asset" ]; then
    asset_headers=$(headers_of "$base$asset")
    check "hashed files are cached for a year" "$(header "$asset_headers" cache-control)" "immutable"
    check "hashed files carry the security headers too" "$(header "$asset_headers" x-content-type-options)" "nosniff"
else
    fail "could not find the script the page loads"
fi
check "a missing asset is a 404, not the page" "$(status_of "$base/assets/nothing-here.js")" "404"

echo "The API"
check "health is UP" "$(curl "${curl_opts[@]}" "$base/actuator/health")" '"status":"UP"'
api=$(headers_of "$base/api/v1/config")
check "public configuration is served" "$(printf '%s\n' "$api" | head -n 1)" "200"
check "API responses carry HSTS" "$(header "$api" strict-transport-security)" "max-age=31536000"
check "API responses may load nothing" "$(header "$api" content-security-policy)" "default-src 'none'"
check "API responses are not cached" "$(header "$api" cache-control)" "no-store"
if [ "$(printf '%s\n' "$api" | grep -ci '^x-content-type-options:')" = "1" ]; then pass "no duplicated headers"; else fail "x-content-type-options is sent more than once"; fi
check "the API needs a sign-in" "$(status_of "$base/api/v1/circles")" "401"
check "no other actuator endpoint" "$(status_of "$base/actuator/env")" "404"
check "no actuator index" "$(status_of "$base/actuator/")" "404"
check "no API documentation" "$(status_of "$base/v3/api-docs")" "404"
check "no Swagger page" "$(status_of "$base/swagger-ui/index.html")" "404"
seed=$(status_of -X POST -H 'Content-Type: application/json' \
    --data '{"email":"asha@barabar.localhost","password":"barabar-demo-2026"}' "$base/api/v1/auth/login")
check "the development sample account does not exist" "$seed" "401"
foreign=$(status_of -X POST -H 'Origin: https://evil.example' -H 'X-Requested-With: XMLHttpRequest' "$base/api/v1/auth/refresh")
check "a cookie request from another site is refused" "$foreign" "403"
big=$(head -c 400000 /dev/zero | tr '\0' 'a' | status_of -X POST -H 'Content-Type: application/json' --data-binary @- "$base/api/v1/auth/login")
check "an oversized request is refused" "$big" "413"

echo
if [ "$failures" -eq 0 ]; then
    echo "All checks passed."
else
    echo "$failures check(s) FAILED."
    exit 1
fi
