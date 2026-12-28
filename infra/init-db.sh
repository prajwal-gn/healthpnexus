#!/bin/bash
set -e
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -v hp="$HAPI_DB_PASSWORD" -v kp="$KC_DB_PASSWORD" <<'SQL'
CREATE USER hapi PASSWORD :'hp';
CREATE DATABASE hapi OWNER hapi;
CREATE USER keycloak PASSWORD :'kp';
CREATE DATABASE keycloak OWNER keycloak;
SQL
