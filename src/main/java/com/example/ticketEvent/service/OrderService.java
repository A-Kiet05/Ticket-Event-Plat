package com.example.ticketEvent.service;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.example.ticketEvent.domain.entities.TicketOrder;

public interface OrderService {

    Page<TicketOrder> listOrdersForUser(UUID userId, Pageable pageable);

    Optional<TicketOrder> getOrderForUser(UUID userId, UUID orderId);

    TicketOrder confirmPayment(UUID userId, UUID orderId, String idempotencyKey, boolean simulateSuccess);

    TicketOrder cancelPendingOrder(UUID userId, UUID orderId);

    boolean expireOrderIfStillPending(UUID orderId);
}
