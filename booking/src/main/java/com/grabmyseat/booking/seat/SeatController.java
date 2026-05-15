package com.grabmyseat.booking.seat;

import com.grabmyseat.booking.capacity.CapacityGate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SeatController {

    public record Seat(long id, String rowLabel, int number, String status, long pricePaise) {}

    public record Event(long id, String name, String venue, OffsetDateTime startsAt,
                        long fromPaise, long seatsLeft) {}

    private final JdbcTemplate jdbc;
    private final CapacityGate capacity;

    public SeatController(JdbcTemplate jdbc, CapacityGate capacity) {
        this.jdbc = jdbc;
        this.capacity = capacity;
    }

    @GetMapping("/api/events")
    public List<Event> events() {
        return jdbc.query("""
                SELECT e.id, e.name, e.venue, e.starts_at, coalesce(min(s.price_paise), 0)
                FROM events e LEFT JOIN seats s ON s.event_id = e.id
                GROUP BY e.id ORDER BY e.id
                """, (rs, n) -> new Event(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getObject(4, OffsetDateTime.class), rs.getLong(5), capacity.remaining(rs.getLong(1))));
    }

    @GetMapping("/api/events/{id}/seats")
    public List<Seat> seats(@PathVariable long id) {
        return jdbc.query("SELECT id, row_label, number, status, price_paise FROM seats WHERE event_id = ? ORDER BY id",
                (rs, n) -> new Seat(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getLong(5)), id);
    }
}
