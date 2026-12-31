#!/usr/bin/env bash
# End-to-end lab order check. Needs Access, EMR and Orders. Made-up data only.
[ -n "${BASH_VERSION:-}" ] || exec bash "$0" "$@"
set -euo pipefail
cd "$(git rev-parse --show-toplevel)/infra"

set -a; . ./.env; set +a
TEST_PW=$(openssl rand -hex 12)
kc() { docker compose exec -T keycloak /opt/keycloak/bin/kcadm.sh "$@"; }

login() { kc config credentials --server http://localhost:8080 --realm master --user "$1" --password "$2"; }
if ! login admin "$KC_ADMIN_PASSWORD"; then
  echo "The password in infra/.env was not accepted. Enter the one you use at http://localhost:8081."
  read -r -p "Admin username: " ADMIN_USER
  read -r -s -p "Admin password: " ADMIN_PW; echo
  login "$ADMIN_USER" "$ADMIN_PW"
fi
kc create clients -r healthpnexus -s clientId=dev-cli -s publicClient=true \
  -s directAccessGrantsEnabled=true -s standardFlowEnabled=false 2>/dev/null || true

make_user() { # username role
  kc create users -r healthpnexus -s username="$1" -s enabled=true -s firstName=Test -s lastName=User \
    -s email="$1@example.com" -s emailVerified=true 2>/dev/null || true
  kc set-password -r healthpnexus --username "$1" --new-password "$TEST_PW"
  kc add-roles -r healthpnexus --uusername "$1" --rolename "$2"
}
field() { python3 -c 'import sys,json; print(json.load(sys.stdin)[sys.argv[1]])' "$1"; }
token() {
  curl -sSf http://localhost:8081/realms/healthpnexus/protocol/openid-connect/token \
    -d grant_type=password -d client_id=dev-cli -d username="$1" -d password="$TEST_PW" | field access_token
}
NAME="pt.$(openssl rand -hex 4)"
make_user dr.test clinician
make_user "$NAME" patient
make_user admin.test admin
DOCTOR=$(token dr.test); PATIENT=$(token "$NAME"); ADMIN=$(token admin.test)

OUT=$(mktemp)
send() { # token method url [body]
  local args=(-sS -o "$OUT" -w '%{http_code}' -X "$2" -H "Authorization: Bearer $1")
  if [ $# -ge 4 ]; then args+=(-H "Content-Type: application/json" -d "$4"); fi
  curl "${args[@]}" "$3"
}
want() { # label expected actual
  if [ "$2" = "$3" ]; then echo "PASS  $1"; else echo "FAIL  $1: got $3"; cat "$OUT"; echo; exit 1; fi
}
EMR=http://localhost:8091/api
ACCESS=http://localhost:8090/api

want "find doctor id" 200 "$(send "$DOCTOR" GET $ACCESS/me)"; DOCTOR_ID=$(field userId < "$OUT")
want "find patient login id" 200 "$(send "$PATIENT" GET $ACCESS/me)"; USER_ID=$(field userId < "$OUT")
# a new number each run, so that earlier test patients do not fill the search results
MOBILE="9$(printf '%09d' $((RANDOM * RANDOM % 1000000000)))"
want "register patient" 201 "$(send "$DOCTOR" POST $EMR/patients \
  "{\"name\":\"Test Patient\",\"gender\":\"female\",\"birthDate\":\"1990-05-05\",\"mobile\":\"$MOBILE\"}")"
ID=$(field id < "$OUT")
want "search by mobile" 200 "$(send "$DOCTOR" POST $EMR/patients/search "{\"mobile\":\"$MOBILE\"}")"
want "search finds the patient" True \
  "$(python3 -c 'import sys,json; print(any(p["id"] == sys.argv[2] for p in json.load(open(sys.argv[1]))))' "$OUT" "$ID")"
want "patient cannot search" 403 "$(send "$PATIENT" POST $EMR/patients/search "{\"mobile\":\"$MOBILE\"}")"
want "link patient login" 204 "$(send "$ADMIN" POST $EMR/patients/$ID/login-link "{\"userId\":\"$USER_ID\"}")"
want "admin lists the doctor" 204 "$(send "$ADMIN" PUT $ACCESS/admin/clinicians/$DOCTOR_ID \
  '{"name":"Test Doctor","speciality":"General medicine"}')"
want "patient sees clinicians" 200 "$(send "$PATIENT" GET $ACCESS/clinicians)"
want "doctor is in the list" True \
  "$(python3 -c 'import sys,json; print(any(c["userId"] == sys.argv[2] for c in json.load(open(sys.argv[1]))))' "$OUT" "$DOCTOR_ID")"
want "create a clinic" 201 "$(send "$ADMIN" POST $ACCESS/admin/clinics "{\"name\":\"Test Clinic $NAME\"}")"
CLINIC=$(field id < "$OUT")
want "add the doctor to the clinic" 204 "$(send "$ADMIN" PUT $ACCESS/admin/clinics/$CLINIC/staff/$DOCTOR_ID)"
ORDERS=http://localhost:8095/api/patients/$ID/orders
CBC='{"test":"Complete blood count","note":"fasting not needed"}'

want "no order without consent" 403 "$(send "$DOCTOR" POST $ORDERS "$CBC")"
want "patient grants consent" 201 "$(send "$PATIENT" POST $ACCESS/consents \
  "{\"granteeId\":\"$DOCTOR_ID\",\"purpose\":\"TREATMENT\",\"scope\":\"EVERYTHING\",\"validDays\":1}")"
CONSENT=$(field id < "$OUT")
want "consent alone is not enough" 403 "$(send "$DOCTOR" POST $ORDERS "$CBC")"
want "assign the patient to the clinic" 204 \
  "$(send "$ADMIN" PUT $ACCESS/admin/clinics/$CLINIC/patients/$ID "{\"clinicianId\":\"$DOCTOR_ID\"}")"
want "order a blood count" 201 "$(send "$DOCTOR" POST $ORDERS "$CBC")"; FIRST=$(field id < "$OUT")
want "order a lipid profile" 201 "$(send "$DOCTOR" POST $ORDERS '{"test":"Lipid profile"}')"; SECOND=$(field id < "$OUT")
want "list orders" 200 "$(send "$DOCTOR" GET $ORDERS)"
want "two orders listed" 2 "$(python3 -c 'import sys,json; print(len(json.load(open(sys.argv[1]))))' "$OUT")"
want "complete the first order" 204 "$(send "$DOCTOR" POST $ORDERS/$FIRST/status '{"status":"completed"}')"
want "completed order cannot be cancelled" 409 \
  "$(send "$DOCTOR" POST $ORDERS/$FIRST/status '{"status":"cancelled","reason":"test"}')"
want "cancelling needs a reason" 400 "$(send "$DOCTOR" POST $ORDERS/$SECOND/status '{"status":"cancelled"}')"
want "cancel the second order" 204 \
  "$(send "$DOCTOR" POST $ORDERS/$SECOND/status '{"status":"cancelled","reason":"ordered twice"}')"
want "FHIR shows it as revoked" revoked \
  "$(curl -sSf -H "X-FHIR-Key: $FHIR_API_KEY" -H "Cache-Control: no-cache" http://localhost:8082/fhir/ServiceRequest/$SECOND | field status)"
want "patient withdraws consent" 204 "$(send "$PATIENT" POST $ACCESS/consents/$CONSENT/withdraw)"
want "orders hidden after withdrawal" 403 "$(send "$DOCTOR" GET $ORDERS)"
rm -f "$OUT"
echo "All order checks passed."
