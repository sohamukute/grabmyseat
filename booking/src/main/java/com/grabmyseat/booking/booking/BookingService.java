package com.grabmyseat.booking.booking;

import com.grabmyseat.booking.seat.SeatHolder;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class BookingService {

    public record BookingRequest(long eventId, List<Long> seatIds) {}

    public record BookingView(UUID id, String status, int seatCount, List<Long> seatIds) {}

    private final SeatHolder seatHolder;
    private final JdbcTemplate jdbc;

    public BookingService(SeatHolder seatHolder, JdbcTemplate jdbc) {
        this.seatHolder = seatHolder;
        this.jdbc = jdbc;
    }

    public UUID book(long userId, BookingRequest request) {
        List<Long> seatIds = request.seatIds();
        if (seatIds == null || seatIds.isEmpty() || seatIds.size() > 4) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Pick between 1 and 4 seats.");
        }
        if (new HashSet<>(seatIds).size() != seatIds.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Each seat can be picked only once.");
        }

        return seatHolder.holdSeats(request.eventId(), seatIds, userId);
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
