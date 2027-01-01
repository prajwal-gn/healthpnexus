#!/usr/bin/env bash
# Checks that the FHIR server can only be reached with the key.
[ -n "${BASH_VERSION:-}" ] || exec bash "$0" "$@"
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
KEY=$(grep '^FHIR_API_KEY=' infra/.env | cut -d= -f2-)
URL="http://localhost:8082/fhir/Patient?_count=1"
code() { curl -s -o /dev/null -w '%{http_code}' "$@" "$URL"; }
want() { if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1: got $3"; exit 1; fi; }
want "no key is refused" 401 "$(code)"
want "wrong key is refused" 401 "$(code -H 'X-FHIR-Key: wrong')"
want "correct key is accepted" 200 "$(code -H "X-FHIR-Key: $KEY")"
