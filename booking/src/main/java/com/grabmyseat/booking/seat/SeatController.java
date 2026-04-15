package com.grabmyseat.booking.seat;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SeatController {

    public record Seat(long id, String rowLabel, int number, String status) {}

    public record Event(long id, String name, long seatsLeft) {}

    private final JdbcTemplate jdbc;

    public SeatController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/events")
    public List<Event> events() {
        return jdbc.query("""
                SELECT e.id, e.name, count(s.id) FILTER (WHERE s.status = 'AVAILABLE')
                FROM events e LEFT JOIN seats s ON s.event_id = e.id
                GROUP BY e.id, e.name ORDER BY e.id
                """, (rs, n) -> new Event(rs.getLong(1), rs.getString(2), rs.getLong(3)));
    }

    @GetMapping("/api/events/{id}/seats")
    public List<Seat> seats(@PathVariable long id) {
        return jdbc.query("SELECT id, row_label, number, status FROM seats WHERE event_id = ? ORDER BY id",
                (rs, n) -> new Seat(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getString(4)), id);
    }
}
