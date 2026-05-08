CREATE TABLE saga_instance (
  id           uuid PRIMARY KEY,
  booking_id   uuid        NOT NULL UNIQUE REFERENCES bookings (id),
  user_id      bigint      NOT NULL,
  amount_paise bigint      NOT NULL,
  state        varchar(16) NOT NULL,
  updated_at   timestamptz NOT NULL DEFAULT now()
);
