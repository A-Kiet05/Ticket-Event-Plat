package com.example.ticketEvent.service;

import com.example.ticketEvent.domain.entities.TicketOrder;

public interface PaymentGateway {

    PaymentResult charge(TicketOrder order, boolean simulateSuccess, String idempotencyKey);

    record PaymentResult(boolean success, String paymentReference, String failureReason) {
    }
}
