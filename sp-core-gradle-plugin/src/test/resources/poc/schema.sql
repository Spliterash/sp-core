-- Shape of the schema the sp-core pipeline produces: Hibernate DDL (quoted identifiers, text, jsonb, enum checks),
-- Envers tables in "history", db-scheduler table and the static objects Hibernate cannot declare.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS btree_gist;
CREATE SCHEMA IF NOT EXISTS history;

CREATE SEQUENCE "public"."receipt_number_seq" START WITH 1 INCREMENT BY 1;
CREATE SEQUENCE "history"."revinfo_seq" START WITH 1 INCREMENT BY 50;

CREATE TABLE "public"."account" (
    "id" uuid NOT NULL,
    "version" integer NOT NULL,
    "created_at" timestamp(6) with time zone NOT NULL,
    "updated_at" timestamp(6) with time zone NOT NULL,
    "name" text NOT NULL,
    "types" varchar(255)[] NOT NULL DEFAULT '{}',
    "tags" text[],
    "kind" text NOT NULL CHECK ("kind" IN ('DEFAULT', 'ADMIN')),
    "level" smallint NOT NULL CHECK ("level" BETWEEN 0 AND 3),
    "settings" jsonb NOT NULL DEFAULT '{}'::jsonb,
    "deleted_at" timestamp(6) with time zone,
    PRIMARY KEY ("id")
);
CREATE TABLE "public"."account_ban" (
    "id" uuid NOT NULL,
    "version" integer NOT NULL,
    "created_at" timestamp(6) with time zone NOT NULL,
    "updated_at" timestamp(6) with time zone NOT NULL,
    "account_id" uuid NOT NULL REFERENCES "public"."account" ("id"),
    "reason" text,
    PRIMARY KEY ("id")
);
CREATE TABLE "public"."room_booking" (
    "id" uuid NOT NULL,
    "version" integer NOT NULL,
    "room_id" uuid NOT NULL,
    "period" tstzrange NOT NULL,
    PRIMARY KEY ("id")
);

CREATE TABLE "history"."revinfo" (
    "rev" bigint NOT NULL,
    "occurred_at" timestamp(6) with time zone NOT NULL,
    "author_id" uuid,
    "request_id" text,
    "change_group_id" uuid NOT NULL,
    "entity_types" text[] NOT NULL,
    PRIMARY KEY ("rev")
);
CREATE TABLE "history"."account_aud" (
    "id" uuid NOT NULL,
    "rev" bigint NOT NULL REFERENCES "history"."revinfo" ("rev"),
    "revtype" smallint,
    "name" text,
    "name_mod" boolean,
    PRIMARY KEY ("rev", "id")
);
CREATE INDEX "revinfo_change_group_id_idx" ON "history"."revinfo" ("change_group_id");
CREATE INDEX "account_aud_id_rev_idx" ON "history"."account_aud" ("id", "rev");

CREATE TABLE "public"."scheduled_tasks" (
    "task_name" text NOT NULL,
    "task_instance" text NOT NULL,
    "task_data" bytea,
    "execution_time" timestamp with time zone NOT NULL,
    "picked" boolean NOT NULL,
    "picked_by" text,
    "last_success" timestamp with time zone,
    "last_failure" timestamp with time zone,
    "consecutive_failures" int,
    "last_heartbeat" timestamp with time zone,
    "version" bigint NOT NULL,
    "priority" smallint,
    PRIMARY KEY ("task_name", "task_instance")
);
CREATE INDEX "execution_time_idx" ON "public"."scheduled_tasks" ("execution_time");
CREATE INDEX "last_heartbeat_idx" ON "public"."scheduled_tasks" ("last_heartbeat");
CREATE INDEX "priority_execution_time_idx" ON "public"."scheduled_tasks" ("priority" DESC, "execution_time" ASC);

CREATE UNIQUE INDEX "account_name_live_uq" ON "public"."account" ("name") WHERE "deleted_at" IS NULL;
CREATE INDEX "account_name_trgm_idx" ON "public"."account" USING gin ("name" gin_trgm_ops);
ALTER TABLE "public"."room_booking" ADD CONSTRAINT "room_booking_no_overlap"
    EXCLUDE USING gist ("room_id" WITH =, "period" WITH &&);
