package com.example.ticketEvent.service.imple;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.EventStatus;
import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.domain.entities.TicketType;
import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.exceptions.TicketLimitExceededException;
import com.example.ticketEvent.exceptions.TicketPurchaseNotAllowedException;
import com.example.ticketEvent.exceptions.TicketSoldOutException;
import com.example.ticketEvent.exceptions.TicketTypeNotFoundException;
import com.example.ticketEvent.exceptions.UserNotFoundException;
import com.example.ticketEvent.repositories.TicketOrderRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.TicketTypeRepository;
import com.example.ticketEvent.repositories.UserRepository;
import com.example.ticketEvent.service.TicketTypeService;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Service
public class TicketTypeServiceImpl implements TicketTypeService {

    public static final int MAX_TICKETS_PER_USER_PER_EVENT = 10;

    private final UserRepository userRepository;
    private final TicketTypeRepository ticketTypeRepository;
    private final TicketRepository ticketRepository;
    private final TicketOrderRepository ticketOrderRepository;

    private long holdDurationMinutes = 10L;

    @Value("${app.ticket.hold-duration-minutes:10}")
    public void setHoldDurationMinutes(long holdDurationMinutes) {
        if (holdDurationMinutes < 1) {
            throw new IllegalArgumentException("Hold duration must be at least 1 minute");
        }
        this.holdDurationMinutes = holdDurationMinutes;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TicketOrder reserveTickets(UUID userId, UUID eventId, UUID ticketTypeId, int quantity) {
        if (quantity < 1 || quantity > MAX_TICKETS_PER_USER_PER_EVENT) {
            throw new IllegalArgumentException(
                    String.format("Quantity must be between 1 and %d", MAX_TICKETS_PER_USER_PER_EVENT));
        }

        // Deterministic lock hierarchy (User -> TicketType) prevents deadlocks while strictly enforcing:
        // 1) per-user 10-ticket/event quota even across parallel requests for different ticket types
        // 2) zero overselling per ticket type under READ_COMMITTED (avoids MySQL REPEATABLE READ stale COUNT)
        User user = userRepository.findByIdWithLock(userId)
                .orElseThrow(() -> new UserNotFoundException(
                        String.format("User with ID '%s' was not found", userId)));

        TicketType ticketType = ticketTypeRepository.findByIdAndEventIdWithLock(ticketTypeId, eventId)
                .orElseThrow(() -> new TicketTypeNotFoundException(
                        String.format("Ticket type with ID '%s' was not found for event '%s'", ticketTypeId, eventId)));

        Event event = ticketType.getEvent();
        if (!EventStatus.PUBLISHED.equals(event.getStatus())) {
            throw new TicketPurchaseNotAllowedException("Tickets can only be purchased for published events");
        }

        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(event.getSalesStart()) || now.isAfter(event.getSalesEnd())) {
            throw new TicketPurchaseNotAllowedException("Ticket sales are not open for this event");
        }

        // Lazy-expiration aware counts include PURCHASED plus unexpired HELD tickets (holdExpiresAt > now)
        int userActiveTickets = ticketRepository.countActiveTicketsByEventIdAndPurchaserId(eventId, userId, now);
        if (userActiveTickets + quantity > MAX_TICKETS_PER_USER_PER_EVENT) {
            throw new TicketLimitExceededException(
                    String.format("Each user can hold at most %d active tickets per event", MAX_TICKETS_PER_USER_PER_EVENT));
        }

        int activeTickets = ticketRepository.countActiveTicketsByTicketTypeId(ticketTypeId, now);
        Integer availableTickets = ticketType.getTotalAvailable();
        // Atomic all-or-nothing check: reject the whole batch if remaining inventory cannot satisfy quantity
        if (availableTickets != null && activeTickets + quantity > availableTickets) {
            throw new TicketSoldOutException("Not enough tickets available for the requested quantity");
        }

        LocalDateTime holdExpiresAt = now.plusMinutes(holdDurationMinutes);
        double totalAmount = BigDecimal.valueOf(ticketType.getPrice())
                .multiply(BigDecimal.valueOf(quantity))
                .doubleValue();

        TicketOrder order = TicketOrder.builder()
                .status(OrderStatus.PENDING)
                .totalAmount(totalAmount)
                .holdExpiresAt(holdExpiresAt)
                .purchaser(user)
                .event(event)
                .tickets(new ArrayList<>(quantity))
                .build();
        TicketOrder savedOrder = ticketOrderRepository.save(order);

        // Tickets start in HELD without QR codes; QR codes are generated only after payment confirmation
        for (int i = 0; i < quantity; i++) {
            Ticket ticket = new Ticket();
            ticket.setPurchaser(user);
            ticket.setTicketType(ticketType);
            ticket.setOrder(savedOrder);
            ticket.setStatus(TicketEventStatus.HELD);
            ticket.setHoldExpiresAt(holdExpiresAt);

            Ticket savedTicket = ticketRepository.save(ticket);
            savedOrder.getTickets().add(savedTicket);
        }

        return savedOrder;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Ticket purchaseTicket(UUID userId, UUID eventId, UUID ticketTypeId) {
        return reserveTickets(userId, eventId, ticketTypeId, 1).getTickets().get(0);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<Ticket> purchaseTickets(UUID userId, UUID eventId, UUID ticketTypeId, int quantity) {
        return reserveTickets(userId, eventId, ticketTypeId, quantity).getTickets();
    }
}
