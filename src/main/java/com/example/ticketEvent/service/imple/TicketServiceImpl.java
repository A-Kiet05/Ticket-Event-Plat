package com.example.ticketEvent.service.imple;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.example.ticketEvent.domain.entities.Event;
import com.example.ticketEvent.domain.entities.EventStatus;
import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.domain.entities.QrCodeStatus;
import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.domain.entities.TicketValidationStatus;
import com.example.ticketEvent.exceptions.TicketCancellationNotAllowedException;
import com.example.ticketEvent.exceptions.TicketNotFoundException;
import com.example.ticketEvent.repositories.TicketOrderRepository;
import com.example.ticketEvent.repositories.TicketRepository;
import com.example.ticketEvent.repositories.TicketValidationRepository;
import com.example.ticketEvent.service.QrCodeService;
import com.example.ticketEvent.service.TicketService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class TicketServiceImpl implements TicketService {

    private final TicketRepository ticketRepository;
    private final TicketOrderRepository ticketOrderRepository;
    private final TicketValidationRepository ticketValidationRepository;
    private final QrCodeService qrCodeService;

    @Override
    public Page<Ticket> viewTickets(UUID userId, Pageable pageable) {
        return ticketRepository.findByPurchaserId(userId, pageable);
    }

    @Override
    public Optional<Ticket> getTicketById(UUID ticketId) {
        return ticketRepository.findById(ticketId);
    }

    @Override
    public Optional<Ticket> getTicketForUser(UUID userId, UUID ticketId) {
        return ticketRepository.findByIdAndPurchaserId(ticketId, userId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Ticket cancelPurchasedTicket(UUID userId, UUID ticketId) {
        // Fetch parent orderId via scalar query first so Ticket is not cached in JPA L1 before row locks are acquired.
        // Lock hierarchy (TicketOrder -> Ticket) prevents deadlocks with check-in (Ticket only) and sibling cancellations.
        TicketOrder lockedOrder = ticketRepository.findOrderIdByIdAndPurchaserId(ticketId, userId)
                .flatMap(ticketOrderRepository::findByIdWithLock)
                .orElse(null);

        Ticket ticket = ticketRepository.findByIdWithLock(ticketId)
                .filter(t -> t.getPurchaser() != null && userId.equals(t.getPurchaser().getId()))
                .orElseThrow(() -> new TicketNotFoundException(
                        String.format("Ticket with ID '%s' was not found", ticketId)));

        if (TicketEventStatus.HELD.equals(ticket.getStatus())) {
            throw new TicketCancellationNotAllowedException(
                    "Held tickets must be cancelled via their pending order");
        }

        if (!TicketEventStatus.PURCHASED.equals(ticket.getStatus())) {
            throw new TicketCancellationNotAllowedException("Only purchased tickets can be cancelled");
        }

        Event event = ticket.getTicketType().getEvent();
        if (EventStatus.COMPLETED.equals(event.getStatus()) || EventStatus.CANCELLED.equals(event.getStatus())) {
            throw new TicketCancellationNotAllowedException(
                    "Cannot cancel a ticket for a completed or cancelled event");
        }

        if (event.getStart() != null && !LocalDateTime.now().isBefore(event.getStart())) {
            throw new TicketCancellationNotAllowedException(
                    "Cannot cancel a ticket after the event has started");
        }

        if (ticketValidationRepository.existsByTicketIdAndStatus(ticketId, TicketValidationStatus.VALID)) {
            throw new TicketCancellationNotAllowedException(
                    "Cannot cancel a ticket that has already been checked in");
        }

        ticket.setStatus(TicketEventStatus.CANCELLED);
        Ticket savedTicket = ticketRepository.saveAndFlush(ticket);

        // Immediately revoke active QR codes so cancelled tickets cannot pass check-in
        qrCodeService.invalidateActiveQrCodes(ticketId, QrCodeStatus.EXPIRED);

        // If every ticket in the parent order is now CANCELLED, transition the parent order to CANCELLED as well
        if (lockedOrder != null
                && !ticketRepository.existsByOrderIdAndStatusNot(lockedOrder.getId(), TicketEventStatus.CANCELLED)) {
            lockedOrder.setStatus(OrderStatus.CANCELLED);
            ticketOrderRepository.save(lockedOrder);
        }

        return savedTicket;
    }

}
