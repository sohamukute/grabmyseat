CREATE TABLE bookings (
  id         uuid PRIMARY KEY,
  user_id    bigint      NOT NULL,
  event_id   bigint      NOT NULL,
  seat_count int         NOT NULL,
  status     varchar(12) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE seats ADD COLUMN booking_id uuid;
