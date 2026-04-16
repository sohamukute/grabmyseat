package com.grabmyseat.booking.seat;

public class SeatTakenException extends RuntimeException {
    public SeatTakenException() {
        super("One of those seats was just taken. Pick others.");
    }
}
