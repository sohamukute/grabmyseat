-- which permit made the booking, so a failed booking can hand it back
ALTER TABLE bookings ADD COLUMN permit_id varchar(64) NOT NULL;
