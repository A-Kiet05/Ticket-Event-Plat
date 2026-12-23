package com.example.ticketEvent.exceptions;

public class OrderStateConflictException extends TicketEventException {

    public OrderStateConflictException() {
    }

    public OrderStateConflictException(String message) {
        super(message);
    }
}
