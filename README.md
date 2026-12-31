# HealthPNexus

A modular healthcare platform built as independent services that share one login, one patient record and one consent model. Clinical data is stored using **FHIR R4**.

> **Early development. Use synthetic data only.** This project is not ready for real patients and has not undergone a security or legal review.

## Status

| Module | State |
|---|---|
| Access Management | Roles, patient consent, decision log |
| EMR | Patient registration, encounters, consent-checked record view |
| File Storage | Upload, consent-checked download, document versions |
| Draft Facts | Rule-based lab result extraction, saved as drafts |
| Verification | Clinician review; approved results saved to FHIR with provenance |
| Orders | Lab test orders: create, complete, cancel |
| Patient Graph | Read-only view of how a patient's visits, notes, orders and results connect |
| Digital Twin | Read-only summary of the recorded current state; no predictions or advice |

A gateway, shared audit service and event system are not built yet.

## Technology Stack

- Java 21
- Spring Boot 4.1
- HAPI FHIR 9 (FHIR R4)
- PostgreSQL 18
- Keycloak 26
- SeaweedFS (S3-compatible storage)
- Python for Draft Facts
- Docker Compose

## Project Structure

```text
healthpnexus/
├── services/
│   ├── access/
│   ├── emr/
│   ├── file-storage/
│   ├── draft-facts/
│   ├── verification/
│   ├── patient-graph/
│   └── orders/
├── infra/
│   ├── compose.yaml
│   ├── compose.override.yaml
│   ├── init-db.sh
│   └── keycloak/
├── platform/
├── contracts/
├── web/
└── docs/
```

## Local Development Ports

| Component | URL / Port |
|---|---|
| Keycloak | http://localhost:8081 |
| HAPI FHIR R4 | http://localhost:8082/fhir |
| EMR service | http://localhost:8091 |
| Access service | http://localhost:8090 |
| File Storage service | http://localhost:8092 |
| Draft Facts service | http://localhost:8093 |
| Verification service | http://localhost:8094 |
| Orders service | http://localhost:8095 |
| Patient Graph service | http://localhost:8096 |
| Digital Twin service | http://localhost:8097 |
| PostgreSQL | localhost:5433 |
| SeaweedFS S3 | http://localhost:8333 |

## Prerequisites

Install the following:

- Java 21
- Maven
- Docker Engine
- Docker Compose
- Python 3
- OpenSSL

## Run Locally

### 1. Configure local secrets

Run once from the repository root:

```bash
cat > infra/.env <<EOF
POSTGRES_PASSWORD=$(openssl rand -hex 16)
HAPI_DB_PASSWORD=$(openssl rand -hex 16)
KC_DB_PASSWORD=$(openssl rand -hex 16)
KC_ADMIN_PASSWORD=$(openssl rand -hex 16)
ACCESS_DB_PASSWORD=$(openssl rand -hex 16)
DRAFTS_DB_PASSWORD=$(openssl rand -hex 16)
VERIFICATION_DB_PASSWORD=$(openssl rand -hex 16)
FHIR_API_KEY=$(openssl rand -hex 32)
S3_ACCESS_KEY=$(openssl rand -hex 12)
S3_SECRET_KEY=$(openssl rand -hex 24)
EOF
```

If `infra/.env` already exists, do not overwrite it. Keep this file private and never commit it.

Database passwords are applied when the database is first initialized.

### 2. Start infrastructure

From the repository root:

```bash
cd infra && docker compose up -d
```

Check running containers:

```bash
docker compose ps
```

The first startup may take a few minutes.

Keycloak uses development mode. Its administrator username is `admin`; the password is stored in `infra/.env`.

### 3. Start backend services

To start everything at once, after the Draft Facts setup in step 5:

```bash
bash scripts/start-all.sh
```

Or start services one at a time.

Start each service in a separate terminal from the repository root.

Access Management:

```bash
cd services/access
mvn spring-boot:run
```

EMR:

```bash
cd services/emr
mvn spring-boot:run
```

File Storage:

```bash
cd services/file-storage
mvn spring-boot:run
```

When starting services one at a time, first load the FHIR key, from the repository root:

```bash
export FHIR_API_KEY=$(grep '^FHIR_API_KEY=' infra/.env | cut -d= -f2-)
```

### 4. Run tests

Access Management:

```bash
cd services/access
mvn test
```

EMR:

```bash
cd services/emr
mvn test
```

File Storage:

```bash
cd services/file-storage
mvn test
```

### 5. Run Draft Facts

```bash
cd services/draft-facts

python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
.venv/bin/python -m pytest
.venv/bin/uvicorn app.main:build --factory --port 8093
```

## Authentication and Roles

Keycloak realm: `healthpnexus`.

Defined roles:

- `admin`
- `clinician`
- `lab-technician`
- `patient`
- `nurse`: reads records, writes intake, visits and uploads, and drafts test requests

A caller who may not see a patient gets 404. A role that may not do an action gets 403.

The lab-technician role does not yet have implemented features.

API requests use Keycloak access tokens:

```http
Authorization: Bearer <access-token>
```

## API Overview

| Service | Method and path | Access |
|---|---|---|
| Access | `GET /api/me` | Signed-in user |
| Access | `POST /api/consents` | Patient |
| Access | `GET /api/consents` | Patient |
| Access | `POST /api/consents/{id}/withdraw` | Patient |
| Access | `POST /api/access/check` | Clinician |
| Access | `PUT /api/admin/clinicians/{userId}` | Admin |
| Access | `GET /api/clinicians` | Patient, admin |
| Access | `POST /api/admin/clinics` | Admin |
| Access | `PUT`, `DELETE /api/admin/clinics/{clinicId}/staff/{userId}` | Admin |
| Access | `PUT /api/admin/clinics/{clinicId}/patients/{patientId}` | Admin |
| Access | `GET /api/clinics/mine` | Clinician |
| Access | `GET /api/admin/audit?patientId=&limit=&cursor=` | Admin |
| Access | `POST /api/tasks` | Clinician, with consent |
| Access | `GET /api/tasks` | Clinician (own and assigned) |
| Access | `POST /api/tasks/{id}/done` | Assignee |
| EMR | `POST /api/patients` | Clinician, admin |
| EMR | `POST /api/patients/search` | Clinician, admin |
| EMR | `POST /api/patients/{id}/login-link` | Admin |
| EMR | `POST /api/patients/{id}/encounters` | Clinician |
| EMR | `GET /api/patients/{id}/record` | Clinician, with consent |
| EMR | `POST /api/patients/{id}/encounters/{encounterId}/intake` | Clinician, with consent |
| EMR | `POST /api/patients/{id}/encounters/{encounterId}/assessments` | Clinician, with consent |
| EMR | `POST /api/patients/{id}/assessments/{assessmentId}/addenda` | Clinician, with consent |
| EMR | `GET /api/patients/{id}/encounters/{encounterId}/notes` | Clinician, with consent |
| Files | `POST /api/patients/{id}/documents` | Clinician |
| Files | `GET /api/patients/{id}/documents` | Clinician, with consent |
| Files | `GET /api/patients/{id}/documents/{docId}/content` | Clinician, with consent |
| Files | `POST /api/patients/{id}/documents/{docId}/versions` | Clinician |
| Orders | `POST /api/patients/{id}/orders` | Clinician, with consent |
| Orders | `GET /api/patients/{id}/orders` | Clinician, with consent |
| Orders | `POST /api/patients/{id}/orders/{orderId}/sign` | Any clinician with access |
| Orders | `POST /api/patients/{id}/orders/{orderId}/status` | Clinician, with consent |
| Patient Graph | `GET /api/patients/{id}/graph` | Clinician, with consent |
| Digital Twin | `GET /api/patients/{id}/twin` | Clinician, with consent |

## API version 1

The Access service also serves its routes under `/api/v1`, for example `/api/v1/me`. There, invalid
input returns 422. Errors from this service look like
`{"error": {"code", "message", "requestId"}}`, and responses carry `X-Request-Id`.

## Retries

Send an `Idempotency-Key` header (8 to 64 letters, digits or hyphens) when creating a visit,
assessment, addendum or test request. Repeating it returns the first result; reusing it with
different content returns 422. It is optional for now.

## Consent Rules

- A patient can consent to a clinic. That covers its clinicians and nurses assigned to the patient
  (`PUT`, `DELETE /api/admin/clinics/{clinicId}/patients/{patientId}/assignments/{userId}`).

- No consent means no access.
- Only the patient can grant or withdraw consent.
- The clinician and the patient must also be in the same clinic.
- Withdrawal applies to the next request.
- Reading a record or document requires consent with purpose `TREATMENT` and scope `EVERYTHING`.
- Records of patients under 18 cannot be read because guardian consent is not implemented.

## Known Limitations

- The FHIR server is reached through a gateway that requires one shared key. The key does not identify a user or apply consent: anyone who holds it, or who can control Docker on the machine, can read every record.
- Keycloak runs in development mode and traffic is not encrypted.
- Uploaded files are type-checked but not scanned for malware.
- Emergency access is not implemented.
- Consent is not required to register patients, record encounters or upload documents.
- ABHA numbers are stored but not verified with ABDM.
- Audit records are partial; some decisions appear only in service logs.

**Do not use real patient information in this development environment.**

## Development Notes

- HAPI FHIR is the clinical data persistence layer.
- The EMR service communicates with HAPI FHIR through its REST API.
- FHIR is configured for R4.
- The local EMR service uses `http://localhost:8082/fhir` as its FHIR base URL.
- Infrastructure configuration is maintained in `infra/compose.yaml` and `infra/compose.override.yaml`.

## Verification service

From `services/verification`: `mvn spring-boot:run` (port 8094).

Routes are under `/api/patients/{id}/verification-cases`, for clinicians with consent:
list, get, `/{caseId}/history`, `/{caseId}/correct`, `/{caseId}/approve`, `/{caseId}/reject`.

Approval needs `patientMatches: true`, `collectedOn` (the date the sample was taken), and
`reviewedValue` and `reviewedUnit` as shown to the clinician. A changed result returns 409.
Results are saved without standard test codes (LOINC).

## Web app

Clinicians can search patients and view the summary and record. Clinicians can also upload and verify reports and order tests. Patients can grant and withdraw consent. Needs Node.js 20.19 or 22.12 (or newer), with the services running.

```bash
cd web
npm install
npm run dev
```

Open http://localhost:5173. Demo users are created by `python3 scripts/seed-sample-data.py`,
which prints their usernames and password.
