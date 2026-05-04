package com.grabmyseat.booking.seat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SeatHolder {

    private final NamedParameterJdbcTemplate jdbc;

    public SeatHolder(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public UUID holdSeats(long eventId, List<Long> seatIds, long userId, UUID requestId, String permitId) {
        UUID bookingId = UUID.randomUUID();
        int held = jdbc.update("""
                UPDATE seats
                SET status = 'HELD', booking_id = :booking, held_until = now() + interval '2 minutes'
                WHERE event_id = :event AND id IN (:seats) AND status = 'AVAILABLE'
                """, Map.of("booking", bookingId, "event", eventId, "seats", seatIds));

        if (held != seatIds.size()) {
            // unchecked, so @Transactional rolls back the seats we did update
            throw new SeatTakenException();
        }
        jdbc.update("""
                INSERT INTO bookings (id, user_id, event_id, request_id, permit_id, seat_count, status)
                VALUES (:id, :user, :event, :request, :permit, :count, 'PENDING')
                """, Map.of("id", bookingId, "user", userId, "event", eventId, "request", requestId,
                "permit", permitId, "count", seatIds.size()));
        return bookingId;
    }
}
