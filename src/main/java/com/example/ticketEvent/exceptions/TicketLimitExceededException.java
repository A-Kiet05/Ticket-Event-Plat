package com.example.ticketEvent.exceptions;

public class TicketLimitExceededException extends TicketEventException {

    public TicketLimitExceededException() {
        super();
    }

    public TicketLimitExceededException(String message) {
        super(message);
    }

    public TicketLimitExceededException(String message, Throwable cause) {
        super(message, cause);
    }
}
