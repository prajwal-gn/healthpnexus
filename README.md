# HealthPNexus

<<<<<<< HEAD
An open-source, modular healthcare platform built around
FHIR interoperability and modern healthcare workflows.

## Vision

To provide a unified healthcare platform connecting clinical
records, patient information, medical documents, verification,
patient intelligence and clinical orders.

## Core Modules

1. EMR Management
2. Access Management
3. Medical File Storage
4. Draft Clinical Facts
5. Clinical Verification
6. Patient Graph
7. Patient Digital Twin
8. Clinical Orders

## Technology Stack

- Backend: Java and Spring Boot
- FHIR: HAPI FHIR
- Frontend: React and TypeScript
- Database: PostgreSQL
- Graph Database: Neo4j (planned)
- Object Storage: MinIO (planned)
- Deployment: Docker

## Repository Structure

- frontend/ - Web applications
- services/ - Independent backend services
- interoperability/ - FHIR integration
- shared/ - Shared libraries
- infrastructure/ - Deployment configuration
- documentation/ - Architecture and technical documentation
- tests/ - Automated testing

## Development Status

Currently in the foundation and repository setup phase.

## License

To be decided before public release.
=======
A modular healthcare platform: eight services that share one login, one patient record and one consent model, with a web app for clinicians, nurses and patients. Clinical data is stored as **FHIR R4**.

> **Early development. Use made-up data only.** This project is not ready for real patients and has not had a security or legal review.

## Screenshots

All data shown is made up.

**Patient summary** (clinician)

![Patient summary with allergies, latest vitals, verified results and open orders](docs/screenshots/clinician-summary.png)

**Report review**: extracted lab results stay drafts until a clinician checks them

![Uploaded blood report with two results waiting for review](docs/screenshots/report-review.png)

**Patient consent**: the patient decides who can open their record

![Patient screen listing who has access, with a form to give consent](docs/screenshots/patient-consent.png)

## The eight modules

| Module | Port | What it does |
|---|---|---|
| Access Management | 8090 | Roles, patient consent, clinics, care tasks, audit log |
| EMR | 8091 | Patient registration, visits, intake, assessments and addenda, record view |
| File Storage | 8092 | Report upload, download and document versions |
| Draft Facts | 8093 | Rule-based extraction of lab results from typed PDFs, saved as drafts |
| Verification | 8094 | Clinician review; approved results are saved to FHIR with provenance |
| Orders | 8095 | Lab test requests: create, sign, complete, cancel |
| Patient Graph | 8096 | How a patient's visits, notes, orders and results connect (read-only) |
| Digital Twin | 8097 | Summary of the recorded current state (read-only, no predictions or advice) |

## How it fits together

- The **web app** (React) signs users in with Keycloak and calls the services.
- The **services** are Java 21 / Spring Boot, except Draft Facts, which is Python (FastAPI).
- **HAPI FHIR** holds clinical data. It is reached through a small nginx gateway that requires a key.
- **PostgreSQL** holds service data and **SeaweedFS** holds uploaded files.

| Component | Address |
|---|---|
| Web app | http://localhost:5173 |
| Keycloak | http://localhost:8081 |
| FHIR gateway | http://localhost:8082/fhir |
| PostgreSQL | localhost:5433 |
| SeaweedFS S3 | http://localhost:8333 |

## Run it locally

The scripts are written for Linux.

**You need:** Java 21, Maven, Docker with Docker Compose, Python 3 with `venv`, Node.js 20.19+ or 22.12+, and OpenSSL.

All commands start from the repository root.

### 1. Create local secrets (once)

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

If `infra/.env` already exists, do not overwrite it: database passwords are set when the database is first created. Never commit this file.

### 2. Set up Draft Facts (once)

```bash
(cd services/draft-facts && python3 -m venv .venv && .venv/bin/pip install -r requirements.txt)
```

### 3. Start everything

```bash
bash scripts/start-all.sh
```

This starts the containers and all eight services. The first run takes a few minutes. Keep the terminal open; `Ctrl+C` stops the services. Logs are in `/tmp/healthpnexus-logs`.

### 4. Create sample users and patients

In a second terminal:

```bash
python3 scripts/seed-sample-data.py
```

It checks the main flows through the real APIs, then prints the usernames, password and patient mobile numbers to use. Each run adds three new patients and sets a new password for the sample users. It also creates a `dev-cli` Keycloak client that allows password sign-in, for local testing only.

### 5. Open the web app

```bash
cd web
npm install
npm run dev
```

Open http://localhost:5173.

| Signed in as | Can do |
|---|---|
| Clinician | Find patients, view summary and record, record visits and notes, upload and verify reports, order and sign tests |
| Nurse | Find patients, view the record, record visits and intake, upload reports, draft test requests |
| Patient | Give and withdraw consent |

Admin tasks (clinics, staff, assignments, audit log) have no screens yet; use the API.

## Tests

GitHub Actions runs the unit tests of all eight services and builds the web app on every push and pull request.

To run them yourself:

```bash
(cd services/access && mvn test)              # same for the other Java services
(cd services/draft-facts && .venv/bin/python -m pytest)
(cd web && npm ci && npm run build)
```

With the services running, `scripts/try-orders.sh`, `try-graph.sh`, `try-twin.sh` and `check-fhir-gateway.sh` check the live system. Run them with `bash`.

## Consent rules

A clinician or nurse can open a patient's record only when the patient has an active consent with purpose `TREATMENT` and scope `EVERYTHING`, given in one of two ways:

| Consent given to | Who it covers |
|---|---|
| A clinician | That person, if they and the patient belong to the same clinic |
| A clinic | Clinicians and nurses of that clinic who are assigned to the patient |

- Only the patient can grant or withdraw consent. Withdrawal applies to the next request.
- The patient needs a login linked to their record (an admin links it).
- Records of patients under 18 cannot be read, because guardian consent is not implemented.
- A patient you may not see returns `404`. An action your role does not allow returns `403`.

## Roles

`admin`, `clinician`, `nurse`, `patient` and `lab-technician` (no features yet), in the Keycloak realm `healthpnexus`.

## API overview

Requests need a Keycloak access token: `Authorization: Bearer <token>`.

In the table, `…` means `/api/patients/{id}`. "With consent" means the consent rules above.

| Service | Method and path | Access |
|---|---|---|
| Access | `GET /api/me` | Signed-in user |
| Access | `POST`, `GET /api/consents` | Patient |
| Access | `POST /api/consents/{id}/withdraw` | Patient |
| Access | `POST /api/access/check` | Clinician, nurse |
| Access | `GET /api/clinicians` | Patient, admin |
| Access | `GET /api/clinics` | Patient |
| Access | `GET /api/clinics/mine` | Clinician, nurse |
| Access | `PUT /api/admin/clinicians/{userId}` | Admin |
| Access | `POST /api/admin/clinics` | Admin |
| Access | `PUT`, `DELETE /api/admin/clinics/{clinicId}/staff/{userId}` | Admin |
| Access | `PUT /api/admin/clinics/{clinicId}/patients/{patientId}` | Admin |
| Access | `PUT`, `DELETE /api/admin/clinics/{clinicId}/patients/{patientId}/assignments/{userId}` | Admin |
| Access | `GET /api/admin/audit` | Admin |
| Access | `POST`, `GET /api/tasks` | Clinician, nurse |
| Access | `POST /api/tasks/{id}/done` | Assignee |
| EMR | `POST /api/patients`, `POST /api/patients/search` | Clinician, nurse, admin |
| EMR | `POST …/login-link` | Admin |
| EMR | `POST …/encounters` | Clinician, nurse |
| EMR | `GET …/record` | Clinician, nurse, with consent |
| EMR | `POST …/encounters/{encounterId}/intake` | Clinician, nurse, with consent |
| EMR | `GET …/encounters/{encounterId}/notes` | Clinician, nurse, with consent |
| EMR | `POST …/encounters/{encounterId}/assessments` | Clinician, with consent |
| EMR | `POST …/assessments/{assessmentId}/addenda` | Clinician, with consent |
| Files | `POST …/documents`, `POST …/documents/{docId}/versions` | Clinician, nurse |
| Files | `GET …/documents`, `GET …/documents/{docId}/content` | Clinician, nurse, with consent |
| Draft Facts | `POST …/documents/{docId}/drafts`, `GET …/drafts` | Clinician |
| Draft Facts | `POST …/drafts/{draftId}/status` | Clinician |
| Verification | `GET …/verification-cases`, `…/{caseId}`, `…/{caseId}/history` | Clinician, with consent |
| Verification | `POST …/verification-cases/{caseId}/correct`, `approve`, `reject` | Clinician, with consent |
| Orders | `POST`, `GET …/orders` | Clinician, nurse, with consent |
| Orders | `POST …/orders/{orderId}/sign`, `status` | Clinician, with consent |
| Patient Graph | `GET …/graph` | Clinician, nurse, with consent |
| Digital Twin | `GET …/twin` | Clinician, nurse, with consent |

**Approving a result** needs `patientMatches: true`, `collectedOn` (the date the sample was taken), and `reviewedValue` and `reviewedUnit` as shown to the clinician. A result that changed in the meantime returns `409`.

**API version 1:** every service serves its routes under `/api/v1`, and the web app uses these. There, invalid input returns `422`. Errors look like `{"error": {"code", "message", "requestId"}}` and responses carry `X-Request-Id`. The older `/api` paths still work.

**Retries:** send an `Idempotency-Key` header (8 to 64 letters, digits or hyphens) when creating a patient, visit, assessment, addendum, test request, upload, consent or task. Repeating it returns the first result; reusing it with different content returns `422`. It is required on `/api/v1` and optional on the older `/api` paths.

## Project structure

```text
healthpnexus/
├── services/       the eight services
├── web/            React web app
├── infra/          Docker Compose, FHIR gateway, Keycloak realm
├── scripts/        start, sample data and live checks
├── sample-data/    example API responses (made up)
├── docs/           screenshots
└── .github/        automated tests
```

## Known limitations

- The FHIR gateway uses one shared key. It does not identify a user or apply consent: anyone who has the key, or who can control Docker on the machine, can read every record.
- Keycloak runs in development mode and traffic is not encrypted.
- Uploaded files are type-checked but not scanned for malware.
- Emergency access is not implemented.
- Consent is not required to register patients, record visits or upload documents.
- Verified results are saved without standard test codes (LOINC).
- ABHA numbers are stored but not verified with ABDM.
- The audit log does not yet cover every action; some appear only in service logs.
- There is no shared API gateway or event system.

**Do not use real patient information in this development environment.**
>>>>>>> 2d77db6e48b2f637a3dc2472e65c99e1cdf9f3c0
