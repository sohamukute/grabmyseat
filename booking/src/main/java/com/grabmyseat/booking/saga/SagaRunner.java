package com.grabmyseat.booking.saga;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

@Component
public class SagaRunner {

    private static final Logger log = LoggerFactory.getLogger(SagaRunner.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SagaService saga;
    private final WalletClient wallet;
    private final Compensator compensator;

    public SagaRunner(JdbcTemplate jdbc, TransactionTemplate tx, SagaService saga,
                      WalletClient wallet, Compensator compensator) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.saga = saga;
        this.wallet = wallet;
        this.compensator = compensator;
    }

    // runs after the hold committed, so no transaction is open during the wallet call
    public void run(UUID bookingId) {
        SagaService.Saga s = saga.findByBooking(bookingId);
        // written before the call: if we die during it, the row says the outcome is unknown
        saga.transition(s.id(), SagaState.STARTED, SagaState.DEBIT_PENDING);

        String result;
        try {
            result = wallet.debit(s.id(), s.userId(), s.amountPaise());
        } catch (RestClientException e) {
            // same key on the retry, so the wallet takes the money at most once
            try {
                result = wallet.debit(s.id(), s.userId(), s.amountPaise());
            } catch (RestClientException again) {
                log.warn("debit for saga {} failed twice, it stays DEBIT_PENDING: {}", s.id(), again.getMessage());
                return;
            }
        }

        if ("DEBITED".equals(result)) {
            saga.transition(s.id(), SagaState.DEBIT_PENDING, SagaState.DEBITED);
            tx.executeWithoutResult(status -> {
                jdbc.update("UPDATE seats SET status = 'SOLD', held_until = NULL WHERE booking_id = ? AND status = 'HELD'",
                        bookingId);
                jdbc.update("UPDATE bookings SET status = 'CONFIRMED' WHERE id = ?", bookingId);
                saga.transition(s.id(), SagaState.DEBITED, SagaState.CONFIRMED);
            });
        } else {
            saga.transition(s.id(), SagaState.DEBIT_PENDING, SagaState.COMPENSATING);
            compensator.compensate(s.id());
        }
    }
}
