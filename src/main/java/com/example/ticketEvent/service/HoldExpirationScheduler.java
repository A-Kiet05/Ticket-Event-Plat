package com.example.ticketEvent.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.repositories.TicketOrderRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class HoldExpirationScheduler {

    private static final int BATCH_SIZE = 100;

    private final TicketOrderRepository ticketOrderRepository;
    private final OrderService orderService;

    // Periodically releases overdue PENDING orders in bounded batches; each order expires in its own short row-locked transaction
    @Scheduled(fixedDelayString = "${app.ticket.hold-expiration-fixed-delay-ms:60000}")
    public int expireOverdueOrders() {
        List<UUID> expiredOrderIds = ticketOrderRepository.findExpiredOrderIds(
                OrderStatus.PENDING,
                LocalDateTime.now(),
                PageRequest.of(0, BATCH_SIZE));

        int expiredCount = 0;
        for (UUID orderId : expiredOrderIds) {
            if (orderService.expireOrderIfStillPending(orderId)) {
                expiredCount++;
            }
        }

        if (expiredCount > 0) {
            log.info("Expired {} overdue held ticket order(s)", expiredCount);
        }
        return expiredCount;
    }
}
