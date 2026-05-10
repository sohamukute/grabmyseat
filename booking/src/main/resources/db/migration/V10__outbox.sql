-- append only: INSERT, never UPDATE or DELETE
CREATE TABLE saga_outbox (
  id         bigserial PRIMARY KEY,
  saga_id    uuid        NOT NULL REFERENCES saga_instance (id),
  event_type varchar(32) NOT NULL,
  payload    jsonb       NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- how far the dispatcher has read, like a consumer offset
CREATE TABLE outbox_cursor (
  name    varchar(32) PRIMARY KEY,
  last_id bigint      NOT NULL
);
INSERT INTO outbox_cursor VALUES ('dispatcher', 0);
