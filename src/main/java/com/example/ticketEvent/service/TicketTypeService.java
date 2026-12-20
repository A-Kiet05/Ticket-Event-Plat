package com.example.ticketEvent.service;

import java.util.List;
import java.util.UUID;

import com.example.ticketEvent.domain.entities.Ticket;

public interface TicketTypeService {

    Ticket purchaseTicket(UUID userId, UUID eventId, UUID ticketTypeId);

    List<Ticket> purchaseTickets(UUID userId, UUID eventId, UUID ticketTypeId, int quantity);

}
