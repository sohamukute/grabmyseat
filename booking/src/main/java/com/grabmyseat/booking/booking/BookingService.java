package com.grabmyseat.booking.booking;

import com.grabmyseat.booking.seat.SeatTakenException;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingService {

    public record BookingRequest(long eventId, List<Long> seatIds) {}

    public record BookingView(UUID id, String status, int seatCount, List<Long> seatIds) {}

    private final JdbcTemplate jdbc;

    public BookingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public UUID book(long userId, BookingRequest request) {
        List<Long> seatIds = request.seatIds();
        if (seatIds == null || seatIds.isEmpty() || seatIds.size() > 4) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Pick between 1 and 4 seats.");
        }
        if (new HashSet<>(seatIds).size() != seatIds.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Each seat can be picked only once.");
        }

        UUID bookingId = UUID.randomUUID();
        for (long seatId : seatIds) {
            String status = jdbc.queryForObject("SELECT status FROM seats WHERE id = ? AND event_id = ?",
                    String.class, seatId, request.eventId());
            if (!"AVAILABLE".equals(status)) {
                throw new SeatTakenException();
            }
            // the race lives between the check above and this line
            jdbc.update("UPDATE seats SET status = 'SOLD', booking_id = ? WHERE id = ?", bookingId, seatId);
        }
        jdbc.update("INSERT INTO bookings (id, user_id, event_id, seat_count, status) VALUES (?, ?, ?, ?, 'CONFIRMED')",
                bookingId, userId, request.eventId(), seatIds.size());
        return bookingId;
    }

    public BookingView find(UUID id, long userId) {
        List<BookingView> rows = jdbc.query("SELECT status, seat_count FROM bookings WHERE id = ? AND user_id = ?",
                (rs, n) -> new BookingView(id, rs.getString(1), rs.getInt(2), null), id, userId);
        if (rows.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Booking not found.");
        }
        List<Long> seatIds = jdbc.queryForList("SELECT id FROM seats WHERE booking_id = ? ORDER BY id", Long.class, id);
        return new BookingView(id, rows.get(0).status(), rows.get(0).seatCount(), seatIds);
    }
}
