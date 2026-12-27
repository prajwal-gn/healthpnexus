# HealthPNexus - Architecture Overview

## Architecture Principles

- Modular service architecture
- FHIR interoperability
- Secure patient data management
- Role-based and attribute-based access control
- Clinical data provenance
- Auditability
- Independent service development

## Core Services

| Service | Responsibility |
|---|---|
| EMR | Electronic medical records |
| Access | Authentication and authorization |
| File Storage | Medical document management |
| Draft Facts | Clinical fact extraction |
| Verification | Clinical information review |
| Patient Graph | Patient health relationships |
| Digital Twin | Longitudinal health representation |
| Orders | Clinical order management |

## Interoperability

HAPI FHIR will provide the initial FHIR R4 interoperability foundation.

## Data Management

PostgreSQL will manage structured application data.
Object storage will manage medical documents.
Neo4j may be used for advanced patient relationship queries.

## Security

All services must enforce authentication, authorization,
audit logging and patient data protection.
