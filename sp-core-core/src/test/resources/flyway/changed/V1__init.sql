-- edited after the first run
CREATE SEQUENCE history.revinfo_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE history.revinfo (
    rev bigint NOT NULL PRIMARY KEY,
    occurred_at timestamp(6) with time zone NOT NULL,
    author_id uuid,
    request_id text,
    change_group_id uuid NOT NULL,
    entity_types text[] NOT NULL
);
CREATE TABLE gadget (
    id uuid NOT NULL PRIMARY KEY,
    version integer NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    name text NOT NULL,
    price integer NOT NULL
);
