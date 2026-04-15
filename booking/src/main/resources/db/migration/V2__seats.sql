CREATE TABLE seats (
  id        bigint PRIMARY KEY,
  event_id  bigint      NOT NULL REFERENCES events (id),
  row_label text        NOT NULL,
  number    int         NOT NULL,
  status    varchar(10) NOT NULL DEFAULT 'AVAILABLE'
);
CREATE INDEX seats_event_status ON seats (event_id, status);

INSERT INTO events VALUES (1, 'Flash Sale Night');
INSERT INTO seats (id, event_id, row_label, number)
SELECT g, 1, chr(65 + (g - 1) / 10), (g - 1) % 10 + 1 FROM generate_series(1, 60) g;
