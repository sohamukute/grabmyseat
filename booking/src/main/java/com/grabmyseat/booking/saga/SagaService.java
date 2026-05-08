package com.grabmyseat.booking.saga;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SagaService {

    record Saga(UUID id, UUID bookingId, long userId, long amountPaise, SagaState state) {}

    private final JdbcTemplate jdbc;

    public SagaService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // joins the caller's transaction, so the hold and the saga commit together
    @Transactional
    public void start(UUID bookingId, long userId, long amountPaise) {
        jdbc.update("""
                INSERT INTO saga_instance (id, booking_id, user_id, amount_paise, state)
                VALUES (?, ?, ?, ?, 'STARTED')
                """, UUID.randomUUID(), bookingId, userId, amountPaise);
    }

    @Transactional
    public void transition(UUID sagaId, SagaState from, SagaState to) {
        if (!from.canMoveTo(to)) throw new IllegalStateException(from + " cannot move to " + to);
        jdbc.update("UPDATE saga_instance SET state = ?, updated_at = now() WHERE id = ?", to.name(), sagaId);
    }

    Saga findByBooking(UUID bookingId) {
        return jdbc.queryForObject("""
                SELECT id, booking_id, user_id, amount_paise, state
                FROM saga_instance WHERE booking_id = ?
                """, (rs, i) -> new Saga(
                        rs.getObject("id", UUID.class),
                        rs.getObject("booking_id", UUID.class),
                        rs.getLong("user_id"),
                        rs.getLong("amount_paise"),
                        SagaState.valueOf(rs.getString("state"))), bookingId);
    }
}
