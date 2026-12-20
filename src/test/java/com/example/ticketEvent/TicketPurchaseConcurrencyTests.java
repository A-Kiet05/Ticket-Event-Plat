package com.example.ticketEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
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
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketType;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.exceptions.TicketLimitExceededException;
import com.example.ticketEvent.exceptions.TicketSoldOutException;
import com.example.ticketEvent.repositories.EventRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.UserRepository;
import com.example.ticketEvent.service.TicketTypeService;

@SpringBootTest
class TicketPurchaseConcurrencyTests {

    @Autowired
    private TicketTypeService ticketTypeService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private TicketRepository ticketRepository;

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
                List<Ticket> tickets = ticketTypeService.purchaseTickets(buyerIds.get(i), eventId, ticketTypeId, 1);
                assertEquals(1, tickets.size());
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

        int persistedActive = ticketRepository.countByTicketTypeIdAndStatusIn(
                ticketTypeId, EnumSet.of(TicketEventStatus.PURCHASED));
        assertEquals(totalAvailable, persistedActive, "Database active ticket count must equal totalAvailable");
    }

    @Test
    void concurrentMultiTicketPurchaseIsAtomicWithZeroPartialOversell() throws Exception {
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
                List<Ticket> tickets = ticketTypeService.purchaseTickets(
                        buyerIds.get(i), eventId, ticketTypeId, requestQuantity);
                assertEquals(requestQuantity, tickets.size());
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

        int persistedActive = ticketRepository.countByTicketTypeIdAndStatusIn(
                ticketTypeId, EnumSet.of(TicketEventStatus.PURCHASED));
        assertEquals(6, persistedActive, "Database must hold exactly 6 tickets with zero partial batch");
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
                ticketTypeService.purchaseTickets(spammerId, eventId, chosenTicketTypeId, 1);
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

        int persistedForUser = ticketRepository.countByTicketTypeEventIdAndPurchaserIdAndStatusIn(
                eventId, spammerId, EnumSet.of(TicketEventStatus.PURCHASED));
        assertEquals(10, persistedForUser);
    }

    @Test
    void cancelledAndExpiredTicketsDoNotConsumeInventoryUnderConcurrency() throws Exception {
        int totalAvailable = 3;
        int threadCount = 10;

        Event event = createPublishedEventWithTicketTypes(List.of(
                new TicketTypeSeed("Reclaimed Seat", 150.0, totalAvailable)));
        UUID eventId = event.getId();
        TicketType ticketType = event.getTicketTypes().get(0);
        UUID ticketTypeId = ticketType.getId();

        User seedUser = userRepository.findById(createUsers(1, "seed-buyer").get(0)).orElseThrow();
        // Pre-seed: 2 CANCELLED + 1 EXPIRED (should NOT count) + 1 PURCHASED (counts -> 2 seats remain)
        ticketRepository.saveAll(List.of(
                Ticket.builder().purchaser(seedUser).ticketType(ticketType).status(TicketEventStatus.CANCELLED).build(),
                Ticket.builder().purchaser(seedUser).ticketType(ticketType).status(TicketEventStatus.CANCELLED).build(),
                Ticket.builder().purchaser(seedUser).ticketType(ticketType).status(TicketEventStatus.EXPIRED).build(),
                Ticket.builder().purchaser(seedUser).ticketType(ticketType).status(TicketEventStatus.PURCHASED).build()));

        List<UUID> buyerIds = createUsers(threadCount, "reclaim-buyer");

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger soldOutCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = new CopyOnWriteArrayList<>();

        runConcurrently(threadCount, i -> {
            try {
                ticketTypeService.purchaseTickets(buyerIds.get(i), eventId, ticketTypeId, 1);
                successCount.incrementAndGet();
            } catch (TicketSoldOutException ex) {
                soldOutCount.incrementAndGet();
            } catch (Throwable ex) {
                unexpectedErrors.add(ex);
            }
        });

        assertTrue(unexpectedErrors.isEmpty(), "Unexpected errors: " + unexpectedErrors);
        assertEquals(2, successCount.get(), "Exactly 2 remaining seats should be sold");
        assertEquals(threadCount - 2, soldOutCount.get());

        int activeCount = ticketRepository.countByTicketTypeIdAndStatusIn(
                ticketTypeId, EnumSet.of(TicketEventStatus.PURCHASED));
        assertEquals(totalAvailable, activeCount, "Total active PURCHASED tickets must equal 3");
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
