-- Работа 1: version с backfill, затем NOT NULL DEFAULT 0; id как UUID.

UPDATE repair_request SET version = 0 WHERE version IS NULL;

ALTER TABLE repair_request ALTER COLUMN version SET DEFAULT 0;
ALTER TABLE repair_request ALTER COLUMN version SET NOT NULL;

ALTER TABLE repair_history DROP CONSTRAINT IF EXISTS fk_history_request;

ALTER TABLE repair_request ALTER COLUMN id TYPE UUID USING CAST(id AS UUID);
ALTER TABLE repair_history ALTER COLUMN request_id TYPE UUID USING CAST(request_id AS UUID);
ALTER TABLE repair_idempotency ALTER COLUMN request_id TYPE UUID USING CAST(request_id AS UUID);
ALTER TABLE open_equipment ALTER COLUMN request_id TYPE UUID USING CAST(request_id AS UUID);

ALTER TABLE repair_history
    ADD CONSTRAINT fk_history_request FOREIGN KEY (request_id) REFERENCES repair_request (id);