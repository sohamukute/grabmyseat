package com.grabmyseat.booking.seat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.grabmyseat.booking.booking.ApiException;
import com.grabmyseat.booking.booking.WalletClient;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class SeatHolder {

    private final NamedParameterJdbcTemplate jdbc;
    private final WalletClient wallet;

    public SeatHolder(NamedParameterJdbcTemplate jdbc, WalletClient wallet) {
        this.jdbc = jdbc;
        this.wallet = wallet;
    }

    @Transactional
    public UUID holdSeats(long eventId, List<Long> seatIds, long userId, UUID requestId,
                          String permitId, long amountPaise) {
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
                INSERT INTO bookings (id, user_id, event_id, request_id, permit_id, seat_count, amount_paise, status)
                VALUES (:id, :user, :event, :request, :permit, :count, :amount, 'PENDING')
                """, Map.of("id", bookingId, "user", userId, "event", eventId, "request", requestId,
                "permit", permitId, "count", seatIds.size(), "amount", amountPaise));

        if (!"DEBITED".equals(wallet.debit(userId, amountPaise))) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "Not enough money in your wallet.");
        }
        jdbc.update("UPDATE seats SET status = 'SOLD', held_until = NULL WHERE booking_id = :booking",
                Map.of("booking", bookingId));
        jdbc.update("UPDATE bookings SET status = 'CONFIRMED' WHERE id = :booking", Map.of("booking", bookingId));
        return bookingId;
    }
}
