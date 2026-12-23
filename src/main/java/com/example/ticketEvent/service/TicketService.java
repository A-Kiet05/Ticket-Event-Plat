package com.example.ticketEvent.service;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.example.ticketEvent.domain.entities.Ticket;

public interface TicketService {

    Page<Ticket> viewTickets(UUID userId, Pageable pageable);

    Optional<Ticket> getTicketById(UUID ticketId);

    Optional<Ticket> getTicketForUser(UUID userId, UUID ticketId);

    Ticket cancelPurchasedTicket(UUID userId, UUID ticketId);
}
