#!/usr/bin/env bash
# End-to-end digital twin check. Needs all services. Made-up data only.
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
want "patient grants consent" 201 "$(send "$PATIENT" POST $ACCESS/consents \
  "{\"granteeId\":\"$DOCTOR_ID\",\"purpose\":\"TREATMENT\",\"scope\":\"EVERYTHING\",\"validDays\":1}")"
CONSENT=$(field id < "$OUT")
want "assign the patient to the clinic" 204 \
  "$(send "$ADMIN" PUT $ACCESS/admin/clinics/$CLINIC/patients/$ID "{\"clinicianId\":\"$DOCTOR_ID\"}")"

visit() { # reason intake-json
  want "record a visit: $1" 201 "$(send "$DOCTOR" POST $EMR/patients/$ID/encounters \
    "{\"type\":\"outpatient\",\"reason\":\"$1\"}")"
  local encounter; encounter=$(field id < "$OUT")
  want "save its intake" 201 "$(send "$DOCTOR" POST $EMR/patients/$ID/encounters/$encounter/intake "$2")"
}
visit "First visit" '{"complaint":"Rash","pulse":90,"allergies":"Penicillin"}'
sleep 2
visit "Follow up" '{"complaint":"Review","pulse":76}'

ORDERS=http://localhost:8095/api/patients/$ID/orders
want "order a test" 201 "$(send "$DOCTOR" POST $ORDERS '{"test":"Lipid profile"}')"
want "order another test" 201 "$(send "$DOCTOR" POST $ORDERS '{"test":"Urine routine"}')"
SECOND=$(field id < "$OUT")
want "cancel the second" 204 \
  "$(send "$DOCTOR" POST $ORDERS/$SECOND/status '{"status":"cancelled","reason":"not needed"}')"

WORK=$(mktemp -d)
python3 ../services/draft-facts/tests/pdf_sample.py "$WORK/report.pdf"
CASES=http://localhost:8094/api/patients/$ID/verification-cases
haemoglobin() { # days-ago value
  want "upload report" 201 "$(curl -sS -o "$OUT" -w '%{http_code}' -H "Authorization: Bearer $DOCTOR" \
    -F "file=@$WORK/report.pdf" -F "title=Blood test" http://localhost:8092/api/patients/$ID/documents)"
  local doc; doc=$(field id < "$OUT")
  want "extract lab results" 201 \
    "$(send "$DOCTOR" POST http://localhost:8093/api/patients/$ID/documents/$doc/drafts)"
  want "open review cases" 200 "$(send "$DOCTOR" GET $CASES)"
  local case_id; case_id=$(python3 -c 'import sys,json; print(next(c["id"] for c in json.load(open(sys.argv[1])) if c["originalTest"]=="Haemoglobin" and c["documentId"]==sys.argv[2]))' "$OUT" "$doc")
  if [ "$2" != 10.2 ]; then
    want "correct the value" 200 "$(send "$DOCTOR" POST $CASES/$case_id/correct \
      "{\"correctedValue\":\"$2\",\"reason\":\"made-up second reading\"}")"
  fi
  want "approve haemoglobin $2" 200 "$(send "$DOCTOR" POST $CASES/$case_id/approve \
    "{\"patientMatches\":true,\"collectedOn\":\"$(date -d "$1 days ago" +%F)\",\"reviewedValue\":\"$2\",\"reviewedUnit\":\"g/dL\"}")"
}
# the newer sample is approved first, so the check shows that results are ordered by sample date
haemoglobin 1 11.0
haemoglobin 30 10.2

TWIN=http://localhost:8097/api/patients/$ID/twin
want "read the digital twin" 200 "$(send "$DOCTOR" GET $TWIN)"
twin() { python3 -c "import sys,json; t=json.load(open(sys.argv[1])); print($1)" "$OUT"; }
want "vitals come from the newest intake" 76 "$(twin 't["vitals"]["values"]["pulse"]')"
want "older allergy is still shown" Penicillin "$(twin 't["allergyNotes"][0]["text"]')"
want "latest result is by sample date" 11.0 "$(twin 'float(t["results"][0]["latest"]["value"])')"
want "it is below the report's range" low "$(twin 't["results"][0]["latest"]["range"]')"
want "one earlier result" 1 "$(twin 'len(t["results"][0]["earlier"])')"
want "only the open order is listed" "Lipid profile" "$(twin '", ".join(o["test"] for o in t["openOrders"])')"
want "last visit" "Follow up" "$(twin 't["lastVisit"]["reason"]')"
echo; python3 -m json.tool "$OUT"; echo
want "patient cannot use this route" 403 "$(send "$PATIENT" GET $TWIN)"
want "patient withdraws consent" 204 "$(send "$PATIENT" POST $ACCESS/consents/$CONSENT/withdraw)"
want "twin hidden after withdrawal" 404 "$(send "$DOCTOR" GET $TWIN)"
rm -rf "$WORK" "$OUT"
echo "All digital twin checks passed."
