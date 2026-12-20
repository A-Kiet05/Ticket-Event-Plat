package com.example.ticketEvent.repositories;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.ticketEvent.domain.entities.TicketType;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

@Repository
public interface TicketTypeRepository extends JpaRepository<TicketType, UUID> {

    @Query("SELECT tt FROM TicketType tt WHERE tt.id = :id")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    Optional<TicketType> findByIdWithLock(@Param("id") UUID id);

    // Lock #2 in purchase lock hierarchy: locks ONLY the ticket_types row (no JOIN FETCH)
    // so MySQL InnoDB does not lock the parent events row and buyers of different ticket types run concurrently
    @Query("SELECT tt FROM TicketType tt WHERE tt.id = :id AND tt.event.id = :eventId")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    Optional<TicketType> findByIdAndEventIdWithLock(@Param("id") UUID id, @Param("eventId") UUID eventId);
}
