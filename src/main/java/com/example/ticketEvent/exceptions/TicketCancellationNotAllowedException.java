package com.example.ticketEvent.exceptions;

public class TicketCancellationNotAllowedException extends TicketEventException {

    public TicketCancellationNotAllowedException() {
    }

    public TicketCancellationNotAllowedException(String message) {
        super(message);
    }
}
