package com.example.ticketEvent.exceptions;

public class TicketPurchaseNotAllowedException extends TicketEventException {

    public TicketPurchaseNotAllowedException() {
        super();
    }

    public TicketPurchaseNotAllowedException(String message) {
        super(message);
    }

    public TicketPurchaseNotAllowedException(String message, Throwable cause) {
        super(message, cause);
    }
}
