#!/bin/bash
set -e
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -v hp="$HAPI_DB_PASSWORD" -v kp="$KC_DB_PASSWORD" <<'SQL'
CREATE USER hapi PASSWORD :'hp';
CREATE DATABASE hapi OWNER hapi;
CREATE USER keycloak PASSWORD :'kp';
CREATE DATABASE keycloak OWNER keycloak;
SQL
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -v ap="$ACCESS_DB_PASSWORD" <<'SQL'
CREATE USER access_svc PASSWORD :'ap';
CREATE DATABASE access_db OWNER access_svc;
SQL
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -v dp="$DRAFTS_DB_PASSWORD" <<'SQL'
CREATE USER drafts_svc PASSWORD :'dp';
CREATE DATABASE drafts_db OWNER drafts_svc;
SQL
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -v vp="$VERIFICATION_DB_PASSWORD" <<'SQL'
CREATE USER verification_svc PASSWORD :'vp';
CREATE DATABASE verification_db OWNER verification_svc;
SQL
