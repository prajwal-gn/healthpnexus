#!/usr/bin/env bash
# Starts the containers and all eight services. Ctrl+C stops the services.
# Run from anywhere inside the repository. Logs are kept in /tmp/healthpnexus-logs.
[ -n "${BASH_VERSION:-}" ] || exec bash "$0" "$@"
set -euo pipefail
ROOT=$(git rev-parse --show-toplevel)
LOGS=/tmp/healthpnexus-logs
mkdir -p "$LOGS"

(cd "$ROOT/infra" && docker compose up -d)

export FHIR_API_KEY=$(grep '^FHIR_API_KEY=' "$ROOT/infra/.env" | cut -d= -f2-)
echo "Waiting for the FHIR server..."
for attempt in $(seq 1 90); do
  curl -sf -o /dev/null -H "X-FHIR-Key: $FHIR_API_KEY" http://localhost:8082/fhir/metadata && break
  [ "$attempt" -lt 90 ] || { echo "FAILED  FHIR server. Run: cd infra && docker compose logs fhir-gateway fhir-server"; exit 1; }
  sleep 2
done

# stop old copies of these services, so none of them runs outdated code
for port in 8090 8091 8092 8093 8094 8095 8096 8097; do fuser -k "$port/tcp" >/dev/null 2>&1 || true; done
sleep 2

trap 'trap - INT TERM EXIT; echo; echo "Stopping services..."; kill 0' INT TERM EXIT

java_service() { # folder
  (cd "$ROOT/services/$1" && exec mvn spring-boot:run -Dspring-boot.run.jvmArguments=-Xmx256m) >"$LOGS/$1.log" 2>&1 &
}

wait_for() { # name port
  for _ in $(seq 1 90); do
    if (exec 3<>"/dev/tcp/127.0.0.1/$2") 2>/dev/null; then echo "UP      $1 (port $2)"; return 0; fi
    sleep 2
  done
  echo "FAILED  $1 (port $2). Last lines of $LOGS/$1.log:"
  tail -n 25 "$LOGS/$1.log"
  return 1
}

# one at a time, to keep memory use down while they build
for service in access:8090 emr:8091 file-storage:8092; do
  java_service "${service%:*}"
  wait_for "${service%:*}" "${service#*:}"
done

(cd "$ROOT/services/draft-facts" && exec .venv/bin/uvicorn app.main:build --factory --port 8093) >"$LOGS/draft-facts.log" 2>&1 &
wait_for draft-facts 8093

for service in verification:8094 orders:8095 patient-graph:8096 digital-twin:8097; do
  java_service "${service%:*}"
  wait_for "${service%:*}" "${service#*:}"
done

echo "All services are running. Keep this terminal open; press Ctrl+C to stop them."
wait
