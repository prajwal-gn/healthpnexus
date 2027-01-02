#!/usr/bin/env python3
"""Creates made-up users and patient data through the real APIs, checking each step.

Put this in scripts/, start all services, then run:  python3 scripts/seed-sample-data.py
Every run adds three new patients. Responses are saved in sample-data/.
"""
import datetime
import getpass
import json
import os
import random
import secrets
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "services" / "draft-facts"))
from tests.pdf_sample import SAMPLE, make_pdf  # noqa: E402

KEYCLOAK = "http://localhost:8081/realms/healthpnexus/protocol/openid-connect/token"
ACCESS = "http://localhost:8090/api"
EMR = "http://localhost:8091/api"
FILES = "http://localhost:8092/api"
DRAFTS = "http://localhost:8093/api"
VERIFY = "http://localhost:8094/api"
ORDERS = "http://localhost:8095/api"
OUT = ROOT / "sample-data"
PASSWORD = os.environ.get("SAMPLE_PASSWORD") or secrets.token_hex(8)
RUN = secrets.token_hex(3)


def kc(*args, check=True):
    done = subprocess.run(
        ["docker", "compose", "exec", "-T", "keycloak", "/opt/keycloak/bin/kcadm.sh", *args],
        cwd=ROOT / "infra", capture_output=True, text=True)
    if check and done.returncode != 0:
        sys.exit(f"Keycloak command failed: {args[0]}\n{done.stderr}")
    return done.returncode == 0


def admin_login():
    env = dict(line.split("=", 1) for line in (ROOT / "infra" / ".env").read_text().splitlines() if "=" in line)
    server = ("config", "credentials", "--server", "http://localhost:8080", "--realm", "master")
    if not kc(*server, "--user", "admin", "--password", env.get("KC_ADMIN_PASSWORD", ""), check=False):
        kc(*server, "--user", input("Keycloak admin username: "), "--password", getpass.getpass("Password: "))


def make_user(name, role):
    kc("create", "users", "-r", "healthpnexus", "-s", f"username={name}", "-s", "enabled=true",
       "-s", "firstName=Sample", "-s", "lastName=User", "-s", f"email={name}@example.com",
       "-s", "emailVerified=true", check=False)  # fails harmlessly if the user exists
    kc("set-password", "-r", "healthpnexus", "--username", name, "--new-password", PASSWORD)
    kc("add-roles", "-r", "healthpnexus", "--uusername", name, "--rolename", role)


def http(method, url, data=None, headers=None):
    request = urllib.request.Request(url, data=data, headers=headers or {}, method=method)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as error:
        return error.code, error.read()
    except urllib.error.URLError as error:
        sys.exit(f"FAIL  cannot reach {url}: {error.reason}. Are all services running?")


def token(user):
    form = f"grant_type=password&client_id=dev-cli&username={user}&password={PASSWORD}".encode()
    status, body = http("POST", KEYCLOAK, form, {"Content-Type": "application/x-www-form-urlencoded"})
    if status != 200:
        sys.exit(f"FAIL  sign in as {user}: {status}")
    return json.loads(body)["access_token"]


def call(label, expected, who, method, url, body=None, data=None, content_type="application/json", key=None):
    headers = {"Authorization": f"Bearer {who}"}
    if key:
        headers["Idempotency-Key"] = key
    if body is not None:
        data = json.dumps(body).encode()
    if data is not None:
        headers["Content-Type"] = content_type
    status, answer = http(method, url, data, headers)
    if status != expected:
        sys.exit(f"FAIL  {label}: expected {expected}, got {status}\n{answer.decode(errors='replace')[:500]}")
    print(f"PASS  {label}")
    return json.loads(answer) if answer else None


def require(label, condition):
    if not condition:
        sys.exit(f"FAIL  {label}")
    print(f"PASS  {label}")


def upload(who, patient, title, content):
    edge = "----sample" + secrets.token_hex(8)
    data = (f'--{edge}\r\nContent-Disposition: form-data; name="title"\r\n\r\n{title}\r\n'
            f'--{edge}\r\nContent-Disposition: form-data; name="file"; filename="report.pdf"\r\n'
            f"Content-Type: application/pdf\r\n\r\n").encode() + content + f"\r\n--{edge}--\r\n".encode()
    return call("upload a PDF report", 201, who, "POST", f"{FILES}/patients/{patient}/documents",
                data=data, content_type=f"multipart/form-data; boundary={edge}")["id"]


def save(name, value):
    OUT.mkdir(exist_ok=True)
    (OUT / f"{name}.json").write_text(json.dumps(value, indent=2) + "\n")


def main():
    admin_login()
    kc("create", "clients", "-r", "healthpnexus", "-s", "clientId=dev-cli", "-s", "publicClient=true",
       "-s", "directAccessGrantsEnabled=true", "-s", "standardFlowEnabled=false", check=False)
    make_user("sample.doctor", "clinician")
    make_user("sample.admin", "admin")
    doctor, admin = token("sample.doctor"), token("sample.admin")
    doctor_id = call("read doctor profile", 200, doctor, "GET", f"{ACCESS}/me")["userId"]
    call("list the doctor", 204, admin, "PUT", f"{ACCESS}/admin/clinicians/{doctor_id}",
         {"name": "Dr Sample", "speciality": "General medicine"})

    clinic = call("create a clinic", 201, admin, "POST", f"{ACCESS}/admin/clinics",
                  {"name": f"Sample Clinic {RUN}"})["id"]
    call("add the doctor to the clinic", 204, admin, "PUT",
         f"{ACCESS}/admin/clinics/{clinic}/staff/{doctor_id}")

    kc("create", "roles", "-r", "healthpnexus", "-s", "name=nurse", check=False)  # fails if it exists
    make_user("sample.nurse", "nurse")
    nurse = token("sample.nurse")
    nurse_id = call("read nurse profile", 200, nurse, "GET", f"{ACCESS}/me")["userId"]
    call("list the nurse", 204, admin, "PUT", f"{ACCESS}/admin/clinicians/{nurse_id}",
         {"name": "Nurse Sample", "speciality": "Nursing"})
    call("add the nurse to the clinic", 204, admin, "PUT",
         f"{ACCESS}/admin/clinics/{clinic}/staff/{nurse_id}", {"role": "nurse"})

    yesterday = str(datetime.date.today() - datetime.timedelta(days=1))
    people = [("Asha Sample", "female", "1990-05-05", True),
              ("Ravi Sample", "male", "1978-11-20", True),
              ("Meena Sample", "female", "1985-02-14", False)]  # gives no consent
    logins = []
    for number, (name, gender, born, consents) in enumerate(people, start=1):
        print(f"\n--- {name} ---")
        login = f"sample.pt{number}.{RUN}"
        make_user(login, "patient")
        logins.append(login)
        patient_token = token(login)
        user_id = call("read patient profile", 200, patient_token, "GET", f"{ACCESS}/me")["userId"]
        mobile = f"9{random.randrange(10**9):09d}"
        print(f"Mobile for search: {mobile}")
        pid = call("register patient", 201, doctor, "POST", f"{EMR}/patients",
                   {"name": name, "gender": gender, "birthDate": born, "mobile": mobile})["id"]
        found = call("search by mobile", 200, doctor, "POST", f"{EMR}/patients/search", {"mobile": mobile})
        require("search finds the patient", any(p["id"] == pid for p in found))
        call("link patient login", 204, admin, "POST", f"{EMR}/patients/{pid}/login-link", {"userId": user_id})
        call("assign patient to the clinic", 204, admin, "PUT",
             f"{ACCESS}/admin/clinics/{clinic}/patients/{pid}", {"clinicianId": doctor_id})
        intake = {"complaint": "Tiredness", "temperatureC": 36.8, "pulse": 78, "systolic": 118,
                  "diastolic": 76, "oxygenSaturation": 98, "weightKg": 61.5, "allergies": "None known"}

        if not consents:
            call("visit is refused without consent", 404, doctor, "POST", f"{EMR}/patients/{pid}/encounters",
                 {"type": "outpatient", "reason": "Tiredness for two weeks"})
            call("intake is refused without consent", 404, doctor, "POST",
                 f"{EMR}/patients/{pid}/encounters/0/intake", intake)
            call("task is refused without consent", 404, doctor, "POST", f"{ACCESS}/tasks",
                 {"title": "Review report", "patientId": pid, "assigneeId": doctor_id, "dueOn": yesterday})
            call("record is refused without consent", 404, doctor, "GET", f"{EMR}/patients/{pid}/record")
            continue
        # The second patient consents to the clinic, the others to the doctor.
        call("patient grants consent", 201, patient_token, "POST", f"{ACCESS}/consents",
             {"granteeId": clinic if number == 2 else doctor_id, "purpose": "TREATMENT",
              "scope": "EVERYTHING", "validDays": 30})
        visit = call("record a visit", 201, doctor, "POST", f"{EMR}/patients/{pid}/encounters",
             {"type": "outpatient", "reason": "Tiredness for two weeks"})["id"]
        notes = f"{EMR}/patients/{pid}/encounters/{visit}"
        if number == 2:
            assignment = f"{ACCESS}/admin/clinics/{clinic}/patients/{pid}/assignments/{doctor_id}"
            record_url = f"{EMR}/patients/{pid}/record"
            call("remove the assignment", 204, admin, "DELETE", assignment)
            call("clinic consent without assignment is refused", 404, doctor, "GET", record_url)
            call("assign the doctor again", 204, admin, "PUT", assignment)
            call("clinic consent with assignment works", 200, doctor, "GET", record_url)
            orders_url = f"{ORDERS}/patients/{pid}/orders"
            call("unassigned nurse sees nothing", 404, nurse, "GET", record_url)
            call("assign the nurse", 204, admin, "PUT",
                 f"{ACCESS}/admin/clinics/{clinic}/patients/{pid}/assignments/{nurse_id}")
            call("assigned nurse reads the record", 200, nurse, "GET", record_url)
            draft = call("nurse drafts a test request", 201, nurse, "POST", orders_url,
                         {"test": "Blood sugar"})["id"]
            call("nurse cannot sign it", 403, nurse, "POST", f"{orders_url}/{draft}/sign")
            call("doctor signs the nurse's request", 204, doctor, "POST", f"{orders_url}/{draft}/sign")
            call("nurse cannot write an assessment", 403, nurse, "POST", f"{notes}/assessments",
                 {"notes": "x"})
        base = f"/patients/{pid}"
        task = call("create a task", 201, doctor, "POST", f"{ACCESS}/tasks",
                    {"title": "Review report", "patientId": pid, "assigneeId": doctor_id,
                     "dueOn": str(datetime.date.today() + datetime.timedelta(days=3))})["id"]
        if number == 2:  # one finished task, the others stay open
            call("finish the task", 204, doctor, "POST", f"{ACCESS}/tasks/{task}/done")
            call("finishing twice is refused", 409, doctor, "POST", f"{ACCESS}/tasks/{task}/done")
        call("save intake", 201, doctor, "POST", f"{notes}/intake", intake)
        call("second intake is refused", 409, doctor, "POST", f"{notes}/intake", intake)
        draft_notes = {"notes": "Likely low iron", "plan": "Order blood tests"}
        key = secrets.token_hex(16)
        assessment = call("save assessment", 201, doctor, "POST", f"{notes}/assessments", draft_notes, key=key)["id"]
        again = call("sending it again is accepted", 201, doctor, "POST", f"{notes}/assessments",
                     draft_notes, key=key)
        require("and gives the same assessment", again["id"] == assessment)
        call("same key with other content is refused", 422, doctor, "POST", f"{notes}/assessments",
             {"notes": "Something else"}, key=key)
        call("add an addendum", 201, doctor, "POST", f"{EMR}{base}/assessments/{assessment}/addenda",
             {"text": "Patient also reports headaches"})
        saved = call("read visit notes", 200, doctor, "GET", f"{notes}/notes")
        require("notes include the addendum",
                saved["intake"] is not None and len(saved["assessments"][0]["addenda"]) == 1)
        if number == 1:
            save("visit-notes", saved)
        key = secrets.token_hex(16)
        lipid = [call("order a lipid profile", 201, doctor, "POST", f"{ORDERS}{base}/orders",
                      {"test": "Lipid profile"}, key=key)["id"] for _ in range(2)]
        require("a repeated order is the same order", lipid[0] == lipid[1])

        if number == 1:
            cbc = call("order a blood count", 201, doctor, "POST", f"{ORDERS}{base}/orders",
                       {"test": "Complete blood count"})["id"]
            doc = upload(doctor, pid, "Blood report", make_pdf(SAMPLE))
            facts = call("extract lab results", 201, doctor, "POST", f"{DRAFTS}{base}/documents/{doc}/drafts")
            require("three results found", facts["found"] == 3)
            cases_url = f"{VERIFY}{base}/verification-cases"
            cases = call("list results to verify", 200, doctor, "GET", cases_url)
            by_test = {c["originalTest"]: c["id"] for c in cases}
            approval = {"patientMatches": True, "collectedOn": yesterday}
            call("approve haemoglobin", 200, doctor, "POST",
                 f"{cases_url}/{by_test['Haemoglobin']}/approve",
                 {**approval, "reviewedValue": "10.2", "reviewedUnit": "g/dL"})
            glucose = f"{cases_url}/{by_test['Fasting Glucose']}"
            call("correct glucose", 200, doctor, "POST", f"{glucose}/correct",
                 {"correctedValue": "101", "reason": "Sample correction"})
            call("approve glucose", 200, doctor, "POST", f"{glucose}/approve",
                 {**approval, "reviewedValue": "101", "reviewedUnit": "mg/dL"})
            sign = f"{ORDERS}{base}/orders/{cbc}/sign"
            call("sign the blood count request", 204, doctor, "POST", sign)
            call("second signature is refused", 409, doctor, "POST", sign)
            call("complete the blood count", 204, doctor, "POST", f"{ORDERS}{base}/orders/{cbc}/status",
                 {"status": "completed"})

        record = call("read the record", 200, doctor, "GET", f"{EMR}{base}/record")
        if number == 1:
            require("two verified results in the record", len(record["observations"]) == 2)
            save("record", record)
            save("documents", call("list documents", 200, doctor, "GET", f"{FILES}{base}/documents"))
            save("verification-cases", call("list cases again", 200, doctor, "GET", cases_url))
            save("orders", call("list orders", 200, doctor, "GET", f"{ORDERS}{base}/orders"))
            save("patient-search", found)
            save("clinicians", call("list clinicians", 200, patient_token, "GET", f"{ACCESS}/clinicians"))

    save("tasks", call("list tasks", 200, doctor, "GET", f"{ACCESS}/tasks"))
    log = call("admin reads the audit log", 200, admin, "GET", f"{ACCESS}/admin/audit?patientId={pid}")
    require("the refused access is in the log",
            any(e["action"] == "access.check" and e["outcome"] == "denied" for e in log["items"]))
    save("audit", log)
    clinics = call("doctor sees own clinics", 200, doctor, "GET", f"{ACCESS}/clinics/mine")
    mine = next(c for c in clinics if c["id"] == clinic)
    require("three patients in the clinic", len(mine["patients"]) == 3)
    save("clinics", clinics)

    print("\nAll sample data checks passed.")
    print(f"Sample logins: sample.doctor, sample.nurse, sample.admin, {', '.join(logins)}")
    print(f"Password for all of them: {PASSWORD}")
    print(f"Sample responses: {OUT}")


if __name__ == "__main__":
    main()
