package com.example.ticketEvent.repositories;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;

@Repository
public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    Integer countByTicketTypeId(UUID ticketTypeId);

    int countByTicketTypeIdAndStatusIn(UUID ticketTypeId, Collection<TicketEventStatus> statuses);

    int countByTicketTypeEventIdAndPurchaserIdAndStatusIn(
            UUID eventId,
            UUID purchaserId,
            Collection<TicketEventStatus> statuses);

    boolean existsByTicketTypeEventIdAndStatusIn(UUID eventId, Collection<TicketEventStatus> statuses);

    Page<Ticket> findByPurchaserId(UUID purchaserId, Pageable pageable);

    Optional<Ticket> findById(UUID ticketId);

    Optional<Ticket> findByIdAndPurchaserId(UUID ticketId, UUID purchaserId);

}
