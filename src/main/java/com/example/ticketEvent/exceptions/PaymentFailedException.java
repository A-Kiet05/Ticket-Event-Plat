package com.example.ticketEvent.exceptions;

public class PaymentFailedException extends TicketEventException {

    public PaymentFailedException() {
    }

    public PaymentFailedException(String message) {
        super(message);
    }
}
