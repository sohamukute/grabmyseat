-- seats go AVAILABLE, HELD, SOLD
ALTER TABLE seats ADD COLUMN held_until timestamptz;
