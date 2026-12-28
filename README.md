# HealthPNexus

A healthcare platform built as independent services that share one login, one patient record and one consent model. Clinical data is stored as FHIR R4.

> **Early development. Use made-up data only.** This project is not ready for real patients and has not had a security or legal review.

## Status

| Module | State |
|---|---|
| Access Management | Roles, patient consent, decision log |
| EMR | Patient registration, encounters, consent-checked record view |
| File Storage | Upload, consent-checked download, document versions |
| Draft Facts | Lab results from typed PDFs, saved as drafts (no AI yet) |
| Verification | Planned |
| Orders | Planned |
| Patient Graph | Planned |
| Digital Twin | Planned |

A gateway, a shared audit service and an event system are not built yet.

## Stack

Java 21, Spring Boot 4.1, HAPI FHIR 9, PostgreSQL 18, Keycloak 26, SeaweedFS (S3 interface), Docker Compose.

## Layout

```
services/   one folder per module
infra/      Docker Compose, database setup, Keycloak realm
platform/   shared components (planned)
contracts/  API and event definitions (planned)
web/        frontend (planned)
docs/       documentation (planned)
```

## Ports

| Component | Port |
|---|---|
| HAPI FHIR server | 8080 |
| Keycloak | 8081 |
| Access service | 8090 |
| EMR service | 8091 |
| File Storage service | 8092 |
| Draft Facts service | 8093 |
| SeaweedFS (S3) | 8333 |
| PostgreSQL | 5433 |

## Run it locally

You need Java 21, Maven, Docker with Compose, and OpenSSL.

### 1. Create local secrets

Do this once, from the repository root. `infra/.env` is ignored by Git. Never commit it.

```bash
cat > infra/.env <<EOF
POSTGRES_PASSWORD=$(openssl rand -hex 16)
HAPI_DB_PASSWORD=$(openssl rand -hex 16)
KC_DB_PASSWORD=$(openssl rand -hex 16)
KC_ADMIN_PASSWORD=$(openssl rand -hex 16)
ACCESS_DB_PASSWORD=$(openssl rand -hex 16)
S3_ACCESS_KEY=$(openssl rand -hex 12)
S3_SECRET_KEY=$(openssl rand -hex 24)
EOF
```

Skip this if the file already exists. The database and Keycloak passwords are applied only when their data is first created.

### 2. Start the infrastructure

```bash
cd infra
docker compose up -d
```

The first start can take a few minutes. Keycloak is at http://localhost:8081 (user `admin`, password in `infra/.env`).

### 3. Start the services

Run each in its own terminal, from the repository root:

```bash
cd services/access && mvn spring-boot:run
cd services/emr && mvn spring-boot:run
cd services/file-storage && mvn spring-boot:run
```

### 4. Run the tests

```bash
cd services/access && mvn test
```

Repeat for `services/emr` and `services/file-storage`.

## Roles

`admin`, `clinician`, `lab-technician` and `patient`, defined in the `healthpnexus` Keycloak realm. `lab-technician` has no features yet.

## API

Every request needs a Keycloak access token: `Authorization: Bearer <token>`.

| Service | Method and path | Who |
|---|---|---|
| Access | `GET /api/me` | any signed-in user |
| Access | `POST /api/consents`, `GET /api/consents` | patient |
| Access | `POST /api/consents/{id}/withdraw` | patient |
| Access | `POST /api/access/check` | clinician |
| EMR | `POST /api/patients` | clinician, admin |
| EMR | `POST /api/patients/{id}/login-link` | admin |
| EMR | `POST /api/patients/{id}/encounters` | clinician |
| EMR | `GET /api/patients/{id}/record` | clinician, with consent |
| Files | `POST /api/patients/{id}/documents` | clinician |
| Files | `GET /api/patients/{id}/documents` | clinician, with consent |
| Files | `GET /api/patients/{id}/documents/{docId}/content` | clinician, with consent |
| Files | `POST /api/patients/{id}/documents/{docId}/versions` | clinician |

## Consent rules

- No consent means no access.
- Only the patient can grant or withdraw it, and withdrawal applies to the next request.
- Reading a record or document needs consent with purpose `TREATMENT` and scope `EVERYTHING`.
- Records of patients under 18 cannot be read, because guardian consent is not built.

## Known limitations

- The FHIR server has no authentication, so anyone on the machine can bypass consent.
- Keycloak runs in development mode and traffic is not encrypted.
- Uploaded files are type-checked but not scanned for malware.
- There is no emergency access.
- Consent is not required to register patients, record encounters or upload documents.
- ABHA numbers are stored but not verified with ABDM.
- Audit records are partial: some decisions appear only in service logs.

## Draft Facts service

Python. From `services/draft-facts`:

```bash
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
.venv/bin/python -m pytest
.venv/bin/uvicorn app.main:build --factory --port 8093
```

Add `DRAFTS_DB_PASSWORD` to `infra/.env` before the database is first created.
