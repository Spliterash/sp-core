-- Texts of the DB storage of persisted queries (sp-core-persisted-queries).
CREATE TABLE IF NOT EXISTS persisted_query (
    id         uuid                     NOT NULL PRIMARY KEY,
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    version    integer                  NOT NULL,
    hash       char(64)                 NOT NULL UNIQUE,
    query      text                     NOT NULL
);
