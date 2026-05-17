-- Lexica V1: initial schema for the write-side aggregate.
-- One row per ingested text. Read-side data (full content, ES index) lives in Elasticsearch.

CREATE TABLE text (
    id           UUID         NOT NULL,
    hash         VARCHAR(64)  NOT NULL,
    size_bytes   BIGINT       NOT NULL,
    created_at   TIMESTAMP    NOT NULL,
    source_type  VARCHAR(32)  NOT NULL,
    source_name  VARCHAR(512),
    CONSTRAINT pk_text PRIMARY KEY (id)
);

CREATE INDEX idx_text_hash         ON text (hash);
CREATE INDEX idx_text_created_at   ON text (created_at);
CREATE INDEX idx_text_source_type  ON text (source_type);
