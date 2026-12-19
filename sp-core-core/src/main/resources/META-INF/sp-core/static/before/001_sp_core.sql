-- sp-core: extensions used by the toolkit (trigram search, EXCLUDE constraints) and the audit schema.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS btree_gist;
CREATE SCHEMA IF NOT EXISTS history;
