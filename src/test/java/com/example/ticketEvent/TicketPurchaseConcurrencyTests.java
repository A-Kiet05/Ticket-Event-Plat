package com.example.ticketEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.EventStatus;
import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.domain.entities.QrCode;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.domain.entities.TicketType;
import com.example.ticketEvent.domain.entities.TicketValidation;
import com.example.ticketEvent.domain.entities.TicketValidationStatus;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.exceptions.OrderStateConflictException;
import com.example.ticketEvent.exceptions.TicketLimitExceededException;
import com.example.ticketEvent.exceptions.TicketSoldOutException;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.QrCodeRepository;
import com.example.ticketEvent.repositories.TicketOrderRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.UserRepository;
import com.example.ticketEvent.service.OrderService;
import com.example.ticketEvent.service.TicketTypeService;
import com.example.ticketEvent.service.TicketValidationService;

@SpringBootTest
class TicketPurchaseConcurrencyTests {

    @Autowired
    private TicketTypeService ticketTypeService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private TicketValidationService ticketValidationService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private TicketRepository ticketRepository;

    @Autowired
    private TicketOrderRepository ticketOrderRepository;

    @Autowired
    private QrCodeRepository qrCodeRepository;

    @Test
    void fortyConcurrentBuyersRacingForFiveTicketsNeverOversell() throws Exception {
        int totalAvailable = 5;
        int threadCount = 40;

        Event event = createPublishedEventWithTicketTypes(List.of(
                new TicketTypeSeed("Limited VIP", 500.0, totalAvailable)));
        UUID eventId = event.getId();
        UUID ticketTypeId = event.getTicketTypes().get(0).getId();

        List<UUID> buyerIds = createUsers(threadCount, "race-buyer");

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger soldOutCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

        runConcurrently(threadCount, i -> {
            try {
                TicketOrder order = ticketTypeService.reserveTickets(buyerIds.get(i), eventId, ticketTypeId, 1);
                assertEquals(OrderStatus.PENDING, order.getStatus());
                assertEquals(1, order.getTickets().size());
                successCount.incrementAndGet();
            } catch (TicketSoldOutException ex) {
                soldOutCount.incrementAndGet();
            } catch (Throwable ex) {
                unexpectedErrors.add(ex);
            }
        });

        assertTrue(unexpectedErrors.isEmpty(), "Unexpected errors during contention: " + unexpectedErrors);
        assertEquals(totalAvailable, successCount.get(), "Exactly 5 buyers must succeed");
        assertEquals(threadCount - totalAvailable, soldOutCount.get(), "Remaining 35 buyers must get TicketSoldOutException");

        int persistedHeld = ticketRepository.countByTicketTypeIdAndStatusIn(
                ticketTypeId, EnumSet.of(TicketEventStatus.HELD));
        assertEquals(totalAvailable, persistedHeld, "Database active HELD ticket count must equal totalAvailable");
    }

    @Test
    void concurrentMultiTicketHoldIsAtomicWithZeroPartialOversell() throws Exception {
        int totalAvailable = 7;
        int requestQuantity = 3;
        int threadCount = 20;

        Event event = createPublishedEventWithTicketTypes(List.of(
                new TicketTypeSeed("Group Pack", 200.0, totalAvailable)));
        UUID eventId = event.getId();
        UUID ticketTypeId = event.getTicketTypes().get(0).getId();

        List<UUID> buyerIds = createUsers(threadCount, "batch-buyer");

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger soldOutCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

        runConcurrently(threadCount, i -> {
            try {
                TicketOrder order = ticketTypeService.reserveTickets(
                        buyerIds.get(i), eventId, ticketTypeId, requestQuantity);
                assertEquals(requestQuantity, order.getTickets().size());
                successCount.incrementAndGet();
            } catch (TicketSoldOutException ex) {
                soldOutCount.incrementAndGet();
            } catch (Throwable ex) {
                unexpectedErrors.add(ex);
            }
        });

        // 7 tickets available, each request wants 3 -> exactly 2 requests succeed (6 tickets), 1 ticket left untouched
        assertTrue(unexpectedErrors.isEmpty(), "Unexpected errors during batch contention: " + unexpectedErrors);
        assertEquals(2, successCount.get(), "Only 2 atomic batches of 3 should succeed out of 7 available");
        assertEquals(threadCount - 2, soldOutCount.get());

        int persistedHeld = ticketRepository.countByTicketTypeIdAndStatusIn(
                ticketTypeId, EnumSet.of(TicketEventStatus.HELD));
        assertEquals(6, persistedHeld, "Database must hold exactly 6 tickets with zero partial batch");
    }

    @Test
    void singleUserSpammingTwoDifferentTicketTypesCannotExceedTenTicketEventQuota() throws Exception {
        int threadCount = 20; // 10 requests on VIP + 10 requests on GA simultaneously

        Event event = createPublishedEventWithTicketTypes(List.of(
                new TicketTypeSeed("VIP", 400.0, 50),
                new TicketTypeSeed("GA", 100.0, 50)));
        UUID eventId = event.getId();
        UUID vipId = event.getTicketTypes().get(0).getId();
        UUID gaId = event.getTicketTypes().get(1).getId();

        UUID spammerId = createUsers(1, "quota-spammer").get(0);

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger limitExceededCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

        runConcurrently(threadCount, i -> {
            UUID chosenTicketTypeId = (i % 2 == 0) ? vipId : gaId;
            try {
                ticketTypeService.reserveTickets(spammerId, eventId, chosenTicketTypeId, 1);
                successCount.incrementAndGet();
            } catch (TicketLimitExceededException ex) {
                limitExceededCount.incrementAndGet();
            } catch (Throwable ex) {
                unexpectedErrors.add(ex);
            }
        });

        assertTrue(unexpectedErrors.isEmpty(), "Unexpected errors / deadlocks: " + unexpectedErrors);
        assertEquals(10, successCount.get(), "User must obtain at most 10 active tickets across all types of an event");
        assertEquals(10, limitExceededCount.get(), "Remaining 10 requests must be rejected with TicketLimitExceededException");

        int persistedForUser = ticketRepository.countActiveTicketsByEventIdAndPurchaserId(
                eventId, spammerId, LocalDateTime.now());
        assertEquals(10, persistedForUser);
    }

    @Test
    void cancelledExpiredAndOverdueHeldTicketsDoNotConsumeInventoryUnderConcurrency() throws Exception {
        int totalAvailable = 3;
        int threadCount = 10;

        Event event = createPublishedEventWithTicketTypes(List.of(
                new TicketTypeSeed("Reclaimed Seat", 150.0, totalAvailable)));
        UUID eventId = event.getId();
        TicketType ticketType = event.getTicketTypes().get(0);
        UUID ticketTypeId = ticketType.getId();

        User seedUser = userRepository.findById(createUsers(1, "seed-buyer").get(0)).orElseThrow();
        // Pre-seed: 1 CANCELLED + 1 EXPIRED + 1 overdue HELD (not yet swept by scheduler) + 1 PURCHASED (counts -> 2 seats remain)
        ticketRepository.saveAllAndFlush(List.of(
                Ticket.builder().purchaser(seedUser).ticketType(ticketType).status(TicketEventStatus.CANCELLED).build(),
                Ticket.builder().purchaser(seedUser).ticketType(ticketType).status(TicketEventStatus.EXPIRED).build(),
                Ticket.builder().purchaser(seedUser).ticketType(ticketType).status(TicketEventStatus.HELD)
                        .holdExpiresAt(LocalDateTime.now().minusMinutes(2)).build(),
                Ticket.builder().purchaser(seedUser).ticketType(ticketType).status(TicketEventStatus.PURCHASED).build()));

        List<UUID> buyerIds = createUsers(threadCount, "reclaim-buyer");

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger soldOutCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

        runConcurrently(threadCount, i -> {
            try {
                ticketTypeService.reserveTickets(buyerIds.get(i), eventId, ticketTypeId, 1);
                successCount.incrementAndGet();
            } catch (TicketSoldOutException ex) {
                soldOutCount.incrementAndGet();
            } catch (Throwable ex) {
                unexpectedErrors.add(ex);
            }
        });

        assertTrue(unexpectedErrors.isEmpty(), "Unexpected errors: " + unexpectedErrors);
        assertEquals(2, successCount.get(), "Exactly 2 remaining seats should be reserved");
        assertEquals(threadCount - 2, soldOutCount.get());

        int activeCount = ticketRepository.countActiveTicketsByTicketTypeId(ticketTypeId, LocalDateTime.now());
        assertEquals(totalAvailable, activeCount, "Total active tickets (1 PURCHASED + 2 HELD) must equal 3");
    }

    @Test
    void concurrentPaymentConfirmationsOnSameOrderNeverDuplicateQrCodes() throws Exception {
        Event event = createPublishedEventWithTicketTypes(List.of(
                new TicketTypeSeed("Concert Floor", 250.0, 20)));
        UUID eventId = event.getId();
        UUID ticketTypeId = event.getTicketTypes().get(0).getId();
        UUID buyerId = createUsers(1, "pay-race-buyer").get(0);

        // Case A: 10 threads retry with the SAME Idempotency-Key -> all return PAID with identical reference & 2 QRs total
        TicketOrder orderA = ticketTypeService.reserveTickets(buyerId, eventId, ticketTypeId, 2);
        Set<String> observedRefs = ConcurrentHashMap.newKeySet();
        List<Throwable> errorsA = new CopyOnWriteArrayList<>();

        runConcurrently(10, i -> {
            try {
                TicketOrder paid = orderService.confirmPayment(buyerId, orderA.getId(), "same-key-1", true);
                assertEquals(OrderStatus.PAID, paid.getStatus());
                observedRefs.add(paid.getPaymentReference());
            } catch (Throwable ex) {
                errorsA.add(ex);
            }
        });

        assertTrue(errorsA.isEmpty(), "Same-key idempotent concurrent retries must not fail: " + errorsA);
        assertEquals(1, observedRefs.size(), "All idempotent retries must observe the exact same payment reference");
        for (Ticket t : orderA.getTickets()) {
            assertEquals(1, qrCodeRepository.findAllByTicketIdAndStatus(t.getId(), QrCodeStatus.ACTIVE).size(),
                    "Each ticket must have strictly 1 ACTIVE QR code");
        }

        // Case B: 10 threads race with DISTINCT Idempotency-Keys -> strictly 1 succeeds, 9 get OrderStateConflictException
        TicketOrder orderB = ticketTypeService.reserveTickets(buyerId, eventId, ticketTypeId, 2);
        AtomicInteger paidSuccess = new AtomicInteger();
        AtomicInteger conflictCount = new AtomicInteger();
        List<Throwable> errorsB = new CopyOnWriteArrayList<>();

        runConcurrently(10, i -> {
            try {
                orderService.confirmPayment(buyerId, orderB.getId(), "distinct-key-" + i, true);
                paidSuccess.incrementAndGet();
            } catch (OrderStateConflictException ex) {
                conflictCount.incrementAndGet();
            } catch (Throwable ex) {
                errorsB.add(ex);
            }
        });

        assertTrue(errorsB.isEmpty(), "Unexpected errors during distinct-key payment race: " + errorsB);
        assertEquals(1, paidSuccess.get(), "Exactly 1 distinct-key payment confirmation must succeed");
        assertEquals(9, conflictCount.get(), "Remaining 9 distinct-key confirmations must fail with 409 conflict");
        for (Ticket t : orderB.getTickets()) {
            assertEquals(1, qrCodeRepository.findAllByTicketIdAndStatus(t.getId(), QrCodeStatus.ACTIVE).size(),
                    "Each ticket must have strictly 1 ACTIVE QR code");
        }
    }

    @Test
    void concurrentPaymentAndCancellationOnSameOrderAreMutuallyExclusive() throws Exception {
        Event event = createPublishedEventWithTicketTypes(List.of(
                new TicketTypeSeed("Arena Seat", 180.0, 50)));
        UUID eventId = event.getId();
        UUID ticketTypeId = event.getTicketTypes().get(0).getId();
        UUID buyerId = createUsers(1, "pay-cancel-buyer").get(0);

        for (int round = 0; round < 5; round++) {
            TicketOrder order = ticketTypeService.reserveTickets(buyerId, eventId, ticketTypeId, 2);
            AtomicInteger paySuccess = new AtomicInteger();
            AtomicInteger cancelSuccess = new AtomicInteger();
            List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

            runConcurrently(2, i -> {
                try {
                    if (i == 0) {
                        orderService.confirmPayment(buyerId, order.getId(), "race-pay-" + order.getId(), true);
                        paySuccess.incrementAndGet();
                    } else {
                        orderService.cancelPendingOrder(buyerId, order.getId());
                        cancelSuccess.incrementAndGet();
                    }
                } catch (OrderStateConflictException expected) {
                    // Losing side of the TicketOrder lock gets a clean conflict
                } catch (Throwable ex) {
                    unexpectedErrors.add(ex);
                }
            });

            assertTrue(unexpectedErrors.isEmpty(), "Unexpected errors in pay-vs-cancel race: " + unexpectedErrors);
            assertEquals(1, paySuccess.get() + cancelSuccess.get(),
                    "Exactly one of pay or cancel must win the TicketOrder lock");

            TicketOrder persisted = ticketOrderRepository.findById(order.getId()).orElseThrow();
            if (paySuccess.get() == 1) {
                assertEquals(OrderStatus.PAID, persisted.getStatus());
                for (Ticket t : order.getTickets()) {
                    assertEquals(TicketEventStatus.PURCHASED, ticketRepository.findById(t.getId()).orElseThrow().getStatus());
                    assertEquals(1, qrCodeRepository.findAllByTicketIdAndStatus(t.getId(), QrCodeStatus.ACTIVE).size());
                }
            } else {
                assertEquals(OrderStatus.CANCELLED, persisted.getStatus());
                for (Ticket t : order.getTickets()) {
                    assertEquals(TicketEventStatus.CANCELLED, ticketRepository.findById(t.getId()).orElseThrow().getStatus());
                    assertEquals(0, qrCodeRepository.findAllByTicketIdAndStatus(t.getId(), QrCodeStatus.ACTIVE).size());
                }
            }
        }
    }

    @Test
    void twentyConcurrentStaffCheckInsOnSameTicketProduceExactlyOneValid() throws Exception {
        Event event = createPublishedEventWithTicketTypes(List.of(
                new TicketTypeSeed("Front Pit", 350.0, 10)));
        UUID eventId = event.getId();
        UUID ticketTypeId = event.getTicketTypes().get(0).getId();

        UUID buyerId = createUsers(1, "checkin-buyer").get(0);
        UUID staffId = UUID.randomUUID();
        userRepository.saveAndFlush(User.builder()
                .id(staffId)
                .name("checkin-staff-0")
                .email("checkin-staff-0@concurrency.test")
                .staffedEvents(new ArrayList<>(List.of(event)))
                .build());

        TicketOrder heldOrder = ticketTypeService.reserveTickets(buyerId, eventId, ticketTypeId, 1);
        TicketOrder paidOrder = orderService.confirmPayment(buyerId, heldOrder.getId(), "checkin-pay-1", true);
        UUID ticketId = paidOrder.getTickets().get(0).getId();
        QrCode activeQr = qrCodeRepository.findByTicketIdAndStatus(ticketId, QrCodeStatus.ACTIVE).orElseThrow();
        String signedQrPayload = activeQr.getPayload();

        AtomicInteger validCount = new AtomicInteger();
        AtomicInteger invalidCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

        // 10 threads scan QR payload + 10 threads validate manually at the exact same instant
        runConcurrently(20, i -> {
            try {
                TicketValidation validation = (i % 2 == 0)
                        ? ticketValidationService.verifyByQrPayload(staffId, signedQrPayload)
                        : ticketValidationService.verifyByTicketId(staffId, ticketId);
                if (TicketValidationStatus.VALID.equals(validation.getStatus())) {
                    validCount.incrementAndGet();
                } else {
                    invalidCount.incrementAndGet();
                }
            } catch (Throwable ex) {
                unexpectedErrors.add(ex);
            }
        });

        assertTrue(unexpectedErrors.isEmpty(), "Unexpected errors during concurrent check-in: " + unexpectedErrors);
        assertEquals(1, validCount.get(), "Strictly 1 check-in must succeed as VALID");
        assertEquals(19, invalidCount.get(), "All other 19 concurrent check-ins must be INVALID");
        assertEquals(QrCodeStatus.USED, qrCodeRepository.findById(activeQr.getId()).orElseThrow().getStatus(),
                "QR code must be marked USED after valid check-in");
    }

    private void runConcurrently(int threadCount, IndexedTask task) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);

        try {
            for (int i = 0; i < threadCount; i++) {
                final int index = i;
                pool.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        task.run(index);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }

            assertTrue(ready.await(15, TimeUnit.SECONDS), "All worker threads must be ready before firing");
            start.countDown();
            assertTrue(done.await(60, TimeUnit.SECONDS), "All worker threads must complete within 60 seconds");
        } finally {
            pool.shutdownNow();
        }
    }

    private Event createPublishedEventWithTicketTypes(List<TicketTypeSeed> seeds) {
        User organizer = userRepository.save(User.builder()
                .id(UUID.randomUUID())
                .name("org-" + UUID.randomUUID().toString().substring(0, 8))
                .email("org@concurrency.test")
                .build());

        Event event = Event.builder()
                .name("Concurrency Test Event " + UUID.randomUUID().toString().substring(0, 6))
                .start(LocalDateTime.now().plusDays(5))
                .end(LocalDateTime.now().plusDays(6))
                .venue("Stress Arena")
                .salesStart(LocalDateTime.now().minusHours(1))
                .salesEnd(LocalDateTime.now().plusDays(4))
                .status(EventStatus.PUBLISHED)
                .organizer(organizer)
                .ticketTypes(new ArrayList<>())
                .build();

        for (TicketTypeSeed seed : seeds) {
            event.getTicketTypes().add(TicketType.builder()
                    .name(seed.name())
                    .price(seed.price())
                    .description("Concurrency test tier")
                    .totalAvailable(seed.totalAvailable())
                    .event(event)
                    .build());
        }

        return eventRepository.saveAndFlush(event);
    }

    private List<UUID> createUsers(int count, String prefix) {
        List<User> users = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID id = UUID.randomUUID();
            users.add(User.builder()
                    .id(id)
                    .name(prefix + "-" + i)
                    .email(prefix + "-" + i + "@concurrency.test")
                    .build());
        }
        userRepository.saveAllAndFlush(users);
        return users.stream().map(User::getId).toList();
    }

    @FunctionalInterface
    private interface IndexedTask {
        void run(int index);
    }

    private record TicketTypeSeed(String name, double price, int totalAvailable) {
    }
}
