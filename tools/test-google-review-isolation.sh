#!/usr/bin/env bash
# Disposable CI resources only. No real Google credentials or production DB access.
set -Eeuo pipefail
image=${1:?supply immutable SHA image}
[[ "$image" =~ ^ghcr\.io/karatanov/oms:sha-[a-f0-9]{40}$ ]]
run="oms-google-review-check-$(openssl rand -hex 5)"
cleanup() {
  docker rm -fv "$run-app" "$run-db" >/dev/null 2>&1 || true
  docker network rm "$run" >/dev/null 2>&1 || true
}
trap cleanup EXIT
trap 'echo "Google review isolation failed at line $LINENO" >&2' ERR
password=$(openssl rand -hex 24)
sql() {
  docker exec "$run-db" mysql --protocol=TCP -h127.0.0.1 --batch --skip-column-names \
    -uoms_google_review "-p$password" oms_google_review -e "$1" 2>/dev/null
}
docker network create "$run" >/dev/null
docker run -d --name "$run-db" --network "$run" --network-alias review-db \
  -e MYSQL_RANDOM_ROOT_PASSWORD=yes -e MYSQL_DATABASE=oms_google_review \
  -e MYSQL_USER=oms_google_review -e MYSQL_PASSWORD="$password" mysql:8.4 >/dev/null
db_ready=false
for tick in $(seq 1 90); do
  if sql 'SELECT 1' >/dev/null; then db_ready=true; break; fi
  sleep 2
done
[[ "$db_ready" == true ]]
docker run -d --name "$run-app" --network "$run" -p 127.0.0.1:18183:8080 \
  -e OMS_GOOGLE_REVIEW=true -e OMS_BRAND=ur3 -e OMS_PUBLIC_BASE_URL=https://review.example.test \
  -e 'DATABASE_URL=jdbc:mysql://review-db:3306/oms_google_review?allowPublicKeyRetrieval=true&useSSL=false' \
  -e DATABASE_DIALECT=mysql -e DATABASE_USER=oms_google_review -e DATABASE_PASSWORD="$password" \
  -e OMS_JWT_SECRET="$(openssl rand -hex 32)" -e OMS_UPLOAD_DIR=/var/lib/oms-review/uploads -e OMS_WEB_DIR=/opt/oms/web \
  -e OMS_GOOGLE_DRIVE_MODE=picker -e OMS_GOOGLE_REDIRECT_URI=https://review.example.test/api/v1/auth/google/callback \
  -e OMS_GOOGLE_CLIENT_ID=12345-fixture.apps.googleusercontent.com -e OMS_GOOGLE_CLIENT_SECRET=fixture-not-real \
  -e OMS_GOOGLE_PICKER_API_KEY=fixture-not-real -e OMS_GOOGLE_PICKER_APP_ID=12345 \
  -e OMS_REVIEW_PROCUREMENT_FILE_ID=synthetic-procurement-id-12345 -e OMS_REVIEW_PAYMENTS_FILE_ID=synthetic-payments-id-1234567 \
  -e PROCUREMENT_AUTO_REFRESH_ENABLED=false -e SUBPROJECT_AUTO_REFRESH_ENABLED=false -e PAYMENT_MONITORING_AUTO_REFRESH_ENABLED=false \
  "$image" >/dev/null
origin=http://127.0.0.1:18183
ready=false
for tick in $(seq 1 120); do
  if curl -fsS --max-time 3 "$origin/ready" 2>/dev/null | jq -e '.status=="READY"' >/dev/null; then ready=true; break; fi
  sleep 2
done
if [[ "$ready" != true ]]; then docker logs "$run-app" --tail 80; exit 1; fi
[[ "$(sql 'SELECT COUNT(*) FROM roles')" == 5 ]]
for table in $(sql 'SHOW TABLES'); do
  case "$table" in roles|flyway_schema_history) continue;; esac
  [[ "$(sql "SELECT COUNT(*) FROM \`$table\`")" == 0 ]]
done
page=$(curl -fsS "$origin/")
grep -q 'synthetic data only' <<<"$page"
grep -q 'window.omsReviewSources=' <<<"$page"
if grep -q 'https://ua-oms.com' <<<"$page"; then exit 1; fi
curl -fsS "$origin/robots.txt" | grep -q 'Disallow: /'
curl -fsS -D - -o /dev/null "$origin/" | grep -qi 'x-robots-tag: noindex'
# Test-only administrator, random password, destroyed with the runner container.
pw=$(openssl rand -hex 24)
hash=$(printf '%s\n' "$pw" | htpasswd -niBC 10 fixture | cut -d: -f2 | tr -d '\r\n' | sed 's/^\$2y\$/\$2a\$/')
sql "INSERT INTO users(uuid,username,email,password_hash,role_id) SELECT UUID(),'fixture','fixture@example.invalid','$hash',id FROM roles WHERE code='ADMIN'"
jwt=$(curl -fsS -H 'Content-Type: application/json' -d "{\"username\":\"fixture\",\"password\":\"$pw\"}" "$origin/api/v1/auth/login" | jq -er .accessToken)
curl -fsS -H "Authorization: Bearer $jwt" "$origin/api/v1/financials/payment-monitoring" | jq -e '.items|length==0' >/dev/null
[[ "$(sql 'SELECT COUNT(*) FROM payment_monitoring_rows')" == 0 ]]
authorization=$(curl -fsS -X POST -H "Authorization: Bearer $jwt" -H 'Origin: https://review.example.test' "$origin/api/v1/auth/google/start?source=payments" | jq -er .url)
grep -q 'scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fdrive.file' <<<"$authorization"
if grep -q 'drive.readonly' <<<"$authorization"; then exit 1; fi
echo 'PASS isolated empty review DB, synthetic sources, noindex and per-file OAuth start (no Google network call)'
