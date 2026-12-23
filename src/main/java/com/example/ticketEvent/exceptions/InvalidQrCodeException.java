package com.example.ticketEvent.exceptions;

public class InvalidQrCodeException extends TicketEventException {

    public InvalidQrCodeException() {
    }

    public InvalidQrCodeException(String message) {
        super(message);
    }
}
