ALTER TABLE bookings ADD COLUMN request_id uuid NOT NULL;
ALTER TABLE bookings ADD CONSTRAINT bookings_user_request UNIQUE (user_id, request_id);
