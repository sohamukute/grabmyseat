package com.grabmyseat.booking.saga;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

enum SagaState {
    STARTED, DEBIT_PENDING, DEBITED, CONFIRMED, COMPENSATING, COMPENSATED;

    private static final Map<SagaState, Set<SagaState>> NEXT = Map.of(
            STARTED,       EnumSet.of(DEBIT_PENDING, COMPENSATING),
            DEBIT_PENDING, EnumSet.of(DEBITED, COMPENSATING),
            DEBITED,       EnumSet.of(CONFIRMED, COMPENSATING),
            COMPENSATING,  EnumSet.of(COMPENSATED),
            CONFIRMED,     EnumSet.noneOf(SagaState.class),
            COMPENSATED,   EnumSet.noneOf(SagaState.class));

    boolean canMoveTo(SagaState next) { return NEXT.get(this).contains(next); }
    boolean isTerminal() { return this == CONFIRMED || this == COMPENSATED; }
}
