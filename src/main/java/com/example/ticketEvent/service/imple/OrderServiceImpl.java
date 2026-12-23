package com.example.ticketEvent.service.imple;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.exceptions.OrderExpiredException;
import com.example.ticketEvent.exceptions.OrderNotFoundException;
import com.example.ticketEvent.exceptions.OrderStateConflictException;
import com.example.ticketEvent.exceptions.PaymentFailedException;
import com.example.ticketEvent.repositories.TicketOrderRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.service.OrderService;
import com.example.ticketEvent.service.PaymentGateway;
import com.example.ticketEvent.service.QrCodeService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;

    private final TicketOrderRepository ticketOrderRepository;
    private final TicketRepository ticketRepository;
    private final PaymentGateway paymentGateway;
    private final QrCodeService qrCodeService;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Page<TicketOrder> listOrdersForUser(UUID userId, Pageable pageable) {
        Page<TicketOrder> page = ticketOrderRepository.findByPurchaserIdOrderByCreatedAtDesc(userId, pageable);
        LocalDateTime now = LocalDateTime.now();
        // Lazily reconcile overdue PENDING orders on the page under a row lock so clients never see stale PENDING state
        for (TicketOrder order : page.getContent()) {
            if (isOverduePending(order, now)) {
                ticketOrderRepository.findByIdWithLock(order.getId())
                        .ifPresent(locked -> {
                            if (isOverduePending(locked, now)) {
                                markExpired(locked);
                                ticketOrderRepository.save(locked);
                            }
                        });
            }
        }
        return page;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<TicketOrder> getOrderForUser(UUID userId, UUID orderId) {
        Optional<TicketOrder> orderOpt = ticketOrderRepository.findByIdAndPurchaserId(orderId, userId);
        if (orderOpt.isEmpty()) {
            return Optional.empty();
        }
        TicketOrder order = orderOpt.get();
        LocalDateTime now = LocalDateTime.now();
        if (isOverduePending(order, now)) {
            TicketOrder locked = ticketOrderRepository.findByIdAndPurchaserIdWithLock(orderId, userId)
                    .orElse(order);
            if (isOverduePending(locked, now)) {
                markExpired(locked);
                ticketOrderRepository.save(locked);
            }
            return Optional.of(locked);
        }
        return Optional.of(order);
    }

    @Override
    // noRollbackFor ensures a lazily expired order's EXPIRED status is committed even though we throw 409 Conflict
    @Transactional(isolation = Isolation.READ_COMMITTED, noRollbackFor = OrderExpiredException.class)
    public TicketOrder confirmPayment(UUID userId, UUID orderId, String idempotencyKey, boolean simulateSuccess) {
        String normalizedKey = normalizeIdempotencyKey(idempotencyKey);

        // Lock TicketOrder to serialize duplicate payment retries, cancellations, and scheduled expiration
        TicketOrder order = ticketOrderRepository.findByIdAndPurchaserIdWithLock(orderId, userId)
                .orElseThrow(() -> new OrderNotFoundException(
                        String.format("Order with ID '%s' was not found", orderId)));

        if (OrderStatus.PAID.equals(order.getStatus())) {
            // Safe idempotent replay when caller retries with the same Idempotency-Key
            if (normalizedKey != null && normalizedKey.equals(order.getPaymentIdempotencyKey())) {
                return order;
            }
            throw new OrderStateConflictException("Order has already been paid");
        }

        if (OrderStatus.CANCELLED.equals(order.getStatus())) {
            throw new OrderStateConflictException("Cancelled order cannot be paid");
        }

        if (OrderStatus.EXPIRED.equals(order.getStatus())) {
            throw new OrderExpiredException("Order hold has expired");
        }

        LocalDateTime now = LocalDateTime.now();
        if (!now.isBefore(order.getHoldExpiresAt())) {
            markExpired(order);
            ticketOrderRepository.saveAndFlush(order);
            throw new OrderExpiredException("Order hold has expired");
        }

        PaymentGateway.PaymentResult paymentResult = paymentGateway.charge(order, simulateSuccess, normalizedKey);
        if (!paymentResult.success()) {
            // Keep the order PENDING so the buyer can retry payment within the remaining hold window
            throw new PaymentFailedException(paymentResult.failureReason());
        }

        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(now);
        order.setPaymentIdempotencyKey(normalizedKey);
        order.setPaymentReference(paymentResult.paymentReference());

        for (Ticket ticket : order.getTickets()) {
            if (TicketEventStatus.HELD.equals(ticket.getStatus())) {
                ticket.setStatus(TicketEventStatus.PURCHASED);
                ticket.setHoldExpiresAt(null);
                Ticket savedTicket = ticketRepository.save(ticket);
                qrCodeService.generateQrCode(savedTicket);
            }
        }

        return ticketOrderRepository.save(order);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED, noRollbackFor = OrderExpiredException.class)
    public TicketOrder cancelPendingOrder(UUID userId, UUID orderId) {
        TicketOrder order = ticketOrderRepository.findByIdAndPurchaserIdWithLock(orderId, userId)
                .orElseThrow(() -> new OrderNotFoundException(
                        String.format("Order with ID '%s' was not found", orderId)));

        if (OrderStatus.PAID.equals(order.getStatus())) {
            throw new OrderStateConflictException(
                    "Paid orders cannot be cancelled in bulk; cancel individual tickets instead");
        }

        if (OrderStatus.CANCELLED.equals(order.getStatus())) {
            throw new OrderStateConflictException("Order is already cancelled");
        }

        if (OrderStatus.EXPIRED.equals(order.getStatus())) {
            throw new OrderExpiredException("Order hold has already expired");
        }

        LocalDateTime now = LocalDateTime.now();
        if (!now.isBefore(order.getHoldExpiresAt())) {
            markExpired(order);
            ticketOrderRepository.saveAndFlush(order);
            throw new OrderExpiredException("Order hold has already expired");
        }

        order.setStatus(OrderStatus.CANCELLED);
        for (Ticket ticket : order.getTickets()) {
            if (TicketEventStatus.HELD.equals(ticket.getStatus())) {
                ticket.setStatus(TicketEventStatus.CANCELLED);
                ticket.setHoldExpiresAt(null);
            }
        }

        return ticketOrderRepository.save(order);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean expireOrderIfStillPending(UUID orderId) {
        Optional<TicketOrder> lockedOpt = ticketOrderRepository.findByIdWithLock(orderId);
        if (lockedOpt.isEmpty()) {
            return false;
        }
        TicketOrder order = lockedOpt.get();
        LocalDateTime now = LocalDateTime.now();
        if (!isOverduePending(order, now)) {
            return false;
        }
        markExpired(order);
        ticketOrderRepository.save(order);
        return true;
    }

    private boolean isOverduePending(TicketOrder order, LocalDateTime now) {
        return OrderStatus.PENDING.equals(order.getStatus())
                && order.getHoldExpiresAt() != null
                && !now.isBefore(order.getHoldExpiresAt());
    }

    private void markExpired(TicketOrder order) {
        order.setStatus(OrderStatus.EXPIRED);
        for (Ticket ticket : order.getTickets()) {
            if (TicketEventStatus.HELD.equals(ticket.getStatus())) {
                ticket.setStatus(TicketEventStatus.EXPIRED);
            }
        }
    }

    private String normalizeIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        String trimmed = idempotencyKey.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return trimmed;
    }
}
