package com.example.ticketEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.EventStatus;
import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.domain.entities.TicketType;
import com.example.ticketEvent.domain.entities.TicketValidationStatus;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.exceptions.InvalidQrCodeException;
import com.example.ticketEvent.exceptions.OrderExpiredException;
import com.example.ticketEvent.exceptions.OrderStateConflictException;
import com.example.ticketEvent.exceptions.PaymentFailedException;
import com.example.ticketEvent.exceptions.TicketCancellationNotAllowedException;
import com.example.ticketEvent.repositories.TicketOrderRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.TicketValidationRepository;
import com.example.ticketEvent.service.HoldExpirationScheduler;
import com.example.ticketEvent.service.OrderService;
import com.example.ticketEvent.service.PaymentGateway;
import com.example.ticketEvent.service.QrCodeService;
import com.example.ticketEvent.service.imple.OrderServiceImpl;
import com.example.ticketEvent.service.imple.TicketServiceImpl;
import com.example.ticketEvent.ulti.QrCodeSigner;

@ExtendWith(MockitoExtension.class)
class OrderAndQrServiceTests {

    @Mock
    private TicketOrderRepository ticketOrderRepository;
    @Mock
    private TicketRepository ticketRepository;
    @Mock
    private TicketValidationRepository ticketValidationRepository;
    @Mock
    private PaymentGateway paymentGateway;
    @Mock
    private QrCodeService qrCodeService;
    @Mock
    private OrderService mockOrderService;

    @InjectMocks
    private OrderServiceImpl orderService;

    @InjectMocks
    private TicketServiceImpl ticketService;

    @Test
    void confirmPaymentSucceedsGeneratesQrAndSupportsIdempotentReplay() {
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        TicketOrder order = buildPendingOrder(userId, orderId, LocalDateTime.now().plusMinutes(8), 2);

        when(ticketOrderRepository.findByIdAndPurchaserIdWithLock(orderId, userId)).thenReturn(Optional.of(order));
        when(paymentGateway.charge(order, true, "idem-1"))
                .thenReturn(new PaymentGateway.PaymentResult(true, "MOCK-PAY-ABC123", null));
        when(ticketRepository.save(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ticketOrderRepository.save(any(TicketOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        TicketOrder paid = orderService.confirmPayment(userId, orderId, "idem-1", true);
        assertEquals(OrderStatus.PAID, paid.getStatus());
        assertEquals("MOCK-PAY-ABC123", paid.getPaymentReference());
        assertEquals("idem-1", paid.getPaymentIdempotencyKey());
        assertNotNull(paid.getPaidAt());
        assertTrue(paid.getTickets().stream().allMatch(t -> t.getStatus() == TicketEventStatus.PURCHASED));
        assertTrue(paid.getTickets().stream().allMatch(t -> t.getHoldExpiresAt() == null));
        verify(qrCodeService, times(2)).generateQrCode(any(Ticket.class));

        // Idempotent replay with same key returns PAID order without charging or regenerating QR
        TicketOrder replay = orderService.confirmPayment(userId, orderId, "idem-1", true);
        assertEquals(OrderStatus.PAID, replay.getStatus());
        verify(paymentGateway, times(1)).charge(any(), anyBoolean(), any());
        verify(qrCodeService, times(2)).generateQrCode(any(Ticket.class));

        // Replay with a different key or missing key throws 409 conflict
        assertThrows(OrderStateConflictException.class,
                () -> orderService.confirmPayment(userId, orderId, "idem-other", true));
        assertThrows(OrderStateConflictException.class,
                () -> orderService.confirmPayment(userId, orderId, null, true));
    }

    @Test
    void confirmPaymentFailureKeepsOrderPendingAndAllowsRetry() {
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        TicketOrder order = buildPendingOrder(userId, orderId, LocalDateTime.now().plusMinutes(5), 1);

        when(ticketOrderRepository.findByIdAndPurchaserIdWithLock(orderId, userId)).thenReturn(Optional.of(order));
        when(paymentGateway.charge(order, false, "idem-fail"))
                .thenReturn(new PaymentGateway.PaymentResult(false, null, "Card declined"));

        assertThrows(PaymentFailedException.class,
                () -> orderService.confirmPayment(userId, orderId, "idem-fail", false));
        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(TicketEventStatus.HELD, order.getTickets().get(0).getStatus());
        verify(qrCodeService, never()).generateQrCode(any());

        // Retry within TTL succeeds
        when(paymentGateway.charge(order, true, "idem-retry"))
                .thenReturn(new PaymentGateway.PaymentResult(true, "MOCK-PAY-RETRY", null));
        when(ticketRepository.save(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ticketOrderRepository.save(any(TicketOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        TicketOrder paid = orderService.confirmPayment(userId, orderId, "idem-retry", true);
        assertEquals(OrderStatus.PAID, paid.getStatus());
        verify(qrCodeService, times(1)).generateQrCode(any());
    }

    @Test
    void confirmPaymentOnOverdueOrderMarksExpiredAndThrows() {
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        TicketOrder order = buildPendingOrder(userId, orderId, LocalDateTime.now().minusSeconds(5), 2);

        when(ticketOrderRepository.findByIdAndPurchaserIdWithLock(orderId, userId)).thenReturn(Optional.of(order));

        assertThrows(OrderExpiredException.class,
                () -> orderService.confirmPayment(userId, orderId, "idem-late", true));

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        assertTrue(order.getTickets().stream().allMatch(t -> t.getStatus() == TicketEventStatus.EXPIRED));
        verify(ticketOrderRepository).saveAndFlush(order);
        verify(paymentGateway, never()).charge(any(), anyBoolean(), any());
    }

    @Test
    void cancelPendingOrderReleasesHoldsAndRejectsPaidOrders() {
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        TicketOrder order = buildPendingOrder(userId, orderId, LocalDateTime.now().plusMinutes(9), 2);

        when(ticketOrderRepository.findByIdAndPurchaserIdWithLock(orderId, userId)).thenReturn(Optional.of(order));
        when(ticketOrderRepository.save(any(TicketOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        TicketOrder cancelled = orderService.cancelPendingOrder(userId, orderId);
        assertEquals(OrderStatus.CANCELLED, cancelled.getStatus());
        assertTrue(cancelled.getTickets().stream().allMatch(t -> t.getStatus() == TicketEventStatus.CANCELLED));
        assertTrue(cancelled.getTickets().stream().allMatch(t -> t.getHoldExpiresAt() == null));

        // Cancelling already-cancelled or paid order throws OrderStateConflictException
        assertThrows(OrderStateConflictException.class, () -> orderService.cancelPendingOrder(userId, orderId));

        order.setStatus(OrderStatus.PAID);
        assertThrows(OrderStateConflictException.class, () -> orderService.cancelPendingOrder(userId, orderId));
    }

    @Test
    void cancelPurchasedTicketRevokesQrAndAutoCancelsOrderOnlyWhenAllTicketsCancelled() {
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        User buyer = User.builder().id(userId).name("buyer").email("b@test.com").build();
        Event futureEvent = Event.builder()
                .id(UUID.randomUUID())
                .status(EventStatus.PUBLISHED)
                .start(LocalDateTime.now().plusDays(2))
                .build();
        TicketType ticketType = TicketType.builder().id(UUID.randomUUID()).event(futureEvent).price(100.0).build();
        TicketOrder order = TicketOrder.builder().id(orderId).status(OrderStatus.PAID).purchaser(buyer).build();
        UUID ticket1Id = UUID.randomUUID();
        UUID ticket2Id = UUID.randomUUID();
        Ticket ticket1 = Ticket.builder()
                .id(ticket1Id).status(TicketEventStatus.PURCHASED).purchaser(buyer).ticketType(ticketType).order(order)
                .build();
        Ticket ticket2 = Ticket.builder()
                .id(ticket2Id).status(TicketEventStatus.PURCHASED).purchaser(buyer).ticketType(ticketType).order(order)
                .build();

        when(ticketRepository.findOrderIdByIdAndPurchaserId(ticket1Id, userId)).thenReturn(Optional.of(orderId));
        when(ticketOrderRepository.findByIdWithLock(orderId)).thenReturn(Optional.of(order));
        when(ticketRepository.findByIdWithLock(ticket1Id)).thenReturn(Optional.of(ticket1));
        when(ticketValidationRepository.existsByTicketIdAndStatus(ticket1Id, TicketValidationStatus.VALID))
                .thenReturn(false);
        when(ticketRepository.saveAndFlush(any(Ticket.class))).thenAnswer(inv -> inv.getArgument(0));
        // Another ticket in the same order is still PURCHASED -> parent order remains PAID
        when(ticketRepository.existsByOrderIdAndStatusNot(orderId, TicketEventStatus.CANCELLED)).thenReturn(true);

        Ticket cancelled1 = ticketService.cancelPurchasedTicket(userId, ticket1Id);
        assertEquals(TicketEventStatus.CANCELLED, cancelled1.getStatus());
        assertEquals(OrderStatus.PAID, order.getStatus());
        verify(qrCodeService).invalidateActiveQrCodes(ticket1Id, QrCodeStatus.EXPIRED);

        // Cancel last remaining ticket -> parent order transitions to CANCELLED
        when(ticketRepository.findOrderIdByIdAndPurchaserId(ticket2Id, userId)).thenReturn(Optional.of(orderId));
        when(ticketRepository.findByIdWithLock(ticket2Id)).thenReturn(Optional.of(ticket2));
        when(ticketValidationRepository.existsByTicketIdAndStatus(ticket2Id, TicketValidationStatus.VALID))
                .thenReturn(false);
        when(ticketRepository.existsByOrderIdAndStatusNot(orderId, TicketEventStatus.CANCELLED)).thenReturn(false);

        Ticket cancelled2 = ticketService.cancelPurchasedTicket(userId, ticket2Id);
        assertEquals(TicketEventStatus.CANCELLED, cancelled2.getStatus());
        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        verify(qrCodeService).invalidateActiveQrCodes(ticket2Id, QrCodeStatus.EXPIRED);
        verify(ticketOrderRepository).save(order);

        // Reject cancelling checked-in ticket, started event, or HELD ticket
        UUID checkedInId = UUID.randomUUID();
        Ticket checkedInTicket = Ticket.builder()
                .id(checkedInId).status(TicketEventStatus.PURCHASED).purchaser(buyer).ticketType(ticketType)
                .build();
        when(ticketRepository.findOrderIdByIdAndPurchaserId(checkedInId, userId)).thenReturn(Optional.empty());
        when(ticketRepository.findByIdWithLock(checkedInId)).thenReturn(Optional.of(checkedInTicket));
        when(ticketValidationRepository.existsByTicketIdAndStatus(checkedInId, TicketValidationStatus.VALID))
                .thenReturn(true);
        assertThrows(TicketCancellationNotAllowedException.class,
                () -> ticketService.cancelPurchasedTicket(userId, checkedInId));

        futureEvent.setStart(LocalDateTime.now().minusMinutes(1));
        assertThrows(TicketCancellationNotAllowedException.class,
                () -> ticketService.cancelPurchasedTicket(userId, checkedInId));

        checkedInTicket.setStatus(TicketEventStatus.HELD);
        assertThrows(TicketCancellationNotAllowedException.class,
                () -> ticketService.cancelPurchasedTicket(userId, checkedInId));
    }

    @Test
    void holdExpirationSchedulerProcessesOverdueIds() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        HoldExpirationScheduler scheduler = new HoldExpirationScheduler(ticketOrderRepository, mockOrderService);

        when(ticketOrderRepository.findExpiredOrderIds(eq(OrderStatus.PENDING), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(id1, id2));
        when(mockOrderService.expireOrderIfStillPending(id1)).thenReturn(true);
        when(mockOrderService.expireOrderIfStillPending(id2)).thenReturn(false);

        int count = scheduler.expireOverdueOrders();
        assertEquals(1, count);
        verify(mockOrderService).expireOrderIfStillPending(id1);
        verify(mockOrderService).expireOrderIfStillPending(id2);
    }

    @Test
    void qrCodeSignerValidatesSignatureAndRejectsTampering() {
        QrCodeSigner signer = new QrCodeSigner("super-secret-signing-key");
        UUID qrId = UUID.randomUUID();
        UUID ticketId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        String payload = signer.sign(qrId, ticketId, eventId);
        QrCodeSigner.ParsedQrPayload parsed = signer.parseAndVerify(payload);
        assertEquals(qrId, parsed.qrCodeId());
        assertEquals(ticketId, parsed.ticketId());
        assertEquals(eventId, parsed.eventId());

        // Different secret must reject
        QrCodeSigner wrongSecretSigner = new QrCodeSigner("different-secret-key");
        assertThrows(InvalidQrCodeException.class, () -> wrongSecretSigner.parseAndVerify(payload));

        // Swapped eventId with original signature must reject
        String[] parts = payload.split("\\.");
        String swappedEventPayload = parts[0] + "." + parts[1] + "." + parts[2] + "." + UUID.randomUUID() + "." + parts[4];
        assertThrows(InvalidQrCodeException.class, () -> signer.parseAndVerify(swappedEventPayload));

        // Wrong version, malformed format, and blank payload must reject
        assertThrows(InvalidQrCodeException.class, () -> signer.parseAndVerify("v2." + parts[1] + "." + parts[2] + "." + parts[3] + "." + parts[4]));
        assertThrows(InvalidQrCodeException.class, () -> signer.parseAndVerify("not-a-valid-payload"));
        assertThrows(InvalidQrCodeException.class, () -> signer.parseAndVerify("   "));
        assertFalse(payload.contains("super-secret-signing-key"));
    }

    private TicketOrder buildPendingOrder(UUID userId, UUID orderId, LocalDateTime holdExpiresAt, int ticketCount) {
        User buyer = User.builder().id(userId).name("buyer").email("buyer@test.com").build();
        Event event = Event.builder().id(UUID.randomUUID()).name("Event").status(EventStatus.PUBLISHED).build();
        TicketType ticketType = TicketType.builder().id(UUID.randomUUID()).event(event).price(100.0).build();
        TicketOrder order = TicketOrder.builder()
                .id(orderId)
                .status(OrderStatus.PENDING)
                .totalAmount(100.0 * ticketCount)
                .holdExpiresAt(holdExpiresAt)
                .purchaser(buyer)
                .event(event)
                .tickets(new ArrayList<>())
                .build();
        for (int i = 0; i < ticketCount; i++) {
            order.getTickets().add(Ticket.builder()
                    .id(UUID.randomUUID())
                    .status(TicketEventStatus.HELD)
                    .holdExpiresAt(holdExpiresAt)
                    .purchaser(buyer)
                    .ticketType(ticketType)
                    .order(order)
                    .build());
        }
        assertNull(order.getPaidAt());
        return order;
    }
}
