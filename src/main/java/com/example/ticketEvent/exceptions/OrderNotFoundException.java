package com.example.ticketEvent.exceptions;

public class OrderNotFoundException extends TicketEventException {

    public OrderNotFoundException() {
    }

    public OrderNotFoundException(String message) {
        super(message);
    }
}
