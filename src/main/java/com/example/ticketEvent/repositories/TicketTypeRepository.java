package com.example.ticketEvent.repositories;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.ticketEvent.domain.entities.TicketType;

import jakarta.persistence.LockModeType;

@Repository
public interface TicketTypeRepository extends JpaRepository<TicketType, UUID> {

    @Query("SELECT tt FROM TicketType tt WHERE tt.id = :id")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TicketType> findByIdWithLock(@Param("id") UUID id);

    // Locks the ticket type row while verifying it belongs to the specified event
    @Query("SELECT tt FROM TicketType tt JOIN FETCH tt.event e WHERE tt.id = :id AND e.id = :eventId")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TicketType> findByIdAndEventIdWithLock(@Param("id") UUID id, @Param("eventId") UUID eventId);
}
