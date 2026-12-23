package com.example.ticketEvent.service.imple;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.service.PaymentGateway;

@Service
public class MockPaymentGateway implements PaymentGateway {

    @Override
    public PaymentResult charge(TicketOrder order, boolean simulateSuccess, String idempotencyKey) {
        if (!simulateSuccess) {
            return new PaymentResult(false, null, "Simulated payment declined by mock gateway");
        }
        String reference = "MOCK-PAY-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        return new PaymentResult(true, reference, null);
    }
}
