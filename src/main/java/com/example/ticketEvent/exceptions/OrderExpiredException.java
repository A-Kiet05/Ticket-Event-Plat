package com.example.ticketEvent.exceptions;

public class OrderExpiredException extends TicketEventException {

    public OrderExpiredException() {
    }

    public OrderExpiredException(String message) {
        super(message);
    }
}
