package com.grabmyseat.booking.saga;

import com.grabmyseat.booking.capacity.CapacityGate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class Compensator {

    record Target(UUID bookingId, long userId, long amountPaise, SagaState state, int version,
                  long eventId, String requestId, String permitId) {}

    private final JdbcTemplate jdbc;
    private final WalletClient wallet;
    private final CapacityGate capacity;
    private final SagaService saga;

    public Compensator(JdbcTemplate jdbc, WalletClient wallet, CapacityGate capacity, SagaService saga) {
        this.jdbc = jdbc;
        this.wallet = wallet;
        this.capacity = capacity;
        this.saga = saga;
    }

    // every step is safe to repeat, so the dispatcher and the sweeper can both run it
    public void compensate(UUID sagaId) {
        Target t = jdbc.queryForObject("""
                SELECT s.booking_id, s.user_id, s.amount_paise, s.state, s.version,
                       b.event_id, b.request_id, b.permit_id
                FROM saga_instance s JOIN bookings b ON b.id = s.booking_id
                WHERE s.id = ?
                """, (rs, i) -> new Target(
                        rs.getObject("booking_id", UUID.class),
                        rs.getLong("user_id"),
                        rs.getLong("amount_paise"),
                        SagaState.valueOf(rs.getString("state")),
                        rs.getInt("version"),
                        rs.getLong("event_id"),
                        rs.getString("request_id"),
                        rs.getString("permit_id")), sagaId);
        if (t.state() != SagaState.COMPENSATING) return;

        wallet.refund(sagaId, t.userId(), t.amountPaise());
        jdbc.update("""
                UPDATE seats SET status = 'AVAILABLE', booking_id = NULL, held_until = NULL
                WHERE booking_id = ? AND status = 'HELD'
                """, t.bookingId());
        jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", t.bookingId());
        capacity.release(t.eventId(), t.requestId(), t.permitId());
        saga.transition(sagaId, SagaState.COMPENSATING, SagaState.COMPENSATED, t.version(),
                "SAGA_COMPENSATED", "{\"bookingId\":\"" + t.bookingId() + "\"}");
    }
}
