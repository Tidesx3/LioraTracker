#!/usr/bin/env bash
# Runs an image as the guide says to (compose.yml) and checks that it starts, keeps what it's told, stops in
# good order and lets a forgotten password be reset. CI runs it on every image before it goes anywhere.
#
#   server/smoke-test.sh <image>
set -euo pipefail
export LIORA_IMAGE=${1:?Usage: server/smoke-test.sh <image>}

here=$(cd "$(dirname "$0")" && pwd)
url=http://127.0.0.1:5467
password=correct-horse-battery
compose() { docker compose -p liora-smoke -f "$here/compose.yml" "$@"; }
finish() {
  local status=$?
  [ "$status" -eq 0 ] || compose logs || true
  compose down --volumes --timeout 5 >/dev/null 2>&1 || true
  rm -f "$cookies"
  exit "$status"
}
trap finish EXIT
fail() {
  echo "smoke test: $1" >&2
  exit 1
}
page() { curl -fsSL "$url/"; }
cookies=$(mktemp)
signed_in() { curl -fsS -b "$cookies" "$url$1"; }
setup_code() { compose logs --no-log-prefix liora | grep -oE 'with this code: \S+' | tail -1 | sed 's/.*: //'; }

echo "It starts, and a new server asks for a password"
compose up -d --wait --wait-timeout 90
page | grep -q 'action="/setup"' || fail "no setup page"

echo "The code in its log sets one"
code=$(setup_code)
[ -n "$code" ] || fail "no setup code in the log"
curl -fsS -o /dev/null -H "Origin: $url" "$url/setup" \
  --data-urlencode "code=$code" --data-urlencode "password=$password" --data-urlencode "repeat=$password"
page | grep -q 'action="/sign-in"' || fail "the password wasn't set"

echo "Signing in leads to the web app, and only that to its answers"
answer=$(curl -sS -o /dev/null -w '%{http_code}' "$url/app/overview")
[ "$answer" = 401 ] || fail "/app/overview answered $answer to a stranger"
curl -fsS -o /dev/null -c "$cookies" -H "Origin: $url" "$url/sign-in" --data-urlencode "password=$password"
app=$(signed_in / | grep -oE 'assets/index-[^"]+\.js') || fail "the web app isn't there"
signed_in "/$app" >/dev/null || fail "its script isn't there"
signed_in /app/overview | grep '"lately":\[\]' >/dev/null || fail "no overview of a new server"

echo "What's changed there is kept"
curl -fsS -o /dev/null -b "$cookies" -H "Origin: $url" -H 'Content-Type: application/json' \
  -d '{"name":"Smoke"}' "$url/app/do/save_folder" || fail "a folder couldn't be made"
signed_in /app/routines | grep '"name":"Smoke"' >/dev/null || fail "the folder isn't there"

echo "Agents find it, and don't get in without a token"
# Without -q, which stops reading at the first match: curl would call that an error.
curl -fsS "$url/api/v1/openapi.json" | grep get_training_summary >/dev/null || fail "the API doesn't describe itself"
answer=$(curl -sS -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' -d '{}' "$url/mcp")
[ "$answer" = 401 ] || fail "/mcp answered $answer without a token"

echo "It stops when it's told to, and still knows the password afterwards"
compose stop
container=$(compose ps -aq liora)
status=$(docker inspect -f '{{.State.ExitCode}}' "$container")
# 143 is Java ending on Docker's signal; 137 would be Docker losing patience.
[ "$status" = 143 ] || [ "$status" = 0 ] || fail "it ended with $status"
compose up -d --wait --wait-timeout 90
page | grep -q 'action="/sign-in"' || fail "it forgot the password"

echo "A forgotten password can be reset"
compose exec -T liora liora-server reset-password
page | grep -q 'action="/setup"' || fail "the password is still there"

echo "All good"
