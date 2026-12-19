-- Mutations saved by scheduleOperation; the executor is an outbox task of sp-core-graphql.
CREATE TABLE IF NOT EXISTS scheduled_operation (
    id            uuid                     NOT NULL PRIMARY KEY,
    created_at    timestamp with time zone NOT NULL,
    updated_at    timestamp with time zone NOT NULL,
    version       integer                  NOT NULL,
    run_at        timestamp with time zone NOT NULL,
    document      text                     NOT NULL,
    variables     text,
    status        text                     NOT NULL,
    author_id     uuid,
    error_code    text,
    error_message text,
    finished_at   timestamp with time zone
);
