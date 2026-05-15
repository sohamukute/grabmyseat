-- what a buyer needs before joining the queue: where, when, how much
ALTER TABLE events ADD COLUMN venue text NOT NULL DEFAULT '';
ALTER TABLE events ADD COLUMN starts_at timestamptz NOT NULL DEFAULT now();
UPDATE events SET name = 'Midnight Brass Live', venue = 'Blue Frog Arena, Mumbai',
  starts_at = '2026-12-31 21:00:00+05:30' WHERE id = 1;

-- price per seat, front rows cost more
ALTER TABLE seats ADD COLUMN price_paise bigint NOT NULL DEFAULT 59900;
UPDATE seats SET price_paise = 149900 WHERE event_id = 1 AND row_label IN ('A', 'B');
UPDATE seats SET price_paise = 99900  WHERE event_id = 1 AND row_label IN ('C', 'D');
