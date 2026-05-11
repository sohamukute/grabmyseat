package com.grabmyseat.booking.saga;

import java.util.UUID;

public class SagaMovedOnException extends RuntimeException {
    public SagaMovedOnException(UUID sagaId) {
        super("saga " + sagaId + " already moved on");
    }
}
