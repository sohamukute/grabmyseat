-- run after a Gatling run against event 1

-- 1. every live booking owns exactly its seats, must return 0 rows
SELECT b.id, b.seat_count, count(s.id) AS owned
FROM bookings b LEFT JOIN seats s ON s.booking_id = b.id
WHERE b.event_id = 1 AND b.status IN ('PENDING', 'CONFIRMED')
GROUP BY b.id, b.seat_count
HAVING count(s.id) <> b.seat_count;

-- 2. seats taken never exceed seats that exist
SELECT count(*) FILTER (WHERE status <> 'AVAILABLE') AS taken, count(*) AS total
FROM seats WHERE event_id = 1;

-- 3. must equal the number of 202 responses in the Gatling report
SELECT count(*) FROM bookings WHERE event_id = 1;
